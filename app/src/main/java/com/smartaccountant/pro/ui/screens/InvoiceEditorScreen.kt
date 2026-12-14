package com.smartaccountant.pro.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smartaccountant.pro.core.utils.ArabicTafqeet
import com.smartaccountant.pro.core.utils.CurrencyFormatter
import com.smartaccountant.pro.core.security.PermissionManager
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.delay
import com.smartaccountant.pro.ui.components.appButtonElevation
import com.smartaccountant.pro.ui.components.appOutlinedFieldColors
import com.smartaccountant.pro.data.model.*
import com.smartaccountant.pro.ui.theme.CreditGreen
import com.smartaccountant.pro.ui.theme.DebitRed
import com.smartaccountant.pro.ui.theme.WarningAmber
import com.smartaccountant.pro.ui.viewmodel.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import android.Manifest
import android.content.pm.PackageManager
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun InvoiceEditorScreen(
    initialType: InvoiceType,
    mainViewModel: MainViewModel,
    onBack: () -> Unit,
    preselectedAccountId: String = ""
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val session by mainViewModel.session.collectAsState()
    val companyId = session.activeCompany?.id ?: ""
    val user = session.currentUser
    val canViewCost = PermissionManager.permissionsOf(user).canViewCostAndProfit
    val canPostOnSave = PermissionManager.permissionsOf(user).canPostOrArchiveInvoice

    val accounts by mainViewModel.container.db.accountDao().observeAccounts(companyId).collectAsState(initial = emptyList())
    val products by mainViewModel.container.db.inventoryDao().observeProducts(companyId).collectAsState(initial = emptyList())
    val invoices by mainViewModel.container.db.invoiceDao().observeInvoices(companyId).collectAsState(initial = emptyList())

    var selectedType by remember { mutableStateOf(initialType) }
    var paymentMethod by remember { mutableStateOf(PaymentMethod.CASH) }
    var selectedAccountId by remember { mutableStateOf(preselectedAccountId) }
    var originalInvoiceId by remember { mutableStateOf<String?>(null) }
    var selectedCashBoxId by remember { mutableStateOf("") }
    var dueDateMillis by remember { mutableLongStateOf(defaultInvoiceDueDate()) }
    var invoiceDateMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showDueDatePicker by remember { mutableStateOf(false) }
    var showInvoiceDatePicker by remember { mutableStateOf(false) }
    var barcodeSearch by remember { mutableStateOf("") }
    var showBarcodeScanner by remember { mutableStateOf(false) }
    val cartItems = remember { mutableStateListOf<InvoiceItemEntity>() }

    var selectedProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var selectedUnitLevel by remember { mutableIntStateOf(1) }
    var meteringMode by remember { mutableStateOf(MeteringMode.NONE) }
    var dimLength by remember { mutableStateOf("1") }
    var dimWidth by remember { mutableStateOf("1") }
    var piecesText by remember { mutableStateOf("1") }
    var qtyText by remember { mutableStateOf("1") }
    var customPriceText by remember { mutableStateOf("") }
    var discountText by remember { mutableStateOf("0") }
    var isDiscountPct by remember { mutableStateOf(session.settings.discountAsPercentageDefault) }
    var notes by remember { mutableStateOf("") }
    val attachmentPathState = remember { mutableStateOf<String?>(null) }
    var attachmentPath by attachmentPathState
    val savedAttachmentPath = remember { mutableStateOf<String?>(null) }
    var isCopyingAttachment by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    val barcodeBringIntoView = remember { BringIntoViewRequester() }
    val priceBringIntoView = remember { BringIntoViewRequester() }

    DisposableEffect(Unit) {
        onDispose {
            attachmentPathState.value?.takeIf { it != savedAttachmentPath.value }
                ?.let(mainViewModel.container.voucherAttachmentService::deleteLocalImage)
        }
    }

    fun attachImageUri(uri: Uri) {
        scope.launch {
            isCopyingAttachment = true
            try {
                val imageFile = withContext(Dispatchers.IO) {
                    mainViewModel.container.voucherAttachmentService.copyImage(companyId, uri)
                }
                attachmentPath?.let(mainViewModel.container.voucherAttachmentService::deleteLocalImage)
                attachmentPath = imageFile.absolutePath
            } catch (error: Exception) {
                mainViewModel.showError(error, "تعذر إرفاق صورة الفاتورة")
            } finally {
                isCopyingAttachment = false
            }
        }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) attachImageUri(uri)
    }

    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (success && uri != null) attachImageUri(uri)
    }

    fun launchCameraCapture() {
        try {
            val safeCompanyId = companyId.ifBlank { "default" }.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val dir = File(context.filesDir, "voucher_attachments/$safeCompanyId").apply { if (!isDirectory) mkdirs() }
            val file = File(dir, "cam_${System.currentTimeMillis()}.jpg")
            val uri = androidx.core.content.FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", file
            )
            pendingCameraUri = uri
            cameraLauncher.launch(uri)
        } catch (e: Exception) {
            mainViewModel.showError(e, "فشل فتح الكاميرا")
        }
    }

    LaunchedEffect(accounts, preselectedAccountId) {
        selectedAccountId = accounts.firstOrNull { it.id == preselectedAccountId }?.id
            ?: accounts.firstOrNull()?.id.orEmpty()
    }
    LaunchedEffect(session.cashBoxes) { if (selectedCashBoxId.isEmpty()) selectedCashBoxId = session.cashBoxes.firstOrNull()?.id ?: "" }

    fun selectProduct(prod: ProductEntity) {
        selectedProduct = prod
        selectedUnitLevel = 1
        meteringMode = MeteringMode.NONE
        qtyText = "1"
        customPriceText = (if (selectedType == InvoiceType.PURCHASE) prod.purchasePrice1 else prod.salePrice1).toString()
    }

    // يبحث عن الصنف برقمه/باركوده ويضيفه تلقائياً بكمية 1 (مسح، كتابة، Enter، أو زر إضافة)
    fun addProductByCode(code: String): Boolean {
        val found = products.firstOrNull { it.barcode.equals(code.trim(), ignoreCase = true) } ?: return false
        selectProduct(found)
        val price = if (selectedType == InvoiceType.PURCHASE) found.purchasePrice1 else found.salePrice1
        cartItems.add(
            InvoiceItemEntity(
                companyId = companyId, invoiceId = "", productId = found.id, productName = found.name,
                unitName = found.unit1Name, quantity = 1.0, unitPrice = price,
                costPriceAtTime = found.purchasePrice1, lineTotal = price
            )
        )
        barcodeSearch = ""
        mainViewModel.showMessage("تمت إضافة الصنف: ${found.name}")
        return true
    }

    // كتابة رقم الصنف/الباركود: عند اكتماله والتوقف لحظة يُضاف الصنف المسجل تلقائياً
    LaunchedEffect(barcodeSearch) {
        val code = barcodeSearch.trim()
        if (code.length < 3) return@LaunchedEffect
        delay(800)
        if (barcodeSearch.trim() == code) addProductByCode(code)
    }

    val subTotal = cartItems.sumOf { it.lineTotal }
    val (discountValue, taxValue, netTotal) = mainViewModel.container.invoiceRepository.calculateInvoiceTotals(
        subTotal = subTotal,
        discountInput = discountText.toDoubleOrNull() ?: 0.0,
        isDiscountPercentage = isDiscountPct,
        enableTax = session.settings.enableTax,
        taxPercent = session.settings.defaultTaxPercent,
        calculateTaxAfterDiscount = session.settings.calculateTaxAfterDiscount
    )

    val defaultCurrency = session.currencies.firstOrNull { it.isDefault } ?: session.currencies.firstOrNull()

    fun submitInvoice() {
        val currentUser = user ?: return
        if (isSaving) return
        if (cartItems.isEmpty()) { mainViewModel.showMessage("املأ الفاتورة أولاً"); return }
        if (isCopyingAttachment) { mainViewModel.showMessage("انتظر حتى يكتمل تحميل الصورة"); return }
        if ((selectedType == InvoiceType.SALE_RETURN || selectedType == InvoiceType.PURCHASE_RETURN) &&
            originalInvoiceId == null
        ) {
            mainViewModel.showMessage("اختر الفاتورة الأصلية للمردود")
            return
        }
        val defaultCur = session.currencies.firstOrNull { it.isDefault }
        val defaultWh = session.warehouses.firstOrNull { it.isDefault } ?: session.warehouses.firstOrNull()
        scope.launch {
            isSaving = true
            try {
                val localAttachment = attachmentPath?.let(::File)
                val uploadedUrl = if (localAttachment != null && localAttachment.isFile) {
                    runCatching {
                        mainViewModel.container.cloudMediaStorage.compressAndUploadAttachment(companyId, localAttachment, "invoices")
                    }.getOrDefault("")
                } else ""
                val attachmentUrl = uploadedUrl.ifBlank { localAttachment?.absolutePath.orEmpty() }
                mainViewModel.container.invoiceRepository.saveInvoice(
                    currentUser = currentUser,
                    invoice = InvoiceEntity(
                        companyId = companyId, invoiceNumber = 0, type = selectedType, paymentMethod = paymentMethod,
                        dateMillis = invoiceDateMillis,
                        accountId = selectedAccountId, originalInvoiceId = originalInvoiceId,
                        cashBoxId = selectedCashBoxId.ifBlank { session.cashBoxes.firstOrNull()?.id },
                        warehouseId = defaultWh?.id ?: "wh-main",
                        currencyId = defaultCur?.id ?: "cur-yer",
                        exchangeRate = defaultCur?.sellRate ?: 1.0, subTotal = subTotal, discountAmount = discountValue,
                        isDiscountPercentage = isDiscountPct, taxAmount = taxValue, netTotal = netTotal,
                        paidAmount = if (paymentMethod == PaymentMethod.CASH) netTotal else 0.0,
                        dueDateMillis = dueDateMillis,
                        notes = notes.trim(),
                        attachmentUrl = attachmentUrl,
                        isPosted = canPostOnSave
                    ),
                    items = cartItems.toList()
                )
                mainViewModel.showMessage(
                    if (canPostOnSave) "تم حفظ الفاتورة وترحيلها بنجاح"
                    else "تم حفظ الفاتورة كمسودة — رحّلها من قائمة الفواتير لتظهر في كشف الحساب"
                )
                savedAttachmentPath.value = attachmentPath
                onBack()
            } catch (e: Exception) {
                mainViewModel.showError(e, "تعذر حفظ الفاتورة")
            } finally {
                isSaving = false
            }
        }
    }

    if (showBarcodeScanner) {
        BarcodeScannerDialog(
            onResult = { scanned ->
                showBarcodeScanner = false
                barcodeSearch = scanned.trim()
                if (!addProductByCode(scanned)) {
                    mainViewModel.showMessage("لا يوجد صنف مسجل بهذا الباركود: ${scanned.trim()}")
                }
            },
            onDismiss = { showBarcodeScanner = false }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("${selectedType.arabicTitle} — فوترة", fontWeight = FontWeight.Bold)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.primaryContainer) {
                                Text(if (canPostOnSave) "ترحيل عند الحفظ" else "مسودة", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                            }
                            Text(session.activeCompany?.nameAr.orEmpty(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") } }
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 8.dp, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(if (session.settings.enableTax) "الإجمالي النهائي شامل الضريبة" else "الإجمالي النهائي", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(netTotal.formatMoney(defaultCurrency?.symbol.orEmpty()), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                    Button(onClick = { submitInvoice() }, enabled = !isSaving, elevation = appButtonElevation(), modifier = Modifier.height(52.dp), shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(when { isSaving -> "جارٍ الحفظ..."; canPostOnSave -> "حفظ وترحيل"; else -> "حفظ كمسودة" }, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // ===== نوع الفاتورة والدفع والتاريخ =====
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            InvoiceType.entries.forEach { t ->
                                FilterChip(
                                    selected = selectedType == t,
                                    onClick = { selectedType = t; originalInvoiceId = null },
                                    label = { Text(t.arabicTitle, fontSize = 12.sp) },
                                )
                            }
                        }
            }

            // ===== العميل/المورد + الصندوق + الباركود =====
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                            Icon(Icons.Default.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(7.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Text("العميل والبيانات الأساسية", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AccountPicker(
                            accounts = accounts,
                            selectedId = selectedAccountId,
                            onSelect = { selectedAccountId = it; originalInvoiceId = null },
                            modifier = Modifier.weight(1f)
                        )
                        CashBoxPicker(cashBoxes = session.cashBoxes, selectedId = selectedCashBoxId, onSelect = { selectedCashBoxId = it }, modifier = Modifier.weight(1f))
                    }
                    accounts.find { it.id == selectedAccountId }?.phone?.takeIf { it.isNotBlank() }?.let { phone ->
                        OutlinedTextField(
                            value = phone, onValueChange = {}, readOnly = true,
                            label = { Text("رقم الجوال") },
                            leadingIcon = { Icon(Icons.Default.Phone, contentDescription = null) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp), colors = appOutlinedFieldColors()
                        )
                    }
                    Text("طريقة الدفع", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (selectedType != InvoiceType.SALE_RETURN && selectedType != InvoiceType.PURCHASE_RETURN) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PaymentMethod.entries.forEach { pm ->
                                    FilterChip(
                                        selected = paymentMethod == pm,
                                        onClick = { paymentMethod = pm },
                                        label = { Text(pm.arabicTitle, fontSize = 12.sp) }
                                    )
                                }
                            }
                        } else {
                            Text(
                                "طريقة الدفع تُحدد من الفاتورة الأصلية: ${invoices.firstOrNull { it.id == originalInvoiceId }?.paymentMethod?.arabicTitle ?: "اختر الفاتورة الأصلية"}",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { showInvoiceDatePicker = true },
                                modifier = Modifier.height(38.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Event, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("تاريخ الفاتورة: ${com.smartaccountant.pro.core.utils.DateUtils.formatDate(invoiceDateMillis)}")
                            }
                            if (paymentMethod == PaymentMethod.CREDIT) {
                                OutlinedButton(
                                    onClick = { showDueDatePicker = true },
                                    modifier = Modifier.height(38.dp),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Default.EventAvailable, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("الاستحقاق: ${com.smartaccountant.pro.core.utils.DateUtils.formatDate(dueDateMillis)}")
                                }
                            }
                        }
                    if (selectedType == InvoiceType.SALE_RETURN || selectedType == InvoiceType.PURCHASE_RETURN) {
                        val sourceTypes = if (selectedType == InvoiceType.SALE_RETURN) {
                            setOf(InvoiceType.SALE, InvoiceType.FREE_SALE)
                        } else {
                            setOf(InvoiceType.PURCHASE, InvoiceType.FREE_PURCHASE)
                        }
                        val originalInvoices = invoices.filter {
                            it.accountId == selectedAccountId && it.type in sourceTypes &&
                                it.isPosted && !it.isArchived && !it.isDeleted
                        }
                        SourceInvoicePicker(
                            invoices = originalInvoices,
                            selectedId = originalInvoiceId,
                            onSelect = { selected ->
                                originalInvoiceId = selected.id
                                paymentMethod = selected.paymentMethod
                            }
                        )
                        if (originalInvoices.isEmpty()) {
                            Text(
                                "لا توجد فواتير مرحّلة لهذا الحساب يمكن إرجاعها.",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = barcodeSearch, onValueChange = { barcodeSearch = it },
                            label = { Text("امسح أو اكتب رقم الصنف/الباركود") },
                            leadingIcon = {
                                IconButton(onClick = { showBarcodeScanner = true }) {
                                    Icon(Icons.Default.QrCodeScanner, contentDescription = "مسح الباركود بالكاميرا")
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (!addProductByCode(barcodeSearch)) {
                                        mainViewModel.showMessage("لا يوجد صنف مسجل بهذا الباركود")
                                    }
                                }
                            ),
                            modifier = Modifier.weight(1f).bringIntoViewRequester(barcodeBringIntoView)
                                .onFocusChanged { state ->
                                    if (state.isFocused) scope.launch { delay(300); barcodeBringIntoView.bringIntoView() }
                                },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
            colors = appOutlinedFieldColors()
                        )
                        Button(
                            onClick = {
                                if (!addProductByCode(barcodeSearch)) {
                                    mainViewModel.showMessage("لا يوجد صنف مسجل بهذا الباركود")
                                }
                            },
                            modifier = Modifier.height(56.dp),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp)
                        ) { Text("إضافة") }
                    }
                }
            }

            // ===== إضافة صنف =====
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                            Icon(Icons.Default.AddShoppingCart, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(7.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Text("إضافة صنف للفاتورة", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    }

                    ProductPicker(
                        products = products,
                        selected = selectedProduct,
                        onSelect = { prod -> selectProduct(prod) }
                    )

                    selectedProduct?.let { prod ->
                        if (session.settings.enableMultiUnits) {
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = selectedUnitLevel == 1, onClick = { selectedUnitLevel = 1; customPriceText = prod.salePrice1.toString() }, label = { Text(prod.unit1Name) })
                                if (prod.unit2Name.isNotBlank()) FilterChip(selected = selectedUnitLevel == 2, onClick = { selectedUnitLevel = 2; customPriceText = prod.salePrice2.toString() }, label = { Text(prod.unit2Name) })
                                if (prod.unit3Name.isNotBlank()) FilterChip(selected = selectedUnitLevel == 3, onClick = { selectedUnitLevel = 3; customPriceText = prod.salePrice3.toString() }, label = { Text(prod.unit3Name) })
                            }
                        }
                        if (session.settings.enableMeteringSystem) {
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MeteringMode.entries.forEach { m ->
                                    FilterChip(selected = meteringMode == m, onClick = { meteringMode = m }, label = { Text(m.arabicTitle, fontSize = 12.sp) })
                                }
                            }
                        }
                        if (meteringMode != MeteringMode.NONE) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = dimLength, onValueChange = { dimLength = it }, label = { Text("الطول / المساحة") }, modifier = Modifier.weight(1f), singleLine = true, shape = RoundedCornerShape(14.dp), colors = appOutlinedFieldColors())
                                OutlinedTextField(value = dimWidth, onValueChange = { dimWidth = it }, label = { Text("العرض / الارتفاع") }, modifier = Modifier.weight(1f), singleLine = true, shape = RoundedCornerShape(14.dp), colors = appOutlinedFieldColors())
                                OutlinedTextField(value = piecesText, onValueChange = { piecesText = it }, label = { Text("العدد") }, modifier = Modifier.weight(1f), singleLine = true, shape = RoundedCornerShape(14.dp), colors = appOutlinedFieldColors())
                            }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                // عدّاد الكمية + / -
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("الكمية", style = MaterialTheme.typography.labelSmall)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { qtyText = ((qtyText.toDoubleOrNull() ?: 1.0) - 1.0).coerceAtLeast(0.5).toString() }) {
                                            Icon(Icons.Default.Remove, contentDescription = "إنقاص")
                                            }
                                            Text(qtyText.ifBlank { "1" }, fontWeight = FontWeight.Bold, modifier = Modifier.width(36.dp), style = MaterialTheme.typography.titleMedium)
                                        IconButton(onClick = { qtyText = ((qtyText.toDoubleOrNull() ?: 1.0) + 1.0).toString() }) {
                                            Icon(Icons.Default.Add, contentDescription = "زيادة")
                                        }
                                    }
                                }
                                OutlinedTextField(value = customPriceText, onValueChange = { customPriceText = it }, label = { Text("سعر الوحدة") }, modifier = Modifier.weight(1f).bringIntoViewRequester(priceBringIntoView).onFocusChanged { state -> if (state.isFocused) scope.launch { delay(300); priceBringIntoView.bringIntoView() } }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = appOutlinedFieldColors())
                            }
                        }
                        val activeUnitFactor = when (selectedUnitLevel) { 2 -> prod.unit2Factor; 3 -> prod.unit3Factor; else -> 1.0 }
                        val enteredUnitPrice = customPriceText.toDoubleOrNull() ?: prod.salePrice1
                        if (selectedType == InvoiceType.SALE && enteredUnitPrice < prod.purchasePrice1 * activeUnitFactor) {
                            Text(
                                "تنبيه: سعر البيع أقل من تكلفة الصنف" +
                                    if (canViewCost) " (${CurrencyFormatter.format(prod.purchasePrice1 * activeUnitFactor)})" else "",
                                color = WarningAmber,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Button(
                            onClick = {
                                val pieces = piecesText.toIntOrNull() ?: 1
                                val len = dimLength.toDoubleOrNull() ?: 1.0
                                val wid = dimWidth.toDoubleOrNull() ?: 1.0
                                val qty = (if (meteringMode == MeteringMode.NONE) qtyText.toDoubleOrNull() ?: 1.0
                                else mainViewModel.container.invoiceRepository.calculateMeteredQuantity(meteringMode, len, wid, wid, pieces, session.settings.minMeterUnder100CmCountsAs1Meter)).coerceAtLeast(0.0)
                                val price = (customPriceText.toDoubleOrNull() ?: prod.salePrice1).coerceAtLeast(0.0)
                                val unitName = when (selectedUnitLevel) { 2 -> prod.unit2Name; 3 -> prod.unit3Name; else -> prod.unit1Name }
                                val factor = when (selectedUnitLevel) { 2 -> prod.unit2Factor; 3 -> prod.unit3Factor; else -> 1.0 }
                                cartItems.add(
                                    InvoiceItemEntity(
                                        companyId = companyId, invoiceId = "", productId = prod.id, productName = prod.name,
                                        unitName = unitName, unitFactor = factor, meteringMode = meteringMode,
                                        dimLength = len, dimWidth = wid, pieceCount = pieces, quantity = qty,
                                        unitPrice = price, costPriceAtTime = prod.purchasePrice1 * factor, lineTotal = qty * price
                                    )
                                )
                                qtyText = "1"
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.AddShoppingCart, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("إدراج البند في الفاتورة")
                        }
                    }
                }
            }

            // ===== أصناف الفاتورة =====
            if (cartItems.isNotEmpty()) {
                if (selectedType == InvoiceType.SALE && cartItems.any { it.unitPrice < it.costPriceAtTime }) {
                    val belowCost = cartItems.filter { it.unitPrice < it.costPriceAtTime }
                    Text(
                        "تنبيه: يوجد صنف في الفاتورة بسعر بيع أقل من التكلفة" +
                            if (canViewCost) " (${belowCost.joinToString { it.productName }})" else "",
                        color = WarningAmber,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                        Icon(Icons.Default.Receipt, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(6.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("أصناف الفاتورة (${cartItems.size})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                }
                cartItems.forEachIndexed { idx, item ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("${item.productName} (${item.unitName})", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                val categoryName = products.find { it.id == item.productId }?.categoryName
                                if (!categoryName.isNullOrBlank()) {
                                    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant) {
                                        Text(categoryName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                                    }
                                    Spacer(Modifier.width(6.dp))
                                }
                                IconButton(onClick = { cartItems.removeAt(idx) }) { Icon(Icons.Default.Delete, contentDescription = "حذف", tint = DebitRed) }
                            }
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerLowest, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = {
                                            val newQty = (item.quantity - 1.0).coerceAtLeast(0.5)
                                            cartItems[idx] = item.copy(quantity = newQty, lineTotal = newQty * item.unitPrice)
                                        }) { Icon(Icons.Default.Remove, contentDescription = "إنقاص", modifier = Modifier.size(18.dp)) }
                                        Text("${item.quantity}", fontWeight = FontWeight.Bold, modifier = Modifier.width(36.dp), textAlign = TextAlign.Center)
                                        IconButton(onClick = {
                                            val newQty = item.quantity + 1.0
                                            cartItems[idx] = item.copy(quantity = newQty, lineTotal = newQty * item.unitPrice)
                                        }) { Icon(Icons.Default.Add, contentDescription = "زيادة", modifier = Modifier.size(18.dp)) }
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(item.unitPrice.formatMoney(defaultCurrency?.symbol.orEmpty()), style = MaterialTheme.typography.bodyMedium)
                                    Text(item.lineTotal.formatMoney(defaultCurrency?.symbol.orEmpty()), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }

            // ===== الخصم والملاحظات =====
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                            Icon(Icons.Default.Sell, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(7.dp))
                        }
                        Spacer(Modifier.width(10.dp))
                        Text("الخصم", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    }
                    if (session.settings.enableDiscount) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(value = discountText, onValueChange = { discountText = it }, label = { Text(if (isDiscountPct) "نسبة الخصم %" else "مبلغ الخصم") }, modifier = Modifier.weight(1f), singleLine = true, shape = RoundedCornerShape(14.dp), colors = appOutlinedFieldColors())
                            FilterChip(selected = isDiscountPct, onClick = { isDiscountPct = !isDiscountPct }, label = { Text(if (isDiscountPct) "نسبة %" else "مبلغ ثابت") })
                        }
                    }
                }
            }

            // ===== مرفق صورة الفاتورة =====
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("مرفق صورة الفاتورة (اختياري)", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { launchCameraCapture() }, enabled = !isCopyingAttachment, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("كاميرا")
                        }
                        OutlinedButton(onClick = { imagePicker.launch("image/*") }, enabled = !isCopyingAttachment, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("معرض")
                        }
                    }
                    attachmentPath?.let { path ->
                        Box(modifier = Modifier.fillMaxWidth().height(140.dp)) {
                            AsyncImage(
                                model = File(path),
                                contentDescription = "صورة المرفق",
                                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop
                            )
                            IconButton(
                                onClick = { attachmentPath = null },
                                modifier = Modifier.align(Alignment.TopEnd).background(Color.Black.copy(alpha = 0.6f), CircleShape)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "حذف الصورة", tint = Color.White)
                            }
                        }
                    }
                }
            }

            // ===== ملخص الفاتورة =====
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SummaryRow("المجموع الفرعي", subTotal.formatMoney(defaultCurrency?.symbol.orEmpty()))
                    if (discountValue > 0) SummaryRow(if (isDiscountPct) "خصم الفاتورة (${discountText}%)" else "خصم الفاتورة", "-${discountValue.formatMoney(defaultCurrency?.symbol.orEmpty())}", DebitRed)
                    if (taxValue > 0) SummaryRow("ضريبة القيمة المضافة (${if (session.settings.defaultTaxPercent % 1.0 == 0.0) session.settings.defaultTaxPercent.toInt() else session.settings.defaultTaxPercent}%)", "+${taxValue.formatMoney(defaultCurrency?.symbol.orEmpty())}", CreditGreen)
                    OutlinedTextField(
                        value = notes, onValueChange = { notes = it },
                        label = { Text("ملاحظات وشروط الفاتورة") },
                        placeholder = { Text("شروط الدفع والتوصيل أو ملاحظات إضافية...") },
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), colors = appOutlinedFieldColors()
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("صافي الفاتورة", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        Column(horizontalAlignment = Alignment.End) {
                            Text(netTotal.formatMoney(defaultCurrency?.symbol.orEmpty()), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text(
                                ArabicTafqeet.convert(netTotal, defaultCurrency?.name ?: "ريال", defaultCurrency?.subUnitName ?: ""),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }

            // ===== مشاركة نصية (الحفظ في الشريط الثابت أسفل الشاشة) =====

            OutlinedButton(
                onClick = {
                    val text = buildInvoiceShareText(
                        companyName = session.activeCompany?.nameAr ?: "",
                        typeTitle = selectedType.arabicTitle,
                        paymentTitle = paymentMethod.arabicTitle,
                        accountName = accounts.find { it.id == selectedAccountId }?.name ?: "",
                        items = cartItems.toList(),
                        subTotal = subTotal, discount = discountValue, tax = taxValue, net = netTotal,
                        currencySymbol = defaultCurrency?.symbol ?: ""
                    )
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, text)
                    }
                    context.startActivity(Intent.createChooser(send, "مشاركة الفاتورة عبر").apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
                },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Default.Share, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("مشاركة الفاتورة نصياً عبر واتساب")
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    if (showInvoiceDatePicker) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = toUtcPickerDate(invoiceDateMillis))
        DatePickerDialog(
            onDismissRequest = { showInvoiceDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { invoiceDateMillis = fromUtcPickerDate(it) }
                    showInvoiceDatePicker = false
                }) { Text("اختيار") }
            },
            dismissButton = {
                TextButton(onClick = { showInvoiceDatePicker = false }) { Text("إلغاء") }
            }
        ) { DatePicker(state = pickerState) }
    }

    if (showDueDatePicker) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = toUtcPickerDate(dueDateMillis))
        DatePickerDialog(
            onDismissRequest = { showDueDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { dueDateMillis = fromUtcPickerDate(it) }
                    showDueDatePicker = false
                }) { Text("اختيار") }
            },
            dismissButton = {
                TextButton(onClick = { showDueDatePicker = false }) { Text("إلغاء") }
            }
        ) { DatePicker(state = pickerState) }
    }
}

