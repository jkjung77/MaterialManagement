package kr.baraplt.material.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import kr.baraplt.material.domain.WorkspaceId
import kr.baraplt.material.domain.WorkspaceSecret
import kr.baraplt.material.MaterialApp
import kr.baraplt.material.data.BackupIo
import kr.baraplt.material.data.LocalWrites
import kr.baraplt.material.data.XlsxExport
import kr.baraplt.material.data.XlsxReader
import kr.baraplt.material.domain.BomImport
import kr.baraplt.material.data.sync.MadeLinkSync
import kr.baraplt.material.data.sync.PendingAfterImport
import kr.baraplt.material.data.sync.MasterEdits
import kr.baraplt.material.data.sync.OpeningEdits
import kr.baraplt.material.data.sync.PendingQueue
import kr.baraplt.material.data.sync.SyncCoordinator
import kr.baraplt.material.data.sync.SyncOutcome
import kr.baraplt.material.data.sync.WorkspaceUser
import kr.baraplt.material.data.entity.MaterialEntity
import kr.baraplt.material.data.entity.ProductBomEntity
import kr.baraplt.material.data.entity.ProductEntity
import kr.baraplt.material.data.entity.FinishedGoodEntity
import kr.baraplt.material.data.entity.StockMovementEntity
import kr.baraplt.material.data.repo.Workspace
import kr.baraplt.material.domain.MovementType
import kr.baraplt.material.data.OpsPermit
import kr.baraplt.material.domain.ScreenLabels
import kr.baraplt.material.domain.CodeNo
import kr.baraplt.material.domain.UserRole
import kr.baraplt.material.domain.YearMonthKey
import kr.baraplt.material.domain.formatQty
import java.time.LocalDate

data class AppUiState(
    val ready: Boolean = false,
    val needsWorkspace: Boolean = false,
    val needsWorkspacePassword: Boolean = false,
    val workspaceId: String = "",
    val workspace: Workspace? = null,
    val role: UserRole = UserRole.STAFF,
    val mastersGrant: Boolean = false,
    val canRecord: Boolean = true,
    val ops: OpsPermit = OpsPermit(),
    val managerPasswordSet: Boolean = true,
    val mastersUntil: Long = 0L,
    val staffName: String = "담당자",
    val serverLinked: Boolean = false,
    val pendingCount: Int = 0,
    val syncing: Boolean = false,
    val message: String? = null,
    val photoEpoch: Int = 0,
    val gradeGood: Int = 55,
    val gradeNormal: Int = 70
) {
    val month: YearMonthKey get() = workspace?.month ?: YearMonthKey.current()
    val closed: Boolean get() = workspace?.closed == true
    val canEditMasters: Boolean
        get() = role == UserRole.MANAGER || mastersGrant || mastersUntil > System.currentTimeMillis()

    /** 지금 권한이 없어도 관리자 암호로 열 수 있으면 추가·수정 버튼을 보여 준다. */
    val mastersReachable: Boolean get() = canEditMasters || serverLinked
    val canEditOps: Boolean get() = canRecord && !closed
    val canSaveInbound: Boolean get() = !closed && (role == UserRole.MANAGER || ops.inbound)
    val canSaveMaterialOut: Boolean get() = !closed && (role == UserRole.MANAGER || ops.materialOut)
    val canSaveProduction: Boolean get() = !closed && (role == UserRole.MANAGER || ops.production)
    val canSaveSequence: Boolean get() = !closed && (role == UserRole.MANAGER || ops.sequence)
    val canSaveFinished: Boolean get() = !closed && (role == UserRole.MANAGER || ops.finished)
    val canClose: Boolean get() = role == UserRole.MANAGER

    fun canEditMovement(type: String, note: String): Boolean {
        if (closed) return false
        if (role == UserRole.MANAGER) return true
        return when (type) {
            MovementType.INBOUND.name -> ops.inbound
            MovementType.OUTBOUND.name -> ops.materialOut
            MovementType.SCRAP.name -> ops.materialOut || (ops.production && note.startsWith("생산불량"))
            else -> false
        }
    }
}

