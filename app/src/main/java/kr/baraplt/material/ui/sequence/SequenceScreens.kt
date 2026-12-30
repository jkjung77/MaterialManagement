package kr.baraplt.material.ui.sequence

import androidx.compose.material3.FilterChip
import kr.baraplt.material.domain.formatInt
import kr.baraplt.material.ui.components.rememberMastersGuard
import kr.baraplt.material.ui.components.PrimaryButton
import kr.baraplt.material.ui.components.KeyValue
import kr.baraplt.material.ui.components.EntryDialog
import kr.baraplt.material.ui.components.GhostButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

import kr.baraplt.material.domain.BarcodeLookup
import kr.baraplt.material.domain.ItemMatch
import kr.baraplt.material.domain.formatMoney
import kr.baraplt.material.domain.parseCount
import kr.baraplt.material.domain.shortItemName
import kr.baraplt.material.ui.AppUiState
import kr.baraplt.material.ui.AppViewModel
import kr.baraplt.material.ui.components.AppCard
import kr.baraplt.material.ui.components.AppListCard
import kr.baraplt.material.ui.components.AppScreenScaffold
import kr.baraplt.material.ui.components.AppSearchField
import kr.baraplt.material.ui.components.DayGrid
import kr.baraplt.material.ui.components.LockedBanner
import kr.baraplt.material.ui.components.MonthSwitcher
import kr.baraplt.material.ui.components.NumberField
import kr.baraplt.material.ui.components.SectionTitle
import kr.baraplt.material.ui.components.TextFieldPlain
import kr.baraplt.material.ui.components.rememberBarcodeScan

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SequenceShipScreen(
    state: AppUiState,
    vm: AppViewModel,
    onBack: () -> Unit,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    startProduct: Long = 0,
    startPlace: Long = 0
) {
    val places = state.workspace?.sequencePlaces.orEmpty()
    val products = state.workspace?.products.orEmpty()
    var placeId by remember { mutableStateOf(startPlace.takeIf { it != 0L } ?: places.firstOrNull()?.id) }
    LaunchedEffect(places) {
        if (places.none { it.id == placeId }) placeId = places.firstOrNull()?.id
    }
    val place = places.firstOrNull { it.id == placeId }
    var query by remember { mutableStateOf("") }
    val filtered = products.filter { ItemMatch.matches(it.codeNo, it.name, query, it.barcode) }
    var productId by remember { mutableStateOf(startProduct.takeIf { it != 0L } ?: products.firstOrNull()?.id) }
    LaunchedEffect(products) {
        if (products.none { it.id == productId }) productId = products.firstOrNull()?.id
    }
    val guard = rememberMastersGuard(state, vm)
    var selectedDay by remember { mutableStateOf<Int?>(null) }
    var inboundText by remember { mutableStateOf("") }
    var releaseText by remember { mutableStateOf("") }
    var supportText by remember { mutableStateOf("") }
    var defectText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }
    val product = products.firstOrNull { it.id == productId }
    val placeLine = product?.places?.firstOrNull { it.placeId == placeId }
    var editingBasics by remember { mutableStateOf(false) }
    val scan = rememberBarcodeScan(onError = vm::show) { code ->
        val hit = BarcodeLookup.pick(code, products, { it.barcode }, { it.codeNo })
        query = if (hit != null) "" else code
        if (hit != null) productId = hit.id else vm.show("바코드 $code 단품을 찾지 못했습니다")
    }
    val days = state.month.dayCount()
    val listState = rememberLazyListState()
    val rows = state.workspace?.sequenceDays
        ?.filter { it.placeId == placeId && it.productId == productId }
        .orEmpty()
    val byDay = rows.associateBy { it.workDate.takeLast(2).toIntOrNull() }
    val markedByDay = byDay.mapNotNull { (day, row) ->
        if (day == null) return@mapNotNull null
        val shown = when {
            row.inbound > 0 -> row.inbound
            row.releaseQty > 0 -> row.releaseQty
            row.supportQty > 0 -> row.supportQty
            row.defect > 0 -> row.defect
            else -> return@mapNotNull null
        }
        day to shown
    }.toMap()
    LaunchedEffect(productId, placeId) { listState.animateScrollToItem(0) }

    AppScreenScaffold(title = "단품출고(서열)", onBack = onBack) { padding ->
            LazyColumn(
                Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
                state = listState,
                contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Text(
                        "서열장과 단품을 고르고 날짜를 누릅니다. 입고는 사내에서 서열장으로, 반출은 서열장에서 사내로 옮깁니다. 지원과 불량은 서열장 재고에서 빠집니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                item { MonthSwitcher(state.month.display(), state.closed, onPrevMonth, onNextMonth) }
                if (state.closed) item { LockedBanner(true) }
                if (places.isEmpty()) {
                    item { Text("서열장이 없습니다. 더보기 → 서열장에서 장소 이름을 추가하세요.", style = MaterialTheme.typography.bodyLarge) }
                    return@LazyColumn
                }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(places, key = { it.id }) { item ->
                            FilterChip(
                                selected = item.id == placeId,
                                onClick = { placeId = item.id },
                                label = { Text(item.name) }
                            )
                        }
                    }
                }
                item(key = "search") { AppSearchField(query, { query = it }, "단품명 / 번호 / 바코드", onScan = scan) }
                if (products.isEmpty()) {
                    item { Text("등록된 단품이 없습니다. 더보기 → 단품 기초정보에서 먼저 등록하세요.", style = MaterialTheme.typography.bodyMedium) }
                    return@LazyColumn
                }
                if (query.isBlank() && product != null && place != null) {
                    item {
                        AppCard {
                            Text("${place.name} · ${product.name}", style = MaterialTheme.typography.titleLarge)
                            KeyValue("${place.name} 현재고", formatInt(placeLine?.current ?: 0))
                            KeyValue("사내 현재고", formatInt(product.inhouse))
                            Text(
                                "이달 입고 ${formatInt(placeLine?.inbound ?: 0)} · 반출 ${formatInt(placeLine?.release ?: 0)} · 지원 ${formatInt(placeLine?.support ?: 0)} · 불량 ${formatInt(placeLine?.defect ?: 0)} · 완성품 ${formatInt(placeLine?.finished ?: 0)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                            KeyValue("${place.name} 시작재고", formatInt(placeLine?.opening ?: 0))
                            KeyValue("${place.name} 리미트", limitText(placeLine?.limit, product.safetyStock))
                            if (placeLine?.low(product.safetyStock) == true) {
                                Text(
                                    "현재고가 리미트 이하입니다.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            if (state.mastersReachable) {
                                Spacer(Modifier.height(8.dp))
                                GhostButton("기초정보 수정") { guard { editingBasics = true } }
                            }
                            Spacer(Modifier.height(12.dp))
                            DayGrid(state.month.year, state.month.month, days, markedByDay, selectedDay) { day ->
                                selectedDay = day
                                val row = byDay[day]
                                inboundText = row?.inbound?.takeIf { it > 0 }?.toString().orEmpty()
                                releaseText = row?.releaseQty?.takeIf { it > 0 }?.toString().orEmpty()
                                supportText = row?.supportQty?.takeIf { it > 0 }?.toString().orEmpty()
                                defectText = row?.defect?.takeIf { it > 0 }?.toString().orEmpty()
                                noteText = row?.note.orEmpty()
                            }
                        }
                    }
                }
                if (query.isBlank()) item { SectionTitle("단품 선택") }
                if (filtered.isEmpty()) {
                    item { Text("찾는 단품이 없습니다.", style = MaterialTheme.typography.bodyMedium) }
                }
                items(filtered, key = { it.id }) { p ->
                    val line = p.places.firstOrNull { it.placeId == placeId }
                    AppListCard(
                        title = "NO.${p.codeNo}  ${p.name}",
                        subtitle = "${place?.name ?: "서열"} ${formatInt(line?.current ?: 0)} · 사내 ${formatInt(p.inhouse)}",
                        onClick = {
                            productId = p.id
                            query = ""
                        },
                        trailing = {
                            if (p.id == productId) Text("선택", color = MaterialTheme.colorScheme.primary)
                            else if (line?.low(p.safetyStock) == true) Text("부족", color = MaterialTheme.colorScheme.error)
                        }
                    )
                }
            }
    }

    if (editingBasics && product != null && place != null) {
        PlaceBasicsDialog(
            title = "${place.name} · ${shortItemName(product.name)}",
            opening = placeLine?.opening ?: 0,
            limit = placeLine?.limit,
            safetyStock = product.safetyStock,
            closed = state.closed,
            onError = vm::show,
            onDismiss = { editingBasics = false },
            onSave = { opening, limit ->
                editingBasics = false
                vm.savePlaceBasics(place.id, product.id, opening, limit)
            }
        )
    }

    val day = selectedDay
    if (day != null && product != null && place != null) {
        EntryDialog(
            title = "${place.name} · ${shortItemName(product.name)} · ${day}일",
            locked = when {
                state.closed -> "마감된 달이라 볼 수만 있습니다."
                !state.canSaveSequence -> "저장 권한이 없어 볼 수만 있습니다."
                else -> null
            },
            summary = "입고 ${inboundText.ifBlank { "0" }} · 반출 ${releaseText.ifBlank { "0" }} · " +
                "지원 ${supportText.ifBlank { "0" }} · 불량 ${defectText.ifBlank { "0" }}" +
                if (noteText.isBlank()) "" else "\n$noteText",
            onDismiss = { selectedDay = null },
            onSave = {
                val inbound = parseCount(inboundText)
                val release = parseCount(releaseText)
                val support = parseCount(supportText)
                val defect = parseCount(defectText)
                if (inbound == null || release == null || support == null || defect == null) {
                    vm.show("입고, 반출, 지원, 불량은 0 이상의 정수로 입력하세요")
                } else {
                    vm.setSequenceDay(place.id, product.id, day, inbound, support, defect, noteText.trim(), release)
                    selectedDay = null
                }
            }
        ) {
            NumberField(inboundText, { inboundText = it }, "입고 (사내 → ${place.name})", integer = true)
            NumberField(releaseText, { releaseText = it }, "반출 (${place.name} → 사내)", integer = true)
            NumberField(supportText, { supportText = it }, "지원", integer = true)
            NumberField(defectText, { defectText = it }, "불량", integer = true)
            TextFieldPlain(noteText, { noteText = it }, "메모")
        }
    }
}

