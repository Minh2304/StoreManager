package com.storemanager.afada.ui.report

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.storemanager.afada.core.designsystem.AfadaTopHeader
import com.storemanager.afada.ui.FormatUtils
import com.storemanager.afada.ui.StoreViewModel
import com.storemanager.afada.ui.theme.AfadaBluePrimary
import com.storemanager.afada.ui.theme.AfadaBlueSecondary
import com.storemanager.afada.ui.theme.AfadaGreenSuccess
import com.storemanager.afada.ui.theme.AfadaOrangeAccent
import com.storemanager.afada.ui.theme.AfadaRedDebt
import com.storemanager.afada.ui.theme.AfadaWarningAmber
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class ReportPeriod(val label: String) {
    TODAY("Hôm nay"),
    WEEK("7 ngày"),
    MONTH("Tháng này"),
    ALL("Tất cả")
}

fun startOfTodayMillis(): Long {
    return Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

fun startTimestampFor(period: ReportPeriod): Long {
    val cal = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return when (period) {
        ReportPeriod.TODAY -> cal.timeInMillis
        ReportPeriod.WEEK -> {
            cal.add(Calendar.DAY_OF_YEAR, -6)
            cal.timeInMillis
        }
        ReportPeriod.MONTH -> {
            cal.set(Calendar.DAY_OF_MONTH, 1)
            cal.timeInMillis
        }
        ReportPeriod.ALL -> 0L
    }
}

fun formatCompactVnd(amount: Double): String {
    val absVal = kotlin.math.abs(amount)
    val sign = if (amount < 0) "-" else ""
    return when {
        absVal >= 1_000_000_000 -> "${sign}${String.format(Locale.US, "%.1f", absVal / 1_000_000_000)}tỷ"
        absVal >= 1_000_000 -> "${sign}${String.format(Locale.US, "%.1f", absVal / 1_000_000).removeSuffix(".0")}tr"
        absVal >= 1_000 -> "${sign}${(absVal / 1_000).toLong()}k"
        else -> "${sign}${absVal.toLong()}đ"
    }
}

@Composable
fun ReportPeriodSelectorBar(
    selectedPeriod: ReportPeriod,
    onSelectPeriod: (ReportPeriod) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ReportPeriod.entries.forEach { period ->
            val selected = period == selectedPeriod
            Surface(
                color = if (selected) AfadaBluePrimary else Color.White,
                shape = RoundedCornerShape(12.dp),
                shadowElevation = if (selected) 2.dp else 0.dp,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelectPeriod(period) }
            ) {
                Text(
                    text = period.label,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                    color = if (selected) Color.White else Color.DarkGray,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                )
            }
        }
    }
}

private data class DailyRevenuePoint(
    val dayKey: String,
    val label: String,
    val revenue: Double
)

private data class TopSellingProductRow(
    val productName: String,
    val unitName: String,
    val totalQty: Int,
    val totalRevenue: Double
)

/**
 * Màn hình Báo cáo Kinh doanh:
 * - Lọc theo kỳ (Hôm nay / 7 ngày / Tháng này / Tất cả)
 * - Tổng hợp Doanh thu, Giá vốn, Lợi nhuận gộp, Chi phí vận hành, Lợi nhuận ròng, Thực thu và Công nợ mới
 * - Biểu đồ cột doanh thu theo ngày & Top mặt hàng bán chạy
 */
