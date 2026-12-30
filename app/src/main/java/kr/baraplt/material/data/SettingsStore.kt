package kr.baraplt.material.data

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kr.baraplt.material.domain.ScreenLabels
import kr.baraplt.material.domain.UserRole
import kr.baraplt.material.domain.WorkspaceId
import kr.baraplt.material.domain.WorkspaceSecret
import kr.baraplt.material.domain.YearMonthKey
import org.json.JSONArray
import org.json.JSONObject

private val Context.dataStore by preferencesDataStore("settings")

class SettingsStore(private val context: Context) {
    private val roleKey = stringPreferencesKey("role")
    private val pinKey = stringPreferencesKey("manager_pin")
    private val monthKey = stringPreferencesKey("working_month")
    private val seededKey = booleanPreferencesKey("seeded")
    private val staffNameKey = stringPreferencesKey("staff_name")
    private val workspaceIdKey = stringPreferencesKey("workspace_id")
    private val workspaceSecretsKey = stringPreferencesKey("workspace_secrets")
    private val accessTokenKey = stringPreferencesKey("access_token")
    private val refreshTokenKey = stringPreferencesKey("refresh_token")
    /** 공장 구분이 없던 때의 대기열·변경 표시. 지금 공장 것으로 읽고, 다음에 쓸 때 공장별 칸으로 옮긴다. */
    private val legacyQueueKey = stringPreferencesKey("sync_queue")
    private val lastSyncKey = longPreferencesKey("last_sync_at")
    private val legacyDirtyKey = longPreferencesKey("masters_dirty_at")
    private val serverLinkedKey = booleanPreferencesKey("server_linked")
    private val gradeGoodKey = intPreferencesKey("grade_good_percent")
    private val gradeNormalKey = intPreferencesKey("grade_normal_percent")
    private val screenLabelsKey = stringPreferencesKey("screen_labels")
    private val canEditMastersKey = booleanPreferencesKey("can_edit_masters")
    private val canRecordKey = booleanPreferencesKey("can_record")
    private val opsPermitKey = stringPreferencesKey("ops_permit")
    private val managerPasswordSetKey = booleanPreferencesKey("manager_password_set")
    private val mastersUntilKey = longPreferencesKey("masters_until")

    val screenLabels: Flow<ScreenLabels> = context.dataStore.data.map {
        ScreenLabels.decode(it[screenLabelsKey], it[workspaceIdKey].orEmpty())
    }

    suspend fun setScreenLabels(workspaceId: String, labels: ScreenLabels) {
        context.dataStore.edit { it[screenLabelsKey] = labels.cleaned().encode(workspaceId) }
    }

    val role: Flow<UserRole> = context.dataStore.data.map {
        runCatching { UserRole.valueOf(it[roleKey] ?: UserRole.STAFF.name) }
            .getOrDefault(UserRole.STAFF)
    }

    /** 서버가 정한 권한. 관리책임자가 아니어도 기초정보 수정 권한을 받을 수 있다. */
    val access: Flow<ServerAccess> = context.dataStore.data.map {
        val role = runCatching { UserRole.valueOf(it[roleKey] ?: UserRole.STAFF.name) }.getOrDefault(UserRole.STAFF)
        val fallback = role == UserRole.MANAGER || (it[canRecordKey] ?: true)
        val ops = if (role == UserRole.MANAGER) OpsPermit() else OpsPermit.decode(it[opsPermitKey], fallback)
        ServerAccess(
            role = role,
            canEditMasters = role == UserRole.MANAGER || (it[canEditMastersKey] ?: false),
            canRecord = role == UserRole.MANAGER || ops.any,
            ops = ops,
            managerPasswordSet = it[managerPasswordSetKey] ?: true,
            mastersUntil = it[mastersUntilKey] ?: 0L
        )
    }

    suspend fun setMastersUntil(until: Long) {
        context.dataStore.edit { it[mastersUntilKey] = until }
    }

    suspend fun setAccess(
        role: UserRole,
        canEditMasters: Boolean,
        canRecord: Boolean,
        managerPasswordSet: Boolean? = null,
        ops: OpsPermit? = null,
    ) {
        val permit = if (role == UserRole.MANAGER) OpsPermit() else (ops ?: OpsPermit.all(canRecord))
        context.dataStore.edit {
            it[roleKey] = role.name
            it[canEditMastersKey] = canEditMasters
            it[canRecordKey] = role == UserRole.MANAGER || permit.any
            it[opsPermitKey] = permit.encode()
            if (managerPasswordSet != null) it[managerPasswordSetKey] = managerPasswordSet
        }
    }

    val managerPin: Flow<String> = context.dataStore.data.map { it[pinKey] ?: "0000" }

