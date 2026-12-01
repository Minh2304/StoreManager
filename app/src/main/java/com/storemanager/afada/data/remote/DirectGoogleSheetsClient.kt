package com.storemanager.afada.data.remote

import android.accounts.Account
import android.content.Context
import android.content.Intent
import android.util.Base64
import com.google.android.gms.auth.GoogleAuthException
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import com.storemanager.afada.data.local.AttendanceRecordEntity
import com.storemanager.afada.data.local.CashflowTransactionEntity
import com.storemanager.afada.data.local.CustomerEntity
import com.storemanager.afada.data.local.DebtTransactionEntity
import com.storemanager.afada.data.local.EmployeeEntity
import com.storemanager.afada.data.local.OrderEntity
import com.storemanager.afada.data.local.OrderItemEntity
import com.storemanager.afada.data.local.OrderWithItems
import com.storemanager.afada.data.local.ProductEntity
import com.storemanager.afada.data.local.ProductUnitEntity
import com.storemanager.afada.data.local.StoreDatabaseEntity
import com.storemanager.afada.data.local.StoreShareInviteEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

sealed class DirectSheetResult<out T> {
    data class Success<T>(val data: T) : DirectSheetResult<T>()
    data class NeedsConsent(val intent: Intent) : DirectSheetResult<Nothing>()
    data class DuplicateName(val message: String) : DirectSheetResult<Nothing>()
    data class Error(val message: String) : DirectSheetResult<Nothing>()
}

data class CreatedSpreadsheetInfo(
    val spreadsheetId: String,
    val spreadsheetUrl: String
)

data class PulledStoreData(
    val products: List<ProductEntity>,
    val productUnits: List<ProductUnitEntity>,
    val customers: List<CustomerEntity>,
    val orders: List<OrderEntity>,
    val orderItems: List<OrderItemEntity>,
    val debtTransactions: List<DebtTransactionEntity>,
    val cashflowTransactions: List<CashflowTransactionEntity>,
    val employees: List<EmployeeEntity> = emptyList(),
    val attendanceRecords: List<AttendanceRecordEntity> = emptyList()
)

data class ShareCodePayload(
    val spreadsheetId: String,
    val shareId: String,
    val shortCode: String,
    val dbName: String,
    val ownerEmail: String,
    val canSell: Boolean,
    val canSettings: Boolean,
    val canDatabase: Boolean,
    val expiresAt: Long
)

object ShareCodeCodec {
    private const val PREFIX = "SM-"

