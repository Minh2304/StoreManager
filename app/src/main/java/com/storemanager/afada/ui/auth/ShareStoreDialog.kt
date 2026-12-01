package com.storemanager.afada.ui.auth

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.storemanager.afada.data.local.StoreDatabaseEntity
import com.storemanager.afada.ui.StoreViewModel
import com.storemanager.afada.ui.theme.AfadaBluePrimary
import com.storemanager.afada.ui.theme.AfadaGreenSuccess
import com.storemanager.afada.ui.theme.AfadaRedDebt

/**
 * Hộp thoại Chia sẻ quyền truy cập cửa hàng:
 * - Tick chọn quyền: Bán hàng / Cài đặt / Database.
 * - Chia sẻ qua Gmail (người nhận nhận thông báo và nhấn Tham gia ngay trong app)
 *   HOẶC tạo Mã Code chia sẻ có hiệu lực 1 giờ để gửi qua Zalo/SMS.
 */
@Composable
fun ShareStoreDialog(
    db: StoreDatabaseEntity,
    viewModel: StoreViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var canSell by remember { mutableStateOf(true) }
    var canSettings by remember { mutableStateOf(false) }
    var canDatabase by remember { mutableStateOf(false) }
    var shareTab by remember { mutableIntStateOf(0) }

    var targetEmail by remember { mutableStateOf("") }
    var generatedCode by remember { mutableStateOf("") }
    var isWorking by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Chia sẻ: ${db.dbName}",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp,
                color = AfadaBluePrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Chọn quyền chia sẻ:", fontSize = 12.sp, fontWeight = FontWeight.Normal, color = Color.Gray)

                PermissionCheckboxRow(
                    label = "Chia sẻ bán hàng",
                    hint = "Tạo đơn, Kho, Công nợ, Lịch sử, Báo cáo, Chấm công",
                    checked = canSell,
                    onCheckedChange = { canSell = it }
                )
                PermissionCheckboxRow(
                    label = "Chia sẻ cài đặt",
                    hint = "Cài đặt chung, Máy in",
                    checked = canSettings,
                    onCheckedChange = { canSettings = it }
                )
                PermissionCheckboxRow(
                    label = "Chia sẻ database",
                    hint = "Xem và mở Google Sheet cửa hàng",
                    checked = canDatabase,
                    onCheckedChange = { canDatabase = it }
                )

                TabRow(
                    selectedTabIndex = shareTab,
                    containerColor = Color(0xFFF5F7FA),
                    contentColor = AfadaBluePrimary
                ) {
                    Tab(
                        selected = shareTab == 0,
                        onClick = {
                            shareTab = 0
                            statusMsg = null
                        },
                        text = { Text("Qua Gmail", fontSize = 13.sp, fontWeight = FontWeight.Medium) }
                    )
                    Tab(
                        selected = shareTab == 1,
                        onClick = {
                            shareTab = 1
                            statusMsg = null
                        },
                        text = { Text("Mã Code 1 giờ", fontSize = 13.sp, fontWeight = FontWeight.Medium) }
                    )
                }

                if (shareTab == 0) {
                    OutlinedTextField(
                        value = targetEmail,
                        onValueChange = { targetEmail = it },
                        label = { Text("Gmail người nhận", fontSize = 13.sp, fontWeight = FontWeight.Normal) },
                        placeholder = { Text("nhanvien@gmail.com", fontSize = 13.sp) },
                        leadingIcon = { Icon(Icons.Default.Email, contentDescription = null) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = {
                            isWorking = true
                            statusMsg = null
                            viewModel.shareStoreByGmail(
                                db = db,
                                targetEmail = targetEmail,
                                canSell = canSell,
                                canSettings = canSettings,
                                canDatabase = canDatabase,
                                onSuccess = { msg ->
                                    isWorking = false
                                    isError = false
                                    statusMsg = msg
                                    targetEmail = ""
                                },
                                onError = { err ->
                                    isWorking = false
                                    isError = true
                                    statusMsg = err
                                }
                            )
                        },
                        enabled = !isWorking,
                        colors = ButtonDefaults.buttonColors(containerColor = AfadaBluePrimary),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                    ) {
                        if (isWorking) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        } else {
                            Text("Gửi lời mời qua Gmail", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    if (generatedCode.isBlank()) {
                        Button(
                            onClick = {
                                isWorking = true
                                statusMsg = null
                                viewModel.createShareCode(
                                    db = db,
                                    canSell = canSell,
                                    canSettings = canSettings,
                                    canDatabase = canDatabase,
                                    onSuccess = { code ->
                                        isWorking = false
                                        isError = false
                                        generatedCode = code
                                        statusMsg = "Mã có hiệu lực trong 1 giờ"
                                    },
                                    onError = { err ->
                                        isWorking = false
                                        isError = true
                                        statusMsg = err
                                    }
                                )
                            },
                            enabled = !isWorking,
                            colors = ButtonDefaults.buttonColors(containerColor = AfadaGreenSuccess),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                        ) {
                            if (isWorking) {
                                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                            } else {
                                Text("Tạo mã chia sẻ (1 giờ)", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        Surface(
                            color = Color(0xFFF3F6FA),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = generatedCode,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AfadaBluePrimary
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(generatedCode))
                                            statusMsg = "Đã sao chép mã chia sẻ!"
                                            isError = false
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Sao chép", fontSize = 13.sp)
                                    }

                                    Button(
                                        onClick = {
                                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(
                                                    Intent.EXTRA_TEXT,
                                                    "Mã tham gia cửa hàng \"${db.dbName}\" (hiệu lực 1 giờ):\n$generatedCode"
                                                )
                                            }
                                            context.startActivity(Intent.createChooser(sendIntent, "Gửi mã chia sẻ"))
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = AfadaBluePrimary),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Gửi mã", fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                statusMsg?.let { msg ->
                    Text(
                        text = msg,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Normal,
                        color = if (isError) AfadaRedDebt else AfadaGreenSuccess
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Đóng", fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun PermissionCheckboxRow(
    label: String,
    hint: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFFF7F9FC))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = CheckboxDefaults.colors(checkedColor = AfadaBluePrimary)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1A1C1E))
            Text(text = hint, fontSize = 11.sp, fontWeight = FontWeight.Normal, color = Color.Gray)
        }
    }
}

@Composable
fun JoinStoreByCodeDialog(
    viewModel: StoreViewModel,
    onJoined: (StoreDatabaseEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var codeInput by remember { mutableStateOf("") }
    var isJoining by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Tham gia cửa hàng",
                fontWeight = FontWeight.ExtraBold,
                color = AfadaBluePrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Dán mã Code chia sẻ (còn hiệu lực trong 1 giờ) được chủ cửa hàng gửi cho bạn:",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Normal,
                    color = Color.Gray
                )
                OutlinedTextField(
                    value = codeInput,
                    onValueChange = {
                        codeInput = it
                        if (errorMsg != null) errorMsg = null
                    },
                    label = { Text("Mã chia sẻ", fontSize = 13.sp, fontWeight = FontWeight.Normal) },
                    placeholder = { Text("SM-...", fontSize = 13.sp) },
                    trailingIcon = {
                        IconButton(onClick = {
                            val clipText = clipboard.getText()?.text
                            if (!clipText.isNullOrBlank()) {
                                codeInput = clipText.trim()
                                errorMsg = null
                            }
                        }) {
                            Icon(Icons.Default.ContentPaste, contentDescription = "Dán")
                        }
                    },
                    textStyle = TextStyle(fontSize = 14.sp),
                    maxLines = 3,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                errorMsg?.let { err ->
                    Text(
                        text = err,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Normal,
                        color = AfadaRedDebt
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = codeInput.trim()
                    if (trimmed.isBlank()) {
                        errorMsg = "Vui lòng nhập mã chia sẻ!"
                        return@Button
                    }
                    isJoining = true
                    errorMsg = null
                    viewModel.joinStoreByCode(
                        rawCode = trimmed,
                        onSuccess = { db, _ ->
                            isJoining = false
                            onJoined(db)
                        },
                        onError = { err ->
                            isJoining = false
                            errorMsg = err
                        }
                    )
                },
                enabled = !isJoining,
                colors = ButtonDefaults.buttonColors(containerColor = AfadaGreenSuccess)
            ) {
                if (isJoining) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                } else {
                    Text("Tham gia", fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Hủy")
            }
        }
    )
}
