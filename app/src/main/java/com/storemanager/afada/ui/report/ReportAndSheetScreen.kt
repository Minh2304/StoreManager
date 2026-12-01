package com.storemanager.afada.ui.report

import android.content.Intent
import android.net.Uri
import java.util.Calendar
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.storemanager.afada.core.designsystem.AfadaTopHeader
import com.storemanager.afada.data.local.OrderWithItems
import com.storemanager.afada.data.remote.DirectGoogleSheetsClient
import com.storemanager.afada.ui.FormatUtils
import com.storemanager.afada.ui.StoreViewModel
import com.storemanager.afada.ui.pos.OrderReceiptDialog
import com.storemanager.afada.ui.theme.AfadaBluePrimary
import com.storemanager.afada.ui.theme.AfadaGreenSuccess
import com.storemanager.afada.ui.theme.AfadaRedDebt
import com.storemanager.afada.ui.theme.AfadaWarningAmber

/**
 * Màn hình Cài Đặt Cửa Hàng (Gồm 3 Tab rõ ràng):
 * 1. Tab "Cài đặt chung": Công tắc Quản lý nhập hàng.
 * 2. Tab "Máy in": Kết nối Máy in nhiệt Bluetooth, Xem trước bản in, Thanh kéo cỡ chữ & Ngân hàng VietQR.
 * 3. Tab "Database": Tự động gắn link Google Sheet của cửa hàng vừa tạo; người dùng chỉ cần nhấn nút để mở Google Sheet kiểm tra.
 *    (Đã xóa toàn bộ các nút Lưu link database, Lưu lên Google Sheets, Tải từ Google Sheets, Nạp lại dữ liệu mẫu).
 */
@Composable
fun ReportAndSheetScreen(
    viewModel: StoreViewModel,
    initialTab: Int = 0,
    onBack: (() -> Unit)? = null
) {
    val settingsState by viewModel.settingsState.collectAsState()
    val currentDatabase by viewModel.currentDatabase.collectAsState()

    val canSettings = currentDatabase?.canSettings ?: true
    val canDatabase = currentDatabase?.canDatabase ?: true

    val visibleTabs = remember(canSettings, canDatabase) {
        buildList {
            if (canSettings) {
                add(0 to "Cài đặt chung")
                add(1 to "Máy in")
            }
            if (canDatabase) {
                add(2 to "Database")
            }
        }
    }

    var selectedTabKey by remember(initialTab, visibleTabs) {
        val preferred = initialTab.coerceIn(0, 2)
        val initialKey = if (visibleTabs.any { it.first == preferred }) {
            preferred
        } else {
            visibleTabs.firstOrNull()?.first ?: -1
        }
        mutableIntStateOf(initialKey)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AfadaTopHeader(
            title = "CÀI ĐẶT CỬA HÀNG",
            subtitle = null,
            onBack = onBack
        )

        if (visibleTabs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Tài khoản chưa được cấp quyền xem Cài đặt hoặc Database",
                    fontSize = 14.sp,
                    color = Color.Gray,
                    fontWeight = FontWeight.Normal
                )
            }
        } else {
            val selectedTabIndex = visibleTabs.indexOfFirst { it.first == selectedTabKey }.coerceAtLeast(0)

            TabRow(
                selectedTabIndex = selectedTabIndex,
                containerColor = Color.White,
                contentColor = AfadaBluePrimary
            ) {
                visibleTabs.forEach { (tabKey, title) ->
                    Tab(
                        selected = selectedTabKey == tabKey,
                        onClick = { selectedTabKey = tabKey },
                        text = { Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
                    )
                }
            }

            when (selectedTabKey) {
                0 -> GeneralSettingsTabContent(
                    viewModel = viewModel,
                    manageStockEnabled = settingsState.manageStockEnabled,
                    onToggleManageStock = { viewModel.toggleManageStock(it) }
                )
                1 -> PrinterSettingsSection(viewModel = viewModel)
                2 -> DatabaseGoogleSheetsTabContent(viewModel = viewModel)
            }
        }
    }
}

/**
 * Tab 1: Cài đặt chung
 * - Công tắc Quản lý nhập hàng.
 * - Ở dưới hiện thanh đơn giản "Thông tin phần mềm": nhấn mũi tên xổ xuống để xem chi tiết
 *   phiên bản, nhánh git release và nút kiểm tra / cập nhật từ xa.
 */