    fun encode(payload: ShareCodePayload): String {
        val bits = (if (payload.canSell) 1 else 0) or
            (if (payload.canSettings) 2 else 0) or
            (if (payload.canDatabase) 4 else 0)
        val json = JSONObject()
            .put("s", payload.spreadsheetId)
            .put("i", payload.shareId)
            .put("c", payload.shortCode)
            .put("n", payload.dbName)
            .put("o", payload.ownerEmail)
            .put("p", bits)
            .put("e", payload.expiresAt)
            .toString()
        val b64 = Base64.encodeToString(
            json.toByteArray(Charsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        return "$PREFIX$b64"
    }

    fun decode(rawInput: String): ShareCodePayload? {
        val cleaned = rawInput.trim().replace("\n", "").replace("\r", "").replace(" ", "")
        if (!cleaned.startsWith(PREFIX, ignoreCase = true)) return null
        val encoded = cleaned.substring(PREFIX.length)
        if (encoded.isBlank()) return null
        return try {
            val jsonStr = String(
                Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING),
                Charsets.UTF_8
            )
            val obj = JSONObject(jsonStr)
            val spreadsheetId = obj.optString("s")
            val shareId = obj.optString("i")
            val shortCode = obj.optString("c")
            val dbName = obj.optString("n")
            val ownerEmail = obj.optString("o")
            val bits = obj.optInt("p", 0)
            val expiresAt = obj.optLong("e", 0L)
            if (spreadsheetId.isBlank() || shareId.isBlank() || shortCode.isBlank()) return null
            ShareCodePayload(
                spreadsheetId = spreadsheetId,
                shareId = shareId,
                shortCode = shortCode,
                dbName = dbName.ifBlank { "Cửa hàng chia sẻ" },
                ownerEmail = ownerEmail,
                canSell = (bits and 1) != 0,
                canSettings = (bits and 2) != 0,
                canDatabase = (bits and 4) != 0,
                expiresAt = expiresAt
            )
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * Client gọi trực tiếp Google Sheets API v4 & Google Drive API v3 bằng OAuth2 token
 * của tài khoản Google (Gmail) trên thiết bị thông qua GoogleAuthUtil:
 * - Lưu dữ liệu tiếng Việt không dấu dễ đọc.
 * - Tách lịch sử đơn hàng theo từng tháng (HoaDon_YYYY_MM), tối ưu ghi nối dòng (append) cho 100 đơn/ngày.
 * - Quản lý Nhân viên, Chấm công và Chia sẻ quyền truy cập cửa hàng qua Gmail / Mã Code 1 giờ.
 */
class DirectGoogleSheetsClient(context: Context) {

    private val appContext = context.applicationContext

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    companion object {
        private const val ROOT_FOLDER_NAME = "Store Manager"
        private const val SHEETS_OAUTH_SCOPE =
            "oauth2:https://www.googleapis.com/auth/spreadsheets " +
                "https://www.googleapis.com/auth/drive.file " +
                "https://www.googleapis.com/auth/drive.metadata.readonly"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private const val SHEET_SAN_PHAM = "SanPham"
        private const val SHEET_DON_VI_TINH = "DonViTinh"
        private const val SHEET_KHACH_HANG = "KhachHang"
        private const val SHEET_CONG_NO = "CongNo"
        private const val SHEET_THU_CHI = "ThuChi"
        private const val SHEET_NHAN_VIEN = "NhanVien"
        private const val SHEET_CHAM_CONG = "ChamCong"
        private const val SHEET_CHIA_SE = "ChiaSeQuyen"
        private const val MONTHLY_ORDER_PREFIX = "HoaDon_"

        private val MONTHLY_ORDER_HEADERS = listOf(
            "Ma_Hoa_Don", "Ngay_Ban", "Ma_KH", "Ten_Khach_Hang",
            "Chi_Tiet_Hang", "Tong_Tien", "Giam_Gia", "Thanh_Tien",
            "Da_Thanh_Toan", "Con_No", "Hinh_Thuc_TT", "Ghi_Chu", "Chi_Tiet_JSON"
        )

        private val MASTER_SCHEMAS: LinkedHashMap<String, List<String>> = linkedMapOf(
            SHEET_SAN_PHAM to listOf(
                "Ma_SP", "Ten_San_Pham", "Danh_Muc", "Don_Vi_Co_Ban",
                "Gia_Von_Co_Ban", "Gia_Ban_Co_Ban", "Ton_Kho",
                "Canh_Bao_Ton", "Anh", "Cap_Nhat"
            ),
            SHEET_DON_VI_TINH to listOf(
                "Ma_DVT", "Ma_SP", "Don_Vi", "Quy_Doi",
                "Gia_Ban", "Gia_Von", "Ma_Vach", "Mac_Dinh"
            ),
            SHEET_KHACH_HANG to listOf(
                "Ma_KH", "Ten_Khach_Hang", "So_Dien_Thoai", "Dia_Chi",
                "Tong_No", "Ghi_Chu_Vo_Ket", "Cap_Nhat"
            ),
            SHEET_CONG_NO to listOf(
                "Ma_GD", "Ngay_GD", "Ma_KH", "Ten_Khach_Hang",
                "So_Tien", "Loai_GD", "Ghi_Chu"
            ),
            SHEET_THU_CHI to listOf(
                "Ma_Phieu", "Ngay_GD", "Loai_Phieu", "Danh_Muc",
                "So_Tien", "Hinh_Thuc_TT", "Ghi_Chu", "Ma_Don_Lien_Ket"
            ),
            SHEET_NHAN_VIEN to listOf(
                "Ma_NV", "Ten_Nhan_Vien", "So_Dien_Thoai", "Chuc_Vu",
                "Luong_Ngay", "Trang_Thai", "Ngay_Tao"
            ),
            SHEET_CHAM_CONG to listOf(
                "Ma_CC", "Ngay", "Ma_NV", "Ten_Nhan_Vien",
                "Gio_Vao", "Gio_Ra", "So_Cong", "Tang_Ca_Gio", "Ghi_Chu", "Cap_Nhat"
            ),
            SHEET_CHIA_SE to listOf(
                "Ma_Chia_Se", "Gmail_Nhan", "Ma_Code",
                "Quyen_Ban_Hang", "Quyen_Cai_Dat", "Quyen_Database",
                "Het_Han", "Trang_Thai", "Ngay_Tao"
            )
        )

        // Các tab dữ liệu đồng bộ toàn phần khi push (không ghi đè ChiaSeQuyen)
        private val SYNC_DATA_MASTER_TABLES = listOf(
            SHEET_SAN_PHAM,
            SHEET_DON_VI_TINH,
            SHEET_KHACH_HANG,
            SHEET_CONG_NO,
            SHEET_THU_CHI,
            SHEET_NHAN_VIEN,
            SHEET_CHAM_CONG
        )

        private val LEGACY_SHEET_ALIASES: Map<String, String> = mapOf(
            "Products" to SHEET_SAN_PHAM,
            "ProductUnits" to SHEET_DON_VI_TINH,
            "Customers" to SHEET_KHACH_HANG,
            "DebtTransactions" to SHEET_CONG_NO,
            "CashflowTransactions" to SHEET_THU_CHI,
            "Employees" to SHEET_NHAN_VIEN,
            "Attendance" to SHEET_CHAM_CONG,
            "Orders" to "HoaDon",
            "OrderItems" to "ChiTietHoaDon"
        )

        fun monthlyOrderSheetName(timestampMs: Long): String {
            val fmt = SimpleDateFormat("yyyy_MM", Locale.US)
            return "$MONTHLY_ORDER_PREFIX${fmt.format(Date(if (timestampMs > 0L) timestampMs else System.currentTimeMillis()))}"
        }
    }

    private data class HttpCallResult(val code: Int, val body: String)

    private fun executeHttp(
        method: String,
        url: String,
        token: String,
        jsonBody: String? = null
    ): HttpCallResult {
        val builder = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")

        val body = jsonBody?.toRequestBody(JSON_MEDIA_TYPE)
        when (method) {
            "GET" -> builder.get()
            "POST" -> builder.post(body ?: "{}".toRequestBody(JSON_MEDIA_TYPE))
            "PUT" -> builder.put(body ?: "{}".toRequestBody(JSON_MEDIA_TYPE))
            "PATCH" -> builder.patch(body ?: "{}".toRequestBody(JSON_MEDIA_TYPE))
            else -> builder.method(method, body)
        }

        httpClient.newCall(builder.build()).execute().use { resp ->
            return HttpCallResult(resp.code, resp.body?.string() ?: "")
        }
    }

    private fun extractGoogleErrorMessage(code: Int, body: String): String {
        return try {
            val root = JSONObject(body)
            val errObj = root.optJSONObject("error")
            val msg = errObj?.optString("message").orEmpty()
            if (msg.isNotBlank()) "Google API ($code): $msg" else "Lỗi Google API ($code)"
        } catch (_: Exception) {
            "Lỗi Google API ($code)"
        }
    }

    private suspend fun <T> withAccessToken(
        email: String,
        block: (token: String) -> DirectSheetResult<T>
    ): DirectSheetResult<T> = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank() || !cleanEmail.contains("@")) {
            return@withContext DirectSheetResult.Error("Email không hợp lệ để kết nối Google Drive")
        }

        val account = Account(cleanEmail, "com.google")
        var token: String
        try {
            token = GoogleAuthUtil.getToken(appContext, account, SHEETS_OAUTH_SCOPE)
        } catch (e: UserRecoverableAuthException) {
            val consentIntent = e.intent
            return@withContext if (consentIntent != null) {
                DirectSheetResult.NeedsConsent(consentIntent)
            } else {
                DirectSheetResult.Error("Cần cấp quyền Google Drive/Sheets cho tài khoản $cleanEmail")
            }
        } catch (e: GoogleAuthException) {
            return@withContext DirectSheetResult.Error(
                "Không xác thực được Google Drive cho $cleanEmail: ${e.message ?: "Lỗi Google Auth"}"
            )
        } catch (e: Exception) {
            return@withContext DirectSheetResult.Error(
                "Không lấy được quyền truy cập Google: ${e.message ?: "Lỗi kết nối"}"
            )
        }

        return@withContext try {
            block(token)
        } catch (unauth: TokenUnauthorizedException) {
            try {
                GoogleAuthUtil.clearToken(appContext, token)
                token = GoogleAuthUtil.getToken(appContext, account, SHEETS_OAUTH_SCOPE)
                block(token)
            } catch (e: UserRecoverableAuthException) {
                val consentIntent = e.intent
                if (consentIntent != null) {
                    DirectSheetResult.NeedsConsent(consentIntent)
                } else {
                    DirectSheetResult.Error("Phiên Google đã hết hạn, vui lòng đăng nhập lại")
                }
            } catch (e: Exception) {
                DirectSheetResult.Error(e.message ?: unauth.message ?: "Lỗi xác thực Google (401)")
            }
        } catch (e: Exception) {
            DirectSheetResult.Error(e.message ?: "Lỗi kết nối Google Sheets")
        }
    }

    private class TokenUnauthorizedException(message: String) : RuntimeException(message)

    private fun ensureStoreManagerFolder(token: String): String {
        val query = URLEncoder.encode(
            "name = '$ROOT_FOLDER_NAME' and mimeType = 'application/vnd.google-apps.folder' and 'root' in parents and trashed = false",
            "UTF-8"
        )
        val searchRes = executeHttp(
            method = "GET",
            url = "https://www.googleapis.com/drive/v3/files?q=$query&fields=files(id,name)&spaces=drive",
            token = token
        )
        if (searchRes.code == 401) throw TokenUnauthorizedException("Token expired")
        if (searchRes.code !in 200..299) {
            throw RuntimeException(extractGoogleErrorMessage(searchRes.code, searchRes.body))
        }

        val existingFiles = JSONObject(searchRes.body).optJSONArray("files")
        val existingId = existingFiles?.optJSONObject(0)?.optString("id").orEmpty()
        if (existingId.isNotBlank()) return existingId

        val createPayload = JSONObject()
            .put("name", ROOT_FOLDER_NAME)
            .put("mimeType", "application/vnd.google-apps.folder")
            .put("parents", JSONArray().put("root"))

        val createRes = executeHttp(
            method = "POST",
            url = "https://www.googleapis.com/drive/v3/files?fields=id,name",
            token = token,
            jsonBody = createPayload.toString()
        )
        if (createRes.code == 401) throw TokenUnauthorizedException("Token expired")
        if (createRes.code !in 200..299) {
            throw RuntimeException(extractGoogleErrorMessage(createRes.code, createRes.body))
        }

        return JSONObject(createRes.body).optString("id")
            .ifBlank { throw RuntimeException("Không tạo được thư mục $ROOT_FOLDER_NAME trên Google Drive") }
    }

    private fun hasDuplicateSpreadsheetInFolder(
        token: String,
        folderId: String,
        storeName: String
    ): Boolean {
        val query = URLEncoder.encode(
            "mimeType = 'application/vnd.google-apps.spreadsheet' and '$folderId' in parents and trashed = false",
            "UTF-8"
        )
        val res = executeHttp(
            method = "GET",
            url = "https://www.googleapis.com/drive/v3/files?q=$query&fields=files(id,name)",
            token = token
        )
        if (res.code == 401) throw TokenUnauthorizedException("Token expired")
        if (res.code !in 200..299) {
            throw RuntimeException(extractGoogleErrorMessage(res.code, res.body))
        }

        val files = JSONObject(res.body).optJSONArray("files") ?: return false
        val targetName = storeName.trim()
        for (i in 0 until files.length()) {
            val existingName = files.optJSONObject(i)?.optString("name")?.trim().orEmpty()
            if (existingName.equals(targetName, ignoreCase = true)) {
                return true
            }
        }
        return false
    }

    private fun moveFileToFolder(token: String, fileId: String, folderId: String) {
        val metaRes = executeHttp(
            method = "GET",
            url = "https://www.googleapis.com/drive/v3/files/$fileId?fields=parents",
            token = token
        )
        if (metaRes.code == 401) throw TokenUnauthorizedException("Token expired")
        val prevParents = buildList {
            val arr = if (metaRes.code in 200..299) JSONObject(metaRes.body).optJSONArray("parents") else null
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val p = arr.optString(i)
                    if (p.isNotBlank() && p != folderId) add(p)
                }
            }
        }.joinToString(",")

        val removeParam = if (prevParents.isNotBlank()) {
            "&removeParents=${URLEncoder.encode(prevParents, "UTF-8")}"
        } else {
            ""
        }
        val moveRes = executeHttp(
            method = "PATCH",
            url = "https://www.googleapis.com/drive/v3/files/$fileId?addParents=${URLEncoder.encode(folderId, "UTF-8")}$removeParam&fields=id,parents",
            token = token,
            jsonBody = "{}"
        )
        if (moveRes.code == 401) throw TokenUnauthorizedException("Token expired")
        if (moveRes.code !in 200..299) {
            throw RuntimeException(extractGoogleErrorMessage(moveRes.code, moveRes.body))
        }
    }

