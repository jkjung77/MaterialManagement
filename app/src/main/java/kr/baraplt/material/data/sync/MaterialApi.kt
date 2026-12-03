package kr.baraplt.material.data.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

class MaterialApi(private val baseUrl: String = DEFAULT_BASE) {

    suspend fun createWorkspace(
        code: String,
        password: String,
        managerName: String,
        managerPassword: String = ""
    ): ApiResult<LoginData> =
        request("POST", "/workspaces", auth = null, body = JSONObject()
            .put("code", code)
            .put("password", password)
            .put("name", code)
            .put("managerName", managerName)
            .put("managerPassword", managerPassword)
        ) { LoginData.from(it.optJSONObject("data") ?: it) }

    suspend fun login(
        workspaceId: String,
        password: String,
        staffName: String,
        managerPassword: String = ""
    ): ApiResult<LoginData> =
        request("POST", "/auth/login", auth = null, body = JSONObject()
            .put("workspaceId", workspaceId)
            .put("password", password)
            .put("staffName", staffName)
            .put("managerPassword", managerPassword)
        ) { LoginData.from(it.optJSONObject("data") ?: it) }

    suspend fun setManagerPassword(token: String, current: String, next: String): ApiResult<LoginData> =
        request(
            "PUT",
            "/workspaces/me/manager-password",
            auth = token,
            body = JSONObject().put("currentPassword", current).put("password", next)
        ) { LoginData.from(it.optJSONObject("data") ?: it) }

    /** 성공하면 기초정보 수정이 열려 있는 남은 시간(ms). 폰 시계와 서버 시계 차이를 빼고 쓴다. */
    suspend fun unlockMasters(token: String, managerPassword: String): ApiResult<Long> =
        request(
            "POST",
            "/auth/masters-unlock",
            auth = token,
            body = JSONObject().put("managerPassword", managerPassword)
        ) { root ->
            val data = root.optJSONObject("data") ?: root
            (data.optLong("mastersUntil") - root.optLong("serverTime")).coerceAtLeast(0)
        }

    suspend fun users(token: String): ApiResult<List<WorkspaceUser>> =
        request("GET", "/workspaces/me/users", auth = token) { root ->
            val arr = (root.optJSONObject("data") ?: root).optJSONArray("users") ?: JSONArray()
            arr.toObjList().map {
                WorkspaceUser(
                    id = it.optLong("id"),
                    name = it.optString("name"),
                    role = it.optString("role"),
                    canEditMasters = it.optBoolean("canEditMasters"),
                    canRecord = it.optBoolean("canRecord", true),
                    ops = kr.baraplt.material.data.OpsPermit.fromUser(
                        it,
                        it.optString("role"),
                        it.optBoolean("canRecord", true),
                    ),
                    isActive = it.optBoolean("isActive", true)
                )
            }
        }

    suspend fun setUserPermission(
        token: String,
        userId: Long,
        canEditMasters: Boolean? = null,
        canRecord: Boolean? = null,
        inbound: Boolean? = null,
        materialOut: Boolean? = null,
        production: Boolean? = null,
        sequence: Boolean? = null,
        finished: Boolean? = null,
    ): ApiResult<JSONObject> {
        val body = JSONObject()
        if (canEditMasters != null) body.put("canEditMasters", canEditMasters)
        if (canRecord != null) body.put("canRecord", canRecord)
        if (inbound != null) body.put("canRecordInbound", inbound)
        if (materialOut != null) body.put("canRecordMaterialOut", materialOut)
        if (production != null) body.put("canRecordProduction", production)
        if (sequence != null) body.put("canRecordSequence", sequence)
        if (finished != null) body.put("canRecordFinished", finished)
        return request(
            "PUT",
            "/workspaces/me/users/$userId/permissions",
            auth = token,
            body = body
        ) { it.optJSONObject("data") ?: it }
    }

    suspend fun changeWorkspacePassword(token: String, current: String, next: String): ApiResult<JSONObject> =
        request(
            "PUT",
            "/workspaces/me/password",
            auth = token,
            body = JSONObject().put("currentPassword", current).put("password", next)
        ) { it.optJSONObject("data") ?: it }

