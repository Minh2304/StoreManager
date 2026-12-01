package com.storemanager.afada.data.remote

import android.accounts.Account
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.GoogleAuthException
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import com.storemanager.afada.data.local.CashflowTransactionEntity
import com.storemanager.afada.data.local.CustomerEntity
import com.storemanager.afada.data.local.DebtTransactionEntity
import com.storemanager.afada.data.local.OrderEntity
import com.storemanager.afada.data.local.OrderItemEntity
import com.storemanager.afada.data.local.ProductEntity
import com.storemanager.afada.data.local.ProductUnitEntity
import com.storemanager.afada.data.local.StoreDatabaseEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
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
    val cashflowTransactions: List<CashflowTransactionEntity>
)

/**
 * Client gọi trực tiếp Google Sheets API v4 & Google Drive API v3 bằng OAuth2 token
 * của tài khoản Google (Gmail) trên thiết bị thông qua GoogleAuthUtil.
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
            "oauth2:https://www.googleapis.com/auth/spreadsheets https://www.googleapis.com/auth/drive.file"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private val TABLE_SCHEMAS: LinkedHashMap<String, List<String>> = linkedMapOf(
            "Products" to listOf(
                "productId", "name", "category", "baseUnit",
                "baseCostPrice", "baseSellPrice", "stockBaseQty",
                "minStockAlert", "imageUri", "updatedAt"
            ),
            "ProductUnits" to listOf(
                "unitId", "productId", "unitName", "conversionRate",
                "sellPrice", "costPrice", "barcode", "isDefault"
            ),
            "Customers" to listOf(
                "customerId", "name", "phone", "address",
                "totalDebt", "emptyCrateNote", "updatedAt"
            ),
            "Orders" to listOf(
                "orderId", "orderDate", "customerId", "customerName",
                "totalAmount", "discount", "finalAmount", "paidAmount",
                "debtAmount", "paymentMethod", "note"
            ),
            "OrderItems" to listOf(
                "itemId", "orderId", "productId", "productName",
                "unitId", "unitName", "conversionRate", "quantity",
                "unitPrice", "costPrice", "lineTotal"
            ),
            "DebtTransactions" to listOf(
                "transId", "date", "customerId", "customerName",
                "amount", "type", "note"
            ),
            "CashflowTransactions" to listOf(
                "transId", "date", "type", "category",
                "amount", "paymentMethod", "note", "refOrderId"
            )
        )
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
     * Tạo 1 Google Spreadsheet mới trong thư mục My Drive -> Store Manager -> <Tên cửa hàng>
     * với đủ 7 sheet bảng dữ liệu. Nếu đã trùng tên trong thư mục, trả về DuplicateName.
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

        val sheetsArray = JSONArray().apply {
            TABLE_SCHEMAS.keys.forEach { title ->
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

    /**
     * Ghi toàn bộ 7 bảng dữ liệu của cửa hàng lên file Google Sheet đích.
     */
    suspend fun pushStoreData(
        email: String,
        spreadsheetId: String,
        products: List<ProductEntity>,
        productUnits: List<ProductUnitEntity>,
        customers: List<CustomerEntity>,
        orders: List<OrderEntity>,
        orderItems: List<OrderItemEntity>,
        debtTransactions: List<DebtTransactionEntity>,
        cashflowTransactions: List<CashflowTransactionEntity>
    ): DirectSheetResult<Unit> = withAccessToken(email) { token ->
        // 1. Đảm bảo đủ 7 tab trong Spreadsheet (phòng trường hợp người dùng lỡ xóa bớt tab)
        val metaRes = executeHttp(
            method = "GET",
            url = "https://sheets.googleapis.com/v4/spreadsheets/$spreadsheetId?fields=sheets.properties.title",
            token = token
        )
        if (metaRes.code == 401) throw TokenUnauthorizedException("Token expired")
        if (metaRes.code !in 200..299) {
            return@withAccessToken DirectSheetResult.Error(extractGoogleErrorMessage(metaRes.code, metaRes.body))
        }

        val existingTitles = mutableSetOf<String>()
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

        val missingSheets = TABLE_SCHEMAS.keys.filter { it !in existingTitles }
        if (missingSheets.isNotEmpty()) {
            val addReqs = JSONArray().apply {
                missingSheets.forEach { title ->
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
                return@withAccessToken DirectSheetResult.Error(extractGoogleErrorMessage(addRes.code, addRes.body))
            }
        }

        // 2. Xóa vùng dữ liệu cũ trước khi ghi mới
        val clearPayload = JSONObject().put(
            "ranges",
            JSONArray().apply { TABLE_SCHEMAS.keys.forEach { put("$it!A:Z") } }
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

        // 3. Đổ toàn bộ header + dữ liệu 7 bảng
        val valueRanges = JSONArray().apply {
            put(buildValueRange("Products", products) { p ->
                listOf(
                    p.productId, p.name, p.category, p.baseUnit,
                    p.baseCostPrice, p.baseSellPrice, p.stockBaseQty,
                    p.minStockAlert, p.imageUri, p.updatedAt
                )
            })
            put(buildValueRange("ProductUnits", productUnits) { u ->
                listOf(
                    u.unitId, u.productId, u.unitName, u.conversionRate,
                    u.sellPrice, u.costPrice, u.barcode, u.isDefault
                )
            })
            put(buildValueRange("Customers", customers) { c ->
                listOf(
                    c.customerId, c.name, c.phone, c.address,
                    c.totalDebt, c.emptyCrateNote, c.updatedAt
                )
            })
            put(buildValueRange("Orders", orders) { o ->
                listOf(
                    o.orderId, o.orderDate, o.customerId, o.customerName,
                    o.totalAmount, o.discount, o.finalAmount, o.paidAmount,
                    o.debtAmount, o.paymentMethod, o.note
                )
            })
            put(buildValueRange("OrderItems", orderItems) { i ->
                listOf(
                    i.itemId, i.orderId, i.productId, i.productName,
                    i.unitId, i.unitName, i.conversionRate, i.quantity,
                    i.unitPrice, i.costPrice, i.lineTotal
                )
            })
            put(buildValueRange("DebtTransactions", debtTransactions) { d ->
                listOf(d.transId, d.date, d.customerId, d.customerName, d.amount, d.type, d.note)
            })
            put(buildValueRange("CashflowTransactions", cashflowTransactions) { cf ->
                listOf(
                    cf.transId, cf.date, cf.type, cf.category,
                    cf.amount, cf.paymentMethod, cf.note, cf.refOrderId
                )
            })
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

    private fun <T> buildValueRange(
        sheetName: String,
        items: List<T>,
        rowMapper: (T) -> List<Any?>
    ): JSONObject {
        val headers = TABLE_SCHEMAS.getValue(sheetName)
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
     * Tải toàn bộ dữ liệu cửa hàng từ Google Sheet về máy theo `dbId`.
     */
    suspend fun pullStoreData(
        email: String,
        dbId: String,
        spreadsheetId: String
    ): DirectSheetResult<PulledStoreData> = withAccessToken(email) { token ->
        val rangesQuery = TABLE_SCHEMAS.keys.joinToString("&ranges=") { sheet ->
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
        val sheetRowsMap = mutableMapOf<String, List<Map<String, Any?>>>()
        val keys = TABLE_SCHEMAS.keys.toList()
        for (idx in 0 until valueRanges.length()) {
            val vr = valueRanges.optJSONObject(idx) ?: continue
            val rangeStr = vr.optString("range")
            val sheetName = rangeStr.substringBefore("!").trim('\'').ifBlank { keys.getOrNull(idx).orEmpty() }
            if (sheetName.isNotBlank()) {
                sheetRowsMap[sheetName] = parseRowsAsMaps(vr.optJSONArray("values"))
            }
        }

        val products = sheetRowsMap["Products"].orEmpty().mapNotNull { row ->
            val id = row.str("productId").ifBlank { return@mapNotNull null }
            ProductEntity(
                productId = id,
                dbId = dbId,
                name = row.str("name"),
                category = row.str("category", "Đồ uống"),
                baseUnit = row.str("baseUnit", "Lon"),
                baseCostPrice = row.dbl("baseCostPrice"),
                baseSellPrice = row.dbl("baseSellPrice"),
                stockBaseQty = row.intVal("stockBaseQty"),
                minStockAlert = row.intVal("minStockAlert", 48),
                imageUri = row.str("imageUri"),
                updatedAt = row.lng("updatedAt", System.currentTimeMillis())
            )
        }

        val units = sheetRowsMap["ProductUnits"].orEmpty().mapNotNull { row ->
            val id = row.str("unitId").ifBlank { return@mapNotNull null }
            ProductUnitEntity(
                unitId = id,
                dbId = dbId,
                productId = row.str("productId"),
                unitName = row.str("unitName"),
                conversionRate = row.intVal("conversionRate", 1),
                sellPrice = row.dbl("sellPrice"),
                costPrice = row.dbl("costPrice"),
                barcode = row.str("barcode"),
                isDefault = row.boolVal("isDefault")
            )
        }

        val customers = sheetRowsMap["Customers"].orEmpty().mapNotNull { row ->
            val id = row.str("customerId").ifBlank { return@mapNotNull null }
            CustomerEntity(
                customerId = id,
                dbId = dbId,
                name = row.str("name"),
                phone = row.str("phone"),
                address = row.str("address"),
                totalDebt = row.dbl("totalDebt"),
                emptyCrateNote = row.str("emptyCrateNote"),
                updatedAt = row.lng("updatedAt", System.currentTimeMillis())
            )
        }

        val orders = sheetRowsMap["Orders"].orEmpty().mapNotNull { row ->
            val id = row.str("orderId").ifBlank { return@mapNotNull null }
            OrderEntity(
                orderId = id,
                dbId = dbId,
                orderDate = row.lng("orderDate", System.currentTimeMillis()),
                customerId = row.str("customerId"),
                customerName = row.str("customerName"),
                totalAmount = row.dbl("totalAmount"),
                discount = row.dbl("discount"),
                finalAmount = row.dbl("finalAmount"),
                paidAmount = row.dbl("paidAmount"),
                debtAmount = row.dbl("debtAmount"),
                paymentMethod = row.str("paymentMethod", "Tiền mặt"),
                note = row.str("note"),
                isSynced = true
            )
        }

        val orderItems = sheetRowsMap["OrderItems"].orEmpty().mapNotNull { row ->
            val id = row.str("itemId").ifBlank { return@mapNotNull null }
            OrderItemEntity(
                itemId = id,
                dbId = dbId,
                orderId = row.str("orderId"),
                productId = row.str("productId"),
                productName = row.str("productName"),
                unitId = row.str("unitId"),
                unitName = row.str("unitName"),
                conversionRate = row.intVal("conversionRate", 1),
                quantity = row.intVal("quantity", 1),
                unitPrice = row.dbl("unitPrice"),
                costPrice = row.dbl("costPrice"),
                lineTotal = row.dbl("lineTotal")
            )
        }

        val debtTrans = sheetRowsMap["DebtTransactions"].orEmpty().mapNotNull { row ->
            val id = row.str("transId").ifBlank { return@mapNotNull null }
            DebtTransactionEntity(
                transId = id,
                dbId = dbId,
                date = row.lng("date", System.currentTimeMillis()),
                customerId = row.str("customerId"),
                customerName = row.str("customerName"),
                amount = row.dbl("amount"),
                type = row.str("type", "THU_NO"),
                note = row.str("note")
            )
        }

        val cashflowTrans = sheetRowsMap["CashflowTransactions"].orEmpty().mapNotNull { row ->
            val id = row.str("transId").ifBlank { return@mapNotNull null }
            CashflowTransactionEntity(
                transId = id,
                dbId = dbId,
                date = row.lng("date", System.currentTimeMillis()),
                type = row.str("type", "THU"),
                category = row.str("category"),
                amount = row.dbl("amount"),
                paymentMethod = row.str("paymentMethod", "Tiền mặt"),
                note = row.str("note"),
                refOrderId = row.str("refOrderId")
            )
        }

        DirectSheetResult.Success(
            PulledStoreData(
                products = products,
                productUnits = units,
                customers = customers,
                orders = orders,
                orderItems = orderItems,
                debtTransactions = debtTrans,
                cashflowTransactions = cashflowTrans
            )
        )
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

    private fun Map<String, Any?>.str(key: String, default: String = ""): String {
        val v = this[key] ?: return default
        return if (v == JSONObject.NULL) default else v.toString().ifBlank { default }
    }

    private fun Map<String, Any?>.dbl(key: String, default: Double = 0.0): Double {
        return when (val v = this[key]) {
            is Number -> v.toDouble()
            is String -> v.replace(",", "").toDoubleOrNull() ?: default
            else -> default
        }
    }

    private fun Map<String, Any?>.lng(key: String, default: Long = 0L): Long {
        return when (val v = this[key]) {
            is Number -> v.toLong()
            is String -> v.replace(",", "").toDoubleOrNull()?.toLong() ?: default
            else -> default
        }
    }

    private fun Map<String, Any?>.intVal(key: String, default: Int = 0): Int {
        return when (val v = this[key]) {
            is Number -> v.toInt()
            is String -> v.replace(",", "").toDoubleOrNull()?.toInt() ?: default
            else -> default
        }
    }

    private fun Map<String, Any?>.boolVal(key: String, default: Boolean = false): Boolean {
        return when (val v = this[key]) {
            is Boolean -> v
            is String -> v.equals("true", ignoreCase = true) || v == "1"
            is Number -> v.toInt() != 0
            else -> default
        }
    }
}
