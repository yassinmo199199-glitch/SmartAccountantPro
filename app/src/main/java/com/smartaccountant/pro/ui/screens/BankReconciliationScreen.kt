package com.smartaccountant.pro.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AssignmentTurnedIn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smartaccountant.pro.core.utils.CurrencyFormatter
import com.smartaccountant.pro.core.utils.DateUtils
import com.smartaccountant.pro.data.model.VoucherEntity
import com.smartaccountant.pro.data.model.VoucherType
import com.smartaccountant.pro.ui.components.PermissionGuard
import com.smartaccountant.pro.ui.theme.CreditGreen
import com.smartaccountant.pro.ui.theme.DebitRed
import com.smartaccountant.pro.ui.theme.TopBarDark
import com.smartaccountant.pro.ui.viewmodel.MainViewModel
import kotlinx.coroutines.launch
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BankReconciliationScreen(mainViewModel: MainViewModel, onBack: () -> Unit) {
    val session by mainViewModel.session.collectAsState()
    val companyId = session.activeCompany?.id ?: ""
    val user = session.currentUser
    val scope = rememberCoroutineScope()

    var selectedCashBoxId by remember { mutableStateOf("") }
    LaunchedEffect(session.cashBoxes) {
        if (selectedCashBoxId.isBlank()) {
            selectedCashBoxId = session.cashBoxes.firstOrNull { it.isDefault }?.id
                ?: session.cashBoxes.firstOrNull()?.id.orEmpty()
        }
    }

    var period by remember { mutableIntStateOf(0) }
    var unreconciledOnly by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var vouchers by remember { mutableStateOf<List<VoucherEntity>>(emptyList()) }
    var togglingId by remember { mutableStateOf<String?>(null) }

    val accounts by mainViewModel.container.db.accountDao()
        .observeAccounts(companyId).collectAsState(initial = emptyList())

    val fromMillis = remember(period) {
        val cal = Calendar.getInstance()
        when (period) {
            1 -> DateUtils.startOfToday()
            2 -> {
                cal.set(Calendar.DAY_OF_WEEK, cal.firstDayOfWeek)
                cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
                cal.timeInMillis
            }
            3 -> {
                cal.set(Calendar.DAY_OF_MONTH, 1)
                cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
                cal.timeInMillis
            }
            else -> 0L
        }
    }

    LaunchedEffect(companyId, selectedCashBoxId, fromMillis, refreshKey) {
        if (companyId.isBlank() || selectedCashBoxId.isBlank()) {
            vouchers = emptyList()
            return@LaunchedEffect
        }
        vouchers = mainViewModel.container.db.voucherDao()
            .getCashBoxVouchersInPeriod(companyId, selectedCashBoxId, fromMillis)
    }

    fun toggleReconciled(voucher: VoucherEntity, checked: Boolean) {
        scope.launch {
            togglingId = voucher.id
            try {
                mainViewModel.container.db.voucherDao()
                    .setVoucherReconciled(voucher.id, checked, System.currentTimeMillis())
                refreshKey++
            } catch (e: Exception) {
                mainViewModel.showError(e, "تعذر تحديث حالة التسوية")
            } finally {
                togglingId = null
            }
        }
    }

    val totalIn = vouchers.filter { it.type == VoucherType.RECEIPT }.sumOf { it.amount * it.exchangeRate }
    val totalOut = vouchers.filter { it.type == VoucherType.PAYMENT }.sumOf { it.amount * it.exchangeRate }
    val reconciledCount = vouchers.count { it.isReconciled }
    val displayed = if (unreconciledOnly) vouchers.filter { !it.isReconciled } else vouchers
    val selectedBoxName = session.cashBoxes.find { it.id == selectedCashBoxId }?.name.orEmpty()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("التسوية البنكية والصناديق", color = Color.White, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع", tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = TopBarDark)
            )
        }
    ) { padding ->
        PermissionGuard(
            user = user,
            permissionCheck = { it.canViewStatements },
            deniedMessage = "التسوية البنكية متاحة لمن يملك صلاحية كشوف الحسابات"
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    session.cashBoxes.forEach { box ->
                        FilterChip(
                            selected = selectedCashBoxId == box.id,
                            onClick = { selectedCashBoxId = box.id },
                            label = { Text(box.name) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(selected = period == 0, onClick = { period = 0 }, label = { Text("الكل") })
                    FilterChip(selected = period == 1, onClick = { period = 1 }, label = { Text("اليوم") })
                    FilterChip(selected = period == 2, onClick = { period = 2 }, label = { Text("هذا الأسبوع") })
                    FilterChip(selected = period == 3, onClick = { period = 3 }, label = { Text("هذا الشهر") })
                    FilterChip(selected = unreconciledOnly, onClick = { unreconciledOnly = !unreconciledOnly }, label = { Text("غير المسوّاة فقط") })
                }

                ElevatedCard(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.AssignmentTurnedIn, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("ملخص تسوية: $selectedBoxName", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        Text("سندات الفترة: ${vouchers.size} • مسوّاة: $reconciledCount • غير مسوّاة: ${vouchers.size - reconciledCount}", style = MaterialTheme.typography.bodyMedium)
                        Text("إجمالي الوارد: ${CurrencyFormatter.format(totalIn)}", style = MaterialTheme.typography.bodyMedium, color = CreditGreen, fontWeight = FontWeight.Bold)
                        Text("إجمالي الصادر: ${CurrencyFormatter.format(totalOut)}", style = MaterialTheme.typography.bodyMedium, color = DebitRed, fontWeight = FontWeight.Bold)
                    }
                }

                if (displayed.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(
                            if (unreconciledOnly) "لا توجد سندات غير مسوّاة في هذه الفترة" else "لا توجد سندات لهذا الصندوق في هذه الفترة",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(displayed, key = { it.id }) { v ->
                            val accountName = accounts.find { it.id == v.accountId }?.name
                                ?: session.cashBoxes.find { it.id == v.accountId }?.name
                                ?: "حساب غير موجود"
                            val symbol = session.currencies.find { it.id == v.currencyId }?.symbol.orEmpty()
                            val amountColor = when (v.type) {
                                VoucherType.RECEIPT -> CreditGreen
                                VoucherType.PAYMENT -> DebitRed
                                else -> MaterialTheme.colorScheme.primary
                            }
                            ElevatedCard(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            v.displayNumber.ifBlank { v.type.arabicTitle },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            "${v.type.arabicTitle} • $accountName • ${DateUtils.formatDate(v.dateMillis)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        CurrencyFormatter.format(v.amount, symbol),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = amountColor
                                    )
                                    Switch(
                                        checked = v.isReconciled,
                                        onCheckedChange = { checked -> toggleReconciled(v, checked) },
                                        enabled = togglingId == null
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