    suspend fun setScreenLabels(token: String, labels: JSONObject): ApiResult<JSONObject> =
        request("PUT", "/workspaces/me/labels", auth = token, body = labels) { it.optJSONObject("data") ?: it }

    suspend fun refresh(refreshToken: String): ApiResult<LoginData> =
        request("POST", "/auth/refresh", auth = null, body = JSONObject().put("refreshToken", refreshToken)) {
            LoginData.from(it.optJSONObject("data") ?: it)
        }

    suspend fun snapshot(token: String, yearMonth: String): ApiResult<JSONObject> =
        request("GET", "/sync/snapshot?yearMonth=$yearMonth", auth = token) { root ->
            root.optJSONObject("data") ?: JSONObject()
        }

    suspend fun push(token: String, body: JSONObject): ApiResult<JSONObject> =
        request("POST", "/sync/push", auth = token, body = body) { it.optJSONObject("data") ?: it }

    suspend fun deleteMovement(token: String, item: JSONObject): ApiResult<JSONObject> =
        request("POST", "/sync/delete-movement", auth = token, body = item) { it.optJSONObject("data") ?: it }

    suspend fun deleteMaterial(token: String, item: JSONObject): ApiResult<JSONObject> =
        request("POST", "/sync/delete-material", auth = token, body = item) { it.optJSONObject("data") ?: it }

    suspend fun deleteProduct(token: String, item: JSONObject): ApiResult<JSONObject> =
        request("POST", "/sync/delete-product", auth = token, body = item) { it.optJSONObject("data") ?: it }

    suspend fun deleteFinished(token: String, item: JSONObject): ApiResult<JSONObject> =
        request("POST", "/sync/delete-finished", auth = token, body = item) { it.optJSONObject("data") ?: it }

    suspend fun importBundle(token: String, bundle: JSONObject): ApiResult<JSONObject> =
        request("POST", "/sync/import", auth = token, body = bundle) { it.optJSONObject("data") ?: it }

    suspend fun stocktake(token: String, body: JSONObject): ApiResult<JSONObject> =
        request("POST", "/stocktake", auth = token, body = body) { it.optJSONObject("data") ?: it }

    suspend fun closeMonth(token: String, yearMonth: String): ApiResult<JSONObject> =
        request("POST", "/months/$yearMonth/close", auth = token) { it.optJSONObject("data") ?: it }

    suspend fun reopenMonth(token: String, yearMonth: String): ApiResult<JSONObject> =
        request("DELETE", "/months/$yearMonth/close", auth = token) { it.optJSONObject("data") ?: it }

    suspend fun photoIndex(token: String): ApiResult<JSONObject> =
        request("GET", "/photos", auth = token) { it.optJSONObject("data") ?: it }

    suspend fun uploadPhoto(token: String, kind: String, codeNo: Int, updatedAt: Long, bytes: ByteArray): ApiResult<JSONObject> =
        requestBytes("PUT", "/photos/$kind/$codeNo", token, bytes, updatedAt) { text, _ ->
            val json = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
            json.optJSONObject("data") ?: json
        }

    suspend fun downloadPhoto(token: String, kind: String, codeNo: Int): ApiResult<PhotoFile> =
        requestBytes("GET", "/photos/$kind/$codeNo", token, null, null) { _, conn ->
            val updated = conn.getHeaderField("X-Updated-At")?.toLongOrNull() ?: 0L
            val bytes = conn.inputStream.use { it.readBytes() }
            PhotoFile(bytes, updated)
        }

    suspend fun deletePhoto(token: String, kind: String, codeNo: Int, updatedAt: Long): ApiResult<JSONObject> =
        request("DELETE", "/photos/$kind/$codeNo?updatedAt=$updatedAt", auth = token) { it.optJSONObject("data") ?: it }

