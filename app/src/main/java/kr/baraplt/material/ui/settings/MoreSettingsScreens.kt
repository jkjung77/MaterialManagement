package kr.baraplt.material.ui.settings

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import kr.baraplt.material.ui.components.ConfirmDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kr.baraplt.material.data.sync.WorkspaceUser
import kr.baraplt.material.domain.BomImport
import kr.baraplt.material.domain.ScreenLabels
import kr.baraplt.material.domain.UserRole
import kr.baraplt.material.ui.AppUiState
import kr.baraplt.material.ui.AppViewModel
import kr.baraplt.material.ui.components.AppCard
import kr.baraplt.material.ui.components.AppListCard
import kr.baraplt.material.ui.components.AppScreenScaffold
import kr.baraplt.material.ui.components.GhostButton
import kr.baraplt.material.ui.components.NumberField
import kr.baraplt.material.ui.components.PasswordField
import kr.baraplt.material.ui.components.PrimaryButton
import kr.baraplt.material.ui.components.SectionTitle
import kr.baraplt.material.ui.components.TextFieldPlain
import kr.baraplt.material.ui.components.rememberMastersGuard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoreScreen(
    state: AppUiState,
        onProducts: () -> Unit,
        onFinished: () -> Unit,
        onSequenceShip: () -> Unit = {},
        onSequencePlaces: () -> Unit = {},
        onSequenceScrap: () -> Unit = {},
    onHistory: () -> Unit,
    onStocktake: () -> Unit,
    onSettings: () -> Unit,
    onGuide: () -> Unit,
    onClose: () -> Unit
) {
    AppScreenScaffold(title = "더보기") { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                MenuRow("단품 기초정보", "단품 등록, BOM(US), 판매단가", onProducts)
            }
            item {
                MenuRow("완제품 · 월계획", "완제품 등록, 구성 단품, 단품지원, 월계획", onFinished)
            }
            item {
                MenuRow("서열장", "울산, 경주처럼 장소 이름을 추가", onSequencePlaces)
            }
            item {
                MenuRow("단품출고(서열)", "서열장별 입고·반출·지원·불량", onSequenceShip)
            }
            item {
                MenuRow("일자별 서열폐기/불량", "서열 단품별 불량 합계, 소손금액", onSequenceScrap)
            }
            item {
                MenuRow("자재입출고 이력", "입고 / 반출 / 폐기 / 재고조정", onHistory)
            }
            item {
                MenuRow("재고조사", "실사 후 차이 조정 · 승인", onStocktake)
            }
            item {
                MenuRow(
                    "월 마감",
                    if (state.closed) "이 달은 마감됨 · 다음 달 시작재고 확정" else "마감하면 실적 수정이 잠깁니다",
                    onClose
                )
            }
            item {
                MenuRow("설정 · 백업", "권한, 이름, 샘플데이터, 백업/복원", onSettings)
            }
            item {
                MenuRow("사용자 설명서", "공장 입장, 권한, 입고, 서버와 맞추기", onGuide)
            }
        }
    }
}

