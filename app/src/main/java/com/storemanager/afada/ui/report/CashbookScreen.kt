package com.storemanager.afada.ui.report

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.storemanager.afada.core.designsystem.AfadaTopHeader
import com.storemanager.afada.data.local.CashflowTransactionEntity
import com.storemanager.afada.ui.FormatUtils
import com.storemanager.afada.ui.StoreViewModel
import com.storemanager.afada.ui.theme.AfadaBluePrimary
import com.storemanager.afada.ui.theme.AfadaGreenSuccess
import com.storemanager.afada.ui.theme.AfadaRedDebt

private enum class CashflowTypeFilter(val label: String) {
    ALL("Tất cả"),
    THU("Khoản Thu"),
    CHI("Khoản Chi")
}

/**
 * Màn hình Sổ Thu - Chi:
 * - Lọc theo khoảng thời gian (Hôm nay / 7 ngày / Tháng này / Tất cả) & loại phiếu (Tất cả / Thu / Chi)
 * - Tổng hợp Tổng Thu, Tổng Chi và Tồn quỹ
 * - Nút Tạo Phiếu Thu / Tạo Phiếu Chi và danh sách giao dịch chi tiết (hỗ trợ xóa có xác nhận)
 */
@Composable
fun CashbookScreen(
    viewModel: StoreViewModel,
    onBack: (() -> Unit)? = null
) {
    val transactions by viewModel.cashflowTransactions.collectAsState()

    var selectedPeriod by remember { mutableStateOf(ReportPeriod.TODAY) }
    var typeFilter by remember { mutableStateOf(CashflowTypeFilter.ALL) }
    var creatingType by remember { mutableStateOf<String?>(null) }
    var deletingItem by remember { mutableStateOf<CashflowTransactionEntity?>(null) }

    val startMs = remember(selectedPeriod) { startTimestampFor(selectedPeriod) }

    val periodTransactions = remember(transactions, startMs) {
        transactions.filter { it.date >= startMs }
    }
    val totalIncome = periodTransactions.filter { it.type == "THU" }.sumOf { it.amount }
    val totalExpense = periodTransactions.filter { it.type == "CHI" }.sumOf { it.amount }
    val netBalance = totalIncome - totalExpense

    val displayedTransactions = remember(periodTransactions, typeFilter) {
        when (typeFilter) {
            CashflowTypeFilter.ALL -> periodTransactions
            CashflowTypeFilter.THU -> periodTransactions.filter { it.type == "THU" }
            CashflowTypeFilter.CHI -> periodTransactions.filter { it.type == "CHI" }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AfadaTopHeader(
            title = "SỔ THU - CHI",
            subtitle = "Theo dõi dòng tiền & quỹ cửa hàng",
            onBack = onBack
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ReportPeriodSelectorBar(
                    selectedPeriod = selectedPeriod,
                    onSelectPeriod = { selectedPeriod = it }
                )
            }

            // Thẻ tổng kết Thu - Chi - Tồn quỹ
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CashbookSummaryColumn(
                            label = "Tổng Thu",
                            value = "+${formatCompactVnd(totalIncome)}",
                            fullValue = FormatUtils.formatVnd(totalIncome),
                            color = AfadaGreenSuccess,
                            modifier = Modifier.weight(1f)
                        )
                        CashbookSummaryColumn(
                            label = "Tổng Chi",
                            value = "-${formatCompactVnd(totalExpense)}",
                            fullValue = FormatUtils.formatVnd(totalExpense),
                            color = AfadaRedDebt,
                            modifier = Modifier.weight(1f)
                        )
                        CashbookSummaryColumn(
                            label = "Tồn quỹ",
                            value = formatCompactVnd(netBalance),
                            fullValue = FormatUtils.formatVnd(netBalance),
                            color = AfadaBluePrimary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Hai nút Tạo Phiếu Thu / Tạo Phiếu Chi
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { creatingType = "THU" },
                        colors = ButtonDefaults.buttonColors(containerColor = AfadaGreenSuccess),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Tạo Phiếu Thu",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1
                        )
                    }

                    Button(
                        onClick = { creatingType = "CHI" },
                        colors = ButtonDefaults.buttonColors(containerColor = AfadaRedDebt),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Icon(Icons.Default.Remove, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Tạo Phiếu Chi",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1
                        )
                    }
                }
            }

            // Bộ lọc loại phiếu
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CashflowTypeFilter.entries.forEach { filter ->
                        val selected = filter == typeFilter
                        Surface(
                            color = if (selected) AfadaBluePrimary.copy(alpha = 0.14f) else Color.White,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { typeFilter = filter }
                        ) {
                            Text(
                                text = filter.label,
                                fontSize = 14.sp,
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                                color = if (selected) AfadaBluePrimary else Color.DarkGray,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }

            if (displayedTransactions.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Chưa có phiếu thu / chi nào trong kỳ đã chọn.",
                            fontSize = 15.sp,
                            color = Color.Gray,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp)
                        )
                    }
                }
            } else {
                items(displayedTransactions, key = { it.transId }) { item ->
                    val isIncome = item.type == "THU"
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        shape = RoundedCornerShape(14.dp),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Surface(
                                        color = if (isIncome) AfadaGreenSuccess.copy(alpha = 0.14f) else AfadaRedDebt.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = if (isIncome) "THU" else "CHI",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (isIncome) AfadaGreenSuccess else AfadaRedDebt,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = item.category,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Color(0xFF1A1C1E),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "${item.paymentMethod} • ${FormatUtils.formatDateTime(item.date)}",
                                    fontSize = 13.sp,
                                    color = Color.Gray
                                )
                                if (item.note.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = item.note,
                                        fontSize = 13.sp,
                                        color = Color.DarkGray,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "${if (isIncome) "+" else "-"}${FormatUtils.formatVnd(item.amount)}",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = if (isIncome) AfadaGreenSuccess else AfadaRedDebt
                                )
                                IconButton(
                                    onClick = { deletingItem = item },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = "Xóa giao dịch",
                                        tint = Color.Gray,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    creatingType?.let { type ->
        AddCashflowDialog(
            type = type,
            onConfirm = { category, amount, paymentMethod, note ->
                viewModel.addCashflowTransaction(
                    type = type,
                    category = category,
                    amount = amount,
                    paymentMethod = paymentMethod,
                    note = note
                )
                creatingType = null
            },
            onDismiss = { creatingType = null }
        )
    }

    deletingItem?.let { item ->
        AlertDialog(
            onDismissRequest = { deletingItem = null },
            title = {
                Text(
                    text = "Xóa phiếu ${if (item.type == "THU") "Thu" else "Chi"}?",
                    fontWeight = FontWeight.ExtraBold,
                    color = AfadaRedDebt
                )
            },
            text = {
                Text(
                    text = "Bạn có chắc muốn xóa giao dịch \"${item.category}\" (${FormatUtils.formatVnd(item.amount)}) khỏi sổ quỹ không?",
                    fontSize = 15.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteCashflowTransaction(item.transId)
                        deletingItem = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AfadaRedDebt)
                ) {
                    Text("Xóa phiếu", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingItem = null }) {
                    Text("Hủy")
                }
            }
        )
    }
}

@Composable
private fun CashbookSummaryColumn(
    label: String,
    value: String,
    fullValue: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = label, fontSize = 13.sp, color = Color.Gray, fontWeight = FontWeight.Medium)
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = value,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = fullValue,
            fontSize = 11.sp,
            color = Color.DarkGray,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddCashflowDialog(
    type: String,
    onConfirm: (category: String, amount: Double, paymentMethod: String, note: String) -> Unit,
    onDismiss: () -> Unit
) {
    val isIncome = type == "THU"
    val categories = remember(type) {
        if (isIncome) {
            listOf("Bán hàng", "Thu nợ", "Thu khác")
        } else {
            listOf("Nhập hàng", "Điện nước / Mặt bằng", "Lương nhân viên", "Vận chuyển", "Chi khác")
        }
    }

    var selectedCategory by remember { mutableStateOf(categories.first()) }
    var amountInput by remember { mutableStateOf("") }
    var paymentMethod by remember { mutableStateOf("Tiền mặt") }
    var note by remember { mutableStateOf("") }

    val parsedAmount = amountInput.toDoubleOrNull() ?: 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (isIncome) "Tạo Phiếu Thu" else "Tạo Phiếu Chi",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 20.sp,
                color = if (isIncome) AfadaGreenSuccess else AfadaRedDebt
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Danh mục:", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.DarkGray)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    categories.forEach { cat ->
                        val isSelected = cat == selectedCategory
                        val activeColor = if (isIncome) AfadaGreenSuccess else AfadaRedDebt
                        Surface(
                            color = if (isSelected) activeColor else Color(0xFFF3F5F8),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { selectedCategory = cat }
                        ) {
                            Text(
                                text = cat,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isSelected) Color.White else Color.DarkGray,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { input ->
                        amountInput = input.filter { it.isDigit() }.take(12)
                    },
                    label = { Text("Số tiền (VNĐ)") },
                    placeholder = { Text("Ví dụ: 500000") },
                    supportingText = if (parsedAmount > 0) {
                        { Text("= ${FormatUtils.formatVnd(parsedAmount)}", fontWeight = FontWeight.Bold, color = AfadaBluePrimary) }
                    } else null,
                    textStyle = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.ExtraBold),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Hình thức:", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.DarkGray)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Tiền mặt", "Chuyển khoản").forEach { method ->
                        val isSelected = method == paymentMethod
                        Surface(
                            color = if (isSelected) AfadaBluePrimary else Color(0xFFF3F5F8),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { paymentMethod = method }
                        ) {
                            Text(
                                text = method,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isSelected) Color.White else Color.DarkGray,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(vertical = 10.dp)
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Ghi chú") },
                    placeholder = { Text("Nội dung thu / chi...") },
                    singleLine = false,
                    maxLines = 2,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (parsedAmount > 0.0) {
                        onConfirm(selectedCategory, parsedAmount, paymentMethod, note)
                    }
                },
                enabled = parsedAmount > 0.0,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isIncome) AfadaGreenSuccess else AfadaRedDebt
                )
            ) {
                Text("Lưu phiếu", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Hủy", fontSize = 15.sp)
            }
        }
    )
}
