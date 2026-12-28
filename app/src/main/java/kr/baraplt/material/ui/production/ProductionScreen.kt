package kr.baraplt.material.ui.production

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
import kr.baraplt.material.domain.ItemMatch
import kr.baraplt.material.domain.shortItemName
import kr.baraplt.material.ui.components.rememberBarcodeScan
import kr.baraplt.material.domain.formatMoney
import kr.baraplt.material.domain.parseCount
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
import kr.baraplt.material.ui.components.rememberMastersGuard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductionScreen(
    state: AppUiState,
    vm: AppViewModel,
    presetProductId: Long?,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onPresetUsed: () -> Unit = {}
) {
    val products = state.workspace?.products.orEmpty()
    var query by remember { mutableStateOf("") }
    val filtered = products.filter { ItemMatch.matches(it.codeNo, it.name, query, it.barcode) }
    var productId by remember { mutableStateOf(presetProductId ?: products.firstOrNull()?.id) }
    LaunchedEffect(presetProductId) {
        if (presetProductId != null) {
            productId = presetProductId
            query = ""
            onPresetUsed()
        }
    }
    LaunchedEffect(products) {
        // 서버와 맞추면 id가 바뀌거나 단품이 없어질 수 있다. 빈 화면으로 두지 않는다.
        if (products.none { it.id == productId }) productId = products.firstOrNull()?.id
    }
    var selectedDay by remember { mutableStateOf<Int?>(null) }
    var qtyText by remember { mutableStateOf("") }
    var defectText by remember { mutableStateOf("") }
    val product = products.firstOrNull { it.id == productId }
    val scan = rememberBarcodeScan(onError = vm::show) { code ->
        val hit = BarcodeLookup.pick(code, products, { it.barcode }, { it.codeNo })
        query = if (hit != null) "" else code
        if (hit != null) productId = hit.id else vm.show("바코드 $code 단품을 찾지 못했습니다")
    }
    val into = state.workspace?.materials?.firstOrNull { it.id == product?.madeMaterialId }
    val days = state.month.dayCount()
    val guard = rememberMastersGuard(state, vm)
    val listState = rememberLazyListState()
    val qtyByDay = state.workspace?.production
        ?.filter { it.productId == productId }
        ?.associate { it.workDate.takeLast(2).toInt() to it.qty }
        .orEmpty()

    AppScreenScaffold(title = "단품 생산실적") { padding ->
    LazyColumn(
        Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
        state = listState,
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                "오전에 전일·당일 실적을 넣으면 자재 투입이 자동 계산됩니다.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item { MonthSwitcher(state.month.display(), state.closed, onPrevMonth, onNextMonth) }
        if (state.closed) item { LockedBanner(true) }
        item(key = "search") { AppSearchField(query, { query = it }, "단품명 / 번호 / 바코드", onScan = scan) }
        if (products.isEmpty()) {
            item { Text("등록된 단품이 없습니다. 더보기 → 단품 기초정보에서 먼저 등록하세요.", style = MaterialTheme.typography.bodyMedium) }
            return@LazyColumn
        }
        // 찾는 중에는 결과를 검색칸 바로 아래에 보인다.
        if (query.isBlank() && product != null) {
            item {
                var planText by remember(product.id, state.month, product.monthPlan) {
                    mutableStateOf(product.monthPlan.takeIf { it > 0 }?.toString().orEmpty())
                }
                AppCard {
                    Text(product.name, style = MaterialTheme.typography.titleLarge)
                    Text("이달 합계 ${formatInt(product.produced)} · 자재투입 ${formatMoney(product.usageAmount)}원", style = MaterialTheme.typography.bodyMedium)
                    if (into != null) {
                        Text(
                            "생산하면 자재로 입고 · NO.${into.codeNo} ${into.name} · ${product.madeFrom}부터 · 이달 ${formatInt(product.toMaterial)} ${into.unit}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    if (state.closed) {
                        Text("이달 생산계획 ${formatInt(product.monthPlan)}", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        NumberField(planText, { planText = it }, "이달 생산계획", integer = true)
                        Spacer(Modifier.height(8.dp))
                        GhostButton("계획 저장") {
                            guard {
                                val plan = parseCount(planText)
                                if (plan == null) vm.show("계획은 0 이상의 정수로 입력하세요")
                                else vm.setProductMonthPlan(product.id, plan)
                            }
                        }
                    }
                    if (product.finishedRefLabel.isNotBlank()) {
                        Text(
                            "완제품 월계획 참고 ${formatInt(product.finishedRefQty)} (${product.finishedRefNote}). 단품 계획과는 따로입니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    DayGrid(state.month.year, state.month.month, days, qtyByDay, selectedDay) { day ->
                        selectedDay = day
                        qtyText = qtyByDay[day]?.toString().orEmpty()
                        val date = "%s-%02d".format(state.month.value, day)
                        val marker = "생산불량 NO.${product.codeNo} $date"
                        val line = product.bom.firstOrNull { it.usQty > 0 }
                        val scrap = state.workspace?.movements?.firstOrNull {
                            it.occurredOn == date && it.note == marker && it.materialId == line?.materialId
                        }
                        val defect = if (line != null && scrap != null) kotlin.math.round(scrap.qty / line.usQty).toInt() else 0
                        defectText = if (defect > 0) defect.toString() else ""
                    }
                }
            }
        }
        if (query.isBlank()) item { SectionTitle("단품 선택") }
        if (filtered.isEmpty()) {
            item { Text("찾는 단품이 없습니다.", style = MaterialTheme.typography.bodyMedium) }
        }
        items(filtered, key = { it.id }) { p ->
            AppListCard(
                title = "NO.${p.codeNo}  ${p.name}",
                subtitle = "실적 ${formatInt(p.produced)} / 계획 ${formatInt(p.monthPlan)}",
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

    LaunchedEffect(productId) {
        listState.animateScrollToItem(0)
    }

    val day = selectedDay
    if (day != null && product != null) {
        EntryDialog(
            title = "${shortItemName(product.name)} · ${day}일",
            locked = when {
                state.closed -> "마감된 달이라 볼 수만 있습니다."
                !state.canSaveProduction -> "저장 권한이 없어 볼 수만 있습니다."
                else -> null
            },
            summary = "생산 ${qtyText.ifBlank { "0" }} · 불량 ${defectText.ifBlank { "0" }}",
            onDismiss = { selectedDay = null },
            onSave = {
                val q = parseCount(qtyText)
                val defect = parseCount(defectText)
                if (q == null || defect == null) {
                    vm.show("생산수량과 불량은 0 이상의 정수로 입력하세요")
                } else {
                    vm.setProduction(product.id, day, q, defect)
                    selectedDay = null
                }
            }
        ) {
            NumberField(qtyText, { qtyText = it }, "생산수량 (양품)", integer = true)
            NumberField(defectText, { defectText = it }, "불량", integer = true)
            Text(
                "불량은 생산수량에 넣지 않습니다. 불량만큼 투입자재가 폐기로 빠집니다. 0으로 저장하면 지워집니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