private const val NO_MASTERS = "기초정보 수정은 관리자 암호를 넣은 뒤 할 수 있습니다"
private const val GONE = "목록이 바뀌어 저장하지 않았습니다. 다시 고른 뒤 저장하세요"
private const val RESUME_SYNC_GAP_MS = 2 * 60 * 1000L
private fun noSave(label: String) = "$label 저장 권한이 없습니다. 관리책임자가 권한에서 켭니다."

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MaterialApp
    private val repo get() = app.container.repository
    private val settings = app.container.settings

    private val message = MutableStateFlow<String?>(null)
    private val photoEpoch = MutableStateFlow(0)
    private val syncing = MutableStateFlow(false)

    val uiState: StateFlow<AppUiState> = settings.workspaceId
        .flatMapLatest { rawId ->
            val id = WorkspaceId.normalize(rawId)
            if (id.isEmpty()) {
                message.map { msg ->
                    AppUiState(ready = true, needsWorkspace = true, message = msg)
                }
            } else {
                settings.workspaceSecrets.flatMapLatest { secrets ->
                    if (!secrets.containsKey(id)) {
                        message.map { msg ->
                            AppUiState(
                                ready = true,
                                needsWorkspacePassword = true,
                                workspaceId = id,
                                message = msg
                            )
                        }
                    } else {
                        app.container.bind(id)
                        settings.workingMonth.flatMapLatest { month ->
                            combine(
                                workspaceOf(month),
                                settings.access.distinctUntilChanged(),
                                combine(
                                    combine(
                                        settings.staffName,
                                        settings.serverLinked,
                                        settings.pendingQueue,
                                        message
                                    ) { name, linked, queue, msg -> arrayOf(name, linked, queue, msg) },
                                    combine(photoEpoch, settings.gradeBounds, syncing) { epoch, bounds, busy ->
                                        arrayOf(epoch, bounds, busy)
                                    }
                                ) { left, right ->
                                    arrayOf(left[0], left[1], left[2], left[3], right[0], right[1], right[2])
                                }
                            ) { ws, access, extra ->
                                val name = extra[0] as String
                                val linked = extra[1] as Boolean
                                val queue = extra[2] as String
                                val msg = extra[3] as String?
                                val epoch = extra[4] as Int
                                val bounds = extra[5] as Pair<*, *>
                                AppUiState(
                                    ready = true,
                                    workspaceId = id,
                                    workspace = ws,
                                    role = access.role,
                                    mastersGrant = access.canEditMasters,
                                    canRecord = access.canRecord,
                                    ops = access.ops,
                                    managerPasswordSet = access.managerPasswordSet,
                                    mastersUntil = access.mastersUntil,
                                    staffName = name,
                                    serverLinked = linked,
                                    pendingCount = runCatching { JSONArray(queue).length() }.getOrDefault(0),
                                    message = msg,
                                    photoEpoch = epoch,
                                    syncing = extra[6] as Boolean,
                                    gradeGood = bounds.first as Int,
                                    gradeNormal = bounds.second as Int
                                )
                            }
                        }
                    }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppUiState())

    /**
     * 재고 계산은 자재·단품 수에 비례해 무겁다. 표의 내용이 바뀔 때만, 화면 스레드 밖에서 한다.
     * 저장 한 번에 표가 여러 개 바뀌어도 밀린 변경은 한 번으로 묶는다.
     */
    private fun workspaceOf(month: YearMonthKey): Flow<Workspace> =
        combine(
            combine(
                repo.observeMaterials(),
                repo.observeProducts(),
                repo.observeFinished(),
                repo.observeBom(),
                combine(repo.observeComposition(), repo.observeSupport()) { _, _ -> Unit }
            ) { _, _, _, _, _ -> Unit },
            combine(
                repo.observeMonthMovements(month),
                repo.observeProduction(month),
                repo.observeOpenings(month),
                repo.observeProductPlans(month),
                repo.observeFinishedPlans(month)
            ) { _, _, _, _, _ -> Unit },
            combine(
                repo.observeFinishedOutput(month),
                repo.observeProductOpenings(month),
                repo.observeCloses(),
                combine(
                    repo.observeSequenceDays(month),
                    repo.observeSequencePlaces(),
                    repo.observeSequencePlaceOpenings(month),
                    repo.observeSequencePlaceLimits()
                ) { _, _, _, _ -> Unit }
            ) { _, _, _, _ -> Unit }
        ) { _, _, _ -> Unit }
            .conflate()
            .map { withContext(Dispatchers.Default) { repo.buildWorkspace(month) } }

    val screenLabels: StateFlow<ScreenLabels> =
        settings.screenLabels.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScreenLabels())

    fun saveScreenLabels(labels: ScreenLabels, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            if (uiState.value.role != UserRole.MANAGER) {
                show("부제목은 관리책임자만 바꿀 수 있습니다")
                onDone(false)
                return@launch
            }
            val err = withContext(Dispatchers.IO) { app.container.sync().saveScreenLabels(labels) }
            show(err ?: "부제목을 저장했습니다. 다른 폰은 「서버와 맞추기」 뒤에 바뀝니다")
            onDone(err == null)
        }
    }

    fun consumeMessage() {
        message.value = null
    }

    fun show(text: String) {
        message.value = text
    }

    fun shiftMonth(delta: Int) {
        viewModelScope.launch {
            val current = settings.workingMonth.first()
            var next = current
            repeat(kotlin.math.abs(delta)) {
                next = if (delta > 0) next.next() else next.previous()
            }
            settings.setWorkingMonth(next)
            if (!uiState.value.serverLinked) return@launch
            delay(400)
            if (settings.workingMonth.first() == next) quietSync(next)
        }
    }

    /** 사용자가 누르지 않은 맞추기. 챙겨야 할 일이 있을 때만 알린다. */
    private suspend fun quietSync(month: YearMonthKey) {
        runSync(month)?.let { if (it.attention) show(it.text) }
    }

    private suspend fun runSync(month: YearMonthKey): SyncOutcome? {
        syncing.value = true
        return try {
            withContext(Dispatchers.IO) { app.container.sync().syncNow(month) }.also {
                if (it.synced) photoEpoch.value = photoEpoch.value + 1
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } finally {
            syncing.value = false
        }
    }

    fun setGradeBounds(goodPercent: Int, normalPercent: Int) {
        viewModelScope.launch {
            if (uiState.value.role != UserRole.MANAGER) {
                show("비율 기준은 관리책임자만 바꿀 수 있습니다")
                return@launch
            }
            if (goodPercent !in 1..97 || normalPercent !in (goodPercent + 1)..99) {
                show("좋음 기준은 보통 기준보다 작아야 합니다")
                return@launch
            }
            settings.setGradeBounds(goodPercent, normalPercent)
            show("자재투입비율 기준을 저장했습니다")
        }
    }

    fun setStaffName(name: String) {
        viewModelScope.launch { settings.setStaffName(name.ifBlank { "담당자" }) }
    }

    fun joinWorkspace(
        rawId: String,
        password: String,
        confirm: String? = null,
        managerPassword: String = "",
        staffName: String? = null,
        onResult: (String?) -> Unit = {}
    ) {
        viewModelScope.launch {
            if (staffName != null) settings.setStaffName(staffName.trim().ifBlank { "담당자" })
            val idError = WorkspaceId.validate(rawId)
            if (idError != null) {
                onResult(idError)
                return@launch
            }
            val id = WorkspaceId.normalize(rawId)
            val secrets = settings.workspaceSecrets.first()
            val known = secrets.containsKey(id)
            if (!known || confirm != null) {
                val pwError = WorkspaceSecret.validate(password, confirm)
                if (pwError != null) {
                    onResult(pwError)
                    return@launch
                }
            }
            val staff = settings.staffName.first()
            // 앞 공장의 맞추기가 도는 중에 공장이 바뀌면 자료가 섞인다. 끝난 뒤에 옮긴다.
            val serverErr = SyncCoordinator.whileIdle {
                syncLogin(id, password, staff, managerPassword, allowCreate = confirm != null)
                    .also { if (it == null) enter(id, password) }
            }
            if (serverErr == null) {
                show(firstSync())
                onResult(null)
                return@launch
            }
            val offlineOk = known && settings.verifyWorkspaceSecret(id, password) &&
                serverErr.contains("연결")
            if (offlineOk) {
                SyncCoordinator.whileIdle {
                    settings.clearTokens()
                    enter(id, password)
                }
                show("오프라인으로 입장했습니다. 통신되면 서버와 맞춥니다")
                onResult(null)
                return@launch
            }
            onResult(serverErr)
        }
    }

    fun setWorkspacePassword(
        password: String,
        confirm: String,
        managerPassword: String = "",
        staffName: String? = null,
        onResult: (String?) -> Unit = {}
    ) {
        viewModelScope.launch {
            if (staffName != null) settings.setStaffName(staffName.trim().ifBlank { "담당자" })
            val id = WorkspaceId.normalize(settings.workspaceId.first())
            if (id.isEmpty()) {
                onResult("공장 ID를 먼저 입력하세요")
                return@launch
            }
            val pwError = WorkspaceSecret.validate(password, confirm)
            if (pwError != null) {
                onResult(pwError)
                return@launch
            }
            val staff = settings.staffName.first()
            val serverErr = SyncCoordinator.whileIdle {
                syncLogin(id, password, staff, managerPassword, allowCreate = true)
                    .also { if (it == null) enter(id, password) }
            }
            if (serverErr == null) {
                show(firstSync())
                onResult(null)
                return@launch
            }
            if (serverErr.contains("연결")) {
                settings.setWorkspaceSecret(id, password)
                onResult(null)
                return@launch
            }
            onResult(serverErr)
        }
    }

    private suspend fun enter(id: String, password: String) = LocalWrites.run {
        settings.setWorkspaceSecret(id, password)
        settings.setWorkspaceId(id)
        app.container.bind(id)
    }

    private suspend fun firstSync(): String {
        val text = runCatching {
            withContext(Dispatchers.IO) { app.container.sync().afterLogin(settings.workingMonth.first()) }
        }.getOrElse { "공장에 들어왔지만 서버와 맞추지 못했습니다. 「서버와 맞추기」를 눌러 주세요" }
        photoEpoch.value = photoEpoch.value + 1
        return text
    }

    fun syncNow() {
        if (syncing.value) return
        viewModelScope.launch {
            val state = uiState.value
            if (state.workspaceId.isBlank()) return@launch
            show(runSync(state.month)?.text ?: "맞추지 못했습니다. 잠시 뒤 다시 누르세요")
        }
    }

    private suspend fun syncLogin(
        id: String,
        password: String,
        staff: String,
        managerPassword: String,
        allowCreate: Boolean
    ): String? {
        return SyncCoordinator(settings, app.container.api, null)
            .loginOrCreate(id, password, staff, managerPassword.trim(), allowCreate)
    }

    private suspend fun syncAfterChange() {
        val state = uiState.value
        if (!state.serverLinked) return
        runCatching {
            withContext(Dispatchers.IO) { app.container.sync().pushNow(state.month) }
        }.onSuccess { if (it.attention) show(it.text) }
    }

    /** 앱을 열거나 다시 돌아왔을 때 다른 폰 입력을 받는다. 너무 자주 받지 않도록 간격을 둔다. */
    fun refreshFromServer() {
        if (syncing.value) return
        viewModelScope.launch {
            val state = uiState.value
            if (!state.serverLinked || state.workspace == null || syncing.value) return@launch
            if (System.currentTimeMillis() - settings.lastSyncAt.first() < RESUME_SYNC_GAP_MS) return@launch
            quietSync(state.month)
        }
    }

    // 저장은 표 쓰기와 대기열 넣기를 한 묶음으로 한다. 화면이 갖고 있던 id는 번호로 다시 찾는다.
    private suspend fun materialIdNow(id: Long): Long? =
        repo.materialIdOf(id, uiState.value.workspace?.materials?.firstOrNull { it.id == id }?.codeNo)

    private suspend fun productIdNow(id: Long): Long? =
        repo.productIdOf(id, uiState.value.workspace?.products?.firstOrNull { it.id == id }?.codeNo)

    private suspend fun finishedIdNow(id: Long): Long? =
        repo.finishedIdOf(id, uiState.value.workspace?.finished?.firstOrNull { it.id == id }?.codeNo)

    private suspend fun placeIdNow(id: Long): Long? =
        repo.placeIdOf(id, uiState.value.workspace?.sequencePlaces?.firstOrNull { it.id == id }?.name)

    fun switchToStaff() {
        if (uiState.value.serverLinked) return
        viewModelScope.launch { settings.setRole(UserRole.STAFF) }
    }

    fun switchToManager(pin: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = !uiState.value.serverLinked && pin == settings.managerPin.first()
            if (ok) settings.setRole(UserRole.MANAGER)
            onResult(ok)
        }
    }

    fun changePin(old: String, new: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = old == settings.managerPin.first() && new.length in 4..8
            if (ok) settings.setPin(new)
            onResult(ok)
        }
    }

    fun changeWorkspacePassword(
        current: String,
        next: String,
        confirm: String,
        onResult: (String?) -> Unit = {}
    ) {
        viewModelScope.launch {
            if (uiState.value.role != UserRole.MANAGER) {
                val msg = "공장 암호는 관리책임자만 바꿀 수 있습니다"
                show(msg)
                onResult(msg)
                return@launch
            }
            val err = withContext(Dispatchers.IO) {
                app.container.sync().changeWorkspacePassword(current, next, confirm)
            }
            show(err ?: "공장 암호를 변경했습니다. 다른 폰은 새 암호로 다시 입장하세요")
            onResult(err)
        }
    }

    fun setManagerPassword(current: String, next: String, confirm: String, onResult: (String?) -> Unit = {}) {
        viewModelScope.launch {
            if (uiState.value.role != UserRole.MANAGER) {
                onResult("관리자 암호는 관리책임자만 바꿀 수 있습니다")
                return@launch
            }
            val err = withContext(Dispatchers.IO) {
                SyncCoordinator(settings, app.container.api, null).setManagerPassword(current, next, confirm)
            }
            show(err ?: "관리자 암호를 저장했습니다. 담당자는 기초정보를 추가·수정할 때 이 암호를 넣습니다")
            onResult(err)
        }
    }

    fun unlockMasters(managerPassword: String, onResult: (String?) -> Unit) {
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) {
                SyncCoordinator(settings, app.container.api, null).unlockMasters(managerPassword)
            }
            if (err == null) show("1시간 동안 기초정보를 추가·수정할 수 있습니다")
            onResult(err)
        }
    }

    fun loadUsers(onResult: (List<WorkspaceUser>, String?) -> Unit) {
        viewModelScope.launch {
            val (users, err) = withContext(Dispatchers.IO) {
                SyncCoordinator(settings, app.container.api, null).users()
            }
            onResult(users, err)
        }
    }

    fun setUserPermission(
        userId: Long,
        canEditMasters: Boolean? = null,
        canRecord: Boolean? = null,
        inbound: Boolean? = null,
        materialOut: Boolean? = null,
        production: Boolean? = null,
        sequence: Boolean? = null,
        finished: Boolean? = null,
        onResult: (String?) -> Unit
    ) {
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) {
                SyncCoordinator(settings, app.container.api, null).setUserPermission(
                    userId, canEditMasters, canRecord, inbound, materialOut, production, sequence, finished
                )
            }
            if (err != null) show(err)
            onResult(err)
        }
    }

    private suspend fun applyItemPhoto(photo: ItemPhotoEdit) {
        if (photo.kind != "material" && photo.kind != "product") return
        if (photo.newCode !in 1..CodeNo.MAX) return
        withContext(Dispatchers.IO) {
            val store = app.container.photos()
            val previous = photo.previousCode?.takeIf { it in 1..CodeNo.MAX && it != photo.newCode }
            when {
                photo.removed -> {
                    if (previous != null) store.tombstone(photo.kind, previous)
                    store.tombstone(photo.kind, photo.newCode)
                }
                photo.jpeg != null -> {
                    if (previous != null) store.tombstone(photo.kind, previous)
                    store.saveJpeg(photo.kind, photo.newCode, photo.jpeg)
                }
                previous != null -> store.move(photo.kind, previous, photo.newCode)
            }
        }
        photoEpoch.value = photoEpoch.value + 1
    }

    /** [opened]는 수정 화면을 열었을 때의 값이다. 손대지 않은 칸과 시작재고(null)는 지금 저장된 값을 지킨다. */
    suspend fun saveMaterial(
        item: MaterialEntity,
        opening: Double?,
        photo: ItemPhotoEdit? = null,
        opened: MaterialEntity? = null
    ): Boolean {
        if (!uiState.value.canEditMasters) {
            show(NO_MASTERS)
            return false
        }
        val taken = uiState.value.workspace?.materials?.firstOrNull { it.codeNo == item.codeNo && it.id != item.id }
        if (taken != null) {
            show("자재번호 ${item.codeNo}은(는) 이미 「${taken.name}」이 쓰고 있습니다")
            return false
        }
        val closed = uiState.value.closed
        val month = uiState.value.month
        val saved = runCatching {
            LocalWrites.run {
                val now = if (item.id == 0L) 0L else materialIdNow(item.id) ?: return@run false
                trackEdits {
                    val id = repo.saveMaterial(item.copy(id = now), opened)
                    if (opening != null && !closed) repo.setOpening(id, month, opening)
                }
                settings.markMastersDirty()
                true
            }
        }.getOrElse {
            show("자재 저장 실패: ${it.message}")
            return false
        }
        if (!saved) {
            show(GONE)
            return false
        }
        if (photo != null) applyItemPhoto(photo)
        show("자재를 저장했습니다")
        viewModelScope.launch { syncAfterChange() }
        return true
    }

    fun deleteMaterial(id: Long, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            if (!uiState.value.canEditMasters) {
                show(NO_MASTERS)
                onDone(false)
                return@launch
            }
            val mat = uiState.value.workspace?.materials?.firstOrNull { it.id == id }
            var unsent = false
            val err = LocalWrites.run {
                val now = materialIdNow(id) ?: return@run GONE
                repo.deleteMaterial(now).also {
                    if (it == null) {
                        val (no, uid) = dropWaiting(MasterEdits.MATERIAL, mat?.codeNo ?: 0)
                        settings.enqueue(SyncCoordinator.deleteMaterial(now, no, uid))
                        unsent = uid.isNotEmpty()
                    }
                }
            }
            if (err != null) {
                show(err)
                onDone(false)
                return@launch
            }
            if (mat != null && mat.codeNo in 1..CodeNo.MAX) {
                dropPhoto("material", mat.codeNo, unsent)
            }
            show("자재를 삭제했습니다")
            onDone(true)
            syncAfterChange()
        }
    }

    /** [opened]는 수정 화면을 열었을 때의 값이다. null인 [bom], [plan], [opening]은 손대지 않은 것이다. */
    fun saveProduct(
        item: ProductEntity,
        bom: List<ProductBomEntity>?,
        plan: Int?,
        photo: ItemPhotoEdit? = null,
        opening: Int? = null,
        sequenceOpening: Int? = null,
        asMaterial: Boolean = false,
        opened: ProductEntity? = null,
        onDone: (Boolean) -> Unit = {}
    ) {
        viewModelScope.launch {
            if (!uiState.value.canEditMasters) {
                show(NO_MASTERS)
                onDone(false)
                return@launch
            }
            if (bom.orEmpty().size > 30) {
                show("투입자재는 30개까지입니다")
                onDone(false)
                return@launch
            }
            val taken = uiState.value.workspace?.products?.firstOrNull { it.codeNo == item.codeNo && it.id != item.id }
            if (taken != null) {
                show("단품번호 ${item.codeNo}은(는) 이미 「${taken.name}」이 쓰고 있습니다")
                onDone(false)
                return@launch
            }
            val state = uiState.value
            val made = state.workspace?.products?.firstOrNull { it.id == item.id }?.madeMaterialId ?: 0L
            if (made != 0L && bom.orEmpty().any { it.materialId == made }) {
                show("이 단품을 생산하면 입고되는 자재는 투입자재에 넣을 수 없습니다")
                onDone(false)
                return@launch
            }
            var linkErr: String? = null
            val saved = runCatching {
                LocalWrites.run {
                    val now = if (item.id == 0L) 0L else productIdNow(item.id) ?: return@run false
                    val lines = bom?.map { it.copy(materialId = materialIdNow(it.materialId) ?: return@run false) }
                    trackEdits {
                        val id = repo.saveProduct(item.copy(id = now), lines, opened)
                        if (!state.closed) {
                            if (plan != null) repo.setProductPlan(id, state.month, plan)
                            if (opening != null || sequenceOpening != null) {
                                repo.setProductOpening(
                                    id,
                                    state.month,
                                    opening ?: state.workspace?.products?.firstOrNull { it.id == item.id }?.opening ?: 0,
                                    sequenceOpening
                                )
                            }
                            if (asMaterial) {
                                val prices = state.workspace?.materials.orEmpty().associate { it.id to it.unitPrice }
                                val draft = MaterialEntity(
                                    codeNo = 0,
                                    name = item.name,
                                    unit = "ea",
                                    unitPrice = bom.orEmpty().sumOf { it.usQty * (prices[it.materialId] ?: 0.0) },
                                    safetyStock = item.safetyStock.toDouble()
                                )
                                linkErr = repo.linkMadeMaterial(id, null, draft, "${state.month.value}-01", moveOpening = true)
                                if (linkErr == null) settings.enqueue(MadeLinkSync.edit(item.codeNo))
                            }
                        }
                    }
                    settings.markMastersDirty()
                    true
                }
            }.getOrElse {
                show("단품 저장 실패: ${it.message}")
                onDone(false)
                return@launch
            }
            if (!saved) {
                show(GONE)
                onDone(false)
                return@launch
            }
            if (photo != null) applyItemPhoto(photo)
            show(
                when {
                    linkErr != null -> "단품은 저장했지만 자재로 등록하지 못했습니다. $linkErr"
                    asMaterial && !state.closed -> "단품을 저장하고 자재로도 등록했습니다"
                    else -> "단품을 저장했습니다"
                }
            )
            onDone(true)
            syncAfterChange()
        }
    }

    /** 단품을 생산하면 자재로 들어가게 한다. [materialId]가 없으면 [draft]로 자재를 새로 만든다. */
    fun linkMadeMaterial(
        productId: Long,
        materialId: Long?,
        draft: MaterialEntity?,
        from: String,
        moveOpening: Boolean,
        onDone: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val state = uiState.value
            val err = when {
                !state.canEditMasters -> NO_MASTERS
                state.closed -> "마감된 달은 바꿀 수 없습니다"
                !isInMonth(from, state.month) -> "입고 시작일은 ${state.month.display()} 안의 날짜로 고르세요"
                else -> LocalWrites.run {
                    val now = productIdNow(productId) ?: return@run GONE
                    val target = if (materialId == null) null else materialIdNow(materialId) ?: return@run GONE
                    trackEdits { repo.linkMadeMaterial(now, target, draft, from, moveOpening) }.also {
                        if (it == null) markLinkEdited(state, productId)
                    }
                }
            }
            show(err ?: "자재로 등록했습니다. 생산실적을 넣으면 자재로 입고됩니다")
            onDone(err == null)
            if (err == null) syncAfterChange()
        }
    }

    /** 저장하면서 바뀐 기초정보와 시작재고를 보낼 것으로 남긴다. LocalWrites 안에서만 부른다. */
    private suspend fun <T> trackEdits(save: suspend () -> T): T {
        val before = repo.exportBundle()
        val result = save()
        val after = repo.exportBundle()
        val masters = MasterEdits.changed(before, after)
        val openings = OpeningEdits.changed(before, after)
        if (masters.isNotEmpty() || openings.isNotEmpty()) {
            settings.editPending { pending -> MasterEdits.record(pending, masters).also { queue -> openings.forEach(queue::put) } }
        }
        return result
    }

    /** 지운 항목에 걸린 대기 설정을 빼고, 서버가 아는 번호와 아직 안 올린 새 항목의 표시를 돌려준다. */
    private suspend fun dropWaiting(target: String, codeNo: Int): Pair<Int, String> {
        var known = codeNo to ""
        settings.editPending { pending ->
            known = MasterEdits.serverNo(pending, target, codeNo) to MasterEdits.newUid(pending, target, codeNo)
            PendingQueue.dropSettings(pending, target = target, codeNo = codeNo)
        }
        return known
    }

    /** 아직 안 올린 항목이면 삭제 표시를 남기지 않는다. 남기면 다른 폰이 그 번호로 만든 항목의 사진이 지워진다. */
    private suspend fun dropPhoto(kind: String, codeNo: Int, unsent: Boolean) {
        withContext(Dispatchers.IO) {
            val store = app.container.photos()
            if (unsent) store.forget(kind, codeNo) else store.tombstone(kind, codeNo)
        }
        photoEpoch.value = photoEpoch.value + 1
    }

    private suspend fun markLinkEdited(state: AppUiState, productId: Long) {
        state.workspace?.products?.firstOrNull { it.id == productId }
            ?.let { settings.enqueue(MadeLinkSync.edit(it.codeNo)) }
        settings.markMastersDirty()
    }

    fun unlinkMadeMaterial(productId: Long) {
        viewModelScope.launch {
            val state = uiState.value
            if (!state.canEditMasters || state.closed) {
                show(if (state.closed) "마감된 달은 바꿀 수 없습니다" else NO_MASTERS)
                return@launch
            }
            val done = LocalWrites.run {
                val now = productIdNow(productId) ?: return@run false
                repo.unlinkMadeMaterial(now)
                markLinkEdited(state, productId)
                true
            }
            show(if (done) "자재 연결을 끊었습니다" else GONE)
            if (done) syncAfterChange()
        }
    }

    fun deleteProduct(id: Long, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            if (!uiState.value.canEditMasters) {
                show(NO_MASTERS)
                onDone(false)
                return@launch
            }
            val product = uiState.value.workspace?.products?.firstOrNull { it.id == id }
            var unsent = false
            val err = LocalWrites.run {
                val now = productIdNow(id) ?: return@run GONE
                repo.deleteProduct(now).also {
                    if (it == null) {
                        val (no, uid) = dropWaiting(MasterEdits.PRODUCT, product?.codeNo ?: 0)
                        settings.enqueue(SyncCoordinator.deleteProduct(now, no, uid))
                        unsent = uid.isNotEmpty()
                    }
                }
            }
            if (err != null) {
                show(err)
                onDone(false)
                return@launch
            }
            if (product != null && product.codeNo in 1..CodeNo.MAX) {
                dropPhoto("product", product.codeNo, unsent)
            }
            show("단품을 삭제했습니다")
            onDone(true)
            syncAfterChange()
        }
    }

    /** [opened]는 수정 화면을 열었을 때의 값이다. null인 [lines], [plan], [support]는 손대지 않은 것이다. */
    fun saveFinished(
        item: FinishedGoodEntity,
        lines: List<Triple<Long, Int, Long>>?,
        plan: Int?,
        support: List<Pair<Long, Int>>? = null,
        opened: FinishedGoodEntity? = null,
        onDone: (Boolean) -> Unit = {}
    ) {
        viewModelScope.launch {
            if (!uiState.value.canEditMasters) {
                show(NO_MASTERS)
                onDone(false)
                return@launch
            }
            if (lines.orEmpty().size > 30) {
                show("완제품 구성 단품은 30개까지입니다")
                onDone(false)
                return@launch
            }
            if (lines.orEmpty().any { it.third == 0L }) {
                show("구성 단품마다 빠질 서열장을 고르세요")
                onDone(false)
                return@launch
            }
            if (support.orEmpty().size > 30) {
                show("단품지원은 30개까지입니다")
                onDone(false)
                return@launch
            }
            val used = lines.orEmpty().map { it.first } + support.orEmpty().map { it.first }
            val part = uiState.value.workspace?.products?.firstOrNull { it.id in used && it.madeMaterialId != 0L }
            if (part != null) {
                show("「${part.name}」 단품은 생산하면 자재로 들어가서 완제품에 넣을 수 없습니다. 복사해서 완제품용 단품을 따로 만드세요")
                onDone(false)
                return@launch
            }
            val taken = uiState.value.workspace?.finished?.firstOrNull { it.codeNo == item.codeNo && it.id != item.id }
            if (taken != null) {
                show("완제품번호 ${item.codeNo}은(는) 이미 「${taken.name}」이 쓰고 있습니다")
                onDone(false)
                return@launch
            }
            val state = uiState.value
            val saved = runCatching {
                LocalWrites.run {
                    val now = if (item.id == 0L) 0L else finishedIdNow(item.id) ?: return@run false
                    val parts = lines?.map { (pid, qty, placeId) ->
                        Triple(
                            productIdNow(pid) ?: return@run false,
                            qty,
                            if (placeId == 0L) 0L else placeIdNow(placeId) ?: return@run false
                        )
                    }
                    val helps = support?.map { (pid, qty) -> (productIdNow(pid) ?: return@run false) to qty }
                    trackEdits {
                        val id = repo.saveFinished(item.copy(id = now), parts, helps, opened)
                        if (plan != null && !state.closed) repo.setFinishedPlan(id, state.month, plan)
                    }
                    settings.markMastersDirty()
                    true
                }
            }.getOrElse {
                show("완제품 저장 실패: ${it.message}")
                onDone(false)
                return@launch
            }
            if (!saved) {
                show(GONE)
                onDone(false)
                return@launch
            }
            show("완제품을 저장했습니다")
            onDone(true)
            syncAfterChange()
        }
    }

    fun setFinishedProduction(finishedId: Long, day: Int, qty: Int) {
        viewModelScope.launch {
            val state = uiState.value
            if (!state.canSaveFinished) {
                show(if (state.closed) "마감된 달은 실적을 수정하지 않습니다" else noSave("완성품 실적"))
                return@launch
            }
            val date = "%s-%02d".format(state.month.value, day)
            val item = state.workspace?.finished?.firstOrNull { it.id == finishedId }
            val saved = LocalWrites.run {
                val now = finishedIdNow(finishedId) ?: return@run false
                repo.setFinishedProduction(now, date, qty)
                settings.enqueue(SyncCoordinator.finishedProduction(now, date, qty, item?.codeNo ?: 0))
                true
            }
            if (!saved) {
                show(GONE)
                return@launch
            }
            show(if (qty > 0) "완성품 실적을 저장했습니다. 구성 단품이 서열 재고에서 빠집니다" else "완성품 실적을 지웠습니다")
            syncAfterChange()
        }
    }

    fun saveSequencePlace(name: String, id: Long = 0, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            if (!uiState.value.canEditMasters) {
                show(NO_MASTERS)
                onDone(false)
                return@launch
            }
            val clean = name.trim()
            val old = uiState.value.workspace?.sequencePlaces?.firstOrNull { it.id == id }?.name
            val err = LocalWrites.run {
                val now = if (id == 0L) 0L else placeIdNow(id) ?: return@run GONE
                trackEdits { repo.saveSequencePlace(clean, now) }.also {
                    if (it != null) return@also
                    if (old != null && old != clean) {
                        settings.editPending { queue ->
                            PendingQueue.renamePlace(queue, old, clean).put(SyncCoordinator.editPlace(old, clean))
                        }
                    }
                    settings.markMastersDirty()
                }
            }
            if (err != null) {
                show(err)
                onDone(false)
                return@launch
            }
            show(if (id == 0L) "서열장을 추가했습니다" else "서열장 이름을 고쳤습니다")
            onDone(true)
            syncAfterChange()
        }
    }

    fun deleteSequencePlace(id: Long, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            if (!uiState.value.canEditMasters) {
                show(NO_MASTERS)
                onDone(false)
                return@launch
            }
            val old = uiState.value.workspace?.sequencePlaces?.firstOrNull { it.id == id }?.name.orEmpty()
            val err = LocalWrites.run {
                val now = placeIdNow(id) ?: return@run GONE
                repo.deleteSequencePlace(now).also {
                    if (it == null) {
                        settings.editPending { pending -> PendingQueue.dropSettings(pending, placeName = old) }
                        settings.enqueue(SyncCoordinator.editPlace(old, ""))
                        settings.markMastersDirty()
                    }
                }
            }
            if (err != null) {
                show(err)
                onDone(false)
                return@launch
            }
            show("서열장을 지웠습니다")
            onDone(true)
            syncAfterChange()
        }
    }

    /**
     * 단품출고(서열)의 「기초정보 수정」. [opening]이 null이면 시작재고는 그대로 둔다.
     * [limit]이 null이면 정한 리미트를 지우고 단품 안전재고를 따른다. 리미트는 달과 상관없어 마감된 달에도 고친다.
     */
    fun savePlaceBasics(placeId: Long, productId: Long, opening: Int?, limit: Int?) {
        viewModelScope.launch {
            val state = uiState.value
            if (!state.canEditMasters) {
                show(NO_MASTERS)
                return@launch
            }
            val item = state.workspace?.products?.firstOrNull { it.id == productId }
            val line = item?.places?.firstOrNull { it.placeId == placeId }
            val name = state.workspace?.sequencePlaces?.firstOrNull { it.id == placeId }?.name
            if (item == null || name == null) {
                show(GONE)
                return@launch
            }
            val newOpening = opening?.takeIf { !state.closed && it != (line?.opening ?: 0) }
            val limitChanged = limit != line?.limit
            if (newOpening == null && !limitChanged) {
                show("바뀐 내용이 없습니다")
                return@launch
            }
            val saved = LocalWrites.run {
                val place = placeIdNow(placeId) ?: return@run false
                val product = productIdNow(productId) ?: return@run false
                if (newOpening != null) {
                    trackEdits { repo.setPlaceOpening(place, product, state.month, newOpening) }
                    settings.markMastersDirty()
                }
                if (limitChanged) {
                    repo.setPlaceLimit(place, product, limit)
                    settings.enqueue(SyncCoordinator.placeLimit(name, product, item.codeNo, limit))
                }
                true
            }
            if (!saved) {
                show(GONE)
                return@launch
            }
            show("「$name」 서열장의 ${item.name} 기초정보를 저장했습니다")
            syncAfterChange()
        }
    }

    fun setSequenceDay(
        placeId: Long,
        productId: Long,
        day: Int,
        inbound: Int,
        support: Int,
        defect: Int,
        note: String,
        release: Int
    ) {
        viewModelScope.launch {
            val state = uiState.value
            if (!state.canSaveSequence) {
                show(if (state.closed) "마감된 달은 실적을 수정하지 않습니다" else noSave("출고 서열"))
                return@launch
            }
            val date = "%s-%02d".format(state.month.value, day)
            val product = state.workspace?.products?.firstOrNull { it.id == productId }
            val place = state.workspace?.sequencePlaces?.firstOrNull { it.id == placeId }
            if (product != null && product.madeMaterialId != 0L) {
                val before = state.workspace?.sequenceDays
                    ?.firstOrNull { it.placeId == placeId && it.productId == productId && it.workDate == date }?.inbound ?: 0
                if (inbound > before && inbound - before > product.inhouse) {
                    show("생산하면 자재로 들어가는 단품입니다. 단품 사내 재고가 ${product.inhouse}개라 출고할 수 없습니다")
                    return@launch
                }
            }
            val saved = LocalWrites.run {
                val placeNow = placeIdNow(placeId) ?: return@run false
                val productNow = productIdNow(productId) ?: return@run false
                repo.setSequenceDay(placeNow, productNow, date, inbound, support, defect, note, release)
                settings.enqueue(
                    SyncCoordinator.sequenceDay(
                        placeNow, place?.name.orEmpty(), productNow, date,
                        inbound, support, defect, note, product?.codeNo ?: 0, release
                    )
                )
                true
            }
            if (!saved) {
                show(GONE)
                return@launch
            }
            val cleared = inbound <= 0 && support <= 0 && defect <= 0 && release <= 0
            show(if (cleared) "이 날짜 서열 실적을 지웠습니다" else "서열 입고·반출·지원·불량을 저장했습니다")
            syncAfterChange()
        }
    }

    fun deleteFinished(id: Long, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            if (!uiState.value.canEditMasters) {
                show(NO_MASTERS)
                onDone(false)
                return@launch
            }
            val item = uiState.value.workspace?.finished?.firstOrNull { it.id == id }
            val err = LocalWrites.run {
                val now = finishedIdNow(id) ?: return@run GONE
                repo.deleteFinished(now).also {
                    if (it == null) {
                        val (no, uid) = dropWaiting(MasterEdits.FINISHED, item?.codeNo ?: 0)
                        settings.enqueue(SyncCoordinator.deleteFinished(now, no, uid))
                    }
                }
            }
            if (err != null) {
                show(err)
                onDone(false)
                return@launch
            }
            show("완제품을 삭제했습니다")
            onDone(true)
            syncAfterChange()
        }
    }

    fun addMovement(
        materialId: Long,
        type: MovementType,
        qty: Double,
        date: String,
        note: String,
        onDone: (Boolean) -> Unit = {}
    ) {
        viewModelScope.launch {
            val state = uiState.value
            val allowed = if (type == MovementType.INBOUND) state.canSaveInbound else state.canSaveMaterialOut
            if (!allowed) {
                show(if (state.closed) "마감된 달은 입력을 할 수 없습니다" else noSave(if (type == MovementType.INBOUND) "자재 입고" else "반출·폐기"))
                onDone(false)
                return@launch
            }
            if (!(qty > 0.0) || qty.isInfinite()) {
                show("수량은 0보다 크게 입력하세요")
                onDone(false)
                return@launch
            }
            if (!isInMonth(date, state.month)) {
                show("일자는 ${state.month.display()} 안의 날짜로 고르세요")
                onDone(false)
                return@launch
            }
            val mat = state.workspace?.materials?.firstOrNull { it.id == materialId }
            val saved = LocalWrites.run {
                val now = materialIdNow(materialId) ?: return@run false
                putMovement(now, type.name, qty, mat?.unitPrice ?: 0.0, date, note, mat?.codeNo ?: 0)
                true
            }
            if (!saved) {
                show(GONE)
                onDone(false)
                return@launch
            }
            show("${type.label} ${formatQty(qty)} 반영")
            onDone(true)
            syncAfterChange()
        }
    }

    private fun isInMonth(date: String, month: YearMonthKey): Boolean =
        date.startsWith(month.value + "-") && runCatching { LocalDate.parse(date) }.isSuccess

    /** 표와 대기열에 함께 넣는다. LocalWrites 안에서 부른다. */
    private suspend fun putMovement(
        materialId: Long,
        type: String,
        qty: Double,
        unitPrice: Double,
        date: String,
        note: String,
        codeNo: Int
    ) {
        repo.addMovement(
            StockMovementEntity(
                materialId = materialId,
                type = type,
                qty = qty,
                unitPrice = unitPrice,
                occurredOn = date,
                note = note,
                createdBy = uiState.value.staffName
            )
        )
        settings.enqueue(SyncCoordinator.movement(materialId, type, qty, unitPrice, date, note, codeNo))
    }

    /** 표에서 지우고, 아직 안 보낸 것이면 보내기를 취소하고 보낸 것이면 서버 삭제를 넣는다. */
    private suspend fun dropMovement(item: StockMovementEntity): Boolean {
        val codeNo = uiState.value.workspace?.materials?.firstOrNull { it.id == item.materialId }?.codeNo ?: 0
        val materialId = materialIdNow(item.materialId) ?: return false
        if (!repo.deleteMovement(item, materialId)) return false
        val target = PendingAfterImport.MovementKey(codeNo, materialId, item.type, item.qty, item.occurredOn, item.unitPrice)
        settings.editPending { queue ->
            PendingAfterImport.cancelUnsentMovement(queue, target) ?: queue.put(
                SyncCoordinator.deleteMovement(
                    item.id, materialId, item.type, item.qty, item.unitPrice, item.occurredOn, codeNo
                )
            )
        }
        return true
    }

    fun deleteMovement(item: StockMovementEntity) {
        viewModelScope.launch {
            val state = uiState.value
            if (!state.canEditMovement(item.type, item.note)) {
                show(if (state.closed) "마감된 달은 삭제할 수 없습니다" else noSave("이 이력"))
                return@launch
            }
            val gone = LocalWrites.run { !dropMovement(item) }
            show(if (gone) "이미 지워졌거나 바뀐 이력입니다" else "이력을 삭제했습니다")
            syncAfterChange()
        }
    }

    fun replaceMovement(old: StockMovementEntity, qty: Double, date: String, note: String) {
        viewModelScope.launch {
            val state = uiState.value
            if (!state.canEditMovement(old.type, old.note)) {
                show(if (state.closed) "마감된 달은 수정할 수 없습니다" else noSave("이 이력"))
                return@launch
            }
            if (qty < 0.0 || qty.isNaN() || qty.isInfinite()) {
                show("수량은 0 이상으로 입력하세요")
                return@launch
            }
            val occurredOn = date.ifBlank { old.occurredOn }
            if (!isInMonth(occurredOn, state.month)) {
                show("일자는 ${state.month.display()} 안의 날짜로 고르세요")
                return@launch
            }
            val codeNo = state.workspace?.materials?.firstOrNull { it.id == old.materialId }?.codeNo ?: 0
            val keptNote = if (
                old.note.startsWith("생산불량") && !state.canSaveMaterialOut && !note.startsWith("생산불량")
            ) {
                old.note
            } else {
                note
            }
            val label = runCatching { MovementType.valueOf(old.type).label }.getOrDefault(old.type)
            val done = LocalWrites.run {
                val now = materialIdNow(old.materialId) ?: return@run false
                if (!dropMovement(old)) return@run false
                if (qty > 0.0) putMovement(now, old.type, qty, old.unitPrice, occurredOn, keptNote, codeNo)
                true
            }
            show(
                when {
                    !done -> "이미 지워졌거나 바뀐 이력입니다"
                    qty == 0.0 -> "이력을 삭제했습니다"
                    else -> "$label ${formatQty(qty)}(으)로 고쳤습니다"
                }
            )
            syncAfterChange()
        }
    }

    fun setProductMonthPlan(productId: Long, qty: Int) {
        viewModelScope.launch {
            val state = uiState.value
            if (state.closed) {
                show("마감된 달은 실적을 수정하지 않습니다")
                return@launch
            }
            if (!state.canEditMasters) {
                show(NO_MASTERS)
                return@launch
            }
            val saved = LocalWrites.run {
                val now = productIdNow(productId) ?: return@run false
                trackEdits { repo.setProductPlan(now, state.month, qty) }
                settings.markMastersDirty()
                true
            }
            if (!saved) {
                show(GONE)
                return@launch
            }
            show("이달 생산계획을 저장했습니다")
            syncAfterChange()
        }
    }

    fun setProduction(productId: Long, day: Int, qty: Int, defect: Int = 0) {
        viewModelScope.launch {
            val state = uiState.value
            if (!state.canSaveProduction) {
                show(if (state.closed) "마감된 달은 실적을 수정하지 않습니다" else noSave("단품 생산실적"))
                return@launch
            }
            val date = "%s-%02d".format(state.month.value, day)
            val product = state.workspace?.products?.firstOrNull { it.id == productId }
            val marker = "생산불량 NO.${product?.codeNo ?: 0} $date"
            val saved = LocalWrites.run {
                val now = productIdNow(productId) ?: return@run false
                repo.setProduction(now, date, qty)
                settings.enqueue(SyncCoordinator.production(now, date, qty, product?.codeNo ?: 0))
                repo.movementsNoted(date, marker).forEach { dropMovement(it) }
                if (defect > 0) product?.bom?.forEach { line ->
                    val scrapQty = defect * line.usQty
                    if (scrapQty <= 0.0) return@forEach
                    val material = materialIdNow(line.materialId) ?: return@forEach
                    val price = state.workspace?.materials?.firstOrNull { it.id == line.materialId }?.unitPrice
                    putMovement(
                        material, MovementType.SCRAP.name, scrapQty, price ?: line.unitPrice, date, marker, line.materialNo
                    )
                }
                true
            }
            if (!saved) {
                show(GONE)
                return@launch
            }
            val into = state.workspace?.materials?.firstOrNull { it.id == product?.madeMaterialId }
                ?.takeIf { date >= product?.madeFrom.orEmpty() }
            show(
                when {
                    defect > 0 -> "생산 $qty, 불량 ${defect}을(를) 저장했습니다"
                    into != null && qty > 0 -> "생산실적을 저장했습니다. 자재 NO.${into.codeNo}에 ${qty}개 입고됩니다"
                    else -> "생산실적을 저장했습니다"
                }
            )
            syncAfterChange()
        }
    }

    fun applyStocktake(counts: Map<Long, Double>, notes: Map<Long, String>, date: String) {
        viewModelScope.launch {
            val state = uiState.value
            if (state.role != UserRole.MANAGER) {
                show("재고조사 조정은 관리책임자 승인 후 반영됩니다")
                return@launch
            }
            if (state.closed) {
                show("마감된 달은 조정할 수 없습니다")
                return@launch
            }
            if (!isInMonth(date, state.month)) {
                show("실사일은 ${state.month.display()} 안의 날짜로 고르세요")
                return@launch
            }
            val codes = state.workspace?.materials?.associate { it.id to it.codeNo }.orEmpty()
            LocalWrites.run {
                val ids = counts.keys.mapNotNull { id -> materialIdNow(id)?.let { id to it } }.toMap()
                val countsNow = counts.entries.mapNotNull { (id, qty) -> ids[id]?.let { it to qty } }.toMap()
                val notesNow = notes.entries.mapNotNull { (id, note) -> ids[id]?.let { it to note } }.toMap()
                val codesNow = codes.entries.mapNotNull { (id, code) -> ids[id]?.let { it to code } }.toMap()
                repo.applyStocktake(state.month, countsNow, notesNow, state.staffName, date)
                settings.enqueue(SyncCoordinator.stocktake(state.month.value, date, countsNow, codesNow, notesNow))
            }
            show("재고조사 차이를 조정했습니다")
            syncAfterChange()
        }
    }

    fun closeMonth() {
        viewModelScope.launch {
            val state = uiState.value
            if (state.role != UserRole.MANAGER) {
                show("마감은 관리책임자만 할 수 있습니다")
                return@launch
            }
            if (state.closed) return@launch
            LocalWrites.run {
                repo.closeMonth(state.month, state.staffName.ifBlank { "관리책임자" })
                settings.enqueue(SyncCoordinator.close(state.month.value))
            }
            show("${state.month.display()}을 마감하고 다음 달 시작재고를 넘겼습니다")
            syncAfterChange()
        }
    }

    fun reopenMonth() {
        viewModelScope.launch {
            if (uiState.value.role != UserRole.MANAGER) return@launch
            val month = uiState.value.month
            LocalWrites.run {
                repo.reopenMonth(month)
                settings.enqueue(SyncCoordinator.reopen(month.value))
            }
            show("마감을 해제했습니다. 고친 뒤 다시 마감해야 다음 달 시작재고가 새로 맞춰집니다")
            syncAfterChange()
        }
    }

    fun reloadSample() {
        viewModelScope.launch {
            if (uiState.value.role != UserRole.MANAGER) {
                show("샘플 넣기는 관리책임자만 할 수 있습니다")
                return@launch
            }
            LocalWrites.run {
                repo.seedSample()
                settings.enqueue(OpeningEdits.all())
                settings.enqueue(MasterEdits.all())
                settings.markMastersDirty()
            }
            settings.setWorkingMonth(YearMonthKey(2026, 8))
            show("엑셀 샘플 데이터를 이 폰에만 넣었습니다. 서버에 올리려면 「서버와 맞추기」를 누르세요")
        }
    }

    suspend fun exportJson(): String = BackupIo.toJson(repo.exportBundle())

    suspend fun exportXlsx(): ByteArray {
        val state = uiState.value
        return XlsxExport.toBytes(repo.exportBundle(), state.workspace, state.workspaceId)
    }

    suspend fun planBomImport(bytes: ByteArray): BomImport.Plan? {
        if (!uiState.value.canEditMasters) {
            show(NO_MASTERS)
            return null
        }
        val sheets = withContext(Dispatchers.IO) { XlsxReader.sheets(bytes) }
        val rows = (listOfNotNull(sheets["BOM"]) + sheets.values).firstOrNull { BomImport.hasHeader(it) }
        if (rows == null) {
            show("BOM 시트(단품번호·자재번호·US 칸)를 찾지 못했습니다. 「엑셀로 저장」한 파일을 고쳐서 쓰세요")
            return null
        }
        return repo.planBomImport(rows)
    }

    fun applyBomImport(plan: BomImport.Plan) {
        viewModelScope.launch {
            if (!uiState.value.canEditMasters) {
                show(NO_MASTERS)
                return@launch
            }
            if (plan.changes.isEmpty()) return@launch
            runCatching {
                LocalWrites.run {
                    trackEdits { repo.applyBomImport(plan.changes) }
                    settings.markMastersDirty()
                }
            }
                .onFailure {
                    show("투입자재 반영 실패: ${it.message}")
                    return@launch
                }
            show("단품 ${plan.changes.size}개의 투입자재를 바꿨습니다")
            syncAfterChange()
        }
    }

    fun importJson(text: String) {
        viewModelScope.launch {
            if (uiState.value.role != UserRole.MANAGER) {
                show("백업 복원은 관리책임자만 할 수 있습니다")
                return@launch
            }
            runCatching {
                val bundle = withContext(Dispatchers.Default) { BackupIo.fromBackup(text) }
                LocalWrites.run {
                    val linked = MadeLinkSync.linkedCodes(repo.exportBundle()) + MadeLinkSync.linkedCodes(bundle)
                    repo.restoreBundle(bundle)
                    settings.enqueue(OpeningEdits.all())
                    settings.enqueue(MasterEdits.all())
                    linked.forEach { settings.enqueue(MadeLinkSync.edit(it)) }
                    val placeName = bundle.sequencePlaces.associate { it.id to it.name }
                    val codeNo = bundle.products.associate { it.id to it.codeNo }
                    bundle.sequencePlaceLimits.forEach {
                        val name = placeName[it.placeId] ?: return@forEach
                        settings.enqueue(SyncCoordinator.placeLimit(name, it.productId, codeNo[it.productId] ?: return@forEach, it.qty))
                    }
                    settings.markMastersDirty()
                }
                show("백업을 이 폰에만 복원했습니다. 서버에 올리려면 「서버와 맞추기」를 누르세요")
            }.onFailure { show("복원하지 못했습니다. 이 앱에서 저장한 백업 파일(JSON)인지 확인하세요") }
        }
    }

    suspend fun nextMaterialNo() = repo.nextMaterialNo()
    suspend fun nextProductNo() = repo.nextProductNo()
    suspend fun nextFinishedNo() = repo.nextFinishedNo()

    fun todayInMonth(): String {
        val month = uiState.value.month
        val today = LocalDate.now()
        val day = if (today.year == month.year && today.monthValue == month.month) today.dayOfMonth else 1
        return "%s-%02d".format(month.value, day)
    }
}

data class ItemPhotoEdit(
    val kind: String,
    val previousCode: Int?,
    val newCode: Int,
    val jpeg: ByteArray?,
    val removed: Boolean
)
