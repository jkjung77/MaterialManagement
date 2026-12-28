package kr.baraplt.material.ui.product

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kr.baraplt.material.data.entity.MaterialEntity
import kr.baraplt.material.domain.ItemMatch
import kr.baraplt.material.domain.MovementType
import kr.baraplt.material.domain.ProductSnapshot
import kr.baraplt.material.domain.formatInt
import kr.baraplt.material.domain.formatQty
import kr.baraplt.material.domain.formatQtyExact
import kr.baraplt.material.domain.parseNumber
import kr.baraplt.material.ui.AppUiState
import kr.baraplt.material.ui.AppViewModel
import kr.baraplt.material.ui.components.AppCard
import kr.baraplt.material.ui.components.AppSearchField
import kr.baraplt.material.ui.components.ConfirmDialog
import kr.baraplt.material.ui.components.DateField
import kr.baraplt.material.ui.components.GhostButton
import kr.baraplt.material.ui.components.KeyValue
import kr.baraplt.material.ui.components.NumberField
import kr.baraplt.material.ui.components.TextFieldPlain

private val UNITS = listOf("ea", "kg", "m", "roll")

/** 단품 상세의 「부품자재로 쓰기」 칸. */
@Composable
fun MadeMaterialCard(state: AppUiState, vm: AppViewModel, p: ProductSnapshot, guard: (() -> Unit) -> Unit) {
    var linking by remember { mutableStateOf(false) }
    var unlinking by remember { mutableStateOf(false) }
    val material = state.workspace?.materials?.firstOrNull { it.id == p.madeMaterialId }
    AppCard {
        if (material == null) {
            Text(
                "생산해서 다른 단품의 부품자재로 쓰면 자재로 등록하세요. 생산실적만 넣으면 그 자재가 저절로 입고됩니다.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (state.mastersReachable) {
                Spacer(Modifier.height(8.dp))
                GhostButton("자재로 바로 등록") {
                    if (state.closed) vm.show("마감된 달입니다. 홈에서 이번 달로 바꾼 뒤 등록하세요")
                    else guard { linking = true }
                }
            }
        } else {
            Text("NO.${material.codeNo}  ${material.name}", style = MaterialTheme.typography.titleSmall)
            KeyValue("입고 시작일", p.madeFrom)
            KeyValue("이달 자재로 입고", "${formatInt(p.toMaterial)} ${material.unit}")
            KeyValue("자재 현재고", "${formatQty(material.current)} ${material.unit}")
            Text(
                "생산실적을 넣거나 고치면 자재 입고도 같이 바뀝니다. 자재 입고 화면에 또 넣지 마세요.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (state.mastersReachable) {
                Spacer(Modifier.height(8.dp))
                GhostButton("자재 연결 끊기") {
                    if (state.closed) vm.show("마감된 달입니다. 홈에서 이번 달로 바꾼 뒤 끊으세요")
                    else guard { unlinking = true }
                }
            }
        }
    }
    if (linking) MadeMaterialDialog(state, vm, p) { linking = false }
    if (unlinking) {
        ConfirmDialog(
            title = "자재 연결을 끊을까요?",
            text = "이달 자재로 들어간 ${formatInt(p.toMaterial)}개가 자재에서 빠지고 단품 사내 재고로 돌아갑니다. " +
                "등록할 때 옮긴 시작재고는 자재에 남습니다. 자재와 단품은 지워지지 않습니다.",
            confirm = "끊기",
            onDismiss = { unlinking = false },
            onConfirm = { vm.unlinkMadeMaterial(p.id) }
        )
    }
}