    /**
     * Tạo 1 Google Spreadsheet mới trong My Drive -> Store Manager -> <Tên cửa hàng>
     * với đủ 8 master sheets và sheet hóa đơn tháng hiện tại (`HoaDon_YYYY_MM`).
     */
    suspend fun createSpreadsheet(
        email: String,
        storeName: String
    ): DirectSheetResult<CreatedSpreadsheetInfo> = withAccessToken(email) { token ->
        val cleanName = storeName.trim().ifBlank { "Sổ Bán Hàng" }
        val folderId = ensureStoreManagerFolder(token)
        if (hasDuplicateSpreadsheetInFolder(token, folderId, cleanName)) {
            return@withAccessToken DirectSheetResult.DuplicateName(
                "Cửa hàng \"$cleanName\" đã tồn tại trong thư mục $ROOT_FOLDER_NAME! Vui lòng đổi tên khác."
            )
        }

        val currentMonthSheet = monthlyOrderSheetName(System.currentTimeMillis())
        val initialSheets = MASTER_SCHEMAS.keys.toList() + currentMonthSheet
        val sheetsArray = JSONArray().apply {
            initialSheets.forEach { title ->
                put(JSONObject().put("properties", JSONObject().put("title", title)))
            }
        }
        val payload = JSONObject()
            .put("properties", JSONObject().put("title", cleanName))
            .put("sheets", sheetsArray)

        val res = executeHttp(
            method = "POST",
            url = "https://sheets.googleapis.com/v4/spreadsheets",
            token = token,
            jsonBody = payload.toString()
        )
        if (res.code == 401) throw TokenUnauthorizedException("Token expired")
        if (res.code !in 200..299) {
            return@withAccessToken DirectSheetResult.Error(extractGoogleErrorMessage(res.code, res.body))
        }

        val json = JSONObject(res.body)
        val spreadsheetId = json.optString("spreadsheetId")
        val spreadsheetUrl = json.optString("spreadsheetUrl")
            .ifBlank { "https://docs.google.com/spreadsheets/d/$spreadsheetId/edit" }

        if (spreadsheetId.isBlank()) {
            DirectSheetResult.Error("Google không trả về mã Google Sheet")
        } else {
            moveFileToFolder(token, spreadsheetId, folderId)
            DirectSheetResult.Success(CreatedSpreadsheetInfo(spreadsheetId, spreadsheetUrl))
        }
    }

    private fun fetchExistingSheetTitles(token: String, spreadsheetId: String): Set<String> {
        val metaRes = executeHttp(
            method = "GET",
            url = "https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId?fields=sheets.properties.title",
            token = token
        )
        if (metaRes.code == 401) throw TokenUnauthorizedException("Token expired")
        if (metaRes.code !in 200..299) {
            throw RuntimeException(extractGoogleErrorMessage(metaRes.code, metaRes.body))
        }

        val existingTitles = linkedSetOf<String>()
        val sheetsArr = JSONObject(metaRes.body).optJSONArray("sheets")
        if (sheetsArr != null) {
            for (i in 0 until sheetsArr.length()) {
                val title = sheetsArr.optJSONObject(i)
                    ?.optJSONObject("properties")
                    ?.optString("title")
                    .orEmpty()
                if (title.isNotBlank()) existingTitles.add(title)
            }
        }
        return existingTitles
    }

    private fun ensureSheetsExist(
        token: String,
        spreadsheetId: String,
        requiredTitles: Collection<String>
    ): Set<String> {
        val existingTitles = fetchExistingSheetTitles(token, spreadsheetId).toMutableSet()
        val missing = requiredTitles.filter { it !in existingTitles }
        if (missing.isEmpty()) return existingTitles

        val addReqs = JSONArray().apply {
            missing.forEach { title ->
                put(JSONObject().put("addSheet", JSONObject().put("properties", JSONObject().put("title", title))))
            }
        }
        val addRes = executeHttp(
            method = "POST",
            url = "https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId:batchUpdate",
            token = token,
            jsonBody = JSONObject().put("requests", addReqs).toString()
        )
        if (addRes.code == 401) throw TokenUnauthorizedException("Token expired")
        if (addRes.code !in 200..299) {
            throw RuntimeException(extractGoogleErrorMessage(addRes.code, addRes.body))
        }
        existingTitles.addAll(missing)
        return existingTitles
    }

