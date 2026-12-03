package kr.baraplt.material.ui.sequence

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
import kr.baraplt.material.ui.components.GhostButton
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
    onNextMonth: () -> Unit
) {
    val places = state.workspace?.sequencePlaces.orEmpty()
    val products = state.workspace?.products.orEmpty()
    var placeId by remember { mutableStateOf(places.firstOrNull()?.id) }
    LaunchedEffect(places) {
        if (places.none { it.id == placeId }) placeId = places.firstOrNull()?.id
    }
    val place = places.firstOrNull { it.id == placeId }
    var query by remember { mutableStateOf("") }
    val filtered = products.filter { ItemMatch.matches(it.codeNo, it.name, query, it.barcode) }
    var productId by remember { mutableStateOf(products.firstOrNull()?.id) }
    var selectedDay by remember { mutableStateOf<Int?>(null) }
    var inboundText by remember { mutableStateOf("") }
    var releaseText by remember { mutableStateOf("") }
    var supportText by remember { mutableStateOf("") }
    var defectText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }
    val product = products.firstOrNull { it.id == productId }
    val placeLine = product?.places?.firstOrNull { it.placeId == placeId }
    var openingText by remember(placeId, productId) {
        mutableStateOf(placeLine?.opening?.takeIf { it != 0 }?.toString().orEmpty())
    }
    val scan = rememberBarcodeScan(onError = vm::show) { code ->
        val hit = BarcodeLookup.pick(code, products, { it.barcode }, { it.codeNo })
        query = code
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
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            Text(
                "서열장을 고른 뒤 날짜에 입고·반출·지원·불량을 넣습니다. 입고는 사내에서 그 서열장으로 옮기고, 반출은 그 서열장에서 사내로 돌아갑니다. 지원과 불량은 그 서열장 재고에서 빠집니다.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp)
            )
            Spacer(Modifier.height(8.dp))
            MonthSwitcher(state.month.display(), state.closed, onPrevMonth, onNextMonth)
            LockedBanner(state.closed)
            if (places.isEmpty()) {
                Text(
                    "서열장이 없습니다. 더보기 → 서열장에서 장소 이름을 추가하세요.",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(top = 16.dp)
                )
                return@Column
            }
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(places, key = { it.id }) { item ->
                    TextButton(onClick = { placeId = item.id }) {
                        Text(
                            item.name,
                            color = if (item.id == placeId) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
            AppSearchField(query, { query = it }, "단품명 / 번호 / 바코드", onScan = scan)
            LazyColumn(
                Modifier.weight(1f),
                state = listState,
                contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (product != null && place != null) {
                    item {
                        AppCard {
                            Text("${place.name} · ${product.name}", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "현재고 ${placeLine?.current ?: 0} · 입고 ${placeLine?.inbound ?: 0} · 반출 ${placeLine?.release ?: 0} · 지원 ${placeLine?.support ?: 0} · 불량 ${placeLine?.defect ?: 0} · 완성품 ${placeLine?.finished ?: 0} · 사내 ${product.inhouse}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            if (state.mastersReachable && !state.closed) {
                                Spacer(Modifier.height(8.dp))
                                NumberField(openingText, { openingText = it }, "이 서열장 시작재고")
                                TextButton(onClick = {
                                    val qty = parseCount(openingText)
                                    if (qty == null) vm.show("시작재고는 0 이상의 정수로 입력하세요")
                                    else vm.setPlaceOpening(place.id, product.id, qty)
                                }) { Text("시작재고 저장") }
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
                item { SectionTitle("단품 선택") }
                if (filtered.isEmpty()) {
                    item { Text("찾는 단품이 없습니다.", style = MaterialTheme.typography.bodyMedium) }
                }
                items(filtered, key = { it.id }) { p ->
                    val line = p.places.firstOrNull { it.placeId == placeId }
                    AppListCard(
                        title = "NO.${p.codeNo}  ${p.name}",
                        subtitle = "${place?.name ?: "서열"} ${line?.current ?: 0} · 사내 ${p.inhouse} · 입고 ${line?.inbound ?: 0} · 반출 ${line?.release ?: 0} · 지원 ${line?.support ?: 0} · 불량 ${line?.defect ?: 0}",
                        onClick = {
                            productId = p.id
                            query = ""
                        },
                        trailing = {
                            if (p.id == productId) Text("선택", color = MaterialTheme.colorScheme.primary)
                        }
                    )
                }
            }
        }
    }

    val day = selectedDay
    if (day != null && product != null && place != null) {
        AlertDialog(
            onDismissRequest = { selectedDay = null },
            title = { Text("${place.name} · ${shortItemName(product.name)} · ${day}일") },
            text = {
                Column {
                    if (state.closed) Text("마감된 달은 수정하지 않습니다.")
                    else if (!state.canSaveSequence) Text("이 화면은 볼 수 있고, 저장은 되지 않습니다.")
                    else {
                        NumberField(inboundText, { inboundText = it }, "입고")
                        Spacer(Modifier.height(8.dp))
                        NumberField(releaseText, { releaseText = it }, "반출")
                        Spacer(Modifier.height(8.dp))
                        NumberField(supportText, { supportText = it }, "지원")
                        Spacer(Modifier.height(8.dp))
                        NumberField(defectText, { defectText = it }, "불량")
                        Spacer(Modifier.height(8.dp))
                        TextFieldPlain(noteText, { noteText = it }, "메모")
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "입고는 사내에서 이 서열장으로 옮깁니다. 반출은 이 서열장에서 빠져 사내 재고에 들어갑니다. 지원과 불량은 이 서열장 재고에서 빠집니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (state.canSaveSequence) {
                            val inbound = parseCount(inboundText)
                            val release = parseCount(releaseText)
                            val support = parseCount(supportText)
                            val defect = parseCount(defectText)
                            if (inbound == null || release == null || support == null || defect == null) {
                                vm.show("입고, 반출, 지원, 불량은 0 이상의 정수로 입력하세요")
                                return@TextButton
                            }
                            vm.setSequenceDay(place.id, product.id, day, inbound, support, defect, noteText, release)
                        }
                        selectedDay = null
                    }
                ) { Text(if (state.canSaveSequence) "저장" else "닫기") }
            },
            dismissButton = { TextButton({ selectedDay = null }) { Text("취소") } }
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
                    Text("$totalQty · ${formatMoney(totalCost)}원", style = MaterialTheme.typography.headlineMedium)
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
                            "${line.defect} · 소손 ${formatMoney(cost)}원",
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
    AppScreenScaffold(title = "서열장", onBack = onBack) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    "장소 이름으로 서열장을 추가합니다. 단품출고할 때 그 서열장을 고릅니다.",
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
                    subtitle = "이름을 바꾸거나 지울 수 있습니다. 실적이 있으면 지울 수 없습니다.",
                    onClick = {
                        editingId = place.id
                        editingName = place.name
                    }
                )
            }
            if (state.mastersReachable) {
                item { SectionTitle("서열장 추가") }
                item { TextFieldPlain(name, { name = it }, "장소 이름") }
                item {
                    GhostButton("추가", modifier = Modifier.fillMaxWidth()) {
                        vm.saveSequencePlace(name) { ok -> if (ok) name = "" }
                    }
                }
            }
        }
    }
    val editId = editingId
    if (editId != null) {
        AlertDialog(
            onDismissRequest = { editingId = null },
            title = { Text("서열장 이름") },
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