    val workingMonth: Flow<YearMonthKey> = context.dataStore.data.map {
        val raw = it[monthKey]
        if (raw.isNullOrBlank()) YearMonthKey.current() else YearMonthKey.parse(raw)
    }

    val seeded: Flow<Boolean> = context.dataStore.data.map { it[seededKey] ?: false }

    val staffName: Flow<String> = context.dataStore.data.map { it[staffNameKey] ?: "담당자" }

    val workspaceId: Flow<String> = context.dataStore.data.map { it[workspaceIdKey].orEmpty() }

    val workspaceSecrets: Flow<Map<String, String>> = context.dataStore.data.map {
        parseSecrets(it[workspaceSecretsKey])
    }

    val accessToken: Flow<String> = context.dataStore.data.map { it[accessTokenKey].orEmpty() }
    val refreshToken: Flow<String> = context.dataStore.data.map { it[refreshTokenKey].orEmpty() }
    val pendingQueue: Flow<String> = context.dataStore.data.map { queueOf(it) }
    val lastSyncAt: Flow<Long> = context.dataStore.data.map { it[lastSyncKey] ?: 0L }
    val serverLinked: Flow<Boolean> = context.dataStore.data.map { it[serverLinkedKey] ?: false }

    val gradeBounds: Flow<Pair<Int, Int>> = context.dataStore.data.map {
        val good = it[gradeGoodKey] ?: 55
        val normal = it[gradeNormalKey] ?: 70
        good.coerceIn(1, 98) to normal.coerceIn(good + 1, 99)
    }

    suspend fun setGradeBounds(goodPercent: Int, normalPercent: Int) {
        val good = goodPercent.coerceIn(1, 98)
        val normal = normalPercent.coerceIn(good + 1, 99)
        context.dataStore.edit {
            it[gradeGoodKey] = good
            it[gradeNormalKey] = normal
        }
    }

    suspend fun setRole(role: UserRole) {
        context.dataStore.edit { it[roleKey] = role.name }
    }

    suspend fun setPin(pin: String) {
        context.dataStore.edit { it[pinKey] = pin }
    }

    suspend fun setWorkingMonth(month: YearMonthKey) {
        context.dataStore.edit { it[monthKey] = month.value }
    }

    suspend fun setSeeded(value: Boolean) {
        context.dataStore.edit { it[seededKey] = value }
    }

    suspend fun setStaffName(name: String) {
        context.dataStore.edit { it[staffNameKey] = name }
    }

    suspend fun setWorkspaceId(id: String) {
        context.dataStore.edit {
            // 다른 공장으로 옮기기 전에, 구분 없이 쌓여 있던 대기열을 원래 공장 칸에 넣어 둔다.
            if (!it[workspaceIdKey].isNullOrBlank()) {
                writeQueue(it, queueOf(it))
                writeDirty(it, dirtyOf(it))
            }
            it[workspaceIdKey] = id
        }
    }

    suspend fun setWorkspaceSecret(id: String, password: String) {
        val key = WorkspaceId.normalize(id)
        val hash = WorkspaceSecret.hash(key, password)
        context.dataStore.edit { prefs ->
            val map = parseSecrets(prefs[workspaceSecretsKey]).toMutableMap()
            map[key] = hash
            val obj = JSONObject()
            map.forEach { (k, v) -> obj.put(k, v) }
            prefs[workspaceSecretsKey] = obj.toString()
        }
    }

    suspend fun setTokens(access: String, refresh: String) {
        context.dataStore.edit {
            it[accessTokenKey] = access
            it[refreshTokenKey] = refresh
            it[serverLinkedKey] = access.isNotBlank()
        }
    }

    suspend fun clearTokens() {
        context.dataStore.edit {
            it.remove(accessTokenKey)
            it.remove(refreshTokenKey)
            it[serverLinkedKey] = false
        }
    }

    suspend fun setLastSync(at: Long) {
        context.dataStore.edit { it[lastSyncKey] = at }
    }

    suspend fun mastersDirtyAt(): Long = dirtyOf(context.dataStore.data.first())

    suspend fun markMastersDirty() {
        context.dataStore.edit {
            if (dirtyOf(it) == 0L) TRACKED.forEach { part -> it[trackedKey(it, part)] = true }
            writeDirty(it, maxOf(System.currentTimeMillis(), dirtyOf(it) + 1))
        }
    }

    /**
     * 고친 것만 보내기 전의 앱이 남긴, 아직 못 보낸 [part]가 있으면 true.
     * 무엇을 고쳤는지 알 수 없으므로 한 번은 통째로 보내야 한다. 공장마다 한 번만 true가 된다.
     */
    suspend fun takeUntracked(part: String): Boolean {
        var untracked = false
        context.dataStore.edit {
            untracked = it[trackedKey(it, part)] != true && dirtyOf(it) > 0L
            it[trackedKey(it, part)] = true
        }
        return untracked
    }

