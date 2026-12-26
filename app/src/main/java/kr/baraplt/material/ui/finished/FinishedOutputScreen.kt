package kr.baraplt.material.ui.finished

import kr.baraplt.material.domain.formatInt
import kr.baraplt.material.ui.components.EntryDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kr.baraplt.material.domain.BarcodeLookup
import kr.baraplt.material.domain.FinishedSearch
import kr.baraplt.material.domain.shortItemName
import kr.baraplt.material.domain.formatMoney
import kr.baraplt.material.domain.parseCount
import kr.baraplt.material.ui.AppUiState
import kr.baraplt.material.ui.AppViewModel
import kr.baraplt.material.ui.components.AppCard
import kr.baraplt.material.ui.components.AppListCard
import kr.baraplt.material.ui.components.AppScreenScaffold
import kr.baraplt.material.ui.components.AppSearchField
import kr.baraplt.material.ui.components.DayGrid
import kr.baraplt.material.ui.components.rememberBarcodeScan
import kr.baraplt.material.ui.components.LockedBanner
import kr.baraplt.material.ui.components.MonthSwitcher
import kr.baraplt.material.ui.components.NumberField
import kr.baraplt.material.ui.components.SectionTitle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinishedOutputScreen(
    state: AppUiState,
    vm: AppViewModel,
    onBack: () -> Unit,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit
) {
    val finished = state.workspace?.finished.orEmpty()
    val products = state.workspace?.products.orEmpty()
    val placeNames = state.workspace?.sequencePlaces.orEmpty().associate { it.id to it.name }
    var query by remember { mutableStateOf("") }
    val filtered = finished.filter {
        FinishedSearch.matches(
            it.codeNo,
            it.name,
            it.barcode,
            FinishedSearch.partsOf(it, products, placeNames),
            query
        )
    }
    var finishedId by remember { mutableStateOf(finished.firstOrNull()?.id) }
    val scan = rememberBarcodeScan(onError = vm::show) { code ->
        val hit = BarcodeLookup.pick(code, finished, { it.barcode }, { it.codeNo })
        if (hit != null) {
            finishedId = hit.id
            query = ""
        } else {
            query = code
        }
    }
    LaunchedEffect(finished) {
        if (finished.none { it.id == finishedId }) finishedId = finished.firstOrNull()?.id
    }
    var selectedDay by remember { mutableStateOf<Int?>(null) }
    var qtyText by remember { mutableStateOf("") }
    val item = finished.firstOrNull { it.id == finishedId }
    val days = state.month.dayCount()
    val listState = rememberLazyListState()
    val qtyByDay = state.workspace?.finishedOutput
        ?.filter { it.finishedGoodId == finishedId }
        ?.associate { it.workDate.takeLast(2).toInt() to it.qty }
        .orEmpty()
    LaunchedEffect(finishedId) {
        listState.animateScrollToItem(0)
    }

    AppScreenScaffold(title = "완성품 실적", onBack = onBack) { padding ->
            LazyColumn(
                Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
                state = listState,
                contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Text(
                        "완성품 수량을 넣으면 구성 단품이 정해 둔 서열장에서 빠집니다. 단품지원은 단품출고(서열)에서 넣고, 자재는 단품 생산실적에서만 빠집니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                item { MonthSwitcher(state.month.display(), state.closed, onPrevMonth, onNextMonth) }
                if (state.closed) item { LockedBanner(true) }
                item(key = "search") {
                    AppSearchField(query, { query = it }, "완제품명 / 번호 / 바코드 / 구성 단품", onScan = scan)
                }
                if (finished.isEmpty()) {
                    item { Text("등록된 완제품이 없습니다. 더보기 → 완제품 · 월계획에서 먼저 등록하세요.", style = MaterialTheme.typography.bodyMedium) }
                    return@LazyColumn
                }
                if (query.isBlank() && item != null) {
                    item {
                        AppCard {
                            Text(item.name, style = MaterialTheme.typography.titleLarge)
                            Text(
                                "이달 합계 ${formatInt(item.produced)} · ${formatMoney(item.salesAmount)}원",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(12.dp))
                            DayGrid(state.month.year, state.month.month, days, qtyByDay, selectedDay) { day ->
                                selectedDay = day
                                qtyText = qtyByDay[day]?.toString().orEmpty()
                            }
                        }
                    }
                }
                if (query.isBlank()) item { SectionTitle("완제품 선택") }
                if (filtered.isEmpty()) {
                    item { Text("찾는 완제품이 없습니다.", style = MaterialTheme.typography.bodyMedium) }
                }
                items(filtered, key = { it.id }) { f ->
                    AppListCard(
                        title = "NO.${f.codeNo}  ${f.name}",
                        subtitle = "실적 ${formatInt(f.produced)} / 계획 ${formatInt(f.monthPlan)} · ${formatMoney(f.salesAmount)}원",
                        onClick = {
                            finishedId = f.id
                            query = ""
                        },
                        trailing = {
                            if (f.id == finishedId) Text("선택", color = MaterialTheme.colorScheme.primary)
                        }
                    )
                }
            }
    }

    val day = selectedDay
    if (day != null && item != null) {
        EntryDialog(
            title = "${shortItemName(item.name)} · ${day}일",
            locked = when {
                state.closed -> "마감된 달이라 볼 수만 있습니다."
                !state.canSaveFinished -> "저장 권한이 없어 볼 수만 있습니다."
                else -> null
            },
            summary = "완성품 ${qtyText.ifBlank { "0" }}",
            onDismiss = { selectedDay = null },
            onSave = {
                val q = parseCount(qtyText)
                if (q == null) {
                    vm.show("완성품 수량은 0 이상의 정수로 입력하세요")
                } else {
                    vm.setFinishedProduction(item.id, day, q)
                    selectedDay = null
                }
            }
        ) {
            NumberField(qtyText, { qtyText = it }, "완성품 수량", integer = true)
            Text(
                "구성 단품이 정해 둔 서열장에서 빠집니다. 재고가 모자라도 저장은 됩니다. 0으로 저장하면 지워집니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
