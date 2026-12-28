package kr.baraplt.material.ui.report

import kr.baraplt.material.domain.formatInt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kr.baraplt.material.domain.DailyTrace
import kr.baraplt.material.domain.DatedQty
import kr.baraplt.material.domain.DayLine
import kr.baraplt.material.domain.ItemMatch
import kr.baraplt.material.domain.TraceItem
import kr.baraplt.material.domain.formatMoney
import kr.baraplt.material.domain.ratioGrade
import kr.baraplt.material.domain.formatPct
import kr.baraplt.material.domain.formatQty
import kr.baraplt.material.ui.AppUiState
import kr.baraplt.material.ui.components.AppCard
import kr.baraplt.material.ui.components.AppScreenScaffold
import kr.baraplt.material.ui.components.AppSearchField
import kr.baraplt.material.ui.components.DayGrid
import kr.baraplt.material.ui.components.KeyValue
import kr.baraplt.material.ui.components.MonthSwitcher
import kr.baraplt.material.ui.components.SectionTitle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportScreen(
    state: AppUiState,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit
) {
    val ws = state.workspace
    val report = ws?.report
    var productQuery by remember { mutableStateOf("") }
    var materialQuery by remember { mutableStateOf("") }
    var selectedDay by remember(state.month) { mutableStateOf<Int?>(null) }
    AppScreenScaffold(title = "매출 대비 자재실적") { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    "단품 생산실적 기준으로 계산합니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            item { MonthSwitcher(state.month.display(), state.closed, onPrevMonth, onNextMonth) }
            if (report != null) {
                item {
                    AppCard {
                        Text("종합", style = MaterialTheme.typography.titleLarge)
                        KeyValue("단품생산금액", "${formatMoney(report.salesAmount)}원 · ${formatInt(report.producedQty)}개")
                        KeyValue("판매금액", "${formatMoney(report.finishedSalesAmount)}원 · ${formatInt(report.finishedProducedQty)}개")
                        KeyValue("현자재 총금액", "${formatMoney(report.stockAmount)}원")
                        KeyValue("현단품 총금액", "${formatMoney(report.productStockAmount)}원")
                        KeyValue("자재 사용금액", "${formatMoney(report.usageAmount)}원")
                        KeyValue("자재 구입금액", "${formatMoney(report.purchaseAmount)}원")
                        KeyValue("폐기(실패비용)", "${formatMoney(report.scrapCost)}원")
                        KeyValue("서열 소손금액", "${formatMoney(report.sequenceScrapCost)}원")
                        KeyValue("자재 투입비율", formatPct(report.materialRatio))
                        KeyValue("판정", ratioGrade(report.salesAmount, report.materialRatio, state.gradeGood, state.gradeNormal))
                                            }
                }
                item { SectionTitle("일자별 실적") }
                item {
                    Text(
                        "날짜를 누르면 그날 생산한 단품과 완성품이 나옵니다. 같은 날짜를 다시 누르면 닫힙니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                item {
                    val marked = (DailyTrace.activeDays(ws.production.map { DatedQty(it.productId, it.workDate, it.qty) }) +
                        DailyTrace.activeDays(ws.finishedOutput.map { DatedQty(it.finishedGoodId, it.workDate, it.qty) }) +
                        DailyTrace.activeDays(ws.sequenceDays.map { DatedQty(it.productId, it.workDate, it.inbound) }) +
                        DailyTrace.activeDays(ws.sequenceDays.map { DatedQty(it.productId, it.workDate, it.defect) }))
                        .associateWith { 1 }
                    DayGrid(
                        state.month.year,
                        state.month.month,
                        state.month.dayCount(),
                        marked,
                        selectedDay,
                        showQty = false
                    ) { day ->
                        selectedDay = if (selectedDay == day) null else day
                    }
                }
                val day = selectedDay
                if (day != null) {
                    val productsThatDay = DailyTrace.onDay(
                        day,
                        ws.production.map { DatedQty(it.productId, it.workDate, it.qty) },
                        ws.products.map { TraceItem(it.id, it.codeNo, it.name, it.barcode) }
                    )
                    val finishedThatDay = DailyTrace.onDay(
                        day,
                        ws.finishedOutput.map { DatedQty(it.finishedGoodId, it.workDate, it.qty) },
                        ws.finished.map { TraceItem(it.id, it.codeNo, it.name) }
                    )
                    val shippedThatDay = DailyTrace.onDay(
                        day,
                        ws.sequenceDays.map { DatedQty(it.productId, it.workDate, it.inbound) },
                        ws.products.map { TraceItem(it.id, it.codeNo, it.name, it.barcode) }
                    )
                    val scrapThatDay = DailyTrace.onDay(
                        day,
                        ws.sequenceDays.map { DatedQty(it.productId, it.workDate, it.defect) },
                        ws.products.map { TraceItem(it.id, it.codeNo, it.name, it.barcode) }
                    )
                    item {
                        Text(
                            "${state.month.month}월 ${day}일 · 단품 ${productsThatDay.size} · 출고 ${shippedThatDay.size} · 완성품 ${finishedThatDay.size} · 서열폐기 ${scrapThatDay.size}",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    dayLines("단품", "trace-p", productsThatDay, showBarcode = true)
                    dayLines("단품출고(서열)", "trace-ship", shippedThatDay, showBarcode = true)
                    dayLines("완성품", "trace-f", finishedThatDay, showBarcode = false)
                    dayLines("서열 폐기/불량", "trace-scrap", scrapThatDay, showBarcode = true)
                }
                item { SectionTitle("단품별") }
                item { AppSearchField(productQuery, { productQuery = it }, "단품명 / 번호 / 바코드") }
                val products = ws.products.filter { ItemMatch.matches(it.codeNo, it.name, productQuery, it.barcode) }
                if (products.isEmpty()) {
                    item { Text("찾는 단품이 없습니다.", style = MaterialTheme.typography.bodyMedium) }
                }
                items(products, key = { "prod-${it.id}" }) { p ->
                    AppCard {
                        Text("NO.${p.codeNo}  ${p.name}", style = MaterialTheme.typography.titleMedium)
                        KeyValue("실적 / 계획", "${formatInt(p.produced)} / ${formatInt(p.monthPlan)}")
                        KeyValue("현재고 사내 / 서열", "${formatInt(p.inhouse)} / ${formatInt(p.sequence)}")
                        KeyValue("시작재고 사내 / 서열", "${formatInt(p.opening)} / ${formatInt(p.sequenceOpening)}")
                        KeyValue("서열 출고 / 반출", "${formatInt(p.shipped)} / ${formatInt(p.released)}")
                        KeyValue("완성품 / 지원 / 불량", "${formatInt(p.compositionUse)} / ${formatInt(p.warehouseSupport)} / ${formatInt(p.sequenceScrap)}")
                        if (p.finishedRefLabel.isNotBlank()) {
                            KeyValue("완제품 참고", formatInt(p.finishedRefQty))
                            Text(
                                p.finishedRefNote.replace("+", " + "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (p.toMaterial > 0) KeyValue("자재로 입고", formatInt(p.toMaterial))
                        KeyValue("생산금액", "${formatMoney(p.salesAmount)}원")
                        KeyValue("투입자재비용", "${formatMoney(p.usageAmount)}원")
                        KeyValue("자재비율", formatPct(p.materialRatio))
                    }
                }
                item { SectionTitle("자재별") }
                item { AppSearchField(materialQuery, { materialQuery = it }, "자재명 / 번호 / 바코드") }
                val materials = ws.materials.filter { it.usage > 0 || it.inbound > 0 || it.made > 0 || it.scrap > 0 }
                    .filter { ItemMatch.matches(it.codeNo, it.name, materialQuery, it.barcode) }
                if (materials.isEmpty()) {
                    item { Text("찾는 자재가 없습니다.", style = MaterialTheme.typography.bodyMedium) }
                }
                items(materials, key = { "mat-${it.id}" }) { m ->
                    AppCard {
                        Text("NO.${m.codeNo}  ${m.name}", style = MaterialTheme.typography.titleMedium)
                        KeyValue("사용량", "${formatQty(m.usage)} ${m.unit}")
                        KeyValue("입고", "${formatQty(m.inbound)} ${m.unit}")
                        if (m.made > 0) KeyValue("자체생산 입고", "${formatQty(m.made)} ${m.unit}")
                        KeyValue("현재고", "${formatQty(m.current)} ${m.unit}")
                        KeyValue("계획 필요수량", "${formatQty(m.planNeed)} ${m.unit}")
                        KeyValue("사용금액", "${formatMoney(m.usageAmount)}원")
                        KeyValue("입고금액", "${formatMoney(m.purchaseAmount)}원")
                    }
                }
            }
        }
    }
}

private fun LazyListScope.dayLines(title: String, keyPrefix: String, lines: List<DayLine>, showBarcode: Boolean) {
    item(key = "$keyPrefix-title") {
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
    if (lines.isEmpty()) {
        item(key = "$keyPrefix-empty") {
            Text("이 날짜에 ${title} 실적이 없습니다.", style = MaterialTheme.typography.bodyMedium)
        }
    }
    items(lines, key = { "$keyPrefix-${it.codeNo}" }) { line ->
        AppCard {
            Text("NO.${line.codeNo}  ${line.name}", style = MaterialTheme.typography.titleMedium)
            KeyValue("수량", formatInt(line.qty))
            if (showBarcode && line.barcode.isNotBlank()) KeyValue("바코드", line.barcode)
        }
    }
}
