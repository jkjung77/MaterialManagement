package kr.baraplt.material.ui.stocktake

import kr.baraplt.material.ui.components.rememberLeaveGuard
import kr.baraplt.material.ui.components.DateField
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kr.baraplt.material.domain.ItemMatch
import kr.baraplt.material.ui.components.rememberBarcodeScan
import kr.baraplt.material.domain.formatQty
import kr.baraplt.material.domain.formatQtyExact
import kr.baraplt.material.domain.parseNumber
import kr.baraplt.material.ui.AppUiState
import kr.baraplt.material.ui.AppViewModel
import kr.baraplt.material.ui.components.AppCard
import kr.baraplt.material.ui.components.AppScreenScaffold
import kr.baraplt.material.ui.components.AppSearchField
import kr.baraplt.material.ui.components.KeyValue
import kr.baraplt.material.ui.components.LockedBanner
import kr.baraplt.material.ui.components.NumberField
import kr.baraplt.material.ui.components.PrimaryButton
import kr.baraplt.material.ui.components.TextFieldPlain

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StocktakeScreen(
    state: AppUiState,
    vm: AppViewModel,
    onBack: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    // 손댄 품목만 담는다. 전부 채워 두면 화면을 연 사이 들어온 입고까지 조정으로 지워진다.
    val drafts = remember { mutableStateMapOf<Long, String>() }
    val reasons = remember { mutableStateMapOf<Long, String>() }
    var submitted by remember { mutableStateOf(false) }
    var date by remember(state.month) { mutableStateOf(vm.todayInMonth()) }
    val manager = state.role.name == "MANAGER"
    val all = state.workspace?.materials.orEmpty()
    val counts = all.mapNotNull { m ->
        val physical = drafts[m.id]?.let(::parseNumber) ?: return@mapNotNull null
        if (kotlin.math.abs(physical - m.current) >= 0.0001) m.id to physical else null
    }.toMap()
    val leave = rememberLeaveGuard(counts.isNotEmpty() && !submitted, onBack)
    val materials = all.filter {
        ItemMatch.matches(it.codeNo, it.name, query, it.barcode)
    }
    val scan = rememberBarcodeScan(onError = vm::show) { query = it }
    AppScreenScaffold(title = "재고조사", onBack = leave) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                Modifier.weight(1f).padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (state.closed) item { LockedBanner(true) }
                if (!state.closed) item {
                    Text(
                        if (manager) "센 수량이 장부와 다른 품목만 고치세요. 승인하면 차이만큼 재고가 조정됩니다."
                        else "재고조사 조정은 관리책임자만 승인할 수 있습니다. 장부재고는 볼 수 있습니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (manager && !state.closed) item { DateField(date, { date = it }, state.month, "실사일") }
                item {
                    AppSearchField(query, { query = it }, "자재명 / 번호 / 바코드", Modifier.fillMaxWidth(), onScan = scan)
                }
                if (materials.isEmpty()) {
                    item {
                        Text(
                            if (all.isEmpty()) "등록된 자재가 없습니다." else "찾는 자재가 없습니다.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                items(materials, key = { it.id }) { m ->
                    val typed = drafts[m.id] ?: formatQtyExact(m.current)
                    val physical = parseNumber(typed)
                    val diff = if (physical == null) 0.0 else physical - m.current
                    val changed = physical != null && kotlin.math.abs(diff) >= 0.0001
                    AppCard {
                        Text("NO.${m.codeNo}  ${m.name}", style = MaterialTheme.typography.titleMedium)
                        KeyValue("장부재고", "${formatQty(m.current)} ${m.unit}")
                        if (manager && !state.closed) {
                            NumberField(typed, { drafts[m.id] = it }, "실사수량", suffix = m.unit)
                        }
                        if (changed) {
                            KeyValue("차이", "${if (diff > 0) "+" else ""}${formatQty(diff)} ${m.unit}")
                            TextFieldPlain(
                                reasons[m.id].orEmpty(),
                                { reasons[m.id] = it },
                                "수정 사유",
                                Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
            if (manager && !state.closed) {
                PrimaryButton(
                    text = if (counts.isEmpty()) "장부와 다른 품목이 없습니다" else "차이 ${counts.size}건 승인 · 조정 반영",
                    onClick = {
                        if (submitted) return@PrimaryButton
                        submitted = true
                        vm.applyStocktake(counts, reasons.filterKeys { it in counts }, date)
                        onBack()
                    },
                    enabled = !submitted && counts.isNotEmpty(),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    }
}