    /**
     * Nối thêm nhanh 1 đơn hàng mới vào đúng sheet tháng `HoaDon_YYYY_MM` (`values:append`),
     * tránh ghi lại toàn bộ lịch sử (~100 đơn/ngày).
     */
    suspend fun appendOrderToMonthlySheet(
        email: String,
        spreadsheetId: String,
        orderWithItems: OrderWithItems
    ): DirectSheetResult<Unit> = withAccessToken(email) { token ->
        val monthSheet = monthlyOrderSheetName(orderWithItems.order.orderDate)
        val existingBefore = fetchExistingSheetTitles(token, spreadsheetId)
        val isNewSheet = monthSheet !in existingBefore
        if (isNewSheet) {
            ensureSheetsExist(token, spreadsheetId, listOf(monthSheet))
            val headerBody = JSONObject().put("values", JSONArray().put(JSONArray(MONTHLY_ORDER_HEADERS)))
            val headerRes = executeHttp(
                method = "PUT",
                url = "https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values/${URLEncoder.encode("$monthSheet!A1", "UTF-8")}?valueInputOption=RAW",
                token = token,
                jsonBody = headerBody.toString()
            )
            if (headerRes.code == 401) throw TokenUnauthorizedException("Token expired")
            if (headerRes.code !in 200..299) {
                return@withAccessToken DirectSheetResult.Error(extractGoogleErrorMessage(headerRes.code, headerRes.body))
            }
        } else {
            // Đảm bảo dòng 1 có header nếu sheet được tạo trống
            val checkHeaderRes = executeHttp(
                method = "GET",
                url = "https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values/${URLEncoder.encode("$monthSheet!A1:A1", "UTF-8")}",
                token = token
            )
            if (checkHeaderRes.code == 401) throw TokenUnauthorizedException("Token expired")
            val hasHeader = checkHeaderRes.code in 200..299 &&
                (JSONObject(checkHeaderRes.body).optJSONArray("values")?.length() ?: 0) > 0
            if (!hasHeader) {
                val headerBody = JSONObject().put("values", JSONArray().put(JSONArray(MONTHLY_ORDER_HEADERS)))
                executeHttp(
                    method = "PUT",
                    url = "https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values/${URLEncoder.encode("$monthSheet!A1", "UTF-8")}?valueInputOption=RAW",
                    token = token,
                    jsonBody = headerBody.toString()
                )
            }
        }

        val row = orderWithItemsToSheetRow(orderWithItems)
        val appendPayload = JSONObject().put("values", JSONArray().put(JSONArray().apply {
            row.forEach { put(it ?: "") }
        }))
        val appendRes = executeHttp(
            method = "POST",
            url = "https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values/${URLEncoder.encode("$monthSheet!A:M", "UTF-8")}:append?valueInputOption=RAW&insertDataOption=INSERT_ROWS",
            token = token,
            jsonBody = appendPayload.toString()
        )
        if (appendRes.code == 401) throw TokenUnauthorizedException("Token expired")
        if (appendRes.code !in 200..299) {
            return@withAccessToken DirectSheetResult.Error(extractGoogleErrorMessage(appendRes.code, appendRes.body))
        }

        DirectSheetResult.Success(Unit)
    }

    /**
     * Đồng bộ các bảng danh mục (SanPham, DonViTinh, KhachHang, CongNo, ThuChi, NhanVien, ChamCong)
     * và chỉ cập nhật các sheet tháng `HoaDon_YYYY_MM` đang có đơn hàng chưa đồng bộ.
     */
    suspend fun pushMasterAndRecentOrders(
        email: String,
        spreadsheetId: String,
        products: List<ProductEntity>,
        productUnits: List<ProductUnitEntity>,
        customers: List<CustomerEntity>,
        unsyncedOrders: List<OrderWithItems>,
        allOrdersWithItems: List<OrderWithItems>,
        debtTransactions: List<DebtTransactionEntity>,
        cashflowTransactions: List<CashflowTransactionEntity>,
        employees: List<EmployeeEntity>,
        attendanceRecords: List<AttendanceRecordEntity>
    ): DirectSheetResult<Unit> = withAccessToken(email) { token ->
        val affectedMonths = unsyncedOrders
            .map { monthlyOrderSheetName(it.order.orderDate) }
            .toSet()

        val requiredSheets = MASTER_SCHEMAS.keys.toList() + affectedMonths
        ensureSheetsExist(token, spreadsheetId, requiredSheets)

        val sheetsToClear = SYNC_DATA_MASTER_TABLES + affectedMonths
        val clearPayload = JSONObject().put(
            "ranges",
            JSONArray().apply { sheetsToClear.forEach { put("$it!A:Z") } }
        )
        val clearRes = executeHttp(
            method = "POST",
            url = "https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values:batchClear",
            token = token,
            jsonBody = clearPayload.toString()
        )
        if (clearRes.code == 401) throw TokenUnauthorizedException("Token expired")
        if (clearRes.code !in 200..299) {
            return@withAccessToken DirectSheetResult.Error(extractGoogleErrorMessage(clearRes.code, clearRes.body))
        }

        val ordersByMonth = allOrdersWithItems.groupBy { monthlyOrderSheetName(it.order.orderDate) }

        val valueRanges = JSONArray().apply {
            put(buildValueRange(SHEET_SAN_PHAM, products) { p ->
                listOf(
                    p.productId, p.name, p.category, p.baseUnit,
                    p.baseCostPrice, p.baseSellPrice, p.stockBaseQty,
                    p.minStockAlert, p.imageUri, formatSheetDate(p.updatedAt)
                )
            })
            put(buildValueRange(SHEET_DON_VI_TINH, productUnits) { u ->
                listOf(
                    u.unitId, u.productId, u.unitName, u.conversionRate,
                    u.sellPrice, u.costPrice, u.barcode, if (u.isDefault) "Co" else "Khong"
                )
            })
            put(buildValueRange(SHEET_KHACH_HANG, customers) { c ->
                listOf(
                    c.customerId, c.name, c.phone, c.address,
                    c.totalDebt, c.emptyCrateNote, formatSheetDate(c.updatedAt)
                )
            })
            put(buildValueRange(SHEET_CONG_NO, debtTransactions) { d ->
                val readableType = when (d.type) {
                    "THU_NO" -> "Thu no"
                    "GHI_NO_DON_HANG" -> "Ghi no don hang"
                    else -> d.type
                }
                listOf(d.transId, formatSheetDate(d.date), d.customerId, d.customerName, d.amount, readableType, d.note)
            })
            put(buildValueRange(SHEET_THU_CHI, cashflowTransactions) { cf ->
                listOf(
                    cf.transId, formatSheetDate(cf.date), cf.type, cf.category,
                    cf.amount, cf.paymentMethod, cf.note, cf.refOrderId
                )
            })
            put(buildValueRange(SHEET_NHAN_VIEN, employees) { emp ->
                listOf(
                    emp.employeeId, emp.name, emp.phone, emp.role,
                    emp.dailyWage, if (emp.isActive) "Dang lam" else "Da nghi",
                    formatSheetDate(emp.createdAt)
                )
            })
            put(buildValueRange(SHEET_CHAM_CONG, attendanceRecords) { att ->
                listOf(
                    att.recordId, att.dateKey, att.employeeId, att.employeeName,
                    att.checkInTime, att.checkOutTime, att.workUnits,
                    att.overtimeHours, att.note, formatSheetDate(att.updatedAt)
                )
            })
            affectedMonths.forEach { monthSheet ->
                val monthOrders = ordersByMonth[monthSheet].orEmpty()
                put(buildCustomHeaderValueRange(monthSheet, MONTHLY_ORDER_HEADERS, monthOrders) { owi ->
                    orderWithItemsToSheetRow(owi)
                })
            }
        }

        val updatePayload = JSONObject()
            .put("valueInputOption", "RAW")
            .put("data", valueRanges)

        val updateRes = executeHttp(
            method = "POST",
            url = "https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values:batchUpdate",
            token = token,
            jsonBody = updatePayload.toString()
        )
        if (updateRes.code == 401) throw TokenUnauthorizedException("Token expired")
        if (updateRes.code !in 200..299) {
            return@withAccessToken DirectSheetResult.Error(extractGoogleErrorMessage(updateRes.code, updateRes.body))
        }

        DirectSheetResult.Success(Unit)
    }

    private fun orderWithItemsToSheetRow(orderWithItems: OrderWithItems): List<Any?> {
        val o = orderWithItems.order
        return listOf(
            o.orderId,
            formatSheetDate(o.orderDate),
            o.customerId,
            o.customerName,
            formatOrderItemsSummary(orderWithItems.items),
            o.totalAmount,
            o.discount,
            o.finalAmount,
            o.paidAmount,
            o.debtAmount,
            o.paymentMethod,
            o.note,
            serializeOrderItemsJson(orderWithItems.items)
        )
    }

