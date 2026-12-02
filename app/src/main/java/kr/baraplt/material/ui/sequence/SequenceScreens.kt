package kr.baraplt.material.ui.sequence

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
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
    onNextMonth: () -> Unit
) {
    val products = state.workspace?.products.orEmpty()
    var query by remember { mutableStateOf("") }
    val filtered = products.filter { ItemMatch.matches(it.codeNo, it.name, query, it.barcode) }
    var productId by remember { mutableStateOf(products.firstOrNull()?.id) }
    var selectedDay by remember { mutableStateOf<Int?>(null) }
    var qtyText by remember { mutableStateOf("") }
    var defectText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }
    val product = products.firstOrNull { it.id == productId }
    val scan = rememberBarcodeScan(onError = vm::show) { code ->
        val hit = BarcodeLookup.pick(code, products, { it.barcode }, { it.codeNo })
        query = code
        if (hit != null) productId = hit.id else vm.show("바코드 $code 단품을 찾지 못했습니다")
    }
    val days = state.month.dayCount()
    val listState = rememberLazyListState()
    val qtyByDay = state.workspace?.sequenceShipments
        ?.filter { it.productId == productId }
        ?.associate { it.workDate.takeLast(2).toInt() to it.qty }
        .orEmpty()
    val scrapByDay = state.workspace?.sequenceScraps
        ?.filter { it.productId == productId }
        ?.associate { it.workDate.takeLast(2).toInt() to it.qty }
        .orEmpty()
    val noteByDay = state.workspace?.sequenceScraps
        ?.filter { it.productId == productId }
        ?.associate { it.workDate.takeLast(2).toInt() to it.note }
        .orEmpty()
    val markedByDay = (qtyByDay.keys + scrapByDay.keys).associateWith { day ->
        val shipped = qtyByDay[day] ?: 0
        if (shipped > 0) shipped else scrapByDay[day] ?: 0
    }
    LaunchedEffect(productId) { listState.animateScrollToItem(0) }

    AppScreenScaffold(title = "단품출고(서열창고입고)", onBack = onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            Text(
                "사내 단품을 서열로 옮깁니다. 출고수량 아래 불량은 그 단품의 서열 재고에서 빠지고, 자재와는 연결되지 않습니다. 단품지원도 완성품 실적을 넣으면 그 단품의 서열에서 빠집니다.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp)
            )
            Spacer(Modifier.height(8.dp))
            MonthSwitcher(state.month.display(), state.closed, onPrevMonth, onNextMonth)
            LockedBanner(state.closed)
            Spacer(Modifier.height(8.dp))
            AppSearchField(query, { query = it }, "단품명 / 번호 / 바코드", onScan = scan)
            LazyColumn(
                Modifier.weight(1f),
                state = listState,
                contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (product != null) {
                    item {
                        AppCard {
                            Text(product.name, style = MaterialTheme.typography.titleLarge)
                            Text(
                                "출고 ${product.shipped} · 불량 ${product.sequenceScrap} · 단품지원 ${product.supportUse} · 사내 ${product.inhouse} · 서열 ${product.sequence}",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(12.dp))
                            DayGrid(state.month.year, state.month.month, days, markedByDay, selectedDay) { day ->
                                selectedDay = day
                                qtyText = qtyByDay[day]?.toString().orEmpty()
                                defectText = scrapByDay[day]?.toString().orEmpty()
                                noteText = noteByDay[day].orEmpty()
                            }
                        }
                    }
                }
                item { SectionTitle("단품 선택") }
                if (filtered.isEmpty()) {
                    item { Text("찾는 단품이 없습니다.", style = MaterialTheme.typography.bodyMedium) }
                }
                items(filtered, key = { it.id }) { p ->
                    AppListCard(
                        title = "NO.${p.codeNo}  ${p.name}",
                        subtitle = "사내 ${p.inhouse} · 서열 ${p.sequence} · 출고 ${p.shipped} · 불량 ${p.sequenceScrap} · 단품지원 ${p.supportUse}",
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
    if (day != null && product != null) {
        AlertDialog(
            onDismissRequest = { selectedDay = null },
            title = { Text("${shortItemName(product.name)} · ${day}일") },
            text = {
                Column {
                    if (state.closed) Text("마감된 달은 수정하지 않습니다.")
                    else if (!state.canRecord) Text("검색만 가능한 이름입니다. 실적은 볼 수 있고, 저장은 되지 않습니다.")
                    else {
                        NumberField(qtyText, { qtyText = it }, "출고수량(서열입고)")
                        Spacer(Modifier.height(8.dp))
                        NumberField(defectText, { defectText = it }, "불량")
                        Spacer(Modifier.height(8.dp))
                        TextFieldPlain(noteText, { noteText = it }, "불량 메모")
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "불량은 이 단품의 서열 재고에서 빠집니다. 단품지원 ${product.supportUse}도 서열에서 빠집니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (state.canEditOps) {
                            val q = parseCount(qtyText)
                            val defect = parseCount(defectText)
                            if (q == null || defect == null) {
                                vm.show("출고수량과 불량은 0 이상의 정수로 입력하세요")
                                return@TextButton
                            }
                            vm.setSequenceShipment(product.id, day, q)
                            vm.setSequenceScrap(product.id, day, defect, noteText)
                        }
                        selectedDay = null
                    }
                ) { Text(if (state.canEditOps) "저장" else "닫기") }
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
    val scraps = state.workspace?.sequenceScraps.orEmpty()
        .filter { it.qty > 0 }
        .sortedByDescending { it.workDate }
    val byDay = scraps.groupBy { it.workDate }
    val totalQty = scraps.sumOf { it.qty }
    val totalCost = scraps.sumOf { line ->
        (products[line.productId]?.sellPrice ?: 0.0) * line.qty
    }
    AppScreenScaffold(title = "일자별 서열폐기/불량", onBack = onBack) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    "단품출고(서열)에서 단품별로 넣은 불량입니다. 각 단품의 서열 재고에서 빠지고, 자재와는 연결되지 않습니다. 소손금액 = 수량 × 단품판매단가.",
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
                items(lines, key = { "${it.productId}-$date" }) { line ->
                    val product = products[line.productId]
                    val cost = (product?.sellPrice ?: 0.0) * line.qty
                    AppListCard(
                        title = if (product != null) "NO.${product.codeNo}  ${product.name}" else "단품 ${line.productId}",
                        subtitle = listOfNotNull(
                            "${line.qty} · 소손 ${formatMoney(cost)}원",
                            line.note.takeIf { it.isNotBlank() }
                        ).joinToString(" · ")
                    )
                }
            }
        }
    }
}
