package kr.baraplt.material.ui.finished

import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Row
import kr.baraplt.material.domain.formatInt
import kr.baraplt.material.ui.components.rememberLeaveGuard
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kr.baraplt.material.data.entity.FinishedGoodEntity
import kr.baraplt.material.domain.BarcodeLookup
import kr.baraplt.material.domain.FinishedSearch
import kr.baraplt.material.domain.ItemMatch
import kr.baraplt.material.domain.CodeNo
import kr.baraplt.material.domain.formatMoney
import kr.baraplt.material.domain.formatQtyExact
import kr.baraplt.material.domain.parseNumber
import kr.baraplt.material.ui.AppUiState
import kr.baraplt.material.ui.AppViewModel
import kr.baraplt.material.ui.components.AppCard
import kr.baraplt.material.ui.components.AppScreenScaffold
import kr.baraplt.material.ui.components.AppSearchField
import kr.baraplt.material.ui.components.GhostButton
import kr.baraplt.material.ui.components.KeyValue
import kr.baraplt.material.ui.components.NumberField
import kr.baraplt.material.ui.components.PrimaryButton
import kr.baraplt.material.ui.components.SectionTitle
import kr.baraplt.material.ui.components.TextFieldPlain
import kr.baraplt.material.ui.components.rememberBarcodeScan
import kr.baraplt.material.ui.components.rememberMastersGuard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinishedListScreen(
    state: AppUiState,
    vm: AppViewModel,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (Long) -> Unit,
    onOutput: () -> Unit = {}
) {
    var query by remember { mutableStateOf("") }
    val products = state.workspace?.products.orEmpty()
    val placeNames = state.workspace?.sequencePlaces.orEmpty().associate { it.id to it.name }
    val all = state.workspace?.finished.orEmpty()
    val finished = all.filter { item ->
        FinishedSearch.matches(
            item.codeNo,
            item.name,
            item.barcode,
            FinishedSearch.partsOf(item, products, placeNames),
            query
        )
    }
    val scan = rememberBarcodeScan(onError = vm::show) { code ->
        val hit = BarcodeLookup.pick(code, all, { it.barcode }, { it.codeNo })
        if (hit != null && state.mastersReachable) onEdit(hit.id) else query = code
    }
    AppScreenScaffold(
        title = "완제품 · 월계획",
        onBack = onBack,
        actions = {
            if (state.mastersReachable) {
                IconButton(onAdd) { Icon(Icons.Default.Add, contentDescription = "추가") }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            Text(
                "이름을 누르면 구성 단품·단품지원·월계획을 넣고 고칩니다. 구성 단품은 빠질 서열장을 같이 고릅니다.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)
            )
            GhostButton("완성품 실적 입력", onClick = onOutput)
            Spacer(Modifier.height(8.dp))
            AppSearchField(query, { query = it }, "완제품명 / 번호 / 바코드 / 구성 단품", onScan = scan)
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
            if (finished.isEmpty()) {
                item {
                    Text(
                        if (all.isEmpty()) "등록된 완제품이 없습니다. 위의 + 로 추가하세요." else "찾는 완제품이 없습니다.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            items(finished, key = { it.id }) { f ->
                AppCard(onClick = if (state.mastersReachable) ({ onEdit(f.id) }) else null) {
                    Text("NO.${f.codeNo}  ${f.name}", style = MaterialTheme.typography.titleMedium)
                    if (f.barcode.isNotBlank()) KeyValue("바코드", f.barcode)
                    KeyValue("월 생산계획", formatInt(f.monthPlan))
                    KeyValue("이달 실적", "${formatInt(f.produced)} · ${formatMoney(f.salesAmount)}원")
                }
            }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FinishedEditScreen(
    state: AppUiState,
    vm: AppViewModel,
    existingId: Long?,
    onBack: () -> Unit
) {
    var confirmDelete by remember { mutableStateOf(false) }
    // 고치는 동안 서버와 맞추면 목록이 바뀐다. 처음 연 내용을 기준으로 삼는다.
    val existing = remember(existingId) { state.workspace?.finished?.firstOrNull { it.id == existingId } }
    val products = state.workspace?.products.orEmpty()
    var code by remember { mutableStateOf(existing?.codeNo?.toString().orEmpty()) }
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var barcode by remember { mutableStateOf(existing?.barcode.orEmpty()) }
    var price by remember { mutableStateOf(existing?.sellPrice?.takeIf { it > 0 }?.let(::formatQtyExact).orEmpty()) }
    var plan by remember { mutableStateOf(existing?.monthPlan?.takeIf { it > 0 }?.toString().orEmpty()) }
    var productQuery by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val selected = remember {
        mutableStateListOf<CompPick>().also { list ->
            existing?.productIds?.forEachIndexed { index, id ->
                list.add(CompPick(id, existing.placeIds.getOrNull(index) ?: 0L))
            }
        }
    }
    val supportSelected = remember {
        mutableStateListOf<Long>().also { it.addAll(existing?.supportIds.orEmpty()) }
    }
    var supportQuery by remember { mutableStateOf("") }
    fun draft() = FinishedGoodEntity(
        id = existing?.id ?: 0,
        codeNo = parseNumber(code)?.toInt() ?: 0,
        name = name.trim(),
        sellPrice = parseNumber(price) ?: 0.0,
        barcode = barcode.trim().uppercase()
    )
    fun parts() = selected.map { pick ->
        val idx = existing?.productIds?.indexOf(pick.productId) ?: -1
        Triple(pick.productId, if (idx >= 0) existing!!.qtyAt(idx) else 1, pick.placeId)
    }
    fun helps() = supportSelected.map { id ->
        val idx = existing?.supportIds?.indexOf(id) ?: -1
        id to if (idx >= 0) existing!!.supportQtyAt(idx) else 1
    }
    val opened = remember { draft() }
    val openedParts = remember { parts() }
    val openedHelps = remember { helps() }
    val openedPlan = remember { parseNumber(plan)?.toInt() ?: 0 }
    val guard = rememberMastersGuard(state, vm)
    val addScan = rememberBarcodeScan(onError = vm::show) { code ->
        val hit = BarcodeLookup.pick(code, products, { it.barcode }, { it.codeNo })
        if (hit != null) {
            if (selected.none { it.productId == hit.id }) {
                if (selected.size < 30) selected.add(CompPick(hit.id, 0L))
                else vm.show("구성 단품은 30개까지입니다")
            }
            productQuery = ""
        } else {
            productQuery = code
            vm.show("바코드 $code 단품을 찾지 못했습니다")
        }
    }
    val supportScan = rememberBarcodeScan(onError = vm::show) { code ->
        val hit = BarcodeLookup.pick(code, products, { it.barcode }, { it.codeNo })
        if (hit != null) {
            if (hit.id !in supportSelected) {
                if (supportSelected.size < 30) supportSelected.add(hit.id)
                else vm.show("단품지원은 30개까지입니다")
            }
            supportQuery = ""
        } else {
            supportQuery = code
            vm.show("바코드 $code 단품을 찾지 못했습니다")
        }
    }
    val form = listOf(name, barcode, price, plan) + selected.map { "$it" } + supportSelected.map { "$it" }
    val first = remember { form }
    val leave = rememberLeaveGuard(form != first, onBack)
    LaunchedEffect(existingId) {
        if (existing == null && code.isEmpty()) code = vm.nextFinishedNo().toString()
    }
    AppScreenScaffold(title = if (existing == null) "완제품 등록" else "완제품 수정", onBack = leave) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { NumberField(code, { code = it }, "완제품번호 (1~${CodeNo.MAX})", integer = true) }
            item { TextFieldPlain(name, { name = it }, "완제품명(Item)") }
            item { TextFieldPlain(barcode, { barcode = it.trim().uppercase() }, "바코드 (예: FG12)") }
            item { NumberField(price, { price = it }, "완제품 판매단가", suffix = "원") }
            item { NumberField(
                    plan,
                    { plan = it },
                    if (state.closed) "이달 생산계획 (마감된 달)" else "이달 생산계획",
                    enabled = !state.closed,
                    integer = true
                ) }
            item { SectionTitle("구성 단품 (최대 30) · 선택 ${selected.size}") }
            item {
                Text(
                    "고른 구성 단품만 보입니다. 단품마다 빠질 서열장을 고르세요. 빼려면 오른쪽 ✕를 누르세요.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            items(selected.size, key = { "sel-${selected[it].productId}" }) { index ->
                val pick = selected[index]
                val p = products.firstOrNull { it.id == pick.productId }
                val places = state.workspace?.sequencePlaces.orEmpty()
                AppCard {
                    PickedRow(if (p != null) "NO.${p.codeNo} ${p.name}" else "단품 ${pick.productId}") {
                        selected.removeAt(index)
                    }
                    if (places.isEmpty()) {
                        Text(
                            "서열장이 없습니다. 더보기 → 서열장에서 먼저 추가하세요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else {
                        FlowRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(0.dp)
                        ) {
                            places.forEach { place ->
                                FilterChip(
                                    selected = pick.placeId == place.id,
                                    onClick = { selected[index] = pick.copy(placeId = place.id) },
                                    label = { Text(place.name) }
                                )
                            }
                        }
                        if (places.none { it.id == pick.placeId }) {
                            Text(
                                "빠질 서열장을 고르세요",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
            item {
                AppSearchField(
                    productQuery,
                    { productQuery = it },
                    "단품명 / 번호 / 바코드",
                    onScan = addScan
                )
            }
            if (productQuery.isBlank()) {
                item { Text("단품명·번호·바코드로 찾아 추가합니다.", style = MaterialTheme.typography.bodyMedium) }
            } else {
                val shown = products.filter { p ->
                    selected.none { it.productId == p.id } &&
                        ItemMatch.matches(p.codeNo, p.name, productQuery, p.barcode)
                }
                if (shown.isEmpty()) {
                    item { Text("찾는 단품이 없습니다.", style = MaterialTheme.typography.bodyMedium) }
                }
                items(shown, key = { it.id }) { p ->
                    FilterChip(
                        selected = false,
                        onClick = {
                            if (selected.size < 30) {
                                selected.add(CompPick(p.id, 0L))
                                productQuery = ""
                            } else vm.show("구성 단품은 30개까지입니다")
                        },
                        label = { Text("NO.${p.codeNo} ${p.name}") },
                        leadingIcon = { Icon(Icons.Default.Add, contentDescription = "추가") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            item { SectionTitle("단품지원 (최대 30) · 선택 ${supportSelected.size}") }
            item {
                Text(
                    "완성품 실적에 단품판매단가가 판매금액에 더해집니다. 재고는 단품출고(서열) 화면의 지원으로 넣습니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            items(supportSelected.toList(), key = { "sup-$it" }) { id ->
                val p = products.firstOrNull { it.id == id }
                AppCard {
                    PickedRow(if (p != null) "NO.${p.codeNo} ${p.name}" else "단품 $id") { supportSelected.remove(id) }
                }
            }
            item {
                AppSearchField(
                    supportQuery,
                    { supportQuery = it },
                    "단품지원 검색 / 바코드",
                    onScan = supportScan
                )
            }
            if (supportQuery.isNotBlank()) {
                val shown = products.filter {
                    it.id !in supportSelected && ItemMatch.matches(it.codeNo, it.name, supportQuery, it.barcode)
                }
                if (shown.isEmpty()) {
                    item { Text("찾는 단품이 없습니다.", style = MaterialTheme.typography.bodyMedium) }
                }
                items(shown, key = { "supadd-${it.id}" }) { p ->
                    FilterChip(
                        selected = false,
                        onClick = {
                            if (supportSelected.size < 30) {
                                supportSelected.add(p.id)
                                supportQuery = ""
                            } else vm.show("단품지원은 30개까지입니다")
                        },
                        label = { Text("NO.${p.codeNo} ${p.name}") },
                        leadingIcon = { Icon(Icons.Default.Add, contentDescription = "추가") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            item {
                PrimaryButton("저장", onClick = {
                    val no = parseNumber(code)?.toInt()
                    if (no == null || !CodeNo.valid(no) || name.isBlank()) {
                        vm.show("번호(1~${CodeNo.MAX})와 완제품명을 확인하세요")
                        return@PrimaryButton
                    }
                    if (saving) return@PrimaryButton
                    guard {
                        saving = true
                        vm.saveFinished(
                            draft(),
                            parts().takeIf { existing == null || it != openedParts },
                            if (existing == null) parseNumber(plan)?.toInt() else (parseNumber(plan)?.toInt() ?: 0).takeIf { it != openedPlan },
                            helps().takeIf { existing == null || it != openedHelps },
                            opened = opened.takeIf { existing != null }
                        ) { ok -> if (ok) onBack() else saving = false }
                    }
                }, enabled = state.mastersReachable && !saving)
            }
            if (existing != null && state.mastersReachable) {
                item {
                    GhostButton("완제품 삭제") { guard { confirmDelete = true } }
                }
            }
        }
    }
    if (confirmDelete && existing != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("이 완제품을 삭제할까요?") },
            text = { Text("구성과 월계획도 함께 지워집니다.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.deleteFinished(existing.id) { ok -> if (ok) onBack() }
                }) { Text("삭제") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("취소") }
            }
        )
    }
}

private data class CompPick(val productId: Long, val placeId: Long)

@Composable
private fun PickedRow(title: String, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        IconButton(onClick = onRemove) { Icon(Icons.Default.Close, contentDescription = "빼기") }
    }
}