@Composable
private fun MadeMaterialDialog(state: AppUiState, vm: AppViewModel, p: ProductSnapshot, onDismiss: () -> Unit) {
    val materials = state.workspace?.materials.orEmpty()
    val monthStart = "${state.month.value}-01"
    // 이름이 같은 자재가 있으면 이미 따로 등록해 쓰던 것일 때가 많다.
    val same = remember { materials.firstOrNull { it.name.trim() == p.name.trim() } }
    var asNew by remember { mutableStateOf(same == null) }
    var pickedId by remember { mutableStateOf(same?.id) }
    var query by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(p.name) }
    var unit by remember { mutableStateOf("ea") }
    var price by remember { mutableStateOf(p.materialCost.takeIf { it > 0 }?.let(::formatQtyExact).orEmpty()) }
    var from by remember { mutableStateOf(if (same == null) monthStart else vm.todayInMonth()) }
    var moveOpening by remember { mutableStateOf(same == null) }
    var saving by remember { mutableStateOf(false) }

    fun mode(new: Boolean) {
        asNew = new
        // 새 자재는 겹칠 입고가 없어 달 처음부터, 쓰던 자재는 이미 넣은 입고와 겹치지 않게 오늘부터가 기본이다.
        from = if (new) monthStart else vm.todayInMonth()
        moveOpening = new
    }

    val picked = materials.firstOrNull { it.id == pickedId }
    val moving = state.workspace?.production.orEmpty().filter { it.productId == p.id && it.workDate >= from }.sumOf { it.qty }
    val typed = if (asNew || picked == null) 0 else state.workspace?.movements.orEmpty().count {
        it.materialId == picked.id && it.type == MovementType.INBOUND.name && it.occurredOn >= from
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("자재로 등록") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = asNew, onClick = { mode(true) }, label = { Text("새 자재") })
                    FilterChip(selected = !asNew, onClick = { mode(false) }, label = { Text("있는 자재") })
                }
                if (asNew) {
                    TextFieldPlain(name, { name = it }, "자재명(품목)")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        UNITS.forEach { u -> FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(u) }) }
                    }
                    NumberField(price, { price = it }, "단위당 단가", suffix = "원")
                    Hint("단가는 이 단품의 자재비로 채웠습니다. 자재번호는 다음 빈 번호가 들어갑니다.")
                } else {
                    if (picked != null) Text("선택: NO.${picked.codeNo}  ${picked.name}", style = MaterialTheme.typography.titleSmall)
                    AppSearchField(query, { query = it }, "자재검색 (번호 또는 품명)")
                    if (query.isNotBlank()) {
                        val found = materials.filter { ItemMatch.matches(it.codeNo, it.name, query, it.barcode) }
                        if (found.isEmpty()) Text("찾는 자재가 없습니다.", style = MaterialTheme.typography.bodyMedium)
                        found.take(5).forEach { m ->
                            OutlinedButton(
                                onClick = {
                                    pickedId = m.id
                                    query = ""
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("NO.${m.codeNo}  ${m.name}", maxLines = 2) }
                        }
                        if (found.size > 5) Hint("더 입력하면 목록이 줄어듭니다.")
                    }
                }
                DateField(from, { from = it }, state.month, "입고 시작일")
                Hint("이 날짜부터 생산한 수량이 1개당 1 ${if (asNew) unit else picked?.unit ?: "ea"}씩 자재로 들어갑니다. 지금까지 넣은 생산 ${formatInt(moving)}개가 바로 옮겨집니다.")
                if (p.opening > 0) {
                    SwitchRow("이달 사내 시작재고 ${formatInt(p.opening)}개도 자재로 옮기기", moveOpening) { moveOpening = it }
                }
                if (typed > 0) {
                    Text(
                        "이 날짜 뒤로 이 자재에 직접 넣은 입고가 ${typed}건 있습니다. 생산분을 넣은 것이면 두 번 잡히니, 등록한 뒤 자재입출고 이력에서 지우세요.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && (if (asNew) name.isNotBlank() else picked != null),
                onClick = {
                    saving = true
                    vm.linkMadeMaterial(
                        productId = p.id,
                        materialId = if (asNew) null else picked?.id,
                        draft = if (!asNew) null else MaterialEntity(
                            codeNo = 0,
                            name = name.trim(),
                            unit = unit,
                            unitPrice = parseNumber(price) ?: 0.0,
                            safetyStock = p.safetyStock.toDouble()
                        ),
                        from = from,
                        moveOpening = moveOpening && p.opening > 0
                    ) { ok -> if (ok) onDismiss() else saving = false }
                }
            ) { Text("등록") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } }
    )
}

@Composable
fun SwitchRow(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