@Composable
private fun GeneralSettingsTabContent(
    viewModel: StoreViewModel,
    manageStockEnabled: Boolean,
    onToggleManageStock: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val updateState by viewModel.updateState.collectAsState()
    var expandSoftwareInfo by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Công tắc Quản lý nhập hàng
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
                        .padding(18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Inventory,
                            contentDescription = null,
                            tint = AfadaBluePrimary,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Text(
                                text = "Quản lý nhập hàng",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 18.sp,
                                color = Color(0xFF1A1C1E)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (manageStockEnabled) {
                                    "Đang BẬT: Hiện số lượng hàng tồn trong kho"
                                } else {
                                    "Đang TẮT: Không cần quan tâm số lượng hàng tồn"
                                },
                                fontSize = 12.sp,
                                color = if (manageStockEnabled) AfadaGreenSuccess else Color.Gray,
                                fontWeight = FontWeight.Normal
                            )
                        }
                    }

                    Switch(
                        checked = manageStockEnabled,
                        onCheckedChange = onToggleManageStock,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = AfadaGreenSuccess
                        )
                    )
                }
            }
        }

        // 2. Thanh "Thông tin phần mềm" đơn giản ở dưới: Nhấn mũi tên xổ xuống để xem chi tiết
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Thanh đơn giản: Chạm vào để xổ xuống / thu gọn
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expandSoftwareInfo = !expandSoftwareInfo }
                            .padding(18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                tint = AfadaBluePrimary,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column {
                                Text(
                                    text = "Thông tin phần mềm",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 17.sp,
                                    color = Color(0xFF1A1C1E)
                                )
                                Text(
                                    text = "v${updateState.currentVersionName}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Normal,
                                    color = Color.Gray
                                )
                            }
                        }

                        Icon(
                            imageVector = if (expandSoftwareInfo) {
                                Icons.Default.KeyboardArrowUp
                            } else {
                                Icons.Default.KeyboardArrowDown
                            },
                            contentDescription = "Xem chi tiết phần mềm",
                            tint = Color.DarkGray,
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    // Nội dung gọn gàng xổ xuống khi nhấn mũi tên:
                    // Chỉ hiện thông tin quan trọng, xóa nút Tải APK mới, chỉ khi có bản mới mới hiện nút "Cập nhật"
                    AnimatedVisibility(visible = expandSoftwareInfo) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 18.dp, end = 18.dp, bottom = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Divider(modifier = Modifier.padding(bottom = 4.dp))

                            SoftwareDetailRow("Phiên bản hiện tại:", "v${updateState.currentVersionName}")
                            SoftwareDetailRow("Phiên bản mới nhất:", "v${updateState.latestVersionName}")

                            updateState.checkMessage?.let { msg ->
                                Text(
                                    text = msg,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (updateState.hasNewUpdate) AfadaGreenSuccess else AfadaBluePrimary
                                )
                            }

                            Spacer(modifier = Modifier.height(4.dp))

                            if (updateState.hasNewUpdate) {
                                Button(
                                    onClick = { viewModel.startAutoUpdateApk(context) },
                                    enabled = !updateState.isDownloadingApk,
                                    colors = ButtonDefaults.buttonColors(containerColor = AfadaGreenSuccess),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                ) {
                                    Icon(Icons.Default.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (updateState.isDownloadingApk) "Đang tự động cập nhật..." else "Cập nhật",
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { viewModel.checkForGitReleaseUpdate(silent = false) },
                                    enabled = !updateState.isChecking,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (updateState.isChecking) "Đang kiểm tra..." else "Kiểm tra cập nhật",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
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
private fun SoftwareDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = Color.Gray,
            fontWeight = FontWeight.Normal
        )
        Text(
            text = value,
            fontSize = 14.sp,
            color = Color(0xFF1A1C1E),
            fontWeight = FontWeight.Bold
        )
    }
}

/**
 * Tab 3: Database
 * - Tự động gắn link Google Sheet của cửa hàng ngay sau khi tạo cửa hàng.
 * - Có nút "MỞ GOOGLE SHEET ĐỂ KIỂM TRA" để mở trực tiếp file Google Sheet của cửa hàng.
 * - Đã xóa các nút: Lưu link database, Lưu lên Google Sheets, Tải từ Google Sheet, Nạp lại dữ liệu mẫu.
 */
@Composable
private fun DatabaseGoogleSheetsTabContent(
    viewModel: StoreViewModel
) {
    val context = LocalContext.current
    val authState by viewModel.authState.collectAsState()
    val databases by viewModel.userDatabases.collectAsState()
    val syncState by viewModel.syncState.collectAsState()

    val currentDb = databases.firstOrNull { it.dbId == authState.currentDbId }
    val storeName = authState.currentDbName.ifBlank { currentDb?.dbName ?: "Cửa hàng của tôi" }
    val realSheetUrl = currentDb?.spreadsheetUrl
        ?.takeIf { it.startsWith("https://docs.google.com/spreadsheets/d/") }
        ?: authState.currentDbSpreadsheetUrl
            .takeIf { it.startsWith("https://docs.google.com/spreadsheets/d/") }

    val statusDotColor = when {
        syncState.isSyncing -> AfadaWarningAmber
        realSheetUrl == null || syncState.isError -> AfadaRedDebt
        else -> AfadaGreenSuccess
    }
    val statusText = when {
        syncState.isSyncing -> syncState.statusMessage ?: "Đang đồng bộ với Google Sheet..."
        realSheetUrl == null -> syncState.statusMessage?.takeIf { it.isNotBlank() }
            ?: "Cửa hàng này chưa tạo file Google Sheet trên Gmail."
        syncState.isError -> syncState.statusMessage ?: "Không đồng bộ được với Google Sheet"
        syncState.lastSyncTime > 0L -> "Đã đồng bộ Google Sheet lúc: ${FormatUtils.formatDateTime(syncState.lastSyncTime)}"
        else -> "Đã liên kết Google Sheet trên Gmail"
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Storage,
                            contentDescription = null,
                            tint = AfadaBluePrimary,
                            modifier = Modifier.size(34.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = storeName,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 19.sp,
                                color = Color(0xFF1A1C1E)
                            )
                            Text(
                                text = authState.loggedInEmail,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Normal,
                                color = Color.Gray
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(statusDotColor)
                        )
                    }

                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (realSheetUrl != null && !syncState.isError) Color(0xFFE8F5E9) else Color(0xFFF3F6FA)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = statusText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Normal,
                                color = if (realSheetUrl != null && !syncState.isError) AfadaGreenSuccess else AfadaRedDebt
                            )

                            if (realSheetUrl != null) {
                                Text(
                                    text = realSheetUrl,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Normal,
                                    color = AfadaBluePrimary
                                )
                            } else {
                                Text(
                                    text = "Nhấn nút bên dưới để tạo Google Sheet mới trong Drive (${authState.loggedInEmail}).",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Normal,
                                    color = Color.DarkGray
                                )
                            }
                        }
                    }

                    if (realSheetUrl != null) {
                        Button(
                            onClick = {
                                try {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(realSheetUrl))
                                    context.startActivity(intent)
                                } catch (_: Exception) {
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = AfadaGreenSuccess),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                        ) {
                            Icon(Icons.Default.OpenInNew, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "MỞ GOOGLE SHEET ĐỂ KIỂM TRA",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    } else {
                        Button(
                            onClick = { viewModel.createAndLinkSheetForCurrentStore() },
                            enabled = !syncState.isSyncing,
                            colors = ButtonDefaults.buttonColors(containerColor = AfadaBluePrimary),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                        ) {
                            if (syncState.isSyncing) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(20.dp)
                                )
                            } else {
                                Icon(Icons.Default.AddCircleOutline, contentDescription = null)
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (syncState.isSyncing) "ĐANG TẠO GOOGLE SHEET..." else "TẠO & LIÊN KẾT GOOGLE SHEET TRONG GMAIL",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Màn hình Lịch sử đơn hàng riêng khi người dùng nhấn nút "Lịch sử" ở Trang chủ
 * (Tối ưu hiển thị ~100 đơn/ngày: lọc theo Hôm nay / Tháng này / Tháng trước / Tất cả, tìm kiếm & phân trang 50 đơn)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrderHistoryScreen(
    viewModel: StoreViewModel,
    onBack: (() -> Unit)? = null
) {
    val orders by viewModel.ordersWithItems.collectAsState()
    var viewingOrderReceipt by remember { mutableStateOf<OrderWithItems?>(null) }
    var selectedPeriod by remember { mutableIntStateOf(1) } // Mặc định Tháng này để tải mượt
    var searchQuery by remember { mutableStateOf("") }
    var visibleLimit by remember(selectedPeriod, searchQuery) { mutableIntStateOf(50) }

    val (todayStartMs, monthStartMs, prevMonthStartMs) = remember(orders.size) {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val todayStart = cal.timeInMillis

        val monthCal = (cal.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
        val monthStart = monthCal.timeInMillis

        val prevCal = (monthCal.clone() as Calendar).apply { add(Calendar.MONTH, -1) }
        val prevStart = prevCal.timeInMillis

        Triple(todayStart, monthStart, prevStart)
    }

    val filteredOrders = remember(orders, selectedPeriod, searchQuery, todayStartMs, monthStartMs, prevMonthStartMs) {
        val byPeriod = when (selectedPeriod) {
            0 -> orders.filter { it.order.orderDate >= todayStartMs }
            1 -> orders.filter { it.order.orderDate >= monthStartMs }
            2 -> orders.filter { it.order.orderDate in prevMonthStartMs until monthStartMs }
            else -> orders
        }
        val q = searchQuery.trim()
        if (q.isBlank()) {
            byPeriod
        } else {
            byPeriod.filter {
                it.order.customerName.contains(q, ignoreCase = true) ||
                    it.order.orderId.contains(q, ignoreCase = true)
            }
        }
    }

    val visibleOrders = remember(filteredOrders, visibleLimit) {
        filteredOrders.take(visibleLimit)
    }
    val totalRevenue = remember(filteredOrders) {
        filteredOrders.sumOf { it.order.finalAmount }
    }

    val periodTabs = listOf("Hôm nay", "Tháng này", "Tháng trước", "Tất cả")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AfadaTopHeader(
            title = "LỊCH SỬ ĐƠN HÀNG",
            subtitle = "${filteredOrders.size}/${orders.size} hóa đơn",
            onBack = onBack
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                periodTabs.forEachIndexed { index, label ->
                    FilterChip(
                        selected = selectedPeriod == index,
                        onClick = { selectedPeriod = index },
                        label = {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = if (selectedPeriod == index) FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AfadaBluePrimary.copy(alpha = 0.14f),
                            selectedLabelColor = AfadaBluePrimary
                        )
                    )
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Tìm mã đơn hoặc tên khách...", fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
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
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Tổng tiền (${filteredOrders.size} đơn):",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.DarkGray
                        )
                        Text(
                            text = FormatUtils.formatVnd(totalRevenue),
                            fontSize = 19.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = AfadaGreenSuccess
                        )
                    }
                }
            }

            items(visibleOrders, key = { it.order.orderId }) { orderWithItems ->
                val o = orderWithItems.order
                val sheetName = remember(o.orderDate) {
                    DirectGoogleSheetsClient.monthlyOrderSheetName(o.orderDate)
                }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewingOrderReceipt = orderWithItems },
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = o.customerName,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                            Text(
                                text = "#${o.orderId} • ${FormatUtils.formatDateTime(o.orderDate)}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Normal,
                                color = Color.Gray
                            )
                            Text(
                                text = "Sheet: $sheetName",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Normal,
                                color = Color.Gray
                            )
                            if (o.note.isNotBlank()) {
                                Text(
                                    text = "Vỏ két: ${o.note}",
                                    fontSize = 12.sp,
                                    color = AfadaBluePrimary,
                                    fontWeight = FontWeight.Normal
                                )
                            }
                        }
                        Text(
                            text = FormatUtils.formatVnd(o.finalAmount),
                            fontWeight = FontWeight.ExtraBold,
                            color = AfadaGreenSuccess,
                            fontSize = 17.sp
                        )
                    }
                }
            }

            if (filteredOrders.size > visibleOrders.size) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        OutlinedButton(
                            onClick = { visibleLimit += 50 },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = "Xem thêm (${filteredOrders.size - visibleOrders.size} đơn còn lại)",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = AfadaBluePrimary
                            )
                        }
                    }
                }
            }
        }
    }

    viewingOrderReceipt?.let { orderWithItems ->
        OrderReceiptDialog(
            orderWithItems = orderWithItems,
            onDismiss = { viewingOrderReceipt = null }
        )
    }
}
