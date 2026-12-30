package kr.baraplt.material.ui.home

import kr.baraplt.material.domain.formatInt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kr.baraplt.material.domain.StockStatus
import kr.baraplt.material.domain.formatQty
import kr.baraplt.material.ui.AppUiState
import kr.baraplt.material.ui.components.AppListCard
import kr.baraplt.material.ui.components.AppScreenScaffold
import kr.baraplt.material.ui.components.StatusChip

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlertListScreen(
    state: AppUiState,
    kind: String,
    onBack: () -> Unit,
    onMaterial: (Long) -> Unit,
    onProduct: (Long) -> Unit,
    onSequence: (Long, Long) -> Unit
) {
    val ws = state.workspace
    val title = when (kind) {
        "product" -> "단품경보"
        "sequence" -> "서열경보"
        else -> "자재경보"
    }
    AppScreenScaffold(title = title, onBack = onBack) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (kind) {
                "product" -> {
                    val rows = ws?.products?.filter { it.stockLow }.orEmpty()
                    if (rows.isEmpty()) {
                        item { Text("사내 안전재고 이하인 단품이 없습니다.", style = MaterialTheme.typography.bodyMedium) }
                    }
                    items(rows, key = { it.id }) { p ->
                        AppListCard(
                            title = "NO.${p.codeNo}  ${p.name}",
                            subtitle = "사내 ${formatInt(p.inhouse)} · 안전 ${formatInt(p.safetyStock)} · 이달 생산 ${formatInt(p.produced)}",
                            onClick = { onProduct(p.id) }
                        )
                    }
                }
                "sequence" -> {
                    val rows = ws?.products?.filter { it.sequenceLow }.orEmpty()
                    if (rows.isEmpty()) {
                        item { Text("서열장 리미트 이하인 단품이 없습니다.", style = MaterialTheme.typography.bodyMedium) }
                    } else {
                        item {
                            Text(
                                "누르면 그 서열장으로 갑니다. 리미트는 거기서 「기초정보 수정」으로 바꿉니다.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    rows.forEach { p ->
                        if (p.places.isEmpty()) {
                            item(key = p.id) {
                                AppListCard(
                                    title = "NO.${p.codeNo}  ${p.name}",
                                    subtitle = "서열 ${formatInt(p.sequence)} · 안전 ${formatInt(p.safetyStock)}",
                                    onClick = { onProduct(p.id) }
                                )
                            }
                        }
                        items(p.lowPlaces, key = { "${p.id}-${it.placeId}" }) { line ->
                            AppListCard(
                                title = "NO.${p.codeNo}  ${p.name}",
                                subtitle = "${line.name} ${formatInt(line.current)} · 리미트 ${formatInt(line.limitOr(p.safetyStock))}" +
                                    if (line.limit == null) " (단품 안전재고)" else "",
                                onClick = { onSequence(p.id, line.placeId) }
                            )
                        }
                    }
                }
                else -> {
                    val rows = ws?.materials?.filter { it.status != StockStatus.OK }.orEmpty()
                    if (rows.isEmpty()) {
                        item { Text("안전재고 이하인 자재가 없습니다.", style = MaterialTheme.typography.bodyMedium) }
                    }
                    items(rows, key = { it.id }) { m ->
                        AppListCard(
                            title = "NO.${m.codeNo}  ${m.name}",
                            subtitle = "현재고 ${formatQty(m.current)} ${m.unit} · 안전 ${formatQty(m.safetyStock)} · 리드타임 ${m.leadTimeDays}일",
                            onClick = { onMaterial(m.id) },
                            trailing = { StatusChip(m.status) }
                        )
                    }
                }
            }
        }
    }
}