private fun defaultInvoiceDueDate(): Long = java.util.Calendar.getInstance().apply {
    add(java.util.Calendar.DAY_OF_MONTH, 30)
    set(java.util.Calendar.HOUR_OF_DAY, 23)
    set(java.util.Calendar.MINUTE, 59)
    set(java.util.Calendar.SECOND, 59)
    set(java.util.Calendar.MILLISECOND, 999)
}.timeInMillis

private fun toUtcPickerDate(localMillis: Long): Long {
    val local = java.util.Calendar.getInstance().apply { timeInMillis = localMillis }
    return java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(local.get(java.util.Calendar.YEAR), local.get(java.util.Calendar.MONTH), local.get(java.util.Calendar.DAY_OF_MONTH))
    }.timeInMillis
}

private fun fromUtcPickerDate(pickerMillis: Long): Long {
    val utc = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = pickerMillis }
    return java.util.Calendar.getInstance().apply {
        clear()
        set(utc.get(java.util.Calendar.YEAR), utc.get(java.util.Calendar.MONTH), utc.get(java.util.Calendar.DAY_OF_MONTH), 23, 59, 59)
        set(java.util.Calendar.MILLISECOND, 999)
    }.timeInMillis
}

private fun Double.formatMoney(currency: String = ""): String {
    val formatted = String.format(Locale.US, "%,.2f", this)
    return if (currency.isBlank()) formatted else "$formatted $currency"
}