private fun limitText(limit: Int?, safetyStock: Int): String = when {
    limit == null && safetyStock > 0 -> "${formatInt(safetyStock)} (단품 안전재고)"
    limit == null -> "-"
    limit == 0 -> "경보 끔"
    else -> formatInt(limit)
}

/** 고른 서열장과 단품의 시작재고·리미트. 시작재고는 달마다, 리미트는 달과 상관없이 하나다. */
@Composable
private fun PlaceBasicsDialog(
    title: String,
    opening: Int,
    limit: Int?,
    safetyStock: Int,
    closed: Boolean,
    onError: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: (Int?, Int?) -> Unit
) {
    var openingText by remember { mutableStateOf(opening.takeIf { it != 0 }?.toString().orEmpty()) }
    var limitText by remember { mutableStateOf(limit?.toString().orEmpty()) }
    EntryDialog(
        title = title,
        locked = null,
        summary = "",
        onDismiss = onDismiss,
        onSave = {
            val newOpening = parseCount(openingText)
            val newLimit = parseCount(limitText)
            if (newOpening == null || newLimit == null) onError("시작재고와 리미트는 0 이상의 정수로 입력하세요")
            else onSave(newOpening, newLimit.takeIf { limitText.isNotBlank() })
        }
    ) {
        NumberField(limitText, { limitText = it }, "리미트 (이 수량 이하면 경보)", integer = true)
        Text(
            (if (safetyStock > 0) "비워 두면 단품 안전재고(${formatInt(safetyStock)})를 따릅니다. " else "비워 두면 경보가 없습니다. ") +
                "0을 넣으면 이 서열장 경보를 끕니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        NumberField(
            openingText,
            { openingText = it },
            if (closed) "이달 시작재고 (마감된 달)" else "이달 시작재고",
            enabled = !closed,
            integer = true
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SequenceScrapScreen(
    state: AppUiState,
    onBack: () -> Unit,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit
) {
    val products = state.workspace?.products.orEmpty().associateBy { it.id }
    val placeName = state.workspace?.sequencePlaces.orEmpty().associate { it.id to it.name }
    val scraps = state.workspace?.sequenceDays.orEmpty()
        .filter { it.defect > 0 }
        .sortedByDescending { it.workDate }
    val byDay = scraps.groupBy { it.workDate }
    val totalQty = scraps.sumOf { it.defect }
    val totalCost = scraps.sumOf { line ->
        (products[line.productId]?.sellPrice ?: 0.0) * line.defect
    }
    AppScreenScaffold(title = "일자별 서열폐기/불량", onBack = onBack) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    "서열장별로 넣은 불량입니다. 그 서열장 재고에서 빠지고, 자재와는 연결되지 않습니다. 소손금액 = 수량 × 단품판매단가.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            item { MonthSwitcher(state.month.display(), state.closed, onPrevMonth, onNextMonth) }
            item {
                AppCard {
                    Text("이달 합계", style = MaterialTheme.typography.titleMedium)
                    Text("${formatInt(totalQty)}개 · ${formatMoney(totalCost)}원", style = MaterialTheme.typography.titleLarge)
                }
            }
            if (byDay.isEmpty()) {
                item { Text("이달에 서열 불량이 없습니다.", style = MaterialTheme.typography.bodyMedium) }
            }
            byDay.forEach { (date, lines) ->
                item { SectionTitle(date) }
                items(lines, key = { "${it.placeId}-${it.productId}-$date" }) { line ->
                    val product = products[line.productId]
                    val cost = (product?.sellPrice ?: 0.0) * line.defect
                    AppListCard(
                        title = if (product != null) "NO.${product.codeNo}  ${product.name}" else "단품 ${line.productId}",
                        subtitle = listOfNotNull(
                            placeName[line.placeId] ?: "서열",
                            "${formatInt(line.defect)}개 · 소손 ${formatMoney(cost)}원",
                            line.note.takeIf { it.isNotBlank() }
                        ).joinToString(" · ")
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SequencePlacesScreen(state: AppUiState, vm: AppViewModel, onBack: () -> Unit) {
    val places = state.workspace?.sequencePlaces.orEmpty()
    var name by remember { mutableStateOf("") }
    var editingId by remember { mutableStateOf<Long?>(null) }
    var editingName by remember { mutableStateOf("") }
    val guard = rememberMastersGuard(state, vm)
    AppScreenScaffold(title = "서열장", onBack = onBack) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    "단품을 보내는 장소입니다. 이름을 누르면 바꾸거나 지울 수 있고, 실적이나 시작재고가 있으면 지울 수 없습니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (places.isEmpty()) {
                item { Text("등록된 서열장이 없습니다.", style = MaterialTheme.typography.bodyMedium) }
            }
            items(places, key = { it.id }) { place ->
                AppListCard(
                    title = place.name,
                    onClick = if (!state.mastersReachable) null else {
                        {
                            guard {
                                editingId = place.id
                                editingName = place.name
                            }
                        }
                    }
                )
            }
            if (state.mastersReachable) {
                item { SectionTitle("서열장 추가") }
                item { TextFieldPlain(name, { name = it }, "장소 이름") }
                item {
                    PrimaryButton("추가", enabled = name.isNotBlank()) {
                        guard { vm.saveSequencePlace(name) { ok -> if (ok) name = "" } }
                    }
                }
            }
        }
    }
    val editId = editingId
    if (editId != null) {
        AlertDialog(
            onDismissRequest = { editingId = null },
            title = { Text("서열장 수정") },
            text = { TextFieldPlain(editingName, { editingName = it }, "장소 이름") },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        vm.deleteSequencePlace(editId) { ok -> if (ok) editingId = null }
                    }) { Text("삭제") }
                    TextButton(onClick = {
                        vm.saveSequencePlace(editingName, editId) { ok -> if (ok) editingId = null }
                    }) { Text("저장") }
                }
            },
            dismissButton = { TextButton({ editingId = null }) { Text("취소") } }
        )
    }
}