    suspend fun clearMastersDirty(stamp: Long) {
        context.dataStore.edit { if (dirtyOf(it) == stamp) writeDirty(it, 0L) }
    }

    suspend fun pendingItems(): JSONArray = parseQueue(queueOf(context.dataStore.data.first()))

    /** 읽고 고쳐 쓰기를 한 번에 한다. 저장과 전송이 동시에 대기열을 건드려도 서로 덮지 않는다. */
    suspend fun editPending(change: (JSONArray) -> JSONArray): JSONArray {
        var result = JSONArray()
        context.dataStore.edit {
            result = change(parseQueue(queueOf(it)))
            writeQueue(it, result.toString())
        }
        return result
    }

    suspend fun enqueue(item: JSONObject) {
        editPending { it.put(item) }
    }

    private fun workspaceSuffix(prefs: Preferences) = WorkspaceId.normalize(prefs[workspaceIdKey].orEmpty())
    private fun queueKey(prefs: Preferences) = stringPreferencesKey("sync_queue/" + workspaceSuffix(prefs))
    private fun dirtyKey(prefs: Preferences) = longPreferencesKey("masters_dirty_at/" + workspaceSuffix(prefs))
    private fun trackedKey(prefs: Preferences, part: String) = booleanPreferencesKey(part + "_tracked/" + workspaceSuffix(prefs))
    private fun queueOf(prefs: Preferences) = prefs[queueKey(prefs)] ?: prefs[legacyQueueKey] ?: "[]"
    private fun dirtyOf(prefs: Preferences) = prefs[dirtyKey(prefs)] ?: prefs[legacyDirtyKey] ?: 0L

    private fun writeQueue(prefs: MutablePreferences, raw: String) {
        prefs[queueKey(prefs)] = raw
        prefs.remove(legacyQueueKey)
    }

    private fun writeDirty(prefs: MutablePreferences, at: Long) {
        prefs[dirtyKey(prefs)] = at
        prefs.remove(legacyDirtyKey)
    }

    private fun parseQueue(raw: String): JSONArray = runCatching { JSONArray(raw) }.getOrElse { JSONArray() }

    suspend fun verifyWorkspaceSecret(id: String, password: String): Boolean {
        val key = WorkspaceId.normalize(id)
        val stored = parseSecrets(
            context.dataStore.data.map { it[workspaceSecretsKey] }.first()
        )[key]
        return stored != null && WorkspaceSecret.matches(key, password, stored)
    }

    companion object {
        const val OPENINGS = "openings"
        const val MASTERS = "masters"
        private val TRACKED = listOf(OPENINGS, MASTERS)

        private fun parseSecrets(raw: String?): Map<String, String> {
            if (raw.isNullOrBlank()) return emptyMap()
            return runCatching {
                val obj = JSONObject(raw)
                obj.keys().asSequence().associateWith { obj.optString(it) }
            }.getOrDefault(emptyMap())
        }
    }
}

data class OpsPermit(
    val inbound: Boolean = true,
    val materialOut: Boolean = true,
    val production: Boolean = true,
    val sequence: Boolean = true,
    val finished: Boolean = true,
) {
    val any: Boolean get() = inbound || materialOut || production || sequence || finished

    fun encode(): String = JSONObject()
        .put("inbound", inbound)
        .put("materialOut", materialOut)
        .put("production", production)
        .put("sequence", sequence)
        .put("finished", finished)
        .toString()

    companion object {
        fun all(on: Boolean) = OpsPermit(on, on, on, on, on)

        fun decode(raw: String?, fallback: Boolean): OpsPermit {
            if (raw.isNullOrBlank()) return all(fallback)
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return all(fallback)
            fun flag(key: String) = if (obj.has(key)) obj.optBoolean(key) else fallback
            return OpsPermit(flag("inbound"), flag("materialOut"), flag("production"), flag("sequence"), flag("finished"))
        }

        fun fromUser(user: JSONObject, role: String, canRecord: Boolean): OpsPermit {
            if (role == "MANAGER") return OpsPermit()
            fun flag(key: String) = if (user.has(key)) user.optBoolean(key) else canRecord
            return OpsPermit(
                flag("canRecordInbound"),
                flag("canRecordMaterialOut"),
                flag("canRecordProduction"),
                flag("canRecordSequence"),
                flag("canRecordFinished"),
            )
        }
    }
}

data class ServerAccess(
    val role: UserRole = UserRole.STAFF,
    val canEditMasters: Boolean = false,
    val canRecord: Boolean = true,
    val ops: OpsPermit = OpsPermit(),
    val managerPasswordSet: Boolean = true,
    val mastersUntil: Long = 0L
) {
    fun mastersOpen(now: Long = System.currentTimeMillis()): Boolean = canEditMasters || mastersUntil > now
}
