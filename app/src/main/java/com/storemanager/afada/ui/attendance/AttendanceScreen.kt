package com.storemanager.afada.ui.attendance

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
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.storemanager.afada.core.designsystem.AfadaTopHeader
import com.storemanager.afada.data.local.AttendanceRecordEntity
import com.storemanager.afada.data.local.EmployeeEntity
import com.storemanager.afada.ui.FormatUtils
import com.storemanager.afada.ui.StoreViewModel
import com.storemanager.afada.ui.theme.AfadaBluePrimary
import com.storemanager.afada.ui.theme.AfadaGreenSuccess
import com.storemanager.afada.ui.theme.AfadaOrangeAccent
import com.storemanager.afada.ui.theme.AfadaRedDebt
import com.storemanager.afada.ui.theme.AfadaWarningAmber
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Màn hình Chấm công & Quản lý nhiều nhân viên:
 * - Tab 1: Chấm công theo ngày (1 chạm Đủ công / Nửa công / Nghỉ + chỉnh giờ vào/ra, tăng ca, ghi chú).
 * - Tab 2: Danh sách nhân viên & Tổng hợp công / tăng ca / lương tạm tính theo tháng.
 * - Dữ liệu được tự động đồng bộ vào sheet `NhanVien` & `ChamCong` trên Google Sheets.
 */
