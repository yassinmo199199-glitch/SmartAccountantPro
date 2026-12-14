package com.smartaccountant.pro.services

import android.content.Context
import com.smartaccountant.pro.data.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

data class ProductImportResult(
    val products: List<ProductEntity> = emptyList(),
    val movements: List<StockMovementEntity> = emptyList(),
    val parsedRows: Int = 0,
    val skippedBlankNames: Int = 0,
    val warehouseFallbacks: Int = 0,
    val skippedDuplicates: Int = 0,
    val sheetWarehouses: List<String> = emptyList(),
    val errorMessage: String? = null
)

class ExcelImportExportService(private val context: Context) {

    fun exportStatementCsv(account: AccountEntity, rows: List<StatementRow>): File {
        val outDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(outDir, "statement_${account.name}_${System.currentTimeMillis()}.csv")
        val sb = StringBuilder("﻿")
        sb.appendLine("التاريخ,نوع المستند,رقم المستند,عليه,له,البيان")
        for (r in rows) {
            sb.appendLine("${r.dateMillis},${r.docType},${r.docNumber},${r.debit},${r.credit},\"${r.description.replace("\"", "'")}\"")
        }
        file.writeText(sb.toString(), Charsets.UTF_8)
        return file
    }

    fun parseAccountsFromCsv(
        inputStream: InputStream,
        companyId: String,
        defaultCurrencyId: String
    ): List<AccountEntity> {
        val lines = inputStream.bufferedReader(Charsets.UTF_8).readLines()
        val result = mutableListOf<AccountEntity>()
        for ((index, rawLine) in lines.withIndex()) {
            if (index == 0 && rawLine.contains("الاسم")) continue
            val cols = rawLine.split(",", ";", "\t").map { it.trim().removeSurrounding("\"") }
            if (cols.isEmpty() || cols[0].isBlank()) continue
            result.add(
                AccountEntity(
                    companyId = companyId,
                    name = cols[0],
                    notes = cols.getOrElse(1) { "" },
                    phone = cols.getOrElse(2) { "" },
                    openingDebit = cols.getOrElse(3) { "0" }.toDoubleOrNull() ?: 0.0,
                    openingCredit = cols.getOrElse(4) { "0" }.toDoubleOrNull() ?: 0.0,
                    defaultCurrencyId = defaultCurrencyId
                )
            )
        }
        return result
    }

    fun parseProductsFromCsv(
        inputStream: InputStream,
        companyId: String,
        warehouseId: String
    ): List<ProductEntity> {
        val lines = inputStream.bufferedReader(Charsets.UTF_8).readLines()
        val result = mutableListOf<ProductEntity>()
        for ((index, rawLine) in lines.withIndex()) {
            if (index == 0 && rawLine.contains("الصنف")) continue
            val cols = rawLine.split(",", ";", "\t").map { it.trim().removeSurrounding("\"") }
            if (cols.isEmpty() || cols[0].isBlank()) continue
            result.add(
                ProductEntity(
                    companyId = companyId,
                    warehouseId = warehouseId,
                    name = cols[0],
                    barcode = cols.getOrElse(1) { "" },
                    unit1Name = cols.getOrElse(2) { "حبة" }.ifBlank { "حبة" },
                    purchasePrice1 = cols.getOrElse(3) { "0" }.toDoubleOrNull() ?: 0.0,
                    salePrice1 = cols.getOrElse(4) { "0" }.toDoubleOrNull() ?: 0.0,
                    stockQuantity = cols.getOrElse(5) { "0" }.toDoubleOrNull() ?: 0.0
                )
            )
        }
        return result
    }

    suspend fun parseProductsSpreadsheet(
        inputStream: InputStream,
        companyId: String,
        warehouses: List<WarehouseEntity>
    ): ProductImportResult = withContext(Dispatchers.IO) {
        try {
            val bytes = inputStream.readBytes()
            if (bytes.isEmpty()) return@withContext ProductImportResult(errorMessage = "الملف فارغ")
            val rows: List<List<String>> = if (bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
                parseXlsxRows(bytes)
            } else {
                parseCsvRows(bytes)
            }
            buildImportedProducts(rows, companyId, warehouses)
        } catch (e: Exception) {
            ProductImportResult(errorMessage = "تعذر قراءة الملف: ${e.message ?: "خطأ غير معروف"}")
        }
    }

    private fun parseCsvRows(bytes: ByteArray): List<List<String>> {
        var text = bytes.toString(Charsets.UTF_8)
        if (text.isNotEmpty() && text[0] == '\uFEFF') text = text.substring(1)
        val lines = text.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.isEmpty()) return emptyList()
        val first = lines.first()
        val delimiter = when {
            first.contains('\t') -> "\t"
            first.count { it == ';' } > first.count { it == ',' } -> ";"
            else -> ","
        }
        return lines.map { line -> line.split(delimiter).map { it.trim().removeSurrounding("\"") } }
    }

    private fun newXmlPullParser(): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = true
        val parser = factory.newPullParser()
        parser.setFeature("http://xmlpull.org/v1/doc/features.html#process-namespaces", true)
        return parser
    }

    private fun parseSharedStringsWithPull(xml: ByteArray): List<String> {
        val parser = newXmlPullParser()
        parser.setInput(ByteArrayInputStream(xml), "UTF-8")
        val out = mutableListOf<String>()
        var currentSi: StringBuilder? = null
        var inT = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "si" -> currentSi = StringBuilder()
                    "t" -> inT = true
                }
                XmlPullParser.TEXT -> if (inT) currentSi?.append(parser.text)
                XmlPullParser.END_TAG -> when (parser.name) {
                    "t" -> inT = false
                    "si" -> {
                        currentSi?.let { out.add(it.toString()) }
                        currentSi = null
                    }
                }
            }
            event = parser.next()
        }
        return out
    }

    private fun parseSheetRowsWithPull(xml: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val parser = newXmlPullParser()
        parser.setInput(ByteArrayInputStream(xml), "UTF-8")
        val rows = mutableListOf<List<String>>()
        var currentRowCells: MutableMap<Int, String>? = null
        var currentCol = -1
        var currentType: String? = null
        var cellText = StringBuilder()
        var captureText = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "row" -> currentRowCells = mutableMapOf()
                    "c" -> {
                        currentCol = columnIndexFromRef(
                            parser.getAttributeValue(null, "r") ?: "",
                            currentRowCells?.keys?.maxOrNull() ?: -1
                        )
                        currentType = parser.getAttributeValue(null, "t")
                        cellText = StringBuilder()
                        captureText = false
                    }
                    "v", "t" -> captureText = true
                }
                XmlPullParser.TEXT -> if (captureText) cellText.append(parser.text)
                XmlPullParser.END_TAG -> when (parser.name) {
                    "v", "t" -> captureText = false
                    "c" -> {
                        val raw = cellText.toString().trim()
                        val value = if (currentType == "s") {
                            raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: ""
                        } else {
                            raw
                        }
                        if (currentCol >= 0) currentRowCells?.put(currentCol, value)
                    }
                    "row" -> {
                        val cells = currentRowCells
                        if (!cells.isNullOrEmpty()) {
                            val width = (cells.keys.maxOrNull() ?: -1) + 1
                            rows.add(List(width) { idx -> cells[idx].orEmpty() })
                        }
                        currentRowCells = null
                    }
                }
            }
            event = parser.next()
        }
        return rows
    }

    private fun parseXlsxRows(bytes: ByteArray): List<List<String>> {
        var sharedStrings: List<String> = emptyList()
        var sheetBytes: ByteArray? = null
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                when {
                    name.endsWith("sharedStrings.xml") -> sharedStrings = parseSharedStringsWithPull(zip.readBytes())
                    sheetBytes == null && name.startsWith("xl/worksheets/") && name.endsWith(".xml") -> sheetBytes = zip.readBytes()
                    else -> zip.readBytes()
                }
                entry = zip.nextEntry
            }
        }
        val sheet = sheetBytes ?: throw IllegalArgumentException("لا توجد ورقة عمل في الملف")
        return parseSheetRowsWithPull(sheet, sharedStrings)
    }

    private fun columnIndexFromRef(ref: String, fallback: Int): Int {
        val letters = ref.takeWhile { it.isLetter() }
        if (letters.isEmpty()) return fallback + 1
        var idx = 0
        for (ch in letters) idx = idx * 26 + (ch.uppercaseChar() - 'A' + 1)
        return idx - 1
    }

    private fun parseQuantity(raw: String): Double {
        if (raw.isBlank()) return 0.0
        val sb = StringBuilder()
        for (ch in raw) {
            when (ch) {
                in '٠'..'٩' -> sb.append('0' + (ch - '٠'))
                '٫' -> sb.append('.')
                ',' -> Unit
                else -> sb.append(ch)
            }
        }
        return (sb.toString().trim().toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
    }

    private fun buildImportedProducts(
        rows: List<List<String>>,
        companyId: String,
        warehouses: List<WarehouseEntity>
    ): ProductImportResult {
        if (rows.isEmpty()) return ProductImportResult(errorMessage = "الملف لا يحتوي صفوفاً")

        fun normalizeHeader(s: String): String =
            s.trim().lowercase().replace("أ", "ا").replace("إ", "ا").replace("آ", "ا").replace("ى", "ي").replace("ة", "ه")

        val codeKeys = listOf("رقم الصنف", "كود الصنف", "الباركود", "كود", "رقم", "sku", "barcode", "code")
        val nameKeys = listOf("اسم الصنف", "الصنف", "الاسم", "name")
        val unitKeys = listOf("الوحده", "وحدة", "unit")
        val warehouseKeys = listOf("المخزن", "warehouse")
        val qtyKeys = listOf("الكميه المتوفره", "الكميه", "الرصيد", "المتوفر", "quantity", "qty", "stock")

        fun findColumn(row: List<String>, keys: List<String>, used: Set<Int>): Int =
            row.indices.firstOrNull { idx ->
                idx !in used && keys.any { normalizeHeader(row[idx]).contains(it) }
            } ?: -1

        var headerRowIdx = -1
        var codeIdx = -1
        var nameIdx = -1
        var unitIdx = -1
        var warehouseIdx = -1
        var qtyIdx = -1
        var bestScore = 0
        for (i in 0 until minOf(5, rows.size)) {
            val used = mutableSetOf<Int>()
            val cCode = findColumn(rows[i], codeKeys, used).also { if (it >= 0) used.add(it) }
            val cName = findColumn(rows[i], nameKeys, used).also { if (it >= 0) used.add(it) }
            val cUnit = findColumn(rows[i], unitKeys, used).also { if (it >= 0) used.add(it) }
            val cWh = findColumn(rows[i], warehouseKeys, used).also { if (it >= 0) used.add(it) }
            val cQty = findColumn(rows[i], qtyKeys, used).also { if (it >= 0) used.add(it) }
            val score = listOf(cCode, cName, cUnit, cWh, cQty).count { it >= 0 }
            if (cName >= 0 && score > bestScore) {
                bestScore = score
                headerRowIdx = i
                codeIdx = cCode; nameIdx = cName; unitIdx = cUnit; warehouseIdx = cWh; qtyIdx = cQty
            }
        }
        val dataStart: Int
        if (headerRowIdx >= 0) {
            dataStart = headerRowIdx + 1
        } else {
            codeIdx = 0; nameIdx = 1; unitIdx = 2; warehouseIdx = 3; qtyIdx = 4
            dataStart = 0
        }

        val now = System.currentTimeMillis()
        val grouped = LinkedHashMap<String, ProductEntity>()
        val movements = mutableListOf<StockMovementEntity>()
        var parsed = 0
        var skippedBlank = 0
        var fallbacks = 0
        var mergedDuplicates = 0
        val sheetWarehouses = LinkedHashSet<String>()
        val defaultWarehouse = warehouses.firstOrNull { it.isDefault } ?: warehouses.firstOrNull()

        for ((rowIndex, row) in rows.drop(dataStart).withIndex()) {
            if (row.all { it.isBlank() }) continue
            parsed++
            fun cell(idx: Int): String = if (idx >= 0) row.getOrElse(idx) { "" } else ""
            val name = cell(nameIdx).trim()
            if (name.isBlank()) {
                skippedBlank++
                continue
            }
            val code = cell(codeIdx).trim()
            val warehouseName = cell(warehouseIdx).trim()
            if (warehouseName.isNotBlank()) sheetWarehouses.add(warehouseName)
            val warehouse = warehouses.firstOrNull { it.name.trim().equals(warehouseName, ignoreCase = true) }
            if (warehouse == null && warehouseName.isNotBlank()) fallbacks++
            val resolvedWarehouseId = warehouse?.id ?: defaultWarehouse?.id ?: "wh-main"
            val qty = parseQuantity(cell(qtyIdx))
            val key = if (code.isNotBlank()) code else "name:" + name.trim().lowercase() + "|" + cell(unitIdx).trim().lowercase()
            val existing = grouped[key]
            val product = if (existing == null) {
                ProductEntity(
                    companyId = companyId,
                    warehouseId = resolvedWarehouseId,
                    name = name,
                    barcode = code,
                    unit1Name = cell(unitIdx).trim().ifBlank { "حبة" },
                    stockQuantity = qty
                )
            } else {
                mergedDuplicates++
                existing.copy(stockQuantity = existing.stockQuantity + qty)
            }
            grouped[key] = product
            if (qty > 0) {
                movements.add(
                    StockMovementEntity(
                        id = "${product.id}_import_${movements.size}",
                        companyId = companyId,
                        productId = product.id,
                        warehouseId = resolvedWarehouseId,
                        sourceDocId = "excel-import",
                        deltaQuantity = qty,
                        updatedAt = now
                    )
                )
            }
        }
        return ProductImportResult(
            products = grouped.values.toList(),
            movements = movements,
            parsedRows = parsed,
            skippedBlankNames = skippedBlank,
            warehouseFallbacks = fallbacks,
            skippedDuplicates = mergedDuplicates,
            sheetWarehouses = sheetWarehouses.toList()
        )
    }
}
