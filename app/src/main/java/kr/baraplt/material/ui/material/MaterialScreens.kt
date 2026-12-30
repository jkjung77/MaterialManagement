package kr.baraplt.material.ui.material

import kr.baraplt.material.ui.components.rememberLeaveGuard
import kr.baraplt.material.ui.components.movementLabel
import kr.baraplt.material.ui.components.TwoCol
import kr.baraplt.material.ui.components.MovementEditDialog
import kr.baraplt.material.ui.components.MovementDeleteDialog
import kr.baraplt.material.ui.components.EDITABLE_MOVEMENT_TYPES
import kr.baraplt.material.ui.components.DateField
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kr.baraplt.material.data.entity.MaterialEntity
import kr.baraplt.material.data.entity.StockMovementEntity
import kr.baraplt.material.domain.BarcodeLookup
import kr.baraplt.material.domain.MaterialSnapshot
import kr.baraplt.material.ui.components.rememberBarcodeScan
import kr.baraplt.material.domain.MovementType
import kr.baraplt.material.domain.StockStatus
import kr.baraplt.material.domain.ItemMatch
import kr.baraplt.material.domain.CodeNo
import kr.baraplt.material.domain.formatMoney
import kr.baraplt.material.domain.formatQty
import kr.baraplt.material.domain.formatQtyExact
import kr.baraplt.material.domain.parseNumber
import kr.baraplt.material.ui.AppUiState
import kr.baraplt.material.ui.AppViewModel
import kr.baraplt.material.ui.ItemPhotoEdit
import kr.baraplt.material.ui.components.AppCard
import kr.baraplt.material.ui.components.AppListCard
import kr.baraplt.material.ui.components.AppScreenScaffold
import kr.baraplt.material.ui.components.AppSearchField
import kr.baraplt.material.ui.components.ItemPhotoEditor
import kr.baraplt.material.ui.components.ItemPhotoLarge
import kr.baraplt.material.ui.components.photoLeading
import kr.baraplt.material.ui.components.GhostButton
import kr.baraplt.material.ui.components.KeyValue
import kr.baraplt.material.ui.components.LockedBanner
import kr.baraplt.material.ui.components.NumberField
import kr.baraplt.material.ui.components.PrimaryButton
import kr.baraplt.material.ui.components.SectionTitle
import kr.baraplt.material.ui.components.StatusChip
import kr.baraplt.material.ui.components.TextFieldPlain
import kr.baraplt.material.ui.components.rememberMastersGuard