    private suspend fun <T> request(
        method: String,
        path: String,
        auth: String?,
        body: JSONObject? = null,
        parse: (JSONObject) -> T
    ): ApiResult<T> = withContext(Dispatchers.IO) {
        val conn = (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
            requestMethod = if (method == "DELETE" && body == null) "DELETE" else method
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Accept", "application/json")
            if (auth != null) setRequestProperty("Authorization", "Bearer $auth")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
            }
            val text = (if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(StandardCharsets.UTF_8)?.readText().orEmpty()
            val json = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
            if (conn.responseCode in 200..299 && json.optBoolean("ok", true)) {
                ApiResult.Ok(parse(json))
            } else {
                ApiResult.Err(
                    json.optString("code").ifBlank { "HTTP_${conn.responseCode}" },
                    json.optString("message").ifBlank { "서버 오류 ${conn.responseCode}" },
                    conn.responseCode
                )
            }
        } catch (e: IOException) {
            ApiResult.Err("NETWORK", e.message ?: "서버에 연결할 수 없습니다", 0)
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun <T> requestBytes(
        method: String,
        path: String,
        auth: String,
        body: ByteArray?,
        updatedAt: Long?,
        parse: (String, HttpURLConnection) -> T
    ): ApiResult<T> = withContext(Dispatchers.IO) {
        val conn = (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 60_000
            setRequestProperty("Accept", if (method == "GET") "image/jpeg" else "application/json")
            setRequestProperty("Authorization", "Bearer $auth")
            if (updatedAt != null) setRequestProperty("X-Updated-At", updatedAt.toString())
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "image/jpeg")
            }
        }
        try {
            if (body != null) conn.outputStream.use { it.write(body) }
            if (conn.responseCode !in 200..299) {
                val text = conn.errorStream?.bufferedReader(StandardCharsets.UTF_8)?.readText().orEmpty()
                val json = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
                return@withContext ApiResult.Err(
                    json.optString("code").ifBlank { "HTTP_${conn.responseCode}" },
                    json.optString("message").ifBlank { "서버 오류 ${conn.responseCode}" },
                    conn.responseCode
                )
            }
            if (method == "GET") {
                ApiResult.Ok(parse("", conn))
            } else {
                val text = conn.inputStream.bufferedReader(StandardCharsets.UTF_8).readText()
                val json = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
                if (json.optBoolean("ok", true)) ApiResult.Ok(parse(text, conn))
                else ApiResult.Err(json.optString("code").ifBlank { "HTTP_${conn.responseCode}" }, json.optString("message"), conn.responseCode)
            }
        } catch (e: IOException) {
            ApiResult.Err("NETWORK", e.message ?: "서버에 연결할 수 없습니다", 0)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val DEFAULT_BASE = "https://material.jayoo.kr/api/v1"
    }
}

sealed class ApiResult<out T> {
    data class Ok<T>(val data: T) : ApiResult<T>()
    data class Err(val code: String, val message: String, val http: Int) : ApiResult<Nothing>()
}

data class PhotoFile(val bytes: ByteArray, val updatedAt: Long)

data class LoginData(
    val accessToken: String,
    val refreshToken: String,
    val workspaceCode: String,
    val userName: String,
    val role: String,
    val canEditMasters: Boolean = false,
    val canRecord: Boolean = true,
    val ops: kr.baraplt.material.data.OpsPermit = kr.baraplt.material.data.OpsPermit(),
    val managerPasswordSet: Boolean = true
) {
    companion object {
        fun from(obj: JSONObject): LoginData {
            val ws = obj.optJSONObject("workspace") ?: JSONObject()
            val user = obj.optJSONObject("user") ?: JSONObject()
            val role = user.optString("role").ifBlank { "STAFF" }
            val canRecord = role == "MANAGER" || !user.has("canRecord") || user.optBoolean("canRecord")
            return LoginData(
                accessToken = obj.optString("accessToken"),
                refreshToken = obj.optString("refreshToken"),
                workspaceCode = ws.optString("code"),
                userName = user.optString("name"),
                role = role,
                canEditMasters = role == "MANAGER" || user.optBoolean("canEditMasters"),
                canRecord = canRecord,
                ops = kr.baraplt.material.data.OpsPermit.fromUser(user, role, canRecord),
                managerPasswordSet = obj.optBoolean("managerPasswordSet", true)
            )
        }
    }
}

data class WorkspaceUser(
    val id: Long,
    val name: String,
    val role: String,
    val canEditMasters: Boolean,
    val canRecord: Boolean = true,
    val ops: kr.baraplt.material.data.OpsPermit = kr.baraplt.material.data.OpsPermit(),
    val isActive: Boolean
)

fun JSONArray.toObjList(): List<JSONObject> = buildList {
    for (i in 0 until length()) add(getJSONObject(i))
}