@Composable
fun BusinessReportScreen(
    viewModel: StoreViewModel,
    onOpenCashbook: () -> Unit,
    onBack: (() -> Unit)? = null
) {
    val orders by viewModel.ordersWithItems.collectAsState()
    val cashflow by viewModel.cashflowTransactions.collectAsState()
    val products by viewModel.productsWithUnits.collectAsState()

    var selectedPeriod by remember { mutableStateOf(ReportPeriod.TODAY) }
    val startMs = remember(selectedPeriod) { startTimestampFor(selectedPeriod) }

    val unitCostLookup = remember(products) {
        buildMap {
            products.forEach { p ->
                p.units.forEach { u ->
                    val resolvedCost = if (u.costPrice > 0.0) u.costPrice else p.product.baseCostPrice * u.conversionRate
                    put(u.unitId, resolvedCost)
                }
            }
        }
    }

    val filteredOrders = remember(orders, startMs) {
        orders.filter { it.order.orderDate >= startMs }
    }
    val filteredCashflow = remember(cashflow, startMs) {
        cashflow.filter { it.date >= startMs }
    }

    val totalRevenue = filteredOrders.sumOf { it.order.finalAmount }
    val totalCogs = filteredOrders.sumOf { orderWithItems ->
        orderWithItems.items.sumOf { item ->
            val unitCost = if (item.costPrice > 0.0) item.costPrice else (unitCostLookup[item.unitId] ?: 0.0)
            item.quantity * unitCost
        }
    }
    val grossProfit = totalRevenue - totalCogs
    val grossMarginPct = if (totalRevenue > 0.0) (grossProfit / totalRevenue) * 100.0 else 0.0

    val operatingExpense = filteredCashflow
        .filter { it.type == "CHI" && it.category != "Nhập hàng" }
        .sumOf { it.amount }
    val netProfit = grossProfit - operatingExpense

    val cashCollected = filteredOrders
        .filter { it.order.paymentMethod.contains("Tiền mặt", ignoreCase = true) }
        .sumOf { it.order.paidAmount }
    val transferCollected = filteredOrders
        .filter { !it.order.paymentMethod.contains("Tiền mặt", ignoreCase = true) }
        .sumOf { it.order.paidAmount }
    val totalCollectedFromSales = cashCollected + transferCollected
    val newDebt = filteredOrders.sumOf { it.order.debtAmount }

    val totalCashIn = filteredCashflow.filter { it.type == "THU" }.sumOf { it.amount }
    val totalCashOut = filteredCashflow.filter { it.type == "CHI" }.sumOf { it.amount }

    val dailyChartPoints = remember(filteredOrders, selectedPeriod) {
        val keyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val labelFmt = SimpleDateFormat("dd/MM", Locale.getDefault())
        val grouped = filteredOrders.groupBy { keyFmt.format(Date(it.order.orderDate)) }

        if (selectedPeriod == ReportPeriod.WEEK) {
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                add(Calendar.DAY_OF_YEAR, -6)
            }
            (0..6).map {
                val d = cal.time
                val k = keyFmt.format(d)
                val rev = grouped[k]?.sumOf { o -> o.order.finalAmount } ?: 0.0
                cal.add(Calendar.DAY_OF_YEAR, 1)
                DailyRevenuePoint(k, labelFmt.format(d), rev)
            }
        } else {
            grouped.entries
                .sortedBy { it.key }
                .takeLast(7)
                .map { (k, dayOrders) ->
                    val sampleDate = dayOrders.first().order.orderDate
                    DailyRevenuePoint(k, labelFmt.format(Date(sampleDate)), dayOrders.sumOf { it.order.finalAmount })
                }
        }
    }

    val topProducts = remember(filteredOrders) {
        filteredOrders
            .flatMap { it.items }
            .groupBy { "${it.productName}|${it.unitName}" }
            .values
            .map { groupItems ->
                val first = groupItems.first()
                TopSellingProductRow(
                    productName = first.productName,
                    unitName = first.unitName,
                    totalQty = groupItems.sumOf { it.quantity },
                    totalRevenue = groupItems.sumOf { it.lineTotal }
                )
            }
            .sortedByDescending { it.totalRevenue }
            .take(10)
    }
    val maxProductRevenue = topProducts.maxOfOrNull { it.totalRevenue }?.coerceAtLeast(1.0) ?: 1.0

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AfadaTopHeader(
            title = "BÁO CÁO KINH DOANH",
            subtitle = null,
            onBack = onBack
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                ReportPeriodSelectorBar(
                    selectedPeriod = selectedPeriod,
                    onSelectPeriod = { selectedPeriod = it }
                )
            }

            // 4 thẻ tổng quan (2x2)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ReportMetricTile(
                            title = "Doanh thu",
                            value = FormatUtils.formatVnd(totalRevenue),
                            subtitle = "${filteredOrders.size} hóa đơn",
                            accentColor = AfadaBluePrimary,
                            modifier = Modifier.weight(1f)
                        )
                        ReportMetricTile(
                            title = "Lợi nhuận gộp",
                            value = FormatUtils.formatVnd(grossProfit),
                            subtitle = "Biên lãi: ${String.format(Locale.US, "%.1f", grossMarginPct)}%",
                            accentColor = if (grossProfit >= 0) AfadaGreenSuccess else AfadaRedDebt,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ReportMetricTile(
                            title = "Thực thu bán hàng",
                            value = FormatUtils.formatVnd(totalCollectedFromSales),
                            subtitle = "TM: ${formatCompactVnd(cashCollected)} • CK: ${formatCompactVnd(transferCollected)}",
                            accentColor = AfadaBlueSecondary,
                            modifier = Modifier.weight(1f)
                        )
                        ReportMetricTile(
                            title = "Ghi nợ mới",
                            value = FormatUtils.formatVnd(newDebt),
                            subtitle = "",
                            accentColor = if (newDebt > 0) AfadaRedDebt else AfadaOrangeAccent,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Thẻ Lợi nhuận ròng & Dòng tiền
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.AccountBalanceWallet,
                                contentDescription = null,
                                tint = AfadaBluePrimary,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Lợi nhuận ròng & Dòng tiền",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF1A1C1E)
                            )
                        }

                        ReportBreakdownRow("Giá vốn hàng bán", FormatUtils.formatVnd(totalCogs), Color.DarkGray)
                        ReportBreakdownRow("Lợi nhuận gộp", FormatUtils.formatVnd(grossProfit), AfadaGreenSuccess)
                        ReportBreakdownRow("Chi phí vận hành (ngoài nhập hàng)", FormatUtils.formatVnd(operatingExpense), AfadaWarningAmber)

                        Divider()

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Lợi nhuận ròng",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF1A1C1E)
                            )
                            Text(
                                text = FormatUtils.formatVnd(netProfit),
                                fontSize = 19.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (netProfit >= 0) AfadaGreenSuccess else AfadaRedDebt
                            )
                        }

                        Surface(
                            color = Color(0xFFF3F6FA),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text("Tổng Thu (Sổ quỹ)", fontSize = 12.sp, color = Color.Gray)
                                    Text(
                                        text = "+${FormatUtils.formatVnd(totalCashIn)}",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = AfadaGreenSuccess
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("Tổng Chi (Sổ quỹ)", fontSize = 12.sp, color = Color.Gray)
                                    Text(
                                        text = "-${FormatUtils.formatVnd(totalCashOut)}",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = AfadaRedDebt
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = onOpenCashbook,
                            colors = ButtonDefaults.buttonColors(containerColor = AfadaBluePrimary),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                        ) {
                            Text(
                                text = "Mở Sổ Thu - Chi",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(Icons.Default.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // Biểu đồ cột doanh thu theo ngày
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.BarChart,
                                contentDescription = null,
                                tint = AfadaBluePrimary,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Biểu đồ doanh thu theo ngày",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF1A1C1E)
                            )
                        }

                        if (dailyChartPoints.isEmpty() || dailyChartPoints.all { it.revenue <= 0.0 }) {
                            Text(
                                text = "Chưa có dữ liệu doanh thu trong kỳ này",
                                fontSize = 14.sp,
                                color = Color.Gray,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 20.dp)
                            )
                        } else {
                            DailyRevenueBarChart(points = dailyChartPoints)
                        }
                    }
                }
            }

            // Tiêu đề Top mặt hàng bán chạy
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.TrendingUp,
                        contentDescription = null,
                        tint = AfadaOrangeAccent,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Top mặt hàng bán chạy",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFF1A1C1E)
                    )
                }
            }

            if (topProducts.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Chưa có hóa đơn bán hàng trong kỳ này.",
                            fontSize = 14.sp,
                            color = Color.Gray,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp)
                        )
                    }
                }
            } else {
                itemsIndexed(topProducts) { index, item ->
                    val ratio = (item.totalRevenue / maxProductRevenue).toFloat().coerceIn(0.05f, 1f)
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        shape = RoundedCornerShape(14.dp),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Surface(
                                        color = if (index < 3) AfadaOrangeAccent else AfadaBluePrimary.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = "#${index + 1}",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (index < 3) Color.White else AfadaBluePrimary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = "${item.productName} (${item.unitName})",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF1A1C1E),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "Đã bán: ${item.totalQty} ${item.unitName}",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Normal,
                                            color = Color.Gray
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = FormatUtils.formatVnd(item.totalRevenue),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = AfadaGreenSuccess
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFFEDF1F7))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(ratio)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(if (index < 3) AfadaOrangeAccent else AfadaBluePrimary)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReportMetricTile(
    title: String,
    value: String,
    subtitle: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                fontSize = 12.sp,
                fontWeight = FontWeight.Normal,
                color = Color.Gray,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Normal,
                    color = Color.Gray,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ReportBreakdownRow(label: String, value: String, valueColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, fontSize = 13.sp, fontWeight = FontWeight.Normal, color = Color.DarkGray)
        Text(text = value, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = valueColor)
    }
}