@Composable
fun AttendanceScreen(
    viewModel: StoreViewModel,
    onBack: (() -> Unit)? = null
) {
    val employees by viewModel.employees.collectAsState()
    val attendanceRecords by viewModel.attendanceRecords.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    var dayOffset by remember { mutableIntStateOf(0) }
    var monthOffset by remember { mutableIntStateOf(0) }

    var editingEmployee by remember { mutableStateOf<EmployeeEntity?>(null) }
    var isAddingEmployee by remember { mutableStateOf(false) }
    var deletingEmployee by remember { mutableStateOf<EmployeeEntity?>(null) }
    var detailAttendanceTarget by remember { mutableStateOf<Pair<EmployeeEntity, AttendanceRecordEntity?>?>(null) }

    val selectedDateInfo = remember(dayOffset) {
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, dayOffset) }
        val key = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
        val display = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(cal.time)
        val prefix = when (dayOffset) {
            0 -> "Hôm nay • "
            -1 -> "Hôm qua • "
            else -> ""
        }
        key to "$prefix$display"
    }
    val dateKey = selectedDateInfo.first
    val dateLabel = selectedDateInfo.second

    val selectedMonthInfo = remember(monthOffset) {
        val cal = Calendar.getInstance().apply { add(Calendar.MONTH, monthOffset) }
        val monthPrefix = SimpleDateFormat("yyyy-MM", Locale.US).format(cal.time)
        val display = SimpleDateFormat("MM/yyyy", Locale.getDefault()).format(cal.time)
        monthPrefix to "Tháng $display"
    }
    val monthPrefix = selectedMonthInfo.first
    val monthLabel = selectedMonthInfo.second

    val dayRecordMap = remember(attendanceRecords, dateKey) {
        attendanceRecords.filter { it.dateKey == dateKey }.associateBy { it.employeeId }
    }
    val activeEmployees = remember(employees) { employees.filter { it.isActive } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            AfadaTopHeader(
                title = "CHẤM CÔNG",
                subtitle = null,
                onBack = onBack
            )

            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = Color.White,
                contentColor = AfadaBluePrimary
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Chấm công", fontSize = 14.sp, fontWeight = FontWeight.Medium) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Nhân viên (${employees.size})", fontSize = 14.sp, fontWeight = FontWeight.Medium) }
                )
            }

            if (selectedTab == 0) {
                val presentCount = activeEmployees.count { (dayRecordMap[it.employeeId]?.workUnits ?: 0.0) > 0.0 }
                val totalDayUnits = activeEmployees.sumOf { dayRecordMap[it.employeeId]?.workUnits ?: 0.0 }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        DateNavigatorBar(
                            label = dateLabel,
                            onPrev = { dayOffset -= 1 },
                            onNext = { if (dayOffset < 0) dayOffset += 1 },
                            canGoNext = dayOffset < 0
                        )
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            MiniStatChip(
                                label = "Đi làm",
                                value = "$presentCount/${activeEmployees.size}",
                                color = AfadaGreenSuccess,
                                modifier = Modifier.weight(1f)
                            )
                            MiniStatChip(
                                label = "Tổng công",
                                value = formatWorkUnit(totalDayUnits),
                                color = AfadaBluePrimary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (activeEmployees.isEmpty()) {
                        item {
                            EmptyEmployeeCard(onAddClick = { isAddingEmployee = true })
                        }
                    } else {
                        items(activeEmployees, key = { it.employeeId }) { emp ->
                            val rec = dayRecordMap[emp.employeeId]
                            AttendanceEmployeeDayCard(
                                employee = emp,
                                record = rec,
                                onQuickMark = { units ->
                                    viewModel.markEmployeeAttendance(
                                        employee = emp,
                                        dateKey = dateKey,
                                        workUnits = units,
                                        checkInTime = rec?.checkInTime.orEmpty(),
                                        checkOutTime = rec?.checkOutTime.orEmpty(),
                                        overtimeHours = rec?.overtimeHours ?: 0.0,
                                        note = rec?.note.orEmpty()
                                    )
                                },
                                onEditDetails = { detailAttendanceTarget = emp to rec }
                            )
                        }
                    }
                }
            } else {
                val monthRecordsByEmployee = remember(attendanceRecords, monthPrefix) {
                    attendanceRecords
                        .filter { it.dateKey.startsWith(monthPrefix) }
                        .groupBy { it.employeeId }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        DateNavigatorBar(
                            label = monthLabel,
                            onPrev = { monthOffset -= 1 },
                            onNext = { if (monthOffset < 0) monthOffset += 1 },
                            canGoNext = monthOffset < 0
                        )
                    }

                    if (employees.isEmpty()) {
                        item {
                            EmptyEmployeeCard(onAddClick = { isAddingEmployee = true })
                        }
                    } else {
                        items(employees, key = { it.employeeId }) { emp ->
                            val empMonthRecords = monthRecordsByEmployee[emp.employeeId].orEmpty()
                            val totalUnits = empMonthRecords.sumOf { it.workUnits }
                            val totalOvertime = empMonthRecords.sumOf { it.overtimeHours }
                            val estPay = (totalUnits * emp.dailyWage) +
                                (totalOvertime * (emp.dailyWage / 8.0) * 1.5)

                            EmployeeSummaryCard(
                                employee = emp,
                                totalUnits = totalUnits,
                                totalOvertime = totalOvertime,
                                estimatedSalary = estPay,
                                onEdit = { editingEmployee = emp },
                                onDelete = { deletingEmployee = emp }
                            )
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { isAddingEmployee = true },
            containerColor = AfadaOrangeAccent,
            contentColor = Color.White,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(18.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(22.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Thêm nhân viên", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
    }

    if (isAddingEmployee || editingEmployee != null) {
        EmployeeEditorDialog(
            existing = editingEmployee,
            onSave = { emp ->
                viewModel.saveEmployee(emp)
                isAddingEmployee = false
                editingEmployee = null
            },
            onDismiss = {
                isAddingEmployee = false
                editingEmployee = null
            }
        )
    }

    deletingEmployee?.let { emp ->
        AlertDialog(
            onDismissRequest = { deletingEmployee = null },
            title = { Text("Xóa nhân viên?", fontWeight = FontWeight.ExtraBold, color = AfadaRedDebt) },
            text = { Text("Bạn có chắc muốn xóa \"${emp.name}\" khỏi danh sách nhân viên không?", fontSize = 14.sp) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteEmployee(emp.employeeId)
                        deletingEmployee = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AfadaRedDebt)
                ) {
                    Text("Xóa", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingEmployee = null }) { Text("Hủy") }
            }
        )
    }

    detailAttendanceTarget?.let { (emp, rec) ->
        AttendanceDetailDialog(
            employee = emp,
            existing = rec,
            onSave = { workUnits, checkIn, checkOut, overtime, note ->
                viewModel.markEmployeeAttendance(
                    employee = emp,
                    dateKey = dateKey,
                    workUnits = workUnits,
                    checkInTime = checkIn,
                    checkOutTime = checkOut,
                    overtimeHours = overtime,
                    note = note
                )
                detailAttendanceTarget = null
            },
            onDismiss = { detailAttendanceTarget = null }
        )
    }
}

@Composable
private fun DateNavigatorBar(
    label: String,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    canGoNext: Boolean
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onPrev) {
                Icon(Icons.Default.ChevronLeft, contentDescription = "Trước", tint = AfadaBluePrimary)
            }
            Text(
                text = label,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = AfadaBluePrimary
            )
            IconButton(onClick = onNext, enabled = canGoNext) {
                Icon(
                    Icons.Default.ChevronRight,
                    contentDescription = "Sau",
                    tint = if (canGoNext) AfadaBluePrimary else Color.LightGray
                )
            }
        }
    }
}

@Composable
private fun MiniStatChip(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = label, fontSize = 12.sp, fontWeight = FontWeight.Normal, color = Color.Gray)
            Text(text = value, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = color)
        }
    }
}

