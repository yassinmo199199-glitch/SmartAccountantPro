package com.smartaccountant.pro.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartaccountant.pro.core.utils.CurrencyFormatter
import com.smartaccountant.pro.core.utils.DateUtils
import com.google.gson.Gson
import com.smartaccountant.pro.data.model.AccountEntity
import com.smartaccountant.pro.data.model.InvoiceEntity
import com.smartaccountant.pro.data.model.ProductEntity
import com.smartaccountant.pro.data.model.SyncStatus
import com.smartaccountant.pro.data.model.VoucherEntity
import com.smartaccountant.pro.ui.theme.CreditGreen
import com.smartaccountant.pro.ui.theme.DebitRed
import com.smartaccountant.pro.ui.theme.TopBarDark
import com.smartaccountant.pro.ui.viewmodel.MainViewModel
import kotlinx.coroutines.launch

private data class ConflictEntry(
    val kind: String,
    val id: String,
    val kindLabel: String,
    val title: String,
    val subtitle: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncCenterScreen(mainViewModel: MainViewModel, onBack: () -> Unit) {
    val session by mainViewModel.session.collectAsState()
    val companyId = session.activeCompany?.id ?: ""
    val syncState by mainViewModel.syncState.collectAsState()
    val scope = rememberCoroutineScope()
    var resolvingId by remember { mutableStateOf<String?>(null) }

    val accounts by mainViewModel.container.db.accountDao().observeAccounts(companyId).collectAsState(initial = emptyList())
    val vouchers by mainViewModel.container.db.voucherDao().observeVouchers(companyId).collectAsState(initial = emptyList())
    val invoices by mainViewModel.container.db.invoiceDao().observeInvoices(companyId).collectAsState(initial = emptyList())
    val products by mainViewModel.container.db.inventoryDao().observeProducts(companyId).collectAsState(initial = emptyList())

    val conflicts = remember(accounts, vouchers, invoices, products) {
        buildList {
            accounts.filter { it.syncStatus == SyncStatus.CONFLICT }.forEach { a ->
                add(ConflictEntry("account", a.id, "حساب", a.name, a.category.arabicTitle))
            }
            vouchers.filter { it.syncStatus == SyncStatus.CONFLICT }.forEach { v ->
                add(
                    ConflictEntry(
                        "voucher", v.id, "سند",
                        v.displayNumber.ifBlank { v.type.arabicTitle },
                        "${v.type.arabicTitle} • ${CurrencyFormatter.format(v.amount)} • ${DateUtils.formatDate(v.dateMillis)}"
                    )
                )
            }
            invoices.filter { it.syncStatus == SyncStatus.CONFLICT }.forEach { inv ->
                add(
                    ConflictEntry(
                        "invoice", inv.id, "فاتورة",
                        inv.displayNumber.ifBlank { "#${inv.invoiceNumber}" },
                        "${inv.type.arabicTitle} • ${CurrencyFormatter.format(inv.netTotal)}"
                    )
                )
            }
            products.filter { it.syncStatus == SyncStatus.CONFLICT }.forEach { p ->
                add(ConflictEntry("product", p.id, "صنف", p.name, "الكمية بالمخزون: ${p.stockQuantity}"))
            }
        }
    }

    val productsSynced = products.count { it.syncStatus == SyncStatus.SYNCED }
    val accountsSynced = accounts.count { it.syncStatus == SyncStatus.SYNCED }
    val vouchersSynced = vouchers.count { it.syncStatus == SyncStatus.SYNCED }
    val invoicesSynced = invoices.count { it.syncStatus == SyncStatus.SYNCED }

    fun keepMine(entry: ConflictEntry) {
        scope.launch {
            resolvingId = entry.id
            try {
                val now = System.currentTimeMillis()
                val db = mainViewModel.container.db
                when (entry.kind) {
                    "account" -> db.accountDao().getAccountById(entry.id)?.let {
                        db.accountDao().upsertAccount(it.copy(syncStatus = SyncStatus.PENDING_UPDATE, conflictJson = null, updatedAt = now))
                    }
                    "voucher" -> db.voucherDao().getVoucherById(entry.id)?.let {
                        db.voucherDao().upsertVoucher(it.copy(syncStatus = SyncStatus.PENDING_UPDATE, conflictJson = null, updatedAt = now))
                    }
                    "invoice" -> db.invoiceDao().getInvoiceById(entry.id)?.let {
                        db.invoiceDao().upsertInvoice(it.copy(syncStatus = SyncStatus.PENDING_UPDATE, conflictJson = null, updatedAt = now))
                    }
                    "product" -> db.inventoryDao().getProductById(entry.id)?.let {
                        db.inventoryDao().upsertProduct(it.copy(syncStatus = SyncStatus.PENDING_UPDATE, conflictJson = null, updatedAt = now))
                    }
                }
                mainViewModel.showMessage("تم اعتماد نسخة هذا الجهاز، ستُرفع في المزامنة القادمة")
                if (companyId.isNotBlank()) {
                    mainViewModel.container.syncEngine.syncPendingNow(companyId, force = true)
                }
            } catch (e: Exception) {
                mainViewModel.showError(e, "تعذر حل التعارض")
            } finally {
                resolvingId = null
            }
        }
    }

    fun keepCloud(entry: ConflictEntry) {
        scope.launch {
            resolvingId = entry.id
            try {
                val db = mainViewModel.container.db
                val gson = Gson()
                val restored = when (entry.kind) {
                    "account" -> db.accountDao().getAccountById(entry.id)?.conflictJson?.let { json ->
                        gson.fromJson(json, AccountEntity::class.java)?.copy(syncStatus = SyncStatus.SYNCED, conflictJson = null)
                    }?.also { db.accountDao().upsertAccount(it) } != null
                    "voucher" -> db.voucherDao().getVoucherById(entry.id)?.conflictJson?.let { json ->
                        gson.fromJson(json, VoucherEntity::class.java)?.copy(syncStatus = SyncStatus.SYNCED, conflictJson = null)
                    }?.also { db.voucherDao().upsertVoucher(it) } != null
                    "invoice" -> db.invoiceDao().getInvoiceById(entry.id)?.conflictJson?.let { json ->
                        gson.fromJson(json, InvoiceEntity::class.java)?.copy(syncStatus = SyncStatus.SYNCED, conflictJson = null)
                    }?.also { db.invoiceDao().upsertInvoice(it) } != null
                    "product" -> db.inventoryDao().getProductById(entry.id)?.conflictJson?.let { json ->
                        gson.fromJson(json, ProductEntity::class.java)?.copy(syncStatus = SyncStatus.SYNCED, conflictJson = null)
                    }?.also { db.inventoryDao().upsertProduct(it) } != null
                    else -> false
                }
                if (restored) {
                    mainViewModel.showMessage("تم اعتماد نسخة السحابة")
                } else {
                    mainViewModel.showMessage("تعذر قراءة نسخة السحابة لهذا العنصر")
                }
            } catch (e: Exception) {
                mainViewModel.showError(e, "تعذر اعتماد نسخة السحابة")
            } finally {
                resolvingId = null
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("مركز المزامنة", color = Color.White, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع", tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = TopBarDark)
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("حالة المزامنة", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        SyncInfoRow("الاتصال بالسحابة", if (syncState.isOnlineCloudActive) "متصل" else "العمل المحلي", if (syncState.isOnlineCloudActive) CreditGreen else MaterialTheme.colorScheme.onSurfaceVariant)
                        SyncInfoRow("جارٍ المزامنة الآن", if (syncState.isSyncing) "نعم" else "لا")
                        SyncInfoRow("سجلات معلقة للرفع", "${syncState.pendingCount}")
                        SyncInfoRow(
                            "تعارضات مكتشفة",
                            "${conflicts.size}",
                            if (conflicts.isNotEmpty()) DebitRed else MaterialTheme.colorScheme.onSurface
                        )
                        SyncInfoRow(
                            "آخر مزامنة ناجحة",
                            syncState.lastSyncTimeMillis?.let { DateUtils.formatDateTime(it) } ?: "—"
                        )
                        Text(
                            syncState.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("تقدم المزامنة حسب النوع", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        SyncTypeRow("الأصناف", productsSynced, products.size)
                        SyncTypeRow("الحسابات", accountsSynced, accounts.size)
                        SyncTypeRow("السندات", vouchersSynced, vouchers.size)
                        SyncTypeRow("الفواتير", invoicesSynced, invoices.size)
                    }
                }
            }

            item {
                if (syncState.isSyncing) {
                    OutlinedButton(
                        onClick = { mainViewModel.container.syncEngine.stopCurrentSync() },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = DebitRed),
                        border = androidx.compose.foundation.BorderStroke(1.dp, DebitRed)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null, tint = DebitRed)
                        Spacer(Modifier.width(8.dp))
                        Text("إيقاف المزامنة الحالية", fontWeight = FontWeight.Bold, color = DebitRed)
                    }
                } else {
                    Button(
                        onClick = {
                            scope.launch {
                                if (companyId.isNotBlank()) mainViewModel.container.syncEngine.syncPendingNow(companyId, force = true)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Default.Sync, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("مزامنة يدوية شاملة الآن", fontWeight = FontWeight.Bold)
                    }
                }
            }

            item {
                Text("التعارضات التي تحتاج قراراً", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "التعارض يعني تعديل نفس العنصر على جهازين. اعتماد نسخة هذا الجهاز يرفعها فوق السحابة، واعتماد نسخة السحابة يستبدل المحلية بها.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (conflicts.isEmpty()) {
                item {
                    ElevatedCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = CreditGreen, modifier = Modifier.size(40.dp))
                            Text("لا توجد تعارضات — جميع البيانات متزامنة", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            } else {
                items(conflicts, key = { it.kind + it.id }) { entry ->
                    ElevatedCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${entry.kindLabel} — ${entry.title}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(entry.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = { keepMine(entry) }, enabled = resolvingId == null) {
                                    Text("اعتماد نسخة هذا الجهاز")
                                }
                                OutlinedButton(onClick = { keepCloud(entry) }, enabled = resolvingId == null) {
                                    Text("اعتماد نسخة السحابة")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncTypeRow(label: String, synced: Int, total: Int) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            if (total == 0) "—" else "$synced من $total",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = if (total > 0 && synced >= total) CreditGreen else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun SyncInfoRow(label: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = valueColor)
    }
}
