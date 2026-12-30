package kr.baraplt.material.ui.home

import kr.baraplt.material.domain.formatInt
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kr.baraplt.material.domain.StockStatus
import kr.baraplt.material.domain.formatMoney
import kr.baraplt.material.domain.formatPct
import kr.baraplt.material.domain.formatQty
import kr.baraplt.material.domain.ratioGrade
import kr.baraplt.material.ui.AppUiState
import kr.baraplt.material.ui.components.AppListCard
import kr.baraplt.material.ui.components.AppScreenScaffold
import kr.baraplt.material.ui.components.GhostButton
import kr.baraplt.material.ui.components.KpiTile
import kr.baraplt.material.ui.components.LockedBanner
import kr.baraplt.material.ui.components.MonthSwitcher
import kr.baraplt.material.ui.components.PrimaryButton
import kr.baraplt.material.ui.components.SectionTitle
import kr.baraplt.material.ui.components.TwoCol
import kr.baraplt.material.domain.ScreenLabels

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: AppUiState,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onInbound: () -> Unit,
    onProduction: () -> Unit,
    onSequenceShip: () -> Unit = {},
    onFinishedOutput: () -> Unit = {},
    onAlert: (String) -> Unit = {},
    onScrap: () -> Unit,
    onStocktake: () -> Unit,
    onMaterial: (Long) -> Unit,
    onSync: () -> Unit = {},
    titleSub: String = ""
) {
    val ws = state.workspace
    AppScreenScaffold(title = ScreenLabels.withSub("만능자재관리", titleSub)) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    listOfNotNull(
                        state.workspaceId.takeIf { it.isNotBlank() },
                        state.staffName,
                        when {
                            state.role.name == "MANAGER" -> "관리책임자"
                            state.canEditMasters && !state.canRecord -> "담당자·검색·기초정보"
                            state.canEditMasters -> "담당자·기초정보"
                            !state.canRecord -> "담당자·검색"
                            else -> "담당자"
                        },
                        if (state.serverLinked) "서버 연결" else "이 폰만"
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            item {
                MonthSwitcher(
                    label = state.month.display(),
                    closed = state.closed,
                    onPrev = onPrevMonth,
                    onNext = onNextMonth
                )
            }
            if (state.closed) item { LockedBanner(true) }
            item {
                GhostButton(
                    when {
                        state.syncing -> "서버와 맞추는 중…"
                        state.pendingCount > 0 -> "서버와 맞추기 · 대기 ${state.pendingCount}건"
                        else -> "서버와 맞추기"
                    },
                    enabled = !state.syncing
                ) { onSync() }
            }
            if (ws != null) {
                if (!state.canRecord) {
                    item {
                        Text(
                            "이 이름은 검색만 할 수 있습니다. 저장은 권한이 켜진 화면만 됩니다.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                item {
                    TwoCol {
                        PrimaryButton("자재 입고", Modifier.weight(1f).fillMaxHeight(), onClick = onInbound)
                        PrimaryButton("단품 생산실적", Modifier.weight(1f).fillMaxHeight(), onClick = onProduction)
                    }
                    Spacer(Modifier.height(8.dp))
                    TwoCol {
                        PrimaryButton("단품출고(서열)", Modifier.weight(1f).fillMaxHeight(), onClick = onSequenceShip)
                        PrimaryButton("완성품 실적", Modifier.weight(1f).fillMaxHeight(), onClick = onFinishedOutput)
                    }
                    Spacer(Modifier.height(8.dp))
                    TwoCol {
                        GhostButton("폐기/반출", Modifier.weight(1f).fillMaxHeight(), onClick = onScrap)
                        GhostButton("재고조사", Modifier.weight(1f).fillMaxHeight(), onClick = onStocktake)
                    }
                }
                item { SectionTitle("이달 현황") }
                item {
                    TwoCol {
                        KpiTile(
                            "자재투입비율",
                            formatPct(ws.report.materialRatio),
                            ratioGrade(ws.report.salesAmount, ws.report.materialRatio, state.gradeGood, state.gradeNormal),
                            Modifier.weight(1f)
                        )
                        KpiTile(
                            "단품생산금액",
                            formatMoney(ws.report.salesAmount),
                            "${formatInt(ws.report.producedQty)}대/개",
                            Modifier.weight(1f),
                            unit = "원"
                        )
                    }
                }
                item {
                    TwoCol {
                        KpiTile(
                            "판매금액",
                            formatMoney(ws.report.finishedSalesAmount),
                            "${formatInt(ws.report.finishedProducedQty)}대/개",
                            Modifier.weight(1f),
                            unit = "원"
                        )
                        KpiTile("자재사용금액", formatMoney(ws.report.usageAmount), "생산에 들어간 자재", Modifier.weight(1f), unit = "원")
                    }
                }
                item {
                    TwoCol {
                        KpiTile("자재입고금액", formatMoney(ws.report.purchaseAmount), "입고 수량 × 단가", Modifier.weight(1f), unit = "원")
                        KpiTile("현자재 총금액", formatMoney(ws.report.stockAmount), "현재고 × 단가", Modifier.weight(1f), unit = "원")
                    }
                }
                item {
                    TwoCol {
                        KpiTile("현단품 총금액", formatMoney(ws.report.productStockAmount), "사내+서열", Modifier.weight(1f), unit = "원")
                        val low = ws.materials.count { it.status != StockStatus.OK }
                        KpiTile("자재경보", "$low", "안전재고 이하", Modifier.weight(1f), unit = "건", onClick = { onAlert("material") })
                    }
                }
                item {
                    TwoCol {
                        val productLow = ws.products.count { it.stockLow }
                        val sequenceLow = ws.products.sumOf { it.sequenceAlerts }
                        KpiTile("단품경보", "$productLow", "사내 안전재고 이하", Modifier.weight(1f), unit = "건", onClick = { onAlert("product") })
                        KpiTile("서열경보", "$sequenceLow", "서열장 리미트 이하", Modifier.weight(1f), unit = "건", onClick = { onAlert("sequence") })
                    }
                }
                val need = ws.required.filter { it.shortage > 0 }
                if (need.isNotEmpty()) {
                    item { SectionTitle("월계획 대비 부족") }
                    items(need.take(8), key = { "need-${it.materialId}" }) { r ->
                        AppListCard(
                            title = "NO.${r.codeNo}  ${r.name}",
                            subtitle = "필요 ${formatQty(r.required)} / 현재 ${formatQty(r.current)} · 부족 ${formatQty(r.shortage)} ${r.unit}${if (r.selfMade) " · 자체생산" else ""}",
                            onClick = { onMaterial(r.materialId) }
                        )
                    }
                }
                item {
                    Text(
                        "현장 통신이 약해도 이 단말에서 바로 입력할 수 있습니다. 퇴근 전 백업을 권장합니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