@Composable
private fun AttendanceEmployeeDayCard(
    employee: EmployeeEntity,
    record: AttendanceRecordEntity?,
    onQuickMark: (Double) -> Unit,
    onEditDetails: () -> Unit
) {
    val currentUnits = record?.workUnits

    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(14.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(AfadaBluePrimary.copy(alpha = 0.1f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Person, contentDescription = null, tint = AfadaBluePrimary, modifier = Modifier.size(20.dp))
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = employee.name,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF1A1C1E),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val infoLine = buildString {
                            append(employee.role)
                            if (employee.dailyWage > 0) append(" • ${FormatUtils.formatVnd(employee.dailyWage)}/ngày")
                        }
                        Text(
                            text = infoLine,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Normal,
                            color = Color.Gray
                        )
                    }
                }

                IconButton(onClick = onEditDetails, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.Schedule, contentDescription = "Chi tiết giờ công", tint = Color.Gray, modifier = Modifier.size(20.dp))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AttendanceStatusChip(
                    label = "Đủ công",
                    selected = currentUnits == 1.0,
                    activeColor = AfadaGreenSuccess,
                    modifier = Modifier.weight(1f),
                    onClick = { onQuickMark(1.0) }
                )
                AttendanceStatusChip(
                    label = "Nửa công",
                    selected = currentUnits == 0.5,
                    activeColor = AfadaWarningAmber,
                    modifier = Modifier.weight(1f),
                    onClick = { onQuickMark(0.5) }
                )
                AttendanceStatusChip(
                    label = "Nghỉ",
                    selected = currentUnits == 0.0,
                    activeColor = AfadaRedDebt,
                    modifier = Modifier.weight(1f),
                    onClick = { onQuickMark(0.0) }
                )
            }

            if (record != null && (record.checkInTime.isNotBlank() || record.overtimeHours > 0 || record.note.isNotBlank())) {
                val extra = buildList {
                    if (record.checkInTime.isNotBlank()) {
                        val outPart = if (record.checkOutTime.isNotBlank()) " - ${record.checkOutTime}" else ""
                        add("Giờ: ${record.checkInTime}$outPart")
                    }
                    if (record.overtimeHours > 0) add("Tăng ca: ${formatWorkUnit(record.overtimeHours)}h")
                    if (record.note.isNotBlank()) add(record.note)
                }.joinToString(" • ")
                Text(
                    text = extra,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Normal,
                    color = Color.Gray
                )
            }
        }
    }
}

@Composable
private fun AttendanceStatusChip(
    label: String,
    selected: Boolean,
    activeColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        color = if (selected) activeColor else Color(0xFFF3F5F8),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) Color.White else Color.DarkGray,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 8.dp)
        )
    }
}

