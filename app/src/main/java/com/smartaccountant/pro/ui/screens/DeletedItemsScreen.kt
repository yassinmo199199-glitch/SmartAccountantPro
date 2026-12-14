package com.smartaccountant.pro.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartaccountant.pro.core.utils.CurrencyFormatter
import com.smartaccountant.pro.core.utils.DateUtils
import com.smartaccountant.pro.data.model.AccountEntity
import com.smartaccountant.pro.data.model.InvoiceEntity
import com.smartaccountant.pro.data.model.ProductEntity
import com.smartaccountant.pro.data.model.VoucherEntity
import com.smartaccountant.pro.ui.components.PermissionGuard
import com.smartaccountant.pro.ui.theme.TopBarDark
import com.smartaccountant.pro.ui.viewmodel.MainViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeletedItemsScreen(mainViewModel: MainViewModel, onBack: () -> Unit) {
    val session by mainViewModel.session.collectAsState()
    val companyId = session.activeCompany?.id ?: ""
    val user = session.currentUser
    val scope = rememberCoroutineScope()

    var tab by remember { mutableIntStateOf(0) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var deletedVouchers by remember { mutableStateOf<List<VoucherEntity>>(emptyList()) }
    var deletedAccounts by remember { mutableStateOf<List<AccountEntity>>(emptyList()) }
    var deletedInvoices by remember { mutableStateOf<List<InvoiceEntity>>(emptyList()) }
    var deletedProducts by remember { mutableStateOf<List<ProductEntity>>(emptyList()) }
    var restoringId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(companyId, refreshKey) {
        if (companyId.isBlank()) return@LaunchedEffect
        val db = mainViewModel.container.db
        deletedVouchers = db.voucherDao().getDeletedVouchers(companyId)
        deletedAccounts = db.accountDao().getDeletedAccounts(companyId)
        deletedInvoices = db.invoiceDao().getDeletedInvoices(companyId)
        deletedProducts = db.inventoryDao().getDeletedProducts(companyId)
    }

    fun restore(kind: String, id: String) {
        scope.launch {
            restoringId = id
            try {
                val now = System.currentTimeMillis()
                val db = mainViewModel.container.db
                when (kind) {
                    "voucher" -> db.voucherDao().restoreVoucher(id, now)
                    "account" -> db.accountDao().restoreAccount(id, now)
                    "invoice" -> {
                        db.invoiceDao().restoreInvoice(id, now)
                        db.invoiceDao().restoreInvoiceItems(id, now)
                    }
                    "product" -> db.inventoryDao().restoreProduct(id, now)
                }
                mainViewModel.showMessage("تمت الاستعادة بنجاح")
                refreshKey++
            } catch (e: Exception) {
                mainViewModel.showError(e, "تعذرت الاستعادة")
            } finally {
                restoringId = null
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("سلة المحذوفات", color = Color.White, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع", tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = TopBarDark)
            )
        }
    ) { padding ->
        PermissionGuard(user = user, permissionCheck = { it.canManageSettings }, deniedMessage = "سلة المحذوفات متاحة لمديري النظام فقط") {
            Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                Text(
                    "العناصر المحذوفة تبقى هنا قابلة للاستعادة، وتُزامَن الاستعادة إلى السحابة.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("سندات (${deletedVouchers.size})") })
                    FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text("حسابات (${deletedAccounts.size})") })
                    FilterChip(selected = tab == 2, onClick = { tab = 2 }, label = { Text("فواتير (${deletedInvoices.size})") })
                    FilterChip(selected = tab == 3, onClick = { tab = 3 }, label = { Text("أصناف (${deletedProducts.size})") })
                }

                when (tab) {
                    0 -> {
                        if (deletedVouchers.isEmpty()) {
                            DeletedEmptyState("لا توجد سندات محذوفة")
                        } else {
                            LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(deletedVouchers, key = { it.id }) { v ->
                                    val symbol = session.currencies.find { it.id == v.currencyId }?.symbol.orEmpty()
                                    DeletedRow(
                                        title = v.displayNumber.ifBlank { v.type.arabicTitle },
                                        subtitle = "${v.type.arabicTitle} • ${CurrencyFormatter.format(v.amount, symbol)} • ${DateUtils.formatDate(v.dateMillis)}",
                                        restoring = restoringId == v.id,
                                        onRestore = { restore("voucher", v.id) }
                                    )
                                }
                            }
                        }
                    }
                    1 -> {
                        if (deletedAccounts.isEmpty()) {
                            DeletedEmptyState("لا توجد حسابات محذوفة")
                        } else {
                            LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(deletedAccounts, key = { it.id }) { a ->
                                    DeletedRow(
                                        title = a.name,
                                        subtitle = a.category.arabicTitle + if (a.phone.isNotBlank()) " • ${a.phone}" else "",
                                        restoring = restoringId == a.id,
                                        onRestore = { restore("account", a.id) }
                                    )
                                }
                            }
                        }
                    }
                    2 -> {
                        if (deletedInvoices.isEmpty()) {
                            DeletedEmptyState("لا توجد فواتير محذوفة")
                        } else {
                            LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(deletedInvoices, key = { it.id }) { inv ->
                                    val symbol = session.currencies.find { it.id == inv.currencyId }?.symbol.orEmpty()
                                    DeletedRow(
                                        title = inv.displayNumber.ifBlank { "#${inv.invoiceNumber}" },
                                        subtitle = "${inv.type.arabicTitle} • ${CurrencyFormatter.format(inv.netTotal, symbol)} • ${DateUtils.formatDate(inv.dateMillis)}",
                                        restoring = restoringId == inv.id,
                                        onRestore = { restore("invoice", inv.id) }
                                    )
                                }
                            }
                        }
                    }
                    else -> {
                        if (deletedProducts.isEmpty()) {
                            DeletedEmptyState("لا توجد أصناف محذوفة")
                        } else {
                            LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(deletedProducts, key = { it.id }) { p ->
                                    DeletedRow(
                                        title = p.name,
                                        subtitle = "الكمية بالمخزون: ${p.stockQuantity}",
                                        restoring = restoringId == p.id,
                                        onRestore = { restore("product", p.id) }
                                    )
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
private fun DeletedRow(title: String, subtitle: String, restoring: Boolean, onRestore: () -> Unit) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedButton(onClick = onRestore, enabled = !restoring) {
                Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (restoring) "جارٍ..." else "استعادة")
            }
        }
    }
}

@Composable
private fun DeletedEmptyState(message: String) {
    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(44.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