@Composable
private fun MenuRow(title: String, subtitle: String, onClick: () -> Unit) {
    AppListCard(
        title = title,
        subtitle = subtitle,
        onClick = onClick,
        trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthCloseScreen(
    state: AppUiState,
    vm: AppViewModel,
    onBack: () -> Unit
) {
    var confirming by remember { mutableStateOf(false) }
    if (confirming) {
        val month = state.month.display()
        ConfirmDialog(
            title = if (state.closed) "$month 마감을 해제할까요?" else "${month}을 마감할까요?",
            text = if (state.closed) {
                "다시 입력할 수 있게 됩니다. 고친 뒤 다시 마감해야 다음 달 시작재고가 새로 맞춰집니다."
            } else {
                "입고·생산·조정이 잠기고, 지금 현재고가 다음 달 시작재고가 됩니다. 다음 달 시작재고를 이미 넣었다면 그 값도 바뀝니다."
            },
            confirm = if (state.closed) "마감 해제" else "마감",
            onDismiss = { confirming = false }
        ) {
            if (state.closed) vm.reopenMonth() else {
                vm.closeMonth()
                onBack()
            }
        }
    }
    AppScreenScaffold(title = "월 마감", onBack = onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(state.month.display(), style = MaterialTheme.typography.headlineMedium)
            Text(
                "다음 달 초에 관리책임자가 지난달을 확인하고 마감합니다. 마감하면 그달 입력이 잠기고, 현재고가 다음 달 시작재고가 됩니다.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            AppCard {
                Text(if (state.closed) "상태: 마감됨" else "상태: 진행 중", style = MaterialTheme.typography.titleMedium)
                Text("권한: ${if (state.role == UserRole.MANAGER) "관리책임자" else "담당자"}", style = MaterialTheme.typography.bodyMedium)
            }
            if (!state.closed) {
                PrimaryButton("이 달 마감하기", onClick = { confirming = true }, enabled = state.canClose)
            } else {
                GhostButton("마감 해제", onClick = { confirming = true }, enabled = state.canClose)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: AppUiState,
    vm: AppViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var workspaceDraft by remember(state.workspaceId) { mutableStateOf(state.workspaceId) }
    var workspacePassword by remember { mutableStateOf("") }
    var workspaceConfirm by remember { mutableStateOf("") }
    var currentManagerPassword by remember { mutableStateOf("") }
    var newManagerPassword by remember { mutableStateOf("") }
    var newManagerConfirm by remember { mutableStateOf("") }
    var users by remember { mutableStateOf<List<WorkspaceUser>?>(null) }
    var usersError by remember { mutableStateOf<String?>(null) }
    val mastersGuard = rememberMastersGuard(state, vm)
    var name by remember(state.staffName) { mutableStateOf(state.staffName) }
    var pin by remember { mutableStateOf("") }
    var oldPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var currentFactoryPassword by remember { mutableStateOf("") }
    var newFactoryPassword by remember { mutableStateOf("") }
    var newFactoryConfirm by remember { mutableStateOf("") }
    var joining by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf<String?>(null) }
    var confirmSeed by remember { mutableStateOf(false) }
    var bomPlan by remember { mutableStateOf<BomImport.Plan?>(null) }
    val savedLabels by vm.screenLabels.collectAsStateWithLifecycle()
    var labelTitle by remember(savedLabels) { mutableStateOf(savedLabels.title) }
    var labelMaterials by remember(savedLabels) { mutableStateOf(savedLabels.materials) }
    var labelProduction by remember(savedLabels) { mutableStateOf(savedLabels.production) }
    var labelReport by remember(savedLabels) { mutableStateOf(savedLabels.report) }
    var gradeGood by remember(state.gradeGood) { mutableStateOf(state.gradeGood.toString()) }
    var gradeNormal by remember(state.gradeNormal) { mutableStateOf(state.gradeNormal.toString()) }

    val exportXlsxLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val bytes = vm.exportXlsx()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                }
                vm.show("엑셀 파일을 저장했습니다")
            }.onFailure { vm.show("엑셀 저장 실패: ${it.message}") }
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val json = vm.exportJson()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                }
                vm.show("백업 파일을 저장했습니다")
            }.onFailure { vm.show("백업 실패: ${it.message}") }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.readText().orEmpty()
                }
                importText = text
            }.onFailure { vm.show("복원 실패: ${it.message}") }
        }
    }
    val bomImportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                }
                bomPlan = vm.planBomImport(bytes)
            }.onFailure { vm.show("엑셀을 읽지 못했습니다. .xlsx 파일인지 확인하세요") }
        }
    }

    AppScreenScaffold(title = "설정", onBack = onBack) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SectionTitle("공장")
                Text(
                    "같은 공장 사람은 같은 ID와 같은 암호를 씁니다. ID만 알면 들어올 수 없습니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                TextFieldPlain(workspaceDraft, { workspaceDraft = it }, "공장 ID")
                Spacer(Modifier.height(8.dp))
                PasswordField(workspacePassword, { workspacePassword = it }, "공장 암호")
                Spacer(Modifier.height(8.dp))
                PasswordField(workspaceConfirm, { workspaceConfirm = it }, "공장 암호 확인 (새 공장일 때)")
                Spacer(Modifier.height(8.dp))
                PrimaryButton(if (joining) "입장하는 중…" else "공장 전환", enabled = !joining) {
                    joining = true
                    vm.joinWorkspace(
                        workspaceDraft,
                        workspacePassword,
                        workspaceConfirm.ifBlank { null },
                        staffName = name
                    ) { err ->
                        joining = false
                        if (err == null) {
                            workspacePassword = ""
                            workspaceConfirm = ""
                        } else {
                            vm.show(err)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                GhostButton(
                    when {
                        !state.serverLinked -> "서버 미연결 · 공장 전환으로 다시 입장하세요"
                        state.syncing -> "서버와 맞추는 중…"
                        else -> "서버와 지금 맞추기"
                    },
                    enabled = state.serverLinked && !state.syncing
                ) { vm.syncNow() }
            }
            item {
                TextFieldPlain(name, { name = it }, "사용자 이름")
                Spacer(Modifier.height(8.dp))
                PrimaryButton("이름 저장") { vm.setStaffName(name) }
            }
            if (state.role == UserRole.MANAGER) {
                item { SectionTitle("화면 부제목") }
                item {
                    Text(
                        "공장 용도에 맞게 괄호 안 이름을 붙입니다. 예: 만능자재관리(물류), 자재(출하). 비우면 붙지 않습니다. 서버에 저장되어 이 공장 폰 모두 같아집니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    TextFieldPlain(labelTitle, { labelTitle = it.take(ScreenLabels.MAX) }, "만능자재관리( ) 예: 물류")
                    Spacer(Modifier.height(8.dp))
                    TextFieldPlain(labelMaterials, { labelMaterials = it.take(ScreenLabels.MAX) }, "자재( ) 예: 출하")
                    Spacer(Modifier.height(8.dp))
                    TextFieldPlain(labelProduction, { labelProduction = it.take(ScreenLabels.MAX) }, "생산( ) 예: 서열")
                    Spacer(Modifier.height(8.dp))
                    TextFieldPlain(labelReport, { labelReport = it.take(ScreenLabels.MAX) }, "실적( ) 예: 물류결산")
                    Spacer(Modifier.height(8.dp))
                    PrimaryButton("부제목 저장") {
                        vm.saveScreenLabels(ScreenLabels(labelTitle, labelMaterials, labelProduction, labelReport))
                    }
                }
            }
            item { SectionTitle("자재투입비율 기준") }
            item {
                Text(
                    "자재 사용금액 ÷ 단품생산금액. 좋음 이하이면 좋음, 보통 이하이면 보통, 그 위는 주의입니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                NumberField(gradeGood, { gradeGood = it }, "좋음 상한", suffix = "%", integer = true)
                Spacer(Modifier.height(8.dp))
                NumberField(gradeNormal, { gradeNormal = it }, "보통 상한", suffix = "%", integer = true)
                Spacer(Modifier.height(8.dp))
                PrimaryButton("비율 기준 저장", enabled = state.role.name == "MANAGER") {
                    val good = gradeGood.toIntOrNull()
                    val normal = gradeNormal.toIntOrNull()
                    if (good == null || normal == null) vm.show("퍼센트를 입력하세요")
                    else vm.setGradeBounds(good, normal)
                }
            }
            item { SectionTitle("권한") }
            item {
                val roleText = when {
                    state.role == UserRole.MANAGER -> "관리책임자"
                    state.canEditMasters && !state.canRecord -> "담당자 · 검색 · 기초정보 수정 가능"
                    state.canEditMasters -> "담당자 · 실적 입력 · 기초정보 수정 가능"
                    !state.canRecord -> "담당자 · 검색만"
                    else -> "담당자 · 실적 입력"
                }
                Text("지금 권한: $roleText", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (state.serverLinked) {
                        "서버에 연결된 폰은 서버 권한을 따릅니다. 입장은 모두 공장 암호만 씁니다. 실적 입력이 켜진 사람만 입고와 생산을 저장합니다. 담당자가 자재·단품·완제품을 추가·수정하려면 그때 관리자 암호를 넣습니다(1시간 유지)."
                    } else {
                        "서버에 연결되지 않은 폰입니다. 이 폰에서만 PIN으로 관리책임자 전환을 합니다. 기본 PIN 0000"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                if (!state.serverLinked && state.role == UserRole.MANAGER) {
                    GhostButton("담당자로 전환") { vm.switchToStaff() }
                    Spacer(Modifier.height(8.dp))
                    PasswordField(oldPin, { oldPin = it }, "현재 PIN")
                    Spacer(Modifier.height(8.dp))
                    PasswordField(newPin, { newPin = it }, "새 PIN (4~8자리)")
                    Spacer(Modifier.height(8.dp))
                    GhostButton("PIN 변경") {
                        vm.changePin(oldPin, newPin) { ok ->
                            vm.show(if (ok) "PIN을 변경했습니다" else "PIN을 확인하세요")
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
                if (state.serverLinked && state.role == UserRole.MANAGER) {
                    Text("관리자 암호", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (state.managerPasswordSet) {
                            "담당자가 자재·단품·완제품을 추가·수정할 때 넣는 암호입니다. 바꾸면 예전 암호로 열어 둔 담당자 수정은 닫힙니다."
                        } else {
                            "관리자 암호가 아직 없습니다. 정하기 전에는 담당자가 기초정보를 추가·수정할 수 없습니다. 공장 암호와 다른 암호를 정하세요."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state.managerPasswordSet) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.height(8.dp))
                    if (state.managerPasswordSet) {
                        PasswordField(currentManagerPassword, { currentManagerPassword = it }, "현재 관리자 암호")
                        Spacer(Modifier.height(8.dp))
                    }
                    PasswordField(newManagerPassword, { newManagerPassword = it }, "새 관리자 암호 (4자 이상)")
                    Spacer(Modifier.height(8.dp))
                    PasswordField(newManagerConfirm, { newManagerConfirm = it }, "새 관리자 암호 확인")
                    Spacer(Modifier.height(8.dp))
                    PrimaryButton(if (state.managerPasswordSet) "관리자 암호 변경" else "관리자 암호 정하기") {
                        vm.setManagerPassword(currentManagerPassword, newManagerPassword, newManagerConfirm) { err ->
                            if (err == null) {
                                currentManagerPassword = ""
                                newManagerPassword = ""
                                newManagerConfirm = ""
                            } else {
                                vm.show(err)
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("담당자 권한", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "화면마다 저장을 켜고 끕니다. 끈 화면은 보고 검색만 됩니다. 기초정보 수정은 관리자 암호 없이 자재·단품·완제품을 고치는 권한입니다. 처음 들어온 이름은 다섯 화면이 모두 꺼져 있어 검색만 됩니다. 마감·재고조사 승인·공장 암호는 관리책임자만 합니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    LaunchedEffect(state.workspaceId) {
                        vm.loadUsers { list, err ->
                            users = list
                            usersError = err
                        }
                    }
                    usersError?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    }
                    users.orEmpty().filter { it.isActive }.forEach { user ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(user.name, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    permitSummary(user),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (user.role != "MANAGER") {
                                    PermitSwitch("기초정보 수정", user.canEditMasters) { allow ->
                                        vm.setUserPermission(user.id, canEditMasters = allow) { err ->
                                            if (err == null) {
                                                users = users?.map {
                                                    if (it.id == user.id) it.copy(canEditMasters = allow) else it
                                                }
                                            }
                                        }
                                    }
                                    PermitSwitch("자재 입고", user.ops.inbound) { allow ->
                                        vm.setUserPermission(user.id, inbound = allow) { err ->
                                            if (err == null) users = users?.map {
                                                if (it.id == user.id) it.withOps(it.ops.copy(inbound = allow)) else it
                                            }
                                        }
                                    }
                                    PermitSwitch("반출 · 폐기", user.ops.materialOut) { allow ->
                                        vm.setUserPermission(user.id, materialOut = allow) { err ->
                                            if (err == null) users = users?.map {
                                                if (it.id == user.id) it.withOps(it.ops.copy(materialOut = allow)) else it
                                            }
                                        }
                                    }
                                    PermitSwitch("단품 생산실적", user.ops.production) { allow ->
                                        vm.setUserPermission(user.id, production = allow) { err ->
                                            if (err == null) users = users?.map {
                                                if (it.id == user.id) it.withOps(it.ops.copy(production = allow)) else it
                                            }
                                        }
                                    }
                                    PermitSwitch("출고 서열", user.ops.sequence) { allow ->
                                        vm.setUserPermission(user.id, sequence = allow) { err ->
                                            if (err == null) users = users?.map {
                                                if (it.id == user.id) it.withOps(it.ops.copy(sequence = allow)) else it
                                            }
                                        }
                                    }
                                    PermitSwitch("완성품 실적", user.ops.finished) { allow ->
                                        vm.setUserPermission(user.id, finished = allow) { err ->
                                            if (err == null) users = users?.map {
                                                if (it.id == user.id) it.withOps(it.ops.copy(finished = allow)) else it
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    GhostButton("사용자 목록 새로고침") {
                        vm.loadUsers { list, err ->
                            users = list
                            usersError = err
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
                if (state.role == UserRole.MANAGER) {
                    Text(
                        "공장 암호 변경. 바꾸면 다른 폰은 새 암호로 다시 입장해야 합니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    PasswordField(currentFactoryPassword, { currentFactoryPassword = it }, "현재 공장 암호")
                    Spacer(Modifier.height(8.dp))
                    PasswordField(newFactoryPassword, { newFactoryPassword = it }, "새 공장 암호 (4자 이상)")
                    Spacer(Modifier.height(8.dp))
                    PasswordField(newFactoryConfirm, { newFactoryConfirm = it }, "새 공장 암호 확인")
                    Spacer(Modifier.height(8.dp))
                    PrimaryButton("공장 암호 변경") {
                        vm.changeWorkspacePassword(
                            currentFactoryPassword,
                            newFactoryPassword,
                            newFactoryConfirm
                        ) { err ->
                            if (err == null) {
                                currentFactoryPassword = ""
                                newFactoryPassword = ""
                                newFactoryConfirm = ""
                            }
                        }
                    }
                } else if (!state.serverLinked) {
                    PasswordField(pin, { pin = it }, "관리책임자 PIN")
                    Spacer(Modifier.height(8.dp))
                    PrimaryButton("관리책임자로 전환") {
                        vm.switchToManager(pin) { ok ->
                            vm.show(if (ok) "관리책임자로 전환했습니다" else "PIN이 올바르지 않습니다")
                        }
                    }
                }
            }
            item { SectionTitle("백업") }
            item {
                Text("통신이 되면 서버에 맞춥니다. 통신이 약하면 이 폰에 쌓아 두었다가 「서버와 맞추기」를 누르세요. 퇴근 전 JSON 백업도 권장합니다.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                PrimaryButton("엑셀로 저장") {
                    val factory = state.workspaceId.ifBlank { "공장" }
                    exportXlsxLauncher.launch("자재관리-$factory-${state.month.value}.xlsx")
                }
                Spacer(Modifier.height(8.dp))
                PrimaryButton("백업 파일 내보내기") {
                    val factory = state.workspaceId.ifBlank { "공장" }
                    exportLauncher.launch("자재관리-$factory-${state.month.value}.json")
                }
                if (state.role == UserRole.MANAGER) {
                    Spacer(Modifier.height(8.dp))
                    GhostButton("백업 파일 가져오기") {
                        importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }
                }
            }
            if (state.mastersReachable) {
                item { SectionTitle("투입자재 엑셀") }
                item {
                    Text(
                        "「엑셀로 저장」한 파일의 BOM 시트에서 US만 고쳐 가져옵니다. 단품번호·자재번호로 맞추며, 파일에 있는 단품의 투입자재만 바뀝니다. 줄을 지우거나 US를 0으로 하면 그 자재가 빠집니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    GhostButton("투입자재 엑셀 가져오기") {
                        mastersGuard {
                            bomImportLauncher.launch(
                                arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/octet-stream", "*/*")
                            )
                        }
                    }
                }
            }
            if (state.role == UserRole.MANAGER) {
                item { SectionTitle("샘플") }
                item {
                    GhostButton("엑셀 샘플 데이터 다시 넣기") { confirmSeed = true }
                }
            }
            item {
                Text("버전 1.1.55 · 서버 동기화 · Material 3", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    importText?.let { text ->
        ConfirmDialog(
            title = "이 폰의 자료를 백업으로 바꿀까요?",
            text = "지금 이 폰에 있는 자료가 모두 백업 파일의 내용으로 바뀝니다. 서버에 이미 자료가 있는 공장이면, " +
                "서버와 맞출 때 기초정보만 올라가고 입출고와 실적은 서버 값으로 돌아갑니다.",
            confirm = "복원",
            onDismiss = { importText = null }
        ) { vm.importJson(text) }
    }

    if (confirmSeed) {
        AlertDialog(
            onDismissRequest = { confirmSeed = false },
            title = { Text("샘플 데이터를 다시 넣을까요?") },
            text = { Text("현재 입력한 내용이 모두 지워지고 APP 엑셀 샘플로 돌아갑니다. 이 폰에만 넣고, 서버에는 바로 올리지 않습니다.") },
            confirmButton = {
                TextButton({
                    confirmSeed = false
                    vm.reloadSample()
                }) { Text("다시 넣기") }
            },
            dismissButton = { TextButton({ confirmSeed = false }) { Text("취소") } }
        )
    }

    bomPlan?.let { plan ->
        val skippedText = if (plan.skipped.isEmpty()) "" else buildString {
            append("\n\n제외 ${plan.skipped.size}건\n")
            append(plan.skipped.take(6).joinToString("\n"))
            if (plan.skipped.size > 6) append("\n외 ${plan.skipped.size - 6}건")
        }
        val codes = plan.changes.map { it.productCode }
        val codeText = codes.take(15).joinToString(", ") { "NO.$it" } + if (codes.size > 15) " 외" else ""
        AlertDialog(
            onDismissRequest = { bomPlan = null },
            title = { Text(if (plan.changes.isEmpty()) "바뀔 투입자재가 없습니다" else "투입자재를 바꿀까요?") },
            text = {
                Text(
                    if (plan.changes.isEmpty()) {
                        "그대로인 단품 ${plan.unchangedProducts}개$skippedText"
                    } else {
                        "단품 ${plan.changes.size}개, 투입자재 ${plan.lineCount}줄로 바뀝니다.\n$codeText\n" +
                            "그대로인 단품 ${plan.unchangedProducts}개. 파일에 없는 단품은 건드리지 않습니다.$skippedText"
                    }
                )
            },
            confirmButton = {
                if (plan.changes.isEmpty()) {
                    TextButton({ bomPlan = null }) { Text("확인") }
                } else {
                    TextButton({
                        bomPlan = null
                        vm.applyBomImport(plan)
                    }) { Text("반영") }
                }
            },
            dismissButton = if (plan.changes.isEmpty()) null else {
                { TextButton({ bomPlan = null }) { Text("취소") } }
            }
        )
    }
}

private fun WorkspaceUser.withOps(next: kr.baraplt.material.data.OpsPermit) =
    copy(ops = next, canRecord = role == "MANAGER" || next.any)

private fun permitSummary(user: WorkspaceUser): String {
    if (user.role == "MANAGER") return "관리책임자"
    val on = buildList {
        if (user.canEditMasters) add("기초정보")
        if (user.ops.inbound) add("입고")
        if (user.ops.materialOut) add("반출·폐기")
        if (user.ops.production) add("생산")
        if (user.ops.sequence) add("서열")
        if (user.ops.finished) add("완성품")
    }
    return if (on.isEmpty()) "검색만" else on.joinToString(" · ")
}

@Composable
private fun PermitSwitch(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}