@Composable
private fun EmployeeSummaryCard(
    employee: EmployeeEntity,
    totalUnits: Double,
    totalOvertime: Double,
    estimatedSalary: Double,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(14.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = employee.name,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF1A1C1E)
                    )
                    val sub = buildList {
                        add(employee.role)
                        if (employee.phone.isNotBlank()) add(employee.phone)
                        if (!employee.isActive) add("Đã nghỉ")
                    }.joinToString(" • ")
                    Text(
                        text = sub,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Normal,
                        color = Color.Gray
                    )
                }

                Row {
                    IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.Edit, contentDescription = "Sửa", tint = AfadaBluePrimary, modifier = Modifier.size(19.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Xóa", tint = Color.Gray, modifier = Modifier.size(19.dp))
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Công: ${formatWorkUnit(totalUnits)} • Tăng ca: ${formatWorkUnit(totalOvertime)}h",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Normal,
                    color = Color.DarkGray
                )
                if (employee.dailyWage > 0) {
                    Text(
                        text = FormatUtils.formatVnd(estimatedSalary),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AfadaGreenSuccess
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyEmployeeCard(onAddClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Chưa có nhân viên nào",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = Color.DarkGray
            )
            Text(
                text = "Thêm nhân viên để bắt đầu chấm công và lưu trên Google Sheet.",
                fontSize = 12.sp,
                fontWeight = FontWeight.Normal,
                color = Color.Gray,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onAddClick,
                colors = ButtonDefaults.buttonColors(containerColor = AfadaBluePrimary),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Thêm nhân viên", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmployeeEditorDialog(
    existing: EmployeeEntity?,
    onSave: (EmployeeEntity) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var phone by remember { mutableStateOf(existing?.phone ?: "") }
    var role by remember { mutableStateOf(existing?.role ?: "Bán hàng") }
    var wageText by remember {
        mutableStateOf(existing?.dailyWage?.takeIf { it > 0 }?.toLong()?.toString() ?: "")
    }
    var isActive by remember { mutableStateOf(existing?.isActive ?: true) }

    val roleOptions = listOf("Bán hàng", "Giao hàng", "Thu ngân", "Kho", "Quản lý")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (existing == null) "Thêm nhân viên" else "Sửa nhân viên",
                fontWeight = FontWeight.ExtraBold,
                color = AfadaBluePrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tên nhân viên", fontSize = 13.sp, fontWeight = FontWeight.Normal) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Số điện thoại", fontSize = 13.sp, fontWeight = FontWeight.Normal) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Vai trò", fontSize = 12.sp, fontWeight = FontWeight.Normal, color = Color.Gray)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    roleOptions.forEach { option ->
                        val selected = role == option
                        Surface(
                            color = if (selected) AfadaBluePrimary else Color(0xFFF3F5F8),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { role = option }
                        ) {
                            Text(
                                text = option,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected) Color.White else Color.DarkGray,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = wageText,
                    onValueChange = { wageText = it.filter { ch -> ch.isDigit() }.take(9) },
                    label = { Text("Lương theo ngày (VNĐ)", fontSize = 13.sp, fontWeight = FontWeight.Normal) },
                    placeholder = { Text("VD: 300000", fontSize = 13.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                if (existing != null) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(true to "Đang làm", false to "Đã nghỉ").forEach { (activeVal, label) ->
                            Surface(
                                color = if (isActive == activeVal) AfadaGreenSuccess else Color(0xFFF3F5F8),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { isActive = activeVal }
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    color = if (isActive == activeVal) Color.White else Color.DarkGray,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isBlank()) return@Button
                    onSave(
                        EmployeeEntity(
                            employeeId = existing?.employeeId ?: "",
                            dbId = existing?.dbId ?: "",
                            name = name.trim(),
                            phone = phone.trim(),
                            role = role,
                            dailyWage = wageText.toDoubleOrNull() ?: 0.0,
                            isActive = isActive,
                            createdAt = existing?.createdAt ?: System.currentTimeMillis()
                        )
                    )
                },
                enabled = name.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = AfadaBluePrimary)
            ) {
                Text("Lưu", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Hủy") }
        }
    )
}

@Composable
private fun AttendanceDetailDialog(
    employee: EmployeeEntity,
    existing: AttendanceRecordEntity?,
    onSave: (workUnits: Double, checkIn: String, checkOut: String, overtime: Double, note: String) -> Unit,
    onDismiss: () -> Unit
) {
    var workUnits by remember { mutableStateOf(existing?.workUnits ?: 1.0) }
    var checkIn by remember { mutableStateOf(existing?.checkInTime ?: "07:30") }
    var checkOut by remember { mutableStateOf(existing?.checkOutTime ?: "17:30") }
    var overtimeText by remember {
        mutableStateOf(existing?.overtimeHours?.takeIf { it > 0 }?.toString() ?: "")
    }
    var note by remember { mutableStateOf(existing?.note ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(employee.name, fontWeight = FontWeight.ExtraBold, color = AfadaBluePrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AttendanceStatusChip(
                        label = "Đủ công",
                        selected = workUnits == 1.0,
                        activeColor = AfadaGreenSuccess,
                        modifier = Modifier.weight(1f),
                        onClick = { workUnits = 1.0 }
                    )
                    AttendanceStatusChip(
                        label = "Nửa công",
                        selected = workUnits == 0.5,
                        activeColor = AfadaWarningAmber,
                        modifier = Modifier.weight(1f),
                        onClick = { workUnits = 0.5 }
                    )
                    AttendanceStatusChip(
                        label = "Nghỉ",
                        selected = workUnits == 0.0,
                        activeColor = AfadaRedDebt,
                        modifier = Modifier.weight(1f),
                        onClick = { workUnits = 0.0 }
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = checkIn,
                        onValueChange = { checkIn = it },
                        label = { Text("Giờ vào", fontSize = 12.sp) },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 15.sp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = checkOut,
                        onValueChange = { checkOut = it },
                        label = { Text("Giờ ra", fontSize = 12.sp) },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 15.sp),
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = overtimeText,
                    onValueChange = { overtimeText = it.filter { ch -> ch.isDigit() || ch == '.' }.take(5) },
                    label = { Text("Giờ tăng ca", fontSize = 12.sp) },
                    placeholder = { Text("VD: 1.5", fontSize = 12.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Ghi chú", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(workUnits, checkIn.trim(), checkOut.trim(), overtimeText.toDoubleOrNull() ?: 0.0, note.trim())
                },
                colors = ButtonDefaults.buttonColors(containerColor = AfadaBluePrimary)
            ) {
                Text("Lưu chấm công", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Hủy") }
        }
    )
}

private fun formatWorkUnit(value: Double): String {
    return if (value % 1.0 == 0.0) value.toInt().toString() else String.format(Locale.US, "%.1f", value)
}