@Composable
fun MaterialListScreen(
    state: AppUiState,
    onOpen: (Long) -> Unit,
    onAdd: () -> Unit,
    canAdd: Boolean,
    onMessage: (String) -> Unit = {}
) {
    var query by rememberSaveable { mutableStateOf("") }
    val scan = rememberBarcodeScan(onError = onMessage) { code ->
        val hit = BarcodeLookup.pick(code, state.workspace?.materials.orEmpty(), { it.barcode }, { it.codeNo })
        if (hit != null) onOpen(hit.id) else {
            query = code
            onMessage("바코드 $code 자재를 찾지 못했습니다")
        }
    }
    var onlyAlert by rememberSaveable { mutableStateOf(false) }
    val items = state.workspace?.materials.orEmpty()
        .filter { if (!onlyAlert) true else it.status != StockStatus.OK }
        .filter {
            ItemMatch.matches(it.codeNo, it.name, query, it.barcode)
        }
    AppScreenScaffold(
        title = "자재",
        floatingActionButton = {
            if (canAdd) {
                FloatingActionButton(onClick = onAdd) {
                    Icon(Icons.Default.Add, contentDescription = "추가")
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            AppSearchField(query, { query = it }, "자재명 / 번호 / 바코드", onScan = scan)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = !onlyAlert, onClick = { onlyAlert = false }, label = { Text("전체 ${state.workspace?.materials?.size ?: 0}") })
                FilterChip(selected = onlyAlert, onClick = { onlyAlert = true }, label = { Text("경보 ${state.workspace?.materials?.count { it.status != StockStatus.OK } ?: 0}") })
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 88.dp)) {
                if (items.isEmpty()) {
                    item {
                        Text(
                            when {
                                state.workspace?.materials.isNullOrEmpty() -> "등록된 자재가 없습니다. 오른쪽 아래 + 로 추가하세요."
                                onlyAlert && query.isBlank() -> "안전재고 이하인 자재가 없습니다."
                                else -> "찾는 자재가 없습니다."
                            },
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                items(items, key = { it.id }) { m ->
                    MaterialRow(state.workspaceId, state.photoEpoch, m) { onOpen(m.id) }
                }
            }
        }
    }
}

@Composable
private fun MaterialRow(workspaceId: String, epoch: Int, m: MaterialSnapshot, onClick: () -> Unit) {
    AppListCard(
        title = "NO.${m.codeNo}  ${m.name}",
        subtitle = "현재고 ${formatQty(m.current)} ${m.unit} · 단가 ${formatMoney(m.unitPrice)}원 · 필요 ${formatQty(m.planNeed)}",
        onClick = onClick,
        leading = photoLeading(workspaceId, "material", m.codeNo, epoch),
        trailing = { StatusChip(m.status) }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MaterialDetailScreen(
    state: AppUiState,
    vm: AppViewModel,
    materialId: Long,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onInbound: () -> Unit,
    onScrap: () -> Unit
) {
    val guard = rememberMastersGuard(state, vm)
    var confirmDelete by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<StockMovementEntity?>(null) }
    var deleting by remember { mutableStateOf<StockMovementEntity?>(null) }
    val m = state.workspace?.materials?.firstOrNull { it.id == materialId }
    val lines = (state.workspace?.movements.orEmpty() + state.workspace?.madeRows.orEmpty())
        .filter { it.materialId == materialId && it.type in EDITABLE_MOVEMENT_TYPES }
        .sortedWith(compareByDescending<StockMovementEntity> { it.occurredOn }.thenByDescending { it.id })
    AppScreenScaffold(title = m?.name ?: "자재", onBack = onBack) { padding ->
        if (m == null) {
            Text("자재를 찾을 수 없습니다", Modifier.padding(padding).padding(16.dp))
            return@AppScreenScaffold
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (state.closed) item { LockedBanner(true) }
            item {
                AppCard {
                    ItemPhotoLarge(state.workspaceId, "material", m.codeNo, state.photoEpoch)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("NO.${m.codeNo}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                            Text(m.name, style = MaterialTheme.typography.titleLarge)
                        }
                        StatusChip(m.status)
                    }
                    Spacer(Modifier.height(12.dp))
                    KeyValue("현재고", "${formatQty(m.current)} ${m.unit}")
                    KeyValue("계획 필요수량", "${formatQty(m.planNeed)} ${m.unit}")
                    KeyValue("시작재고", formatQty(m.opening))
                    KeyValue("입고", formatQty(m.inbound))
                    if (m.makers.isNotEmpty()) KeyValue("자체생산 입고", formatQty(m.made))
                    KeyValue("생산투입", formatQty(m.usage))
                    KeyValue("반출", formatQty(m.outbound))
                    KeyValue("폐기", formatQty(m.scrap))
                    KeyValue("조정", formatQty(m.adjust))
                    KeyValue("안전재고", formatQty(m.safetyStock))
                    KeyValue("리드타임", "${m.leadTimeDays}일")
                    KeyValue("단가", "${formatMoney(m.unitPrice)}원 / ${m.unit}")
                    if (m.barcode.isNotBlank()) KeyValue("바코드", m.barcode)
                    if (m.packUnit.isNotBlank()) KeyValue("포장단위", m.packUnit)
                    KeyValue("입고금액", "${formatMoney(m.purchaseAmount)}원")
                    KeyValue("사용금액", "${formatMoney(m.usageAmount)}원")
                }
            }
            item {
                TwoCol {
                    PrimaryButton("입고", Modifier.weight(1f), onClick = onInbound)
                    GhostButton("폐기 / 반출", Modifier.weight(1f), onClick = onScrap)
                }
            }
            item { SectionTitle("${state.month.display()} 입고 · 폐기 · 반출") }
            item {
                Text(
                    "잘못 넣은 수량은 아래 줄에서 고칩니다. 이름·단가·시작재고는 「기초정보 수정」에서 고칩니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (m.makers.isNotEmpty()) item { MadeNotice(m) }
            if (lines.isEmpty()) {
                item { Text("이달 입고·폐기·반출이 없습니다.", style = MaterialTheme.typography.bodyMedium) }
            }
            items(lines, key = { "mv-${it.id}" }) { mv ->
                val label = if (mv.id < 0) "자체생산 입고" else movementLabel(mv.type)
                AppCard {
                    Text("$label  ${formatQty(mv.qty)} ${m.unit}", style = MaterialTheme.typography.titleMedium)
                    Text(mv.occurredOn, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (mv.note.isNotBlank()) {
                        Text(mv.note, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (mv.id > 0 && state.canEditMovement(mv.type, mv.note)) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { editing = mv },
                                modifier = Modifier.weight(1f)
                            ) { Text("수정") }
                            OutlinedButton(
                                onClick = { deleting = mv },
                                modifier = Modifier.weight(1f)
                            ) { Text("삭제") }
                        }
                    }
                }
            }
            if (state.mastersReachable) {
                item {
                    GhostButton("기초정보 수정", onClick = onEdit)
                    Spacer(Modifier.height(8.dp))
                    GhostButton("자재 삭제") { guard { confirmDelete = true } }
                }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("이 자재를 삭제할까요?") },
            text = { Text("이름이나 단가만 바꾸면 「기초정보 수정」을 쓰면 됩니다. 입고나 단품에 쓰인 자재는 지울 수 없습니다.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.deleteMaterial(materialId) { ok -> if (ok) onBack() }
                }) { Text("삭제") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("취소") }
            }
        )
    }
    editing?.let { line ->
        MovementEditDialog(line, m?.unit.orEmpty(), state.month, onDismiss = { editing = null }) { qty, date, note ->
            vm.replaceMovement(line, qty, date, note)
        }
    }
    deleting?.let { line ->
        MovementDeleteDialog(line, m?.name.orEmpty(), m?.unit.orEmpty(), onDismiss = { deleting = null }) {
            vm.deleteMovement(line)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MaterialEditScreen(
    state: AppUiState,
    vm: AppViewModel,
    existingId: Long?,
    onBack: () -> Unit
) {
    // 고치는 동안 서버와 맞추면 목록이 바뀐다. 처음 연 내용을 기준으로 삼는다.
    val existing = remember(existingId) { state.workspace?.materials?.firstOrNull { it.id == existingId } }
    var code by remember { mutableStateOf(existing?.codeNo?.toString().orEmpty()) }
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var barcode by remember { mutableStateOf(existing?.barcode.orEmpty()) }
    var unit by remember { mutableStateOf(existing?.unit ?: "ea") }
    var pack by remember { mutableStateOf(existing?.packUnit.orEmpty()) }
    var price by remember { mutableStateOf(existing?.unitPrice?.let { if (it == 0.0) "" else formatQtyExact(it) }.orEmpty()) }
    var safety by remember { mutableStateOf(existing?.safetyStock?.let { if (it == 0.0) "" else formatQtyExact(it) }.orEmpty()) }
    var lead by remember { mutableStateOf(existing?.leadTimeDays?.takeIf { it > 0 }?.toString().orEmpty()) }
    var opening by remember { mutableStateOf(existing?.opening?.let { if (it == 0.0) "" else formatQtyExact(it) }.orEmpty()) }
    var pendingPhoto by remember { mutableStateOf<ByteArray?>(null) }
    var photoRemoved by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val guard = rememberMastersGuard(state, vm)
    fun draft() = MaterialEntity(
        id = existing?.id ?: 0,
        codeNo = parseNumber(code)?.toInt() ?: 0,
        name = name.trim(),
        unit = unit,
        packUnit = pack.trim(),
        unitPrice = parseNumber(price) ?: 0.0,
        safetyStock = parseNumber(safety) ?: 0.0,
        leadTimeDays = parseNumber(lead)?.toInt() ?: 0,
        barcode = barcode.trim().uppercase()
    )
    val opened = remember { draft() }
    val openedOpening = remember { parseNumber(opening) ?: 0.0 }
    val form = listOf(name, barcode, unit, pack, price, safety, lead, opening)
    val first = remember { form }
    val leave = rememberLeaveGuard(form != first || pendingPhoto != null || photoRemoved, onBack)
    LaunchedEffect(existingId, existing) {
        if (existing == null && existingId == null && code.isEmpty()) {
            code = vm.nextMaterialNo().toString()
        }
    }
    AppScreenScaffold(title = if (existing == null) "자재 등록" else "자재 수정", onBack = leave) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { NumberField(code, { code = it }, "자재번호 (1~${CodeNo.MAX})", integer = true) }
            item { TextFieldPlain(name, { name = it }, "자재명(품목)") }
            item { TextFieldPlain(barcode, { barcode = it.trim().uppercase() }, "바코드 (예: VN05L)") }
            item {
                Text("단위", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (listOf("ea", "kg", "m", "roll") + listOfNotNull(existing?.unit?.takeIf { it.isNotBlank() })).distinct().forEach { u ->
                        FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(u) })
                    }
                }
            }
            item { TextFieldPlain(pack, { pack = it }, "포장단위 (선택)") }
            item { NumberField(price, { price = it }, "단위당 단가", suffix = "원") }
            item { NumberField(safety, { safety = it }, "안전재고", suffix = unit) }
            item { NumberField(lead, { lead = it }, "리드타임", suffix = "일", integer = true) }
            item { NumberField(
                    opening,
                    { opening = it },
                    if (state.closed) "이달 시작재고 (마감된 달)" else "이달 시작재고",
                    enabled = !state.closed,
                    suffix = unit,
                    allowNegative = true
                ) }
            item {
                ItemPhotoEditor(
                    workspaceId = state.workspaceId,
                    kind = "material",
                    savedCode = existing?.codeNo,
                    epoch = state.photoEpoch,
                    pending = pendingPhoto,
                    removed = photoRemoved,
                    enabled = state.mastersReachable,
                    onPicked = {
                        pendingPhoto = it
                        photoRemoved = false
                    },
                    onRemove = {
                        pendingPhoto = null
                        photoRemoved = true
                    },
                    onError = { vm.show(it) }
                )
            }
            item {
                PrimaryButton("저장", onClick = {
                    val no = parseNumber(code)?.toInt()
                    if (no == null || !CodeNo.valid(no)) {
                        vm.show("자재번호는 1~${CodeNo.MAX}입니다")
                        return@PrimaryButton
                    }
                    if (name.isBlank()) {
                        vm.show("자재명을 입력하세요")
                        return@PrimaryButton
                    }
                    if (saving) return@PrimaryButton
                    guard {
                        saving = true
                        scope.launch {
                            val ok = vm.saveMaterial(
                                draft(),
                                // 비우면 0으로 고친 것이다. 새 자재에서 비우면 시작재고를 만들지 않는다.
                                opening = if (existing == null) parseNumber(opening) else (parseNumber(opening) ?: 0.0).takeIf { it != openedOpening },
                                photo = ItemPhotoEdit("material", existing?.codeNo, no, pendingPhoto, photoRemoved),
                                opened = opened.takeIf { existing != null }
                            )
                            if (ok) onBack() else saving = false
                        }
                    }
                }, enabled = state.mastersReachable && !saving)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MovementScreen(
    state: AppUiState,
    vm: AppViewModel,
    typeName: String,
    presetMaterialId: Long?,
    onBack: () -> Unit
) {
    val types = if (typeName == "SCRAP") listOf(MovementType.SCRAP, MovementType.OUTBOUND) else listOf(MovementType.INBOUND)
    val materials = state.workspace?.materials.orEmpty()
    var type by remember { mutableStateOf(types.first()) }
    var materialId by remember { mutableStateOf(presetMaterialId) }
    var qty by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(vm.todayInMonth()) }
    var materialQuery by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(presetMaterialId, materials.map { it.id }) {
        if (materialId == null || materials.none { it.id == materialId }) {
            materialId = presetMaterialId?.takeIf { id -> materials.any { it.id == id } }
                ?: materials.firstOrNull()?.id
        }
    }
    val selected = materials.firstOrNull { it.id == materialId }
    val listState = rememberLazyListState()
    val unsaved = rememberLeaveGuard(qty.isNotBlank() && !saving, onBack)
    val scan = rememberBarcodeScan(onError = vm::show) { code ->
        val hit = BarcodeLookup.pick(code, materials, { it.barcode }, { it.codeNo })
        materialQuery = if (hit != null) "" else code
        if (hit != null) materialId = hit.id else vm.show("바코드 $code 자재를 찾지 못했습니다")
    }
    LaunchedEffect(materialId) {
        listState.animateScrollToItem(0)
    }
    val shown = materials.filter { ItemMatch.matches(it.codeNo, it.name, materialQuery, it.barcode) }
    val canSave = if (typeName == "INBOUND") state.canSaveInbound else state.canSaveMaterialOut
    AppScreenScaffold(title = if (typeName == "INBOUND") "자재 입고" else "폐기 / 반출", onBack = unsaved) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (state.closed) item { LockedBanner(true) }
            if (!state.closed && !canSave) {
                item { Text("이 화면은 볼 수 있고, 저장은 되지 않습니다.", style = MaterialTheme.typography.bodyMedium) }
            }
            if (types.size > 1) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        types.forEach { t ->
                            FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.label) })
                        }
                    }
                }
            }
            item { AppSearchField(materialQuery, { materialQuery = it }, "자재명 / 번호 / 바코드", onScan = scan) }
            // 찾는 중에는 결과를 검색칸 바로 아래에 보인다.
            if (materialQuery.isNotBlank()) {
                if (shown.isEmpty()) {
                    item { Text("찾는 자재가 없습니다.", style = MaterialTheme.typography.bodyMedium) }
                }
                items(shown, key = { "find-${it.id}" }) { m ->
                    MaterialPick(m, m.id == materialId) {
                        materialId = m.id
                        materialQuery = ""
                    }
                }
                return@LazyColumn
            }
            if (selected != null) {
                item {
                    Text(
                        "선택: NO.${selected.codeNo}  ${selected.name} · 현재고 ${formatQty(selected.current)} ${selected.unit}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (typeName == "INBOUND" && selected != null && selected.makers.isNotEmpty()) item { MadeNotice(selected) }
            item { NumberField(qty, { qty = it }, "수량", suffix = selected?.unit) }
            item { DateField(date, { date = it }, state.month, "일자") }
            item { TextFieldPlain(note, { note = it }, "메모") }
            item {
                PrimaryButton("반영", onClick = {
                    val q = parseNumber(qty)
                    val id = materialId
                    when {
                        saving -> Unit
                        materials.isEmpty() -> vm.show("먼저 자재를 등록하세요")
                        id == null -> vm.show("자재를 선택하세요")
                        q == null || q <= 0.0 -> vm.show("수량은 0보다 크게 입력하세요")
                        else -> {
                            saving = true
                            vm.addMovement(id, type, q, date, note.trim()) { ok ->
                                if (ok) onBack() else saving = false
                            }
                        }
                    }
                }, enabled = canSave && !saving)
            }
            item { SectionTitle("자재 선택") }
            if (materials.isEmpty()) {
                item {
                    Text(
                        "등록된 자재가 없습니다. 자재 탭에서 품목을 먼저 등록하세요.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            items(materials, key = { it.id }) { m ->
                MaterialPick(m, m.id == materialId) { materialId = m.id }
            }
        }
    }
}

@Composable
private fun MadeNotice(m: MaterialSnapshot) {
    Text(
        "단품 ${m.makers.joinToString(", ")} 생산분은 저절로 입고됩니다. 생산한 수량을 입고로 또 넣지 마세요. 고칠 때는 생산실적에서 고칩니다.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.primary
    )
}

@Composable
private fun MaterialPick(m: MaterialSnapshot, selected: Boolean, onClick: () -> Unit) {
    AppListCard(
        title = "NO.${m.codeNo}  ${m.name}",
        subtitle = "현재고 ${formatQty(m.current)} ${m.unit}",
        onClick = onClick,
        trailing = { if (selected) Text("선택됨", color = MaterialTheme.colorScheme.primary) }
    )
}