@Composable
private fun SummaryRow(label: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = valueColor)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SourceInvoicePicker(
    invoices: List<InvoiceEntity>,
    selectedId: String?,
    onSelect: (InvoiceEntity) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = invoices.firstOrNull { it.id == selectedId }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected?.let {
                "${it.type.arabicTitle} ${it.displayNumber.ifBlank { "#${it.invoiceNumber}" }}"
            } ?: "",
            onValueChange = {},
            readOnly = true,
            label = { Text("الفاتورة الأصلية *") },
            leadingIcon = { Icon(Icons.Default.Link, contentDescription = null) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
            shape = RoundedCornerShape(14.dp),
            colors = appOutlinedFieldColors()
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            invoices.forEach { invoice ->
                DropdownMenuItem(
                    text = {
                        Text(
                            "${invoice.displayNumber.ifBlank { "#${invoice.invoiceNumber}" }} • " +
                                "${com.smartaccountant.pro.core.utils.DateUtils.formatDate(invoice.dateMillis)} • " +
                                CurrencyFormatter.format(invoice.netTotal)
                        )
                    },
                    onClick = { onSelect(invoice); expanded = false }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun AccountPicker(accounts: List<AccountEntity>, selectedId: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val pickerScope = rememberCoroutineScope()
    val fieldBringIntoView = remember { BringIntoViewRequester() }
    val selected = accounts.find { it.id == selectedId }
    val filtered = remember(query, accounts) {
        if (query.isBlank()) accounts else accounts.filter { it.name.contains(query.trim(), true) }
    }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = modifier) {
        OutlinedTextField(
            value = if (expanded) query else (selected?.name ?: ""),
            onValueChange = { query = it; expanded = true },
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryEditable)
                .bringIntoViewRequester(fieldBringIntoView)
                .onFocusChanged { state ->
                    if (state.isFocused) pickerScope.launch { delay(300); fieldBringIntoView.bringIntoView() }
                },
            singleLine = true,
            label = { Text("العميل / المورد") },
            placeholder = { Text("اختر العميل / المورد") },
            leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            shape = RoundedCornerShape(14.dp),
            colors = appOutlinedFieldColors()
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false; query = "" }) {
            filtered.take(50).forEach { acc ->
                DropdownMenuItem(
                    text = { Text("${acc.name} (${acc.category.arabicTitle})") },
                    onClick = { onSelect(acc.id); query = ""; expanded = false }
                )
            }
            if (filtered.isEmpty()) DropdownMenuItem(text = { Text("لا توجد نتائج") }, onClick = { expanded = false })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CashBoxPicker(cashBoxes: List<CashBoxEntity>, selectedId: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    val selected = cashBoxes.find { it.id == selectedId }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = modifier) {
        OutlinedTextField(
            value = selected?.name ?: "الصندوق",
            onValueChange = {},
            readOnly = true,
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
            singleLine = true,
            label = { Text("الصندوق") },
            leadingIcon = { Icon(Icons.Default.AccountBalanceWallet, contentDescription = null) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            shape = RoundedCornerShape(14.dp),
            colors = appOutlinedFieldColors()
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            cashBoxes.forEach { box ->
                DropdownMenuItem(
                    text = { Text("${box.name}${if (box.isBank) " (بنك)" else ""}") },
                    onClick = { onSelect(box.id); expanded = false }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun ProductPicker(products: List<ProductEntity>, selected: ProductEntity?, onSelect: (ProductEntity) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val pickerScope = rememberCoroutineScope()
    val fieldBringIntoView = remember { BringIntoViewRequester() }
    val filtered = remember(query, products) {
        if (query.isBlank()) products else products.filter {
            it.name.contains(query.trim(), true) || it.barcode.contains(query.trim(), true)
        }
    }
    // كتابة رقم صنف/باركود مسجل بالكامل تملأ الاسم والسعر تلقائياً دون فتح القائمة
    LaunchedEffect(query) {
        val code = query.trim()
        if (code.isNotEmpty()) {
            products.firstOrNull { it.barcode.equals(code, ignoreCase = true) }?.let(onSelect)
        }
    }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = if (expanded) query else (selected?.let { "${it.name} — متوفر: ${it.stockQuantity} ${it.unit1Name}" } ?: ""),
            onValueChange = { query = it; expanded = true },
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryEditable)
                .bringIntoViewRequester(fieldBringIntoView)
                .onFocusChanged { state ->
                    if (state.isFocused) pickerScope.launch { delay(300); fieldBringIntoView.bringIntoView() }
                },
            singleLine = true,
            label = { Text("الصنف") },
            placeholder = { Text("ابحث عن صنف بالاسم أو الباركود") },
            leadingIcon = { Icon(Icons.Default.Inventory2, contentDescription = null) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            shape = RoundedCornerShape(14.dp),
            colors = appOutlinedFieldColors()
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false; query = "" }) {
            filtered.take(50).forEach { prod ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(prod.name)
                            Text("متوفر: ${prod.stockQuantity} ${prod.unit1Name} | بيع: ${CurrencyFormatter.format(prod.salePrice1)}", style = MaterialTheme.typography.labelSmall)
                        }
                    },
                    onClick = { onSelect(prod); query = ""; expanded = false }
                )
            }
            if (filtered.isEmpty()) DropdownMenuItem(text = { Text("لا توجد نتائج") }, onClick = { expanded = false })
        }
    }
}

@OptIn(androidx.camera.core.ExperimentalGetImage::class)
@Composable
private fun BarcodeScannerDialog(onResult: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var scanned by remember { mutableStateOf(false) }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }
    DisposableEffect(Unit) {
        onDispose {
            cameraProvider?.unbindAll()
            analysisExecutor.shutdown()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("مسح باركود الصنف") },
        text = {
            if (hasPermission) {
                AndroidView(
                    factory = { ctx ->
                        val previewView = PreviewView(ctx)
                        val providerFuture = ProcessCameraProvider.getInstance(ctx)
                        providerFuture.addListener({
                            try {
                                val provider = providerFuture.get()
                                cameraProvider = provider
                                val preview = Preview.Builder().build().also {
                                    it.setSurfaceProvider(previewView.surfaceProvider)
                                }
                                val analysis = ImageAnalysis.Builder()
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .build()
                                val scanner = BarcodeScanning.getClient(
                                    BarcodeScannerOptions.Builder()
                                        .setBarcodeFormats(
                                            Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A,
                                            Barcode.FORMAT_CODE_128, Barcode.FORMAT_CODE_39, Barcode.FORMAT_CODE_93,
                                            Barcode.FORMAT_ITF, Barcode.FORMAT_CODABAR, Barcode.FORMAT_QR_CODE
                                        )
                                        .build()
                                )
                                analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                    val mediaImage = imageProxy.image
                                    if (mediaImage == null) {
                                        imageProxy.close()
                                        return@setAnalyzer
                                    }
                                    try {
                                        val inputImage = InputImage.fromMediaImage(
                                            mediaImage,
                                            imageProxy.imageInfo.rotationDegrees
                                        )
                                        scanner.process(inputImage)
                                            .addOnSuccessListener(ContextCompat.getMainExecutor(ctx)) { barcodes ->
                                                if (!scanned) {
                                                    barcodes.firstOrNull()?.rawValue?.let { value ->
                                                        scanned = true
                                                        onResult(value)
                                                    }
                                                }
                                            }
                                            .addOnFailureListener { }
                                            .addOnCompleteListener { imageProxy.close() }
                                    } catch (_: Exception) {
                                        imageProxy.close()
                                    }
                                }
                                provider.unbindAll()
                                provider.bindToLifecycle(
                                    lifecycleOwner,
                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                    preview,
                                    analysis
                                )
                            } catch (_: Exception) {
                            }
                        }, ContextCompat.getMainExecutor(ctx))
                        previewView
                    },
                    modifier = Modifier.fillMaxWidth().height(320.dp)
                )
            } else {
                Text("يلزم إذن الكاميرا لمسح الباركود")
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("إغلاق") }
        }
    )
}

private fun buildInvoiceShareText(
    companyName: String,
    typeTitle: String,
    paymentTitle: String,
    accountName: String,
    items: List<InvoiceItemEntity>,
    subTotal: Double,
    discount: Double,
    tax: Double,
    net: Double,
    currencySymbol: String
): String {
    val sb = StringBuilder()
    sb.appendLine("فاتورة $typeTitle - $companyName")
    sb.appendLine("العميل/المورد: $accountName | الدفع: $paymentTitle")
    sb.appendLine("----------------------------------------")
    items.forEach { item ->
        sb.appendLine("${item.productName} | ${item.quantity} ${item.unitName} × ${item.unitPrice} = ${item.lineTotal}")
    }
    sb.appendLine("----------------------------------------")
    sb.appendLine("الإجمالي: $subTotal")
    if (discount > 0) sb.appendLine("الخصم: -$discount")
    if (tax > 0) sb.appendLine("الضريبة: +$tax")
    sb.appendLine("الصافي: $net $currencySymbol")
    return sb.toString()
}