    private fun formatOrderItemsSummary(items: List<OrderItemEntity>): String {
        return items.joinToString(", ") { "${it.quantity} ${it.unitName} ${it.productName}" }
    }

    private fun serializeOrderItemsJson(items: List<OrderItemEntity>): String {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject()
                    .put("id", item.itemId)
                    .put("pid", item.productId)
                    .put("pn", item.productName)
                    .put("uid", item.unitId)
                    .put("un", item.unitName)
                    .put("cr", item.conversionRate)
                    .put("q", item.quantity)
                    .put("up", item.unitPrice)
                    .put("cp", item.costPrice)
                    .put("lt", item.lineTotal)
            )
        }
        return arr.toString()
    }

    private fun deserializeOrderItemsJson(
        dbId: String,
        orderId: String,
        jsonStr: String
    ): List<OrderItemEntity> {
        if (jsonStr.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(jsonStr)
            val list = mutableListOf<OrderItemEntity>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val itemId = o.optString("id").ifBlank { "${orderId}_${i + 1}" }
                list.add(
                    OrderItemEntity(
                        itemId = itemId,
                        dbId = dbId,
                        orderId = orderId,
                        productId = o.optString("pid"),
                        productName = o.optString("pn"),
                        unitId = o.optString("uid"),
                        unitName = o.optString("un"),
                        conversionRate = o.optInt("cr", 1),
                        quantity = o.optInt("q", 1),
                        unitPrice = o.optDouble("up", 0.0),
                        costPrice = o.optDouble("cp", 0.0),
                        lineTotal = o.optDouble("lt", 0.0)
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun <T> buildValueRange(
        sheetName: String,
        items: List<T>,
        rowMapper: (T) -> List<Any?>
    ): JSONObject = buildCustomHeaderValueRange(sheetName, MASTER_SCHEMAS.getValue(sheetName), items, rowMapper)

    private fun <T> buildCustomHeaderValueRange(
        sheetName: String,
        headers: List<String>,
        items: List<T>,
        rowMapper: (T) -> List<Any?>
    ): JSONObject {
        val values = JSONArray().apply {
            put(JSONArray(headers))
            items.forEach { item ->
                val row = JSONArray()
                rowMapper(item).forEach { cell -> row.put(cell ?: "") }
                put(row)
            }
        }
        return JSONObject()
            .put("range", "$sheetName!A1")
            .put("values", values)
    }

    /**
     * Tải toàn bộ dữ liệu cửa hàng từ Google Sheet về máy theo `dbId`:
     * Đọc các master sheets + tất cả các sheet hóa đơn theo tháng (`HoaDon_YYYY_MM`) + sheet cũ (tương thích ngược).
     */
    suspend fun pullStoreData(
        email: String,
        dbId: String,
        spreadsheetId: String
    ): DirectSheetResult<PulledStoreData> = withAccessToken(email) { token ->
        val existingTitles = fetchExistingSheetTitles(token, spreadsheetId)
        val reverseLegacy = LEGACY_SHEET_ALIASES.entries.associate { (legacy, vi) -> vi to legacy }

        val masterToFetch = SYNC_DATA_MASTER_TABLES.mapNotNull { viName ->
            when {
                viName in existingTitles -> viName
                reverseLegacy[viName] in existingTitles -> reverseLegacy[viName]
                else -> null
            }
        }
        val monthlyOrderSheets = existingTitles
            .filter { it.startsWith(MONTHLY_ORDER_PREFIX) }
            .sorted()
        val legacyOrderSheets = listOfNotNull(
            if ("HoaDon" in existingTitles) "HoaDon" else if ("Orders" in existingTitles) "Orders" else null,
            if ("ChiTietHoaDon" in existingTitles) "ChiTietHoaDon" else if ("OrderItems" in existingTitles) "OrderItems" else null
        )

        val sheetsToFetch = (masterToFetch + monthlyOrderSheets + legacyOrderSheets).distinct()
        if (sheetsToFetch.isEmpty()) {
            return@withAccessToken DirectSheetResult.Success(
                PulledStoreData(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
            )
        }

        val sheetRowsMap = mutableMapOf<String, List<Map<String, Any?>>>()
        sheetsToFetch.chunked(6).forEach { chunk ->
            val rangesQuery = chunk.joinToString("&ranges=") { sheet ->
                URLEncoder.encode("$sheet!A:Z", "UTF-8")
            }
            val url =
                "https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values:batchGet" +
                    "?valueRenderOption=UNFORMATTED_VALUE&ranges=$rangesQuery"

            val res = executeHttp(method = "GET", url = url, token = token)
            if (res.code == 401) throw TokenUnauthorizedException("Token expired")
            if (res.code !in 200..299) {
                return@withAccessToken DirectSheetResult.Error(extractGoogleErrorMessage(res.code, res.body))
            }

            val valueRanges = JSONObject(res.body).optJSONArray("valueRanges") ?: JSONArray()
            for (idx in 0 until valueRanges.length()) {
                val vr = valueRanges.optJSONObject(idx) ?: continue
                val rangeStr = vr.optString("range")
                val rawName = rangeStr.substringBefore("!").trim('\'').ifBlank { chunk.getOrNull(idx).orEmpty() }
                val canonicalName = LEGACY_SHEET_ALIASES[rawName] ?: rawName
                if (canonicalName.isNotBlank()) {
                    sheetRowsMap[canonicalName] = parseRowsAsMaps(vr.optJSONArray("values"))
                }
            }
        }

        val products = sheetRowsMap[SHEET_SAN_PHAM].orEmpty().mapNotNull { row ->
            val id = row.str("Ma_SP", "productId").ifBlank { return@mapNotNull null }
            ProductEntity(
                productId = id,
                dbId = dbId,
                name = row.str("Ten_San_Pham", "name"),
                category = row.str("Danh_Muc", "category", "Đồ uống"),
                baseUnit = row.str("Don_Vi_Co_Ban", "baseUnit", "Lon"),
                baseCostPrice = row.dbl("Gia_Von_Co_Ban", "baseCostPrice"),
                baseSellPrice = row.dbl("Gia_Ban_Co_Ban", "baseSellPrice"),
                stockBaseQty = row.intVal("Ton_Kho", "stockBaseQty"),
                minStockAlert = row.intVal("Canh_Bao_Ton", "minStockAlert", 48),
                imageUri = row.str("Anh", "imageUri"),
                updatedAt = row.dateVal("Cap_Nhat", "updatedAt", System.currentTimeMillis())
            )
        }

        val units = sheetRowsMap[SHEET_DON_VI_TINH].orEmpty().mapNotNull { row ->
            val id = row.str("Ma_DVT", "unitId").ifBlank { return@mapNotNull null }
            ProductUnitEntity(
                unitId = id,
                dbId = dbId,
                productId = row.str("Ma_SP", "productId"),
                unitName = row.str("Don_Vi", "unitName"),
                conversionRate = row.intVal("Quy_Doi", "conversionRate", 1),
                sellPrice = row.dbl("Gia_Ban", "sellPrice"),
                costPrice = row.dbl("Gia_Von", "costPrice"),
                barcode = row.str("Ma_Vach", "barcode"),
                isDefault = row.boolVal("Mac_Dinh", "isDefault")
            )
        }

        val customers = sheetRowsMap[SHEET_KHACH_HANG].orEmpty().mapNotNull { row ->
            val id = row.str("Ma_KH", "customerId").ifBlank { return@mapNotNull null }
            CustomerEntity(
                customerId = id,
                dbId = dbId,
                name = row.str("Ten_Khach_Hang", "name"),
                phone = row.str("So_Dien_Thoai", "phone"),
                address = row.str("Dia_Chi", "address"),
                totalDebt = row.dbl("Tong_No", "totalDebt"),
                emptyCrateNote = row.str("Ghi_Chu_Vo_Ket", "emptyCrateNote"),
                updatedAt = row.dateVal("Cap_Nhat", "updatedAt", System.currentTimeMillis())
            )
        }

        val orders = mutableListOf<OrderEntity>()
        val orderItems = mutableListOf<OrderItemEntity>()

        // Đọc hóa đơn từ các sheet theo tháng HoaDon_YYYY_MM + sheet cũ HoaDon (nếu có)
        val allOrderSheetKeys = monthlyOrderSheets + listOfNotNull(if ("HoaDon" in sheetRowsMap) "HoaDon" else null)
        allOrderSheetKeys.forEach { sheetKey ->
            sheetRowsMap[sheetKey].orEmpty().forEach { row ->
                val id = row.str("Ma_Hoa_Don", "orderId")
                if (id.isBlank()) return@forEach
                orders.add(
                    OrderEntity(
                        orderId = id,
                        dbId = dbId,
                        orderDate = row.dateVal("Ngay_Ban", "orderDate", System.currentTimeMillis()),
                        customerId = row.str("Ma_KH", "customerId"),
                        customerName = row.str("Ten_Khach_Hang", "customerName"),
                        totalAmount = row.dbl("Tong_Tien", "totalAmount"),
                        discount = row.dbl("Giam_Gia", "discount"),
                        finalAmount = row.dbl("Thanh_Tien", "finalAmount"),
                        paidAmount = row.dbl("Da_Thanh_Toan", "paidAmount"),
                        debtAmount = row.dbl("Con_No", "debtAmount"),
                        paymentMethod = row.str("Hinh_Thuc_TT", "paymentMethod", "Tiền mặt"),
                        note = row.str("Ghi_Chu", "note"),
                        isSynced = true
                    )
                )
                val jsonItems = row.str("Chi_Tiet_JSON", "itemsJson")
                if (jsonItems.isNotBlank()) {
                    orderItems.addAll(deserializeOrderItemsJson(dbId, id, jsonItems))
                }
            }
        }

        // Tương thích ngược chi tiết đơn hàng từ sheet ChiTietHoaDon cũ
        sheetRowsMap["ChiTietHoaDon"].orEmpty().forEach { row ->
            val id = row.str("Ma_Dong", "itemId")
            if (id.isBlank()) return@forEach
            if (orderItems.none { it.itemId == id }) {
                orderItems.add(
                    OrderItemEntity(
                        itemId = id,
                        dbId = dbId,
                        orderId = row.str("Ma_Hoa_Don", "orderId"),
                        productId = row.str("Ma_SP", "productId"),
                        productName = row.str("Ten_San_Pham", "productName"),
                        unitId = row.str("Ma_DVT", "unitId"),
                        unitName = row.str("Don_Vi", "unitName"),
                        conversionRate = row.intVal("Quy_Doi", "conversionRate", 1),
                        quantity = row.intVal("So_Luong", "quantity", 1),
                        unitPrice = row.dbl("Don_Gia", "unitPrice"),
                        costPrice = row.dbl("Gia_Von", "costPrice"),
                        lineTotal = row.dbl("Thanh_Tien", "lineTotal")
                    )
                )
            }
        }

        val debtTrans = sheetRowsMap[SHEET_CONG_NO].orEmpty().mapNotNull { row ->
            val id = row.str("Ma_GD", "transId").ifBlank { return@mapNotNull null }
            val rawType = row.str("Loai_GD", "type", "THU_NO")
            val normalizedType = when {
                rawType.equals("Thu no", ignoreCase = true) || rawType == "THU_NO" -> "THU_NO"
                rawType.equals("Ghi no don hang", ignoreCase = true) || rawType == "GHI_NO_DON_HANG" -> "GHI_NO_DON_HANG"
                else -> rawType
            }
            DebtTransactionEntity(
                transId = id,
                dbId = dbId,
                date = row.dateVal("Ngay_GD", "date", System.currentTimeMillis()),
                customerId = row.str("Ma_KH", "customerId"),
                customerName = row.str("Ten_Khach_Hang", "customerName"),
                amount = row.dbl("So_Tien", "amount"),
                type = normalizedType,
                note = row.str("Ghi_Chu", "note")
            )
        }

        val cashflowTrans = sheetRowsMap[SHEET_THU_CHI].orEmpty().mapNotNull { row ->
            val id = row.str("Ma_Phieu", "transId").ifBlank { return@mapNotNull null }
            CashflowTransactionEntity(
                transId = id,
                dbId = dbId,
                date = row.dateVal("Ngay_GD", "date", System.currentTimeMillis()),
                type = row.str("Loai_Phieu", "type", "THU"),
                category = row.str("Danh_Muc", "category"),
                amount = row.dbl("So_Tien", "amount"),
                paymentMethod = row.str("Hinh_Thuc_TT", "paymentMethod", "Tiền mặt"),
                note = row.str("Ghi_Chu", "note"),
                refOrderId = row.str("Ma_Don_Lien_Ket", "refOrderId")
            )
        }

        val employees = sheetRowsMap[SHEET_NHAN_VIEN].orEmpty().mapNotNull { row ->
            val id = row.str("Ma_NV", "employeeId").ifBlank { return@mapNotNull null }
            val statusStr = row.str("Trang_Thai", "isActive", "Dang lam")
            EmployeeEntity(
                employeeId = id,
                dbId = dbId,
                name = row.str("Ten_Nhan_Vien", "name"),
                phone = row.str("So_Dien_Thoai", "phone"),
                role = row.str("Chuc_Vu", "role", "Nhân viên"),
                dailyWage = row.dbl("Luong_Ngay", "dailyWage"),
                isActive = !statusStr.equals("Da nghi", ignoreCase = true) && !statusStr.equals("false", ignoreCase = true),
                createdAt = row.dateVal("Ngay_Tao", "createdAt", System.currentTimeMillis())
            )
        }

        val attendanceRecords = sheetRowsMap[SHEET_CHAM_CONG].orEmpty().mapNotNull { row ->
            val id = row.str("Ma_CC", "recordId").ifBlank { return@mapNotNull null }
            AttendanceRecordEntity(
                recordId = id,
                dbId = dbId,
                employeeId = row.str("Ma_NV", "employeeId"),
                employeeName = row.str("Ten_Nhan_Vien", "employeeName"),
                dateKey = row.str("Ngay", "dateKey"),
                checkInTime = row.str("Gio_Vao", "checkInTime"),
                checkOutTime = row.str("Gio_Ra", "checkOutTime"),
                workUnits = row.dbl("So_Cong", "workUnits", 1.0),
                overtimeHours = row.dbl("Tang_Ca_Gio", "overtimeHours", 0.0),
                note = row.str("Ghi_Chu", "note"),
                updatedAt = row.dateVal("Cap_Nhat", "updatedAt", System.currentTimeMillis())
            )
        }

        DirectSheetResult.Success(
            PulledStoreData(
                products = products,
                productUnits = units,
                customers = customers,
                orders = orders.distinctBy { it.orderId },
                orderItems = orderItems.distinctBy { it.itemId },
                debtTransactions = debtTrans,
                cashflowTransactions = cashflowTrans,
                employees = employees,
                attendanceRecords = attendanceRecords
            )
        )
    }

    // --- CHIA SẺ QUYỀN TRUY CẬP CỬA HÀNG (GMAIL HOẶC MÃ CODE 1 GIỜ) ---

    suspend fun grantSpreadsheetPermission(
        email: String,
        spreadsheetId: String,
        targetEmailOrNull: String?
    ): DirectSheetResult<Unit> = withAccessToken(email) { token ->
        val payload = if (!targetEmailOrNull.isNullOrBlank()) {
            JSONObject()
                .put("type", "user")
                .put("role", "writer")
                .put("emailAddress", targetEmailOrNull.trim().lowercase())
        } else {
            JSONObject()
                .put("type", "anyone")
                .put("role", "writer")
        }
        val res = executeHttp(
            method = "POST",
            url = "https://www.googleapis.com/drive/v3/files/$spreadsheetId/permissions?sendNotificationEmail=false",
            token = token,
            jsonBody = payload.toString()
        )
        if (res.code == 401) throw TokenUnauthorizedException("Token expired")
        if (res.code !in 200..299) {
            return@withAccessToken DirectSheetResult.Error(extractGoogleErrorMessage(res.code, res.body))
        }
        DirectSheetResult.Success(Unit)
    }

    private fun ensureShareSheetWithHeader(token: String, spreadsheetId: String) {
        val existingBefore = fetchExistingSheetTitles(token, spreadsheetId)
        if (SHEET_CHIA_SE !in existingBefore) {
            ensureSheetsExist(token, spreadsheetId, listOf(SHEET_CHIA_SE))
            val headerBody = JSONObject().put(
                "values",
                JSONArray().put(JSONArray(MASTER_SCHEMAS.getValue(SHEET_CHIA_SE)))
            )
            val res = executeHttp(
                method = "PUT",
                url = "https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values/${URLEncoder.encode("$SHEET_CHIA_SE!A1", "UTF-8")}?valueInputOption=RAW",
                token = token,
                jsonBody = headerBody.toString()
            )
            if (res.code == 401) throw TokenUnauthorizedException("Token expired")
        }
    }

    suspend fun appendShareInviteToSheet(
        email: String,
        spreadsheetId: String,
        invite: StoreShareInviteEntity
    ): DirectSheetResult<Unit> = withAccessToken(email) { token ->
        ensureShareSheetWithHeader(token, spreadsheetId)
        val row = listOf(
            invite.shareId,
            invite.targetEmail,
            invite.shareCode,
            if (invite.canSell) "Co" else "Khong",
            if (invite.canSettings) "Co" else "Khong",
            if (invite.canDatabase) "Co" else "Khong",
            formatSheetDate(invite.expiresAt),
            invite.status,
            formatSheetDate(invite.createdAt)
        )
        val appendPayload = JSONObject().put("values", JSONArray().put(JSONArray().apply {
            row.forEach { put(it) }
        }))
        val res = executeHttp(
            method = "POST",
            url = "https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values/${URLEncoder.encode("$SHEET_CHIA_SE!A:I", "UTF-8")}:append?valueInputOption=RAW&insertDataOption=INSERT_ROWS",
            token = token,
            jsonBody = appendPayload.toString()
        )
        if (res.code == 401) throw TokenUnauthorizedException("Token expired")
        if (res.code !in 200..299) {
            return@withAccessToken DirectSheetResult.Error(extractGoogleErrorMessage(res.code, res.body))
        }
        DirectSheetResult.Success(Unit)
    }

    suspend fun updateShareInviteStatusInSheet(
        email: String,
        spreadsheetId: String,
        shareId: String,
        newStatus: String
    ): DirectSheetResult<Unit> = withAccessToken(email) { token ->
        val res = executeHttp(
            method = "GET",
            url = "https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values/${URLEncoder.encode("$SHEET_CHIA_SE!A:I", "UTF-8")}?valueRenderOption=UNFORMATTED_VALUE",
            token = token
        )
        if (res.code == 401) throw TokenUnauthorizedException("Token expired")
        if (res.code !in 200..299) {
            return@withAccessToken DirectSheetResult.Error(extractGoogleErrorMessage(res.code, res.body))
        }
        val values = JSONObject(res.body).optJSONArray("values") ?: return@withAccessToken DirectSheetResult.Success(Unit)
        var targetRowNum = -1
        for (i in 1 until values.length()) {
            val row = values.optJSONArray(i) ?: continue
            if (row.optString(0) == shareId) {
                targetRowNum = i + 1
                break
            }
        }
        if (targetRowNum <= 1) return@withAccessToken DirectSheetResult.Success(Unit)

        val putPayload = JSONObject().put("values", JSONArray().put(JSONArray().put(newStatus)))
        val putRes = executeHttp(
            method = "PUT",
            url = "https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values/${URLEncoder.encode("$SHEET_CHIA_SE!H$targetRowNum", "UTF-8")}?valueInputOption=RAW",
            token = token,
            jsonBody = putPayload.toString()
        )
        if (putRes.code == 401) throw TokenUnauthorizedException("Token expired")
        DirectSheetResult.Success(Unit)
    }

    suspend fun verifyShareCodeOnSheet(
        email: String,
        spreadsheetId: String,
        shareId: String,
        shortCode: String
    ): DirectSheetResult<Boolean> = withAccessToken(email) { token ->
        val res = executeHttp(
            method = "GET",
            url = "https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values/${URLEncoder.encode("$SHEET_CHIA_SE!A:I", "UTF-8")}?valueRenderOption=UNFORMATTED_VALUE",
            token = token
        )
        if (res.code == 401) throw TokenUnauthorizedException("Token expired")
        if (res.code !in 200..299) {
            return@withAccessToken DirectSheetResult.Error(extractGoogleErrorMessage(res.code, res.body))
        }
        val rows = parseRowsAsMaps(JSONObject(res.body).optJSONArray("values"))
        val matched = rows.firstOrNull {
            it.str("Ma_Chia_Se", "shareId") == shareId &&
                it.str("Ma_Code", "shortCode").equals(shortCode, ignoreCase = true)
        } ?: return@withAccessToken DirectSheetResult.Success(false)

        val status = matched.str("Trang_Thai", "status", "PENDING")
        val expiresAt = matched.dateVal("Het_Han", "expiresAt", 0L)
        val valid = status != "DECLINED" && status != "REVOKED" &&
            (expiresAt <= 0L || System.currentTimeMillis() <= expiresAt)
        DirectSheetResult.Success(valid)
    }

    /**
     * Quét các Google Sheet được chia sẻ với tài khoản hiện tại (`sharedWithMe = true`),
     * đọc tab `ChiaSeQuyen` để lấy các lời mời `PENDING` gửi cho `myEmail`.
     */
    suspend fun fetchIncomingSharedInvites(myEmail: String): DirectSheetResult<List<StoreShareInviteEntity>> =
        withAccessToken(myEmail) { token ->
            val cleanMyEmail = myEmail.trim().lowercase()
            val query = URLEncoder.encode(
                "sharedWithMe = true and mimeType = 'application/vnd.google-apps.spreadsheet' and trashed = false",
                "UTF-8"
            )
            val url = "https://www.googleapis.com/drive/v3/files" +
                "?q=$query&fields=files(id,name,webViewLink,owners(emailAddress))&pageSize=20"

            val res = executeHttp(method = "GET", url = url, token = token)
            if (res.code == 401) throw TokenUnauthorizedException("Token expired")
            if (res.code !in 200..299) {
                return@withAccessToken DirectSheetResult.Error(extractGoogleErrorMessage(res.code, res.body))
            }

            val files = JSONObject(res.body).optJSONArray("files") ?: JSONArray()
            val invites = mutableListOf<StoreShareInviteEntity>()

            for (i in 0 until files.length()) {
                val f = files.optJSONObject(i) ?: continue
                val spreadsheetId = f.optString("id")
                val dbName = f.optString("name")
                if (spreadsheetId.isBlank() || dbName.isBlank()) continue
                val sheetUrl = f.optString("webViewLink")
                    .ifBlank { "https://docs.google.com/spreadsheets/d/$spreadsheetId/edit" }
                val ownerEmail = f.optJSONArray("owners")?.optJSONObject(0)?.optString("emailAddress").orEmpty()

                val shareRes = executeHttp(
                    method = "GET",
                    url = "https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId/values/${URLEncoder.encode("$SHEET_CHIA_SE!A:I", "UTF-8")}?valueRenderOption=UNFORMATTED_VALUE",
                    token = token
                )
                if (shareRes.code !in 200..299) continue
                val rows = parseRowsAsMaps(JSONObject(shareRes.body).optJSONArray("values"))
                rows.forEach { row ->
                    val target = row.str("Gmail_Nhan", "targetEmail").trim().lowercase()
                    val status = row.str("Trang_Thai", "status", "PENDING")
                    if (target == cleanMyEmail && status.equals("PENDING", ignoreCase = true)) {
                        val shareId = row.str("Ma_Chia_Se", "shareId")
                        if (shareId.isNotBlank()) {
                            invites.add(
                                StoreShareInviteEntity(
                                    shareId = shareId,
                                    spreadsheetId = spreadsheetId,
                                    spreadsheetUrl = sheetUrl,
                                    dbName = dbName,
                                    ownerEmail = ownerEmail,
                                    targetEmail = target,
                                    shareCode = row.str("Ma_Code", "shareCode"),
                                    canSell = row.boolVal("Quyen_Ban_Hang", "canSell"),
                                    canSettings = row.boolVal("Quyen_Cai_Dat", "canSettings"),
                                    canDatabase = row.boolVal("Quyen_Database", "canDatabase"),
                                    expiresAt = row.dateVal("Het_Han", "expiresAt", System.currentTimeMillis() + 86_400_000L),
                                    status = "PENDING",
                                    createdAt = row.dateVal("Ngay_Tao", "createdAt", System.currentTimeMillis())
                                )
                            )
                        }
                    }
                }
            }

            DirectSheetResult.Success(invites)
        }

    /**
     * Liệt kê các Google Sheet do ứng dụng tạo trong Google Drive của tài khoản (scope drive.file).
     */
    suspend fun listAppSpreadsheets(email: String): DirectSheetResult<List<StoreDatabaseEntity>> =
        withAccessToken(email) { token ->
            val query = URLEncoder.encode(
                "mimeType='application/vnd.google-apps.spreadsheet' and trashed=false",
                "UTF-8"
            )
            val url = "https://www.googleapis.com/drive/v3/files" +
                "?q=$query&fields=files(id,name,webViewLink)&orderBy=createdTime%20desc"

            val res = executeHttp(method = "GET", url = url, token = token)
            if (res.code == 401) throw TokenUnauthorizedException("Token expired")
            if (res.code !in 200..299) {
                return@withAccessToken DirectSheetResult.Error(extractGoogleErrorMessage(res.code, res.body))
            }

            val files = JSONObject(res.body).optJSONArray("files") ?: JSONArray()
            val cleanEmail = email.trim().lowercase()
            val list = mutableListOf<StoreDatabaseEntity>()
            for (i in 0 until files.length()) {
                val f = files.optJSONObject(i) ?: continue
                val fileId = f.optString("id")
                val name = f.optString("name")
                if (fileId.isBlank() || name.isBlank()) continue
                val sheetUrl = f.optString("webViewLink")
                    .ifBlank { "https://docs.google.com/spreadsheets/d/$fileId/edit" }
                list.add(
                    StoreDatabaseEntity(
                        dbId = "GS_${fileId.take(12)}",
                        ownerEmail = cleanEmail,
                        dbName = name,
                        spreadsheetId = fileId,
                        spreadsheetUrl = sheetUrl,
                        createdAt = System.currentTimeMillis() - i
                    )
                )
            }
            DirectSheetResult.Success(list)
        }

    /**
     * Chuyển Google Sheet vào thùng rác Drive khi xóa cửa hàng.
     */
    suspend fun trashSpreadsheet(email: String, spreadsheetId: String): DirectSheetResult<Unit> =
        withAccessToken(email) { token ->
            val res = executeHttp(
                method = "PATCH",
                url = "https://www.googleapis.com/drive/v3/files/$spreadsheetId",
                token = token,
                jsonBody = JSONObject().put("trashed", true).toString()
            )
            if (res.code == 401) throw TokenUnauthorizedException("Token expired")
            if (res.code !in 200..299) {
                return@withAccessToken DirectSheetResult.Error(extractGoogleErrorMessage(res.code, res.body))
            }
            DirectSheetResult.Success(Unit)
        }

    private fun parseRowsAsMaps(values: JSONArray?): List<Map<String, Any?>> {
        if (values == null || values.length() <= 1) return emptyList()
        val headerArr = values.optJSONArray(0) ?: return emptyList()
        val headers = (0 until headerArr.length()).map { headerArr.optString(it).trim() }
        val result = mutableListOf<Map<String, Any?>>()
        for (r in 1 until values.length()) {
            val rowArr = values.optJSONArray(r) ?: continue
            if (rowArr.length() == 0) continue
            val map = HashMap<String, Any?>(headers.size)
            for (c in headers.indices) {
                val h = headers[c]
                if (h.isNotBlank() && c < rowArr.length()) {
                    map[h] = rowArr.opt(c)
                }
            }
            result.add(map)
        }
        return result
    }

    private fun formatSheetDate(ms: Long): String {
        if (ms <= 0L) return ""
        return SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(Date(ms))
    }

    private fun Map<String, Any?>.firstNonNull(viKey: String, enKey: String): Any? {
        return this[viKey] ?: this[enKey]
    }

    private fun Map<String, Any?>.str(viKey: String, enKey: String, default: String = ""): String {
        val v = firstNonNull(viKey, enKey) ?: return default
        return if (v == JSONObject.NULL) default else v.toString().ifBlank { default }
    }

    private fun Map<String, Any?>.dbl(viKey: String, enKey: String, default: Double = 0.0): Double {
        return when (val v = firstNonNull(viKey, enKey)) {
            is Number -> v.toDouble()
            is String -> v.replace(",", "").toDoubleOrNull() ?: default
            else -> default
        }
    }

    private fun Map<String, Any?>.dateVal(viKey: String, enKey: String, default: Long = 0L): Long {
        return when (val v = firstNonNull(viKey, enKey)) {
            is Number -> v.toLong()
            is String -> {
                val trimmed = v.trim()
                trimmed.replace(",", "").toDoubleOrNull()?.toLong()
                    ?: try {
                        SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).parse(trimmed)?.time ?: default
                    } catch (_: Exception) {
                        default
                    }
            }
            else -> default
        }
    }

    private fun Map<String, Any?>.intVal(viKey: String, enKey: String, default: Int = 0): Int {
        return when (val v = firstNonNull(viKey, enKey)) {
            is Number -> v.toInt()
            is String -> v.replace(",", "").toDoubleOrNull()?.toInt() ?: default
            else -> default
        }
    }

    private fun Map<String, Any?>.boolVal(viKey: String, enKey: String, default: Boolean = false): Boolean {
        return when (val v = firstNonNull(viKey, enKey)) {
            is Boolean -> v
            is String -> {
                val s = v.trim()
                s.equals("Co", ignoreCase = true) ||
                    s.equals("true", ignoreCase = true) ||
                    s == "1" ||
                    s.equals("yes", ignoreCase = true)
            }
            is Number -> v.toInt() != 0
            else -> default
        }
    }
}