@Composable
private fun DailyRevenueBarChart(points: List<DailyRevenuePoint>) {
    val maxVal = points.maxOfOrNull { it.revenue }?.coerceAtLeast(1.0) ?: 1.0

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            points.forEach { p ->
                Text(
                    text = if (p.revenue > 0) formatCompactVnd(p.revenue) else "",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = AfadaBluePrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
        ) {
            val count = points.size.coerceAtLeast(1)
            val slotWidth = size.width / count
            val barWidth = (slotWidth * 0.56f).coerceAtMost(48.dp.toPx())
            val chartBottom = size.height - 4.dp.toPx()
            val maxBarHeight = chartBottom - 8.dp.toPx()

            // Đường nền đáy
            drawLine(
                color = Color(0xFFE0E6EE),
                start = Offset(0f, chartBottom),
                end = Offset(size.width, chartBottom),
                strokeWidth = 2f
            )

            points.forEachIndexed { idx, point ->
                val ratio = (point.revenue / maxVal).toFloat().coerceIn(0f, 1f)
                val barHeight = if (point.revenue > 0) (maxBarHeight * ratio).coerceAtLeast(6.dp.toPx()) else 2.dp.toPx()
                val left = idx * slotWidth + (slotWidth - barWidth) / 2f
                val top = chartBottom - barHeight

                drawRoundRect(
                    color = if (point.revenue > 0) AfadaBluePrimary else Color(0xFFE5EAF0),
                    topLeft = Offset(left, top),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            points.forEach { p ->
                Text(
                    text = p.label,
                    fontSize = 11.sp,
                    color = Color.Gray,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
