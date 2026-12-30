package kr.baraplt.material.data.sync

import kr.baraplt.material.data.BackupIo
import kr.baraplt.material.data.ItemPhotoStore
import kr.baraplt.material.data.LocalWrites
import kr.baraplt.material.data.OpsPermit
import kr.baraplt.material.data.SettingsStore
import kr.baraplt.material.data.entity.SequencePlaceLimitEntity
import kr.baraplt.material.data.repo.AppRepository
import kr.baraplt.material.data.repo.BackupBundle
import kr.baraplt.material.domain.PhotoStamp
import kr.baraplt.material.domain.PhotoSyncAction
import kr.baraplt.material.domain.PhotoSyncPlan
import kr.baraplt.material.domain.MonthCarry
import kr.baraplt.material.domain.ScreenLabels
import kr.baraplt.material.domain.CodeNo
import kr.baraplt.material.domain.UserRole
import kr.baraplt.material.domain.WorkspaceId
import kr.baraplt.material.domain.WorkspacePasswordChange
import kr.baraplt.material.domain.YearMonthKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class SyncCoordinator(
    private val settings: SettingsStore,
    private val api: MaterialApi,
    private val repo: AppRepository?,
    private val photos: ItemPhotoStore? = null,
    private val boundId: String? = null
) {
    private fun db(): AppRepository = repo ?: error("공장이 아직 연결되지 않았습니다")
    suspend fun loginOrCreate(
        workspaceId: String,
        password: String,
        staffName: String,
        managerPassword: String = "",
        allowCreate: Boolean = false
    ): String? {
        return when (val result = api.login(workspaceId, password, staffName, managerPassword)) {
            is ApiResult.Ok -> {
                applyLogin(result.data)
                null
            }
            is ApiResult.Err -> when (result.code) {
                // 공장 ID를 잘못 적은 사람이 빈 공장을 새로 만들지 않도록, 암호 확인까지 넣었을 때만 만든다.
                "WORKSPACE_AUTH" -> if (allowCreate) {
                    createThenLogin(workspaceId, password, staffName, managerPassword, result.message)
                } else {
                    "공장 ID나 공장 암호가 맞지 않습니다. 새 공장을 만들려면 공장 암호 확인도 넣으세요"
                }
                "MANAGER_AUTH" -> if (managerPassword.isBlank()) {
                    "「$staffName」은 관리책임자 이름입니다. 관리자 암호를 넣으세요"
                } else {
                    "관리자 암호가 올바르지 않습니다"
                }
                "NETWORK" -> "서버에 연결할 수 없습니다"
                else -> result.message
            }
        }
    }

    private suspend fun createThenLogin(
        workspaceId: String,
        password: String,
        staffName: String,
        managerPassword: String,
        loginMessage: String
    ): String? {
        return when (val created = api.createWorkspace(workspaceId, password, staffName, managerPassword)) {
            is ApiResult.Ok -> {
                applyLogin(created.data)
                null
            }
            is ApiResult.Err -> if (created.code == "DUPLICATE_WORKSPACE") loginMessage else created.message
        }
    }

    private suspend fun applyLogin(data: LoginData) {
        settings.setTokens(data.accessToken, data.refreshToken)
        settings.setStaffName(data.userName.ifBlank { settings.staffName.first() })
        val role = runCatching { UserRole.valueOf(data.role) }.getOrDefault(UserRole.STAFF)
        settings.setAccess(role, data.canEditMasters, data.canRecord, data.managerPasswordSet, data.ops)
    }

    suspend fun setManagerPassword(current: String, next: String, confirm: String): String? {
        val pw = next.trim()
        if (pw.length !in 4..32) return "관리자 암호는 4~32자로 넣으세요"
        if (pw != confirm.trim()) return "새 관리자 암호 확인이 맞지 않습니다"
        val id = WorkspaceId.normalize(settings.workspaceId.first())
        if (id.isNotBlank() && settings.verifyWorkspaceSecret(id, pw)) return "관리자 암호는 공장 암호와 달라야 합니다"
        if (!linked()) return NOT_LINKED
        return when (val result = withToken { api.setManagerPassword(it, current.trim(), pw) }) {
            is ApiResult.Ok -> {
                applyLogin(result.data)
                null
            }
            is ApiResult.Err -> when (result.code) {
                "FORBIDDEN" -> "관리책임자만 바꿀 수 있습니다"
                "UNAUTHORIZED" -> "다시 로그인하세요"
                "NETWORK" -> "서버에 연결할 수 없습니다"
                else -> result.message
            }
        }
    }

    suspend fun users(): Pair<List<WorkspaceUser>, String?> {
        if (!linked()) return emptyList<WorkspaceUser>() to "서버에 연결되어 있지 않습니다"
        return when (val result = withToken { api.users(it) }) {
            is ApiResult.Ok -> result.data to null
            is ApiResult.Err -> emptyList<WorkspaceUser>() to
                if (result.code == "NETWORK") "서버에 연결할 수 없습니다" else result.message
        }
    }

    suspend fun setUserPermission(
        userId: Long,
        canEditMasters: Boolean? = null,
        canRecord: Boolean? = null,
        inbound: Boolean? = null,
        materialOut: Boolean? = null,
        production: Boolean? = null,
        sequence: Boolean? = null,
        finished: Boolean? = null,
    ): String? {
        if (!linked()) return "서버에 연결되어 있지 않습니다"
        return when (
            val result = withToken {
                api.setUserPermission(
                    it, userId, canEditMasters, canRecord, inbound, materialOut, production, sequence, finished
                )
            }
        ) {
            is ApiResult.Ok -> null
            is ApiResult.Err -> if (result.code == "NETWORK") "서버에 연결할 수 없습니다" else result.message
        }
    }

    suspend fun changeWorkspacePassword(current: String, next: String, confirm: String): String? {
        val err = WorkspacePasswordChange.validate(current, next, confirm)
        if (err != null) return err
        val id = WorkspaceId.normalize(settings.workspaceId.first())
        if (id.isBlank()) return "공장에 입장하세요"
        val known = settings.workspaceSecrets.first().containsKey(id)
        if (known && !settings.verifyWorkspaceSecret(id, current)) {
            return "현재 공장 암호가 올바르지 않습니다"
        }
        if (!linked()) return NOT_LINKED
        return when (val result = withToken { api.changeWorkspacePassword(it, current.trim(), next.trim()) }) {
            is ApiResult.Err -> when (result.code) {
                "FORBIDDEN" -> "관리책임자 이름으로 공장 암호를 넣고 「공장 전환」을 누르세요"
                "UNAUTHORIZED" -> "다시 로그인하세요"
                "WORKSPACE_AUTH" -> "현재 공장 암호가 올바르지 않습니다"
                else -> result.message
            }
            is ApiResult.Ok -> {
                settings.setWorkspaceSecret(id, next.trim())
                if (result.data.optString("accessToken").isNotBlank()) {
                    applyLogin(LoginData.from(result.data))
                    null
                } else {
                    loginOrCreate(id, next.trim(), settings.staffName.first())
                }
            }
        }
    }

    /** 입장 직후. 보낼 것을 먼저 보내고 받는다. 권한이 없어 못 올리는 기초정보 수정은 서버 값으로 바꾼다. */
    suspend fun afterLogin(month: YearMonthKey): String {
        val done = locked { fullSync(month, discardLockedMasters = true) }
        return if (done.synced) done.text.replaceFirst(SYNCED, "서버와 연결했습니다") else done.text
    }

    suspend fun syncNow(month: YearMonthKey): SyncOutcome = locked { fullSync(month) }

    /**
     * 저장 직후에는 방금 넣은 입고·생산만 보낸다. 서버 자료를 통째로 다시 받으면
     * 입력이 쌓일수록 저장이 느려지므로, 다른 폰 입력은 앱을 열 때나 「서버와 맞추기」에서 받는다.
     * 마감·재고조사가 대기 중이면 전체 맞추기로 넘긴다.
     */
    suspend fun pushNow(month: YearMonthKey): SyncOutcome = locked {
        val waiting = settings.pendingItems()
        val quick = (0 until waiting.length()).all { waiting.optJSONObject(it)?.optString("kind") in QUICK_KINDS }
        if (!quick) return@locked fullSync(month)
        enrichPending()
        val out = Outbox(settings.pendingItems())
        sendDeletes(out)
        val withMasters = settings.mastersDirtyAt() > 0L && settings.access.first().mastersOpen()
        sendPush(out, withMasters)
        // 서버가 지우지 않은 항목은 이 폰에서만 사라진 상태다. 다시 받아 되살린다.
        if (out.restore) return@locked fullSync(month, notice = out.notice)
        val text = if (out.notice.isBlank()) "서버에 보냈습니다" else "서버에 보냈습니다. ${out.notice}"
        SyncOutcome(if (withMasters) withPhotos(text) else text, attention = out.notice.isNotBlank(), synced = true)
    }

    /** 동기화는 한 번에 하나만 돈다. 그 사이 다른 공장으로 옮겼으면 이 공장 자료를 보내지 않는다. */
    private suspend fun locked(block: suspend () -> SyncOutcome): SyncOutcome = syncLock.withLock {
        try {
            if (!linked()) stop(NOT_LINKED)
            checkWorkspace()
            if (settings.takeUntracked(SettingsStore.OPENINGS)) settings.enqueue(OpeningEdits.all())
            if (settings.takeUntracked(SettingsStore.MASTERS)) settings.enqueue(MasterEdits.all())
            block()
        } catch (e: Stop) {
            e.outcome
        }
    }

    private suspend fun checkWorkspace() {
        if (boundId != null && WorkspaceId.normalize(settings.workspaceId.first()) != WorkspaceId.normalize(boundId)) {
            stop("공장이 바뀌어 맞추기를 멈췄습니다")
        }
    }

    private class Stop(val outcome: SyncOutcome) : Exception()

    private fun stop(text: String, attention: Boolean = false): Nothing = throw Stop(SyncOutcome(text, attention))

    private fun stop(err: ApiResult.Err): Nothing =
        if (err.code == "NETWORK") stop("서버에 연결할 수 없습니다") else stop(err.message, attention = err.http in 400..499)

    private suspend fun linked(): Boolean = settings.accessToken.first().isNotBlank()

    /** 토큰이 만료됐을 때만 한 번 갱신하고 다시 보낸다. 통신이 끊긴 것만으로 로그인을 풀지 않는다. */
    private suspend fun <T> withToken(call: suspend (String) -> ApiResult<T>): ApiResult<T> {
        val first = call(settings.accessToken.first())
        if (first !is ApiResult.Err || first.code != "UNAUTHORIZED") return first
        val refresh = settings.refreshToken.first()
        if (refresh.isBlank()) return first
        return when (val again = api.refresh(refresh)) {
            is ApiResult.Ok -> {
                applyLogin(again.data)
                call(again.data.accessToken)
            }
            is ApiResult.Err -> again
        }
    }

    /** 동기화 중 호출. 로그인이 끝났으면 여기서 멈춘다. */
    private suspend fun <T> send(call: suspend (String) -> ApiResult<T>): ApiResult<T> {
        val result = withToken(call)
        if (result is ApiResult.Err && result.code == "UNAUTHORIZED") {
            settings.clearTokens()
            stop("다시 로그인하세요. 저장한 내용은 이 폰에 남아 있습니다", attention = true)
        }
        return result
    }

    private class Outbox(
        var pending: JSONArray,
        var notice: String = "",
        var sent: Boolean = false,
        var restore: Boolean = false,
        var links: List<JSONObject> = emptyList()
    ) {
        fun items(): List<JSONObject> = (0 until pending.length()).mapNotNull { pending.optJSONObject(it) }

        fun warn(text: String) {
            if (notice.isBlank()) notice = text
        }
    }

    /** 처리한 것만 저장된 대기열에서 뺀다. 보내는 사이 새로 저장한 항목은 그대로 남는다. */
    private suspend fun commit(out: Outbox, next: JSONArray) {
        val before = out.pending
        settings.editPending { PendingQueue.settle(before, next, it) }
        out.pending = next
    }

    private suspend fun sendDeletes(out: Outbox) {
        for (item in out.items()) {
            val kind = item.optString("kind")
            if (kind !in DELETE_KINDS) continue
            val result = send { token ->
                when (kind) {
                    "delete_material" -> api.deleteMaterial(token, item)
                    "delete_product" -> api.deleteProduct(token, item)
                    "delete_finished" -> api.deleteFinished(token, item)
                    else -> api.deleteMovement(token, item)
                }
            }
            if (result is ApiResult.Err) {
                if (result.code !in FINAL_REFUSALS) stop(result)
                out.warn(
                    if (result.code == "MONTH_CLOSED") "마감된 달 이력은 서버에서 지우지 않았습니다" else result.message
                )
                out.restore = true
            }
            out.sent = true
            // 처리한 삭제를 남겨 두면, 같은 번호로 다시 만든 항목까지 다음 전송에서 지운다.
            commit(out, PendingQueue.without(out.pending, item))
        }
    }

    private suspend fun sendPush(
        out: Outbox,
        includeMasters: Boolean,
        discardLockedMasters: Boolean = false
    ) {
        val dirtyStamp = settings.mastersDirtyAt()
        val body = buildPush(out.pending, includeMasters)
        if (body.length() == 0) return
        val data = when (val pushed = send { api.push(it, body) }) {
            is ApiResult.Err -> stop(pushed)
            is ApiResult.Ok -> pushed.data
        }
        out.sent = true
        // 서버 쪽 수정 시간이 먼저 끝났으면 기초정보만 빠지고 성공한다. 그때는 다시 보낼 것으로 남긴다.
        // 고친 칸만 받는 것을 모르는 서버면 masterEdits가 없다. 그때도 지우지 않고 남긴다.
        val mastersApplied = includeMasters && data.optBoolean("mastersApplied", true) && data.optBoolean("masterEdits")
        if (mastersApplied) settings.clearMastersDirty(dirtyStamp)
        val rejected = (data.optJSONArray("rejected") ?: JSONArray()).toObjList()
        // 이 폰에만 있는 자재일 수 있으므로, 기초정보를 다 올린 뒤에도 없다고 할 때만 뺀다.
        val mastersSent = mastersApplied || dirtyStamp == 0L || discardLockedMasters
        val refused = rejected.filter {
            it.optString("code") in setOf("VALIDATION", "FORBIDDEN") ||
                (it.optString("code") == "NOT_FOUND" && mastersSent)
        }
        val before = out.items()
        var next = PendingAfterImport.dropAccepted(out.pending, data.optJSONArray("accepted"))
        next = PendingAfterImport.dropAccepted(next, JSONArray(refused))
        if (mastersApplied) next = PendingAfterImport.dropKinds(next, setOf(PLACE_EDIT, OpeningEdits.ALL, MasterEdits.KIND, MasterEdits.ALL))
        commit(out, next)
        takeNumbers(out, MasterEdits.numbers(data.optJSONArray("numbers")))
        if (mastersApplied) out.links = MadeLinkSync.edits(out.pending)
        data.optJSONArray("notices")?.optString(0)?.takeIf { it.isNotBlank() }?.let {
            out.warn(it)
            out.restore = true
        }
        refused.firstOrNull()?.let {
            out.warn(PendingAfterImport.describe(it, before) + " 이 항목은 서버에 저장되지 않았습니다")
            out.restore = true
        }
        rejected.firstOrNull { it !in refused }?.let {
            val hint = if (it.optString("code") == "MONTH_CLOSED") " 관리책임자가 마감을 해제하면 다시 보냅니다" else ""
            stop("전송이 거절되었습니다. " + PendingAfterImport.describe(it, before) + hint, attention = true)
        }
    }

    /**
     * 다른 폰이 먼저 쓴 번호라 서버가 다른 번호로 저장한 항목을 이 폰에서도 그 번호로 바꾼다.
     * 그대로 두면 남은 재고조사, 실적, 사진이 그 번호를 쓰는 다른 항목으로 간다.
     */
    private suspend fun takeNumbers(out: Outbox, moved: Map<String, Map<Int, Int>>) {
        if (moved.isEmpty()) return
        LocalWrites.run {
            val local = db().exportBundle()
            moved.forEach { (target, numbers) ->
                val mine = when (target) {
                    MasterEdits.MATERIAL -> local.materials.map { it.codeNo }
                    MasterEdits.PRODUCT -> local.products.map { it.codeNo }
                    else -> local.finished.map { it.codeNo }
                }
                val all = MasterEdits.makeRoom(numbers, mine.toSet())
                db().renumber(target, all)
                settings.editPending { PendingQueue.renumberAll(it, target, all) }
                out.pending = PendingQueue.renumberAll(out.pending, target, all)
                if (target != MasterEdits.FINISHED) photos?.renumber(target, all)
            }
        }
    }

    /** 「마감 해제」는 실적보다 먼저, 재고조사와 마감은 실적을 다 보낸 뒤에 보낸다. */
    private suspend fun sendExtras(out: Outbox, items: List<JSONObject>) {
        for (item in items) {
            val result = send { token ->
                when (item.optString("kind")) {
                    "stocktake" -> api.stocktake(token, item)
                    "close" -> api.closeMonth(token, item.optString("yearMonth"))
                    else -> api.reopenMonth(token, item.optString("yearMonth"))
                }
            }
            if (result is ApiResult.Err && result.code != "CONFLICT") {
                if (result.code !in FINAL_REFUSALS) stop(result)
                out.warn(
                    if (item.optString("kind") == "stocktake") "재고조사는 서버에 반영되지 않았습니다. ${result.message}"
                    else result.message
                )
            }
            out.sent = true
            commit(out, PendingQueue.without(out.pending, item))
        }
    }

    private suspend fun fullSync(
        month: YearMonthKey,
        discardLockedMasters: Boolean = false,
        notice: String = ""
    ): SyncOutcome {
        var carried = notice
        repeat(MAX_ROUNDS) {
            enrichPending()
            val out = Outbox(settings.pendingItems(), carried)
            val done = syncRound(out, month, discardLockedMasters)
            if (done != null) return done
            carried = out.notice
        }
        return SyncOutcome("서버에 보냈습니다. 저장이 이어지고 있어 다른 폰 입력은 다음에 받습니다")
    }

    /** 받는 사이 이 폰에 새로 저장한 것이 있으면 null. 그대로 바꾸면 방금 넣은 값이 사라지므로 다시 보낸다. */
    private suspend fun syncRound(out: Outbox, month: YearMonthKey, discardLockedMasters: Boolean): SyncOutcome? {
        sendDeletes(out)
        sendExtras(out, PendingQueue.leadingReopens(out.pending))
        var snap = snapshot(month)
        if (isEmpty(snap) && settings.access.first().role == UserRole.MANAGER && uploadAll(out)) snap = snapshot(month)
        out.sent = false

        val mastersOpen = settings.access.first().mastersOpen()
        val dirty = settings.mastersDirtyAt() > 0L
        sendPush(
            out,
            includeMasters = dirty && mastersOpen,
            discardLockedMasters = discardLockedMasters
        )
        sendExtras(out, out.items().filter { it.optString("kind") in EXTRA_KINDS })
        if (out.sent) snap = snapshot(month)
        val linksKnown = MadeLinkSync.known(snap)
        if (linksKnown) commit(out, out.links.fold(out.pending) { left, item -> PendingQueue.without(left, item) })

        if (SyncPolicy.keepLocalMasters(materialCount(snap), db().exportBundle().materials.size)) {
            stop(
                "서버에 아직 자재가 없어 이 폰 자료를 그대로 두었습니다. " +
                    "관리책임자 폰에서 「서버와 맞추기」를 먼저 누르세요",
                attention = true
            )
        }
        val lockedStamp = if (dirty && !mastersOpen) settings.mastersDirtyAt() else 0L
        if (lockedStamp > 0L && !discardLockedMasters) {
            stop(
                "이 폰에서 고친 기초정보를 아직 올리지 못했습니다. 자재나 단품 수정 화면에서 관리자 암호를 넣은 뒤 " +
                    "「서버와 맞추기」를 누르세요. 고친 내용을 버리려면 공장에 다시 입장하세요",
                attention = true
            )
        }
        val restored = LocalWrites.run {
            checkWorkspace()
            val changed = PendingQueue.hasNew(out.pending, settings.pendingItems()) ||
                settings.mastersDirtyAt() != lockedStamp
            if (!changed) {
                if (lockedStamp > 0L) {
                    settings.clearMastersDirty(lockedStamp)
                    settings.editPending { PendingAfterImport.dropKinds(it, setOf(PLACE_EDIT, MadeLinkSync.KIND, OpeningEdits.KIND, OpeningEdits.ALL, MasterEdits.KIND, MasterEdits.ALL)) }
                } else if (!linksKnown) {
                    holdLinks()
                }
                restoreSnapshot(PendingAfterImport.stripOrphans(snap))
            }
            !changed
        }
        if (!restored) return null
        if (linksKnown && mastersOpen && MadeLinkSync.edits(settings.pendingItems()).isNotEmpty()) {
            // 서버가 이제 연결을 받는다. 방금 받은 최신 기초정보에 얹어 다시 보낸다.
            settings.markMastersDirty()
            return null
        }
        if (lockedStamp > 0L) out.warn("올릴 권한이 없는 기초정보 수정은 서버 값으로 바꿨습니다")
        settings.setLastSync(System.currentTimeMillis())
        val text = if (out.notice.isBlank()) SYNCED else "$SYNCED. ${out.notice}"
        return SyncOutcome(withPhotos(text), attention = out.notice.isNotBlank(), synced = true)
    }

    /** 연결을 모르는 서버와 맞출 때, 이 폰의 연결을 나중에 보낼 것으로 남긴다. */
    private suspend fun holdLinks() {
        val linked = MadeLinkSync.linkedCodes(db().exportBundle())
        settings.editPending { pending ->
            (linked - MadeLinkSync.codes(pending)).forEach { pending.put(MadeLinkSync.edit(it)) }
            pending
        }
    }

    /** 서버가 비어 있을 때만 이 폰 자료를 통째로 올린다. 실패하면 멈춘다. */
    private suspend fun uploadAll(out: Outbox): Boolean {
        val bundle = LocalWrites.run {
            // 대기열과 표를 같은 때의 것으로 맞춰야, 올린 것과 남길 것이 어긋나지 않는다.
            out.pending = settings.pendingItems()
            db().exportBundle()
        }
        if (bundle.materials.isEmpty()) return false
        val stamp = settings.mastersDirtyAt()
        val result = send { api.importBundle(it, JSONObject(BackupIo.toJson(bundle))) }
        if (result is ApiResult.Err) stop(result)
        settings.clearMastersDirty(stamp)
        commit(out, JSONArray(MadeLinkSync.edits(out.pending)))
        return true
    }

    private fun materialCount(snap: JSONObject): Int = snap.optJSONArray("materials")?.length() ?: 0

    private fun isEmpty(snap: JSONObject): Boolean = materialCount(snap) == 0

    private suspend fun withPhotos(message: String): String {
        val extra = syncPhotos(settings.access.first().mastersOpen())
        return if (extra.isNullOrBlank()) message else "$message $extra"
    }

    private suspend fun syncPhotos(canUpload: Boolean): String? {
        val store = photos ?: return null
        val remote = when (val index = send { api.photoIndex(it) }) {
            is ApiResult.Err -> return if (index.code == "HTTP_404") null else "사진은 다음에 맞춰집니다"
            is ApiResult.Ok -> photoStamps(index.data)
        }
        var failed = false
        for (op in PhotoSyncPlan.ops(store.stamps(), remote)) {
            val stamp = op.stamp
            val stepFailed = when (op.action) {
                PhotoSyncAction.UPLOAD -> {
                    if (!canUpload) false
                    else {
                        val bytes = store.read(stamp.kind, stamp.codeNo)
                        if (bytes == null) false
                        else send { api.uploadPhoto(it, stamp.kind, stamp.codeNo, stamp.updatedAt, bytes) } is ApiResult.Err
                    }
                }
                PhotoSyncAction.DELETE_REMOTE -> {
                    if (!canUpload) false
                    else {
                        val deleted = send { api.deletePhoto(it, stamp.kind, stamp.codeNo, stamp.updatedAt) }
                        deleted is ApiResult.Err && deleted.code != "HTTP_404" && deleted.code != "NOT_FOUND"
                    }
                }
                PhotoSyncAction.DOWNLOAD -> when (val down = send { api.downloadPhoto(it, stamp.kind, stamp.codeNo) }) {
                    is ApiResult.Ok -> {
                        val updated = down.data.updatedAt.coerceAtLeast(stamp.updatedAt)
                        store.saveJpeg(stamp.kind, stamp.codeNo, down.data.bytes, updated)
                        false
                    }
                    is ApiResult.Err -> down.code != "HTTP_404" && down.code != "NOT_FOUND"
                }
            }
            if (stepFailed) failed = true
        }
        return if (failed) "사진은 다음에 맞춰집니다" else null
    }

    private fun photoStamps(data: JSONObject): List<PhotoStamp> {
        val items = data.optJSONArray("items") ?: return emptyList()
        val out = mutableListOf<PhotoStamp>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val kind = item.optString("kind")
            val code = item.optInt("codeNo")
            if ((kind != "material" && kind != "product") || code !in 1..CodeNo.MAX) continue
            out += PhotoStamp(kind, code, item.optLong("updatedAt"))
        }
        return out
    }

    /** 받지 못한 것과 비어 있는 것은 다르다. 못 받았으면 멈추고, 빈 서버로 여겨 덮어쓰지 않는다. */
    private suspend fun snapshot(month: YearMonthKey): JSONObject {
        val snap = when (val result = send { api.snapshot(it, month.value) }) {
            is ApiResult.Err -> stop(result)
            is ApiResult.Ok -> result.data
        }
        if (snap.optJSONArray("materials") == null) stop("서버에서 데이터를 받지 못했습니다. 잠시 뒤 다시 맞추세요")
        applyScreenLabels(snap)
        applyMe(snap)
        return snap
    }

    private suspend fun applyMe(snap: JSONObject) {
        val me = snap.optJSONObject("me") ?: return
        val role = runCatching { UserRole.valueOf(me.optString("role")) }.getOrNull() ?: return
        val canRecord = role == UserRole.MANAGER || !me.has("canRecord") || me.optBoolean("canRecord")
        settings.setAccess(
            role,
            role == UserRole.MANAGER || me.optBoolean("canEditMasters"),
            canRecord,
            ops = OpsPermit.fromUser(me, role.name, canRecord),
        )
        val left = me.optLong("mastersUntil") - snap.optLong("serverTime")
        settings.setMastersUntil(if (left > 0) System.currentTimeMillis() + left else 0L)
    }

    suspend fun unlockMasters(managerPassword: String): String? {
        if (managerPassword.isBlank()) return "관리자 암호를 넣으세요"
        if (!linked()) return NOT_LINKED
        return when (val result = withToken { api.unlockMasters(it, managerPassword.trim()) }) {
            is ApiResult.Ok -> {
                settings.setMastersUntil(System.currentTimeMillis() + result.data)
                null
            }
            is ApiResult.Err -> when (result.code) {
                "NETWORK" -> "서버에 연결할 수 없습니다"
                "UNAUTHORIZED" -> "다시 로그인하세요"
                else -> result.message
            }
        }
    }

    private suspend fun applyScreenLabels(snap: JSONObject) {
        val labels = snap.optJSONObject("workspace")?.optJSONObject("labels") ?: return
        val id = settings.workspaceId.first()
        if (id.isBlank()) return
        settings.setScreenLabels(
            id,
            ScreenLabels(
                labels.optString("title"),
                labels.optString("materials"),
                labels.optString("production"),
                labels.optString("report")
            )
        )
    }

    suspend fun saveScreenLabels(labels: ScreenLabels): String? {
        val id = settings.workspaceId.first()
        if (id.isBlank()) return "공장에 입장하세요"
        if (!linked()) return NOT_LINKED
        val clean = labels.cleaned()
        val body = JSONObject()
            .put("title", clean.title)
            .put("materials", clean.materials)
            .put("production", clean.production)
            .put("report", clean.report)
        return when (val result = withToken { api.setScreenLabels(it, body) }) {
            is ApiResult.Ok -> {
                settings.setScreenLabels(id, clean)
                null
            }
            is ApiResult.Err -> when (result.code) {
                "FORBIDDEN" -> "관리책임자 이름으로 공장에 입장한 폰에서만 저장할 수 있습니다"
                "NETWORK" -> "서버에 연결할 수 없습니다"
                else -> result.message
            }
        }
    }

    private suspend fun restoreSnapshot(data: JSONObject) {
        val before = db().exportBundle()
        val incoming = BackupIo.fromJson(data.toString())
        val places = if (data.has("sequencePlaces")) incoming.sequencePlaces else before.sequencePlaces
        val days = if (data.has("sequenceDays")) {
            remapSequenceDays(before.sequencePlaces, places, before.sequenceDays, incoming.sequenceDays, data.optString("yearMonth"))
        } else {
            before.sequenceDays
        }
        // 서버는 모든 달의 서열장 시작재고를 보낸다. 0으로 고치면 줄이 없어지므로, 없는 것은 지운 것이다.
        val placeOpenings =
            if (data.has("sequencePlaceOpenings")) incoming.sequencePlaceOpenings else before.sequencePlaceOpenings
        db().restoreBundle(
            incoming.copy(
                products = MadeLinkSync.keep(before, incoming, MadeLinkSync.codes(settings.pendingItems())),
                openings = MonthCarry.keepOtherMonths(incoming.openings, before.openings) { it.yearMonth },
                productOpenings = MonthCarry.keepOtherMonths(incoming.productOpenings, before.productOpenings) { it.yearMonth },
                sequencePlaces = places,
                sequenceDays = days,
                sequencePlaceOpenings = placeOpenings,
                sequencePlaceLimits = if (data.has("sequencePlaceLimits")) incoming.sequencePlaceLimits
                else keepPlaceLimits(before, incoming.copy(sequencePlaces = places))
            )
        )
        val after = db().exportBundle()
        enrichPending(
            extraIdToCode = before.materials.associate { it.id to it.codeNo },
            extraCodeToId = after.materials.associate { it.codeNo to it.id },
            extraProdIdToCode = before.products.associate { it.id to it.codeNo },
            extraProdCodeToId = after.products.associate { it.codeNo to it.id }
        )
    }

    /** 리미트를 모르는 서버에서 받을 때, 이 폰에 정한 값을 이름과 번호로 다시 잇는다. */
    private fun keepPlaceLimits(before: BackupBundle, after: BackupBundle): List<SequencePlaceLimitEntity> {
        val placeName = before.sequencePlaces.associate { it.id to it.name }
        val placeId = after.sequencePlaces.associate { it.name to it.id }
        val code = before.products.associate { it.id to it.codeNo }
        val productId = after.products.associate { it.codeNo to it.id }
        return before.sequencePlaceLimits.mapNotNull { row ->
            val place = placeId[placeName[row.placeId]] ?: return@mapNotNull null
            val product = productId[code[row.productId]] ?: return@mapNotNull null
            row.copy(id = 0, placeId = place, productId = product)
        }
    }

    /** 서버 자료를 받으면 이 폰의 id가 바뀐다. 대기 항목을 번호(codeNo) 기준으로 다시 잇는다. */
    private suspend fun enrichPending(
        extraIdToCode: Map<Long, Int> = emptyMap(),
        extraCodeToId: Map<Int, Long> = emptyMap(),
        extraProdIdToCode: Map<Long, Int> = emptyMap(),
        extraProdCodeToId: Map<Int, Long> = emptyMap()
    ) {
        val bundle = db().exportBundle()
        val idToCode = extraIdToCode + bundle.materials.associate { it.id to it.codeNo }
        val codeToId = extraCodeToId + bundle.materials.associate { it.codeNo to it.id }
        val prodIdToCode = extraProdIdToCode + bundle.products.associate { it.id to it.codeNo }
        val prodCodeToId = extraProdCodeToId + bundle.products.associate { it.codeNo to it.id }
        settings.editPending { pending ->
            JSONArray().also { next ->
                pending.toObjList().forEach { item ->
                    next.put(
                        when (item.optString("kind")) {
                            "movement", "delete_movement" -> PendingSyncIds.enrichMovement(item, idToCode, codeToId)
                            "production", "sequence_shipment", "sequence_scrap", "sequence_day", "place_limit" ->
                                PendingSyncIds.enrichProduction(item, prodIdToCode, prodCodeToId)
                            OpeningEdits.KIND ->
                                if (item.optString("target") == "material") PendingSyncIds.enrichMovement(item, idToCode, codeToId)
                                else PendingSyncIds.enrichProduction(item, prodIdToCode, prodCodeToId)
                            else -> item
                        }
                    )
                }
            }
        }
    }

    private suspend fun buildPush(pending: JSONArray, includeMasters: Boolean): JSONObject {
        val body = JSONObject()
        val items = pending.toObjList()
        PUSH_KEYS.forEach { (kind, key) ->
            val mine = items.filter { it.optString("kind") == kind }
            if (mine.isNotEmpty()) body.put(key, JSONArray(mine))
        }
        if (!includeMasters) return body
        val local = db().exportBundle()
        val json = JSONObject(BackupIo.toJson(local))
        val allMasters = items.any { it.optString("kind") == MasterEdits.ALL }
        if (allMasters) {
            MASTER_KEYS.forEach { body.put(it, json.optJSONArray(it) ?: JSONArray()) }
            MadeLinkSync.stamp(body.getJSONArray("products"), MadeLinkSync.codes(pending))
            body.put("masterEdits", JSONObject())
        } else {
            body.put("masterEdits", MasterEdits.body(pending, local))
        }
        val edits = items.filter { it.optString("kind") == PLACE_EDIT }
        if (edits.isNotEmpty()) body.put("sequencePlaceEdits", JSONArray(edits))
        val openings = items.filter { it.optString("kind") == OpeningEdits.KIND }
        if (openings.isNotEmpty()) body.put("openingEdits", JSONArray(openings))
        val allOpenings = items.any { it.optString("kind") == OpeningEdits.ALL }
        if (allOpenings) {
            // 통째로 보낸 시작재고는 자재·단품 줄이 함께 있어야 서버가 주인을 찾는다.
            (OPENING_KEYS + listOf("materials", "products")).forEach { body.put(it, json.optJSONArray(it) ?: JSONArray()) }
            MadeLinkSync.stamp(body.getJSONArray("products"), MadeLinkSync.codes(pending))
        }
        // 새로 넣은 서열장만 보낸다. 가진 것을 다 보내면 다른 폰이 지우거나 이름을 바꾼 서열장이 되살아난다.
        val names = MasterEdits.places(pending)
        val places = (json.optJSONArray("sequencePlaces") ?: JSONArray()).toObjList()
            .filter { allOpenings || allMasters || it.optString("name") in names }
        if (places.isNotEmpty()) {
            body.put("sequencePlaces", JSONArray(places))
            if (allOpenings) body.put("sequencePlaceOpenings", placeOpeningsForSync(local))
            else body.put("sequencePlacesMerge", true)
        }
        return body
    }

    private fun placeOpeningsForSync(bundle: kr.baraplt.material.data.repo.BackupBundle): JSONArray {
        val names = bundle.sequencePlaces.associate { it.id to it.name }
        val codes = bundle.products.associate { it.id to it.codeNo }
        val arr = JSONArray()
        bundle.sequencePlaceOpenings.forEach { row ->
            arr.put(
                JSONObject()
                    .put("placeId", row.placeId)
                    .put("placeName", names[row.placeId].orEmpty())
                    .put("productId", row.productId)
                    .put("codeNo", codes[row.productId] ?: 0)
                    .put("yearMonth", row.yearMonth)
                    .put("qty", row.qty)
            )
        }
        return arr
    }

    private fun remapSequenceDays(
        beforePlaces: List<kr.baraplt.material.data.entity.SequencePlaceEntity>,
        incomingPlaces: List<kr.baraplt.material.data.entity.SequencePlaceEntity>,
        local: List<kr.baraplt.material.data.entity.SequenceDayEntity>,
        server: List<kr.baraplt.material.data.entity.SequenceDayEntity>,
        asked: String
    ): List<kr.baraplt.material.data.entity.SequenceDayEntity> {
        val nameOf = beforePlaces.associate { it.id to it.name }
        val idOf = incomingPlaces.associate { it.name to it.id }
        val mine = local.map { day ->
            val name = nameOf[day.placeId]
            day.copy(id = 0, placeId = name?.let { idOf[it] } ?: day.placeId)
        }
        return MonthCarry.keepOtherMonths(server, mine, asked) { it.workDate.take(7) }
    }


    companion object {
        /** 동기화는 DB를 통째로 다시 쓰므로 한 번에 하나만 돈다. */
        private val syncLock = Mutex()

        /** 공장을 바꾸는 동안에는 동기화가 돌지 않게 한다. 앞 공장의 대기 자료가 새 공장으로 가면 안 된다. */
        suspend fun <T> whileIdle(block: suspend () -> T): T = syncLock.withLock { block() }

        private const val MAX_ROUNDS = 3
        private const val SYNCED = "서버와 맞췄습니다"
        private const val NOT_LINKED = "서버에 연결되어 있지 않습니다. 공장에 다시 입장하세요"
        private const val PLACE_EDIT = "edit_place"

        /** 다시 보내도 같은 답인 거절. 대기열에 두면 뒤의 자료까지 막힌다. */
        private val FINAL_REFUSALS = setOf("MONTH_CLOSED", "FORBIDDEN", "IN_USE", "VALIDATION", "NOT_FOUND")

        private val PUSH_KEYS = listOf(
            "movement" to "movements",
            "production" to "production",
            "finished_production" to "finishedProduction",
            "sequence_shipment" to "sequenceShipments",
            "sequence_scrap" to "sequenceScraps",
            "sequence_day" to "sequenceDays",
            "place_limit" to "placeLimits"
        )

        private val MASTER_KEYS = listOf(
            "materials", "products", "bom", "finished", "composition", "finishedSupport",
            "productPlans", "monthlyPlans"
        )

        private val OPENING_KEYS = listOf("openings", "productOpenings")

        private val EXTRA_KINDS = setOf("close", "reopen", "stocktake")

        private val QUICK_KINDS = setOf(
            "movement",
            "production",
            "finished_production",
            "sequence_shipment",
            "sequence_scrap",
            "sequence_day",
            "place_limit",
            "delete_movement",
            "delete_material",
            "delete_product",
            "delete_finished",
            PLACE_EDIT,
            OpeningEdits.KIND,
            OpeningEdits.ALL,
            MasterEdits.KIND,
            MasterEdits.ALL
        )

        private val DELETE_KINDS = setOf(
            "delete_movement",
            "delete_material",
            "delete_product",
            "delete_finished"
        )

        /** 서열장 이름 변경. [to]가 비면 삭제. */
        fun editPlace(from: String, to: String) = JSONObject().put("kind", PLACE_EDIT).put("from", from).put("to", to)

        /** [uid]는 아직 서버에 올리지 않은 새 항목의 표시. 있으면 서버가 번호 대신 이것으로 찾는다. */
        fun deleteMaterial(id: Long, codeNo: Int, uid: String = "") = JSONObject()
            .put("kind", "delete_material")
            .put("id", id)
            .put("codeNo", codeNo)
            .put("uid", uid)

        fun deleteProduct(id: Long, codeNo: Int, uid: String = "") = JSONObject()
            .put("kind", "delete_product")
            .put("id", id)
            .put("codeNo", codeNo)
            .put("uid", uid)

        fun deleteFinished(id: Long, codeNo: Int, uid: String = "") = JSONObject()
            .put("kind", "delete_finished")
            .put("id", id)
            .put("codeNo", codeNo)
            .put("uid", uid)

        fun deleteMovement(
            id: Long,
            materialId: Long,
            type: String,
            qty: Double,
            unitPrice: Double,
            occurredOn: String,
            codeNo: Int = 0
        ) = JSONObject()
            .put("kind", "delete_movement")
            .put("id", id)
            .put("materialId", materialId)
            .put("codeNo", codeNo)
            .put("type", type)
            .put("qty", qty)
            .put("unitPrice", unitPrice)
            .put("occurredOn", occurredOn)

        fun movement(
            materialId: Long,
            type: String,
            qty: Double,
            unitPrice: Double,
            occurredOn: String,
            note: String,
            codeNo: Int = 0
        ) = JSONObject()
            .put("kind", "movement")
            .put("clientUid", UUID.randomUUID().toString())
            .put("materialId", materialId)
            .put("codeNo", codeNo)
            .put("type", type)
            .put("qty", qty)
            .put("unitPrice", unitPrice)
            .put("occurredOn", occurredOn)
            .put("note", note)

        fun production(productId: Long, workDate: String, qty: Int, codeNo: Int = 0) = JSONObject()
            .put("kind", "production")
            .put("clientUid", UUID.randomUUID().toString())
            .put("productId", productId)
            .put("codeNo", codeNo)
            .put("workDate", workDate)
            .put("qty", qty)

        fun finishedProduction(finishedId: Long, workDate: String, qty: Int, codeNo: Int) = JSONObject()
            .put("kind", "finished_production")
            .put("clientUid", UUID.randomUUID().toString())
            .put("finishedGoodId", finishedId)
            .put("codeNo", codeNo)
            .put("workDate", workDate)
            .put("qty", qty)

        fun sequenceDay(
            placeId: Long,
            placeName: String,
            productId: Long,
            workDate: String,
            inbound: Int,
            support: Int,
            defect: Int,
            note: String,
            codeNo: Int = 0,
            release: Int = 0
        ) = JSONObject()
            .put("kind", "sequence_day")
            .put("clientUid", UUID.randomUUID().toString())
            .put("placeId", placeId)
            .put("placeName", placeName)
            .put("productId", productId)
            .put("codeNo", codeNo)
            .put("workDate", workDate)
            .put("inbound", inbound)
            .put("support", support)
            .put("defect", defect)
            .put("note", note)
            .put("release", release)

        /** 서열장 한 곳의 리미트. [qty]가 null이면 정한 값을 지운다. */
        fun placeLimit(placeName: String, productId: Long, codeNo: Int, qty: Int?) = JSONObject()
            .put("kind", "place_limit")
            .put("clientUid", UUID.randomUUID().toString())
            .put("placeName", placeName)
            .put("productId", productId)
            .put("codeNo", codeNo)
            .put("qty", qty ?: JSONObject.NULL)

        fun sequenceShipment(productId: Long, workDate: String, qty: Int, codeNo: Int = 0) = JSONObject()
            .put("kind", "sequence_shipment")
            .put("clientUid", UUID.randomUUID().toString())
            .put("productId", productId)
            .put("codeNo", codeNo)
            .put("workDate", workDate)
            .put("qty", qty)

        fun sequenceScrap(productId: Long, workDate: String, qty: Int, note: String, codeNo: Int = 0) = JSONObject()
            .put("kind", "sequence_scrap")
            .put("clientUid", UUID.randomUUID().toString())
            .put("productId", productId)
            .put("codeNo", codeNo)
            .put("workDate", workDate)
            .put("qty", qty)
            .put("note", note)

        fun stocktake(
            yearMonth: String,
            occurredOn: String,
            counts: Map<Long, Double>,
            codes: Map<Long, Int> = emptyMap(),
            notes: Map<Long, String> = emptyMap()
        ): JSONObject {
            val arr = JSONArray()
            // 같은 날 다시 조사해 고친 값도 새 건으로 보내야 서버가 받는다.
            val round = UUID.randomUUID().toString().take(8)
            counts.forEach { (id, qty) ->
                val code = codes[id] ?: 0
                arr.put(
                    JSONObject()
                        .put("materialId", id)
                        .put("codeNo", code)
                        .put("physicalQty", qty)
                        .put("note", notes[id].orEmpty())
                        .put("clientUid", "stocktake-$yearMonth-${if (code > 0) code else id}-$occurredOn-$round")
                )
            }
            return JSONObject()
                .put("kind", "stocktake")
                .put("yearMonth", yearMonth)
                .put("occurredOn", occurredOn)
                .put("counts", arr)
        }

        fun close(yearMonth: String) = JSONObject().put("kind", "close").put("yearMonth", yearMonth)
        fun reopen(yearMonth: String) = JSONObject().put("kind", "reopen").put("yearMonth", yearMonth)
    }
}

/** [attention]이면 저장 뒤 조용히 보낸 경우에도 화면에 알린다. */
data class SyncOutcome(val text: String, val attention: Boolean = false, val synced: Boolean = false)
