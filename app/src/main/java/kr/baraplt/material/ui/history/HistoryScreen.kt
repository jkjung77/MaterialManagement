package kr.baraplt.material.ui.history

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import kr.baraplt.material.ui.components.movementLabel
import kr.baraplt.material.ui.components.MovementDeleteDialog
import kr.baraplt.material.ui.components.MovementEditDialog
import kr.baraplt.material.ui.components.EDITABLE_MOVEMENT_TYPES
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kr.baraplt.material.data.entity.StockMovementEntity
import kr.baraplt.material.domain.MovementType
import kr.baraplt.material.domain.formatQty
import kr.baraplt.material.ui.AppUiState
import kr.baraplt.material.ui.AppViewModel
import kr.baraplt.material.ui.components.AppCard
import kr.baraplt.material.ui.components.AppScreenScaffold
import kr.baraplt.material.ui.components.DayGrid

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    state: AppUiState,
    vm: AppViewModel,
    onBack: () -> Unit
) {
    var type by remember { mutableStateOf<String?>(null) }
    var selectedDay by remember(state.month) { mutableStateOf<Int?>(null) }
    var editing by remember { mutableStateOf<StockMovementEntity?>(null) }
    var deleting by remember { mutableStateOf<StockMovementEntity?>(null) }
    val materials = state.workspace?.materials?.associateBy { it.id }.orEmpty()
    val monthRows = (state.workspace?.movements.orEmpty() + state.workspace?.madeRows.orEmpty())
        .filter { type == null || it.type == type }
        .sortedWith(compareByDescending<StockMovementEntity> { it.occurredOn }.thenByDescending { it.id })
    val marked = monthRows
        .mapNotNull { it.occurredOn.takeLast(2).toIntOrNull() }
        .distinct()
        .associateWith { 1 }
    val rows = if (selectedDay == null) {
        monthRows
    } else {
        val day = "%02d".format(selectedDay)
        monthRows.filter { it.occurredOn.endsWith("-$day") }
    }
    AppScreenScaffold(title = "자재입출고 이력", onBack = onBack) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(selected = type == null, onClick = { type = null }, label = { Text("전체") })
                    MovementType.entries.forEach { t ->
                        FilterChip(selected = type == t.name, onClick = { type = t.name }, label = { Text(t.label) })
                    }
                }
            }
            item {
                Text(
                    if (selectedDay == null) {
                        "${state.month.display()} ${rows.size}건 · 날짜를 누르면 그날만 보입니다."
                    } else {
                        "${state.month.month}월 ${selectedDay}일 ${rows.size}건 · 다시 누르면 이달 전체가 나옵니다."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            item {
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
            items(rows, key = { it.id }) { mv ->
                val mat = materials[mv.materialId]
                AppCard {
                    Text(
                        "${if (mv.id < 0) "자체생산 입고" else movementLabel(mv.type)} ${formatQty(mv.qty)} ${mat?.unit.orEmpty()}",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        if (mat != null) "NO.${mat.codeNo}  ${mat.name}" else "지워진 자재",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        listOf(mv.occurredOn, mv.createdBy).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (mv.note.isNotBlank()) Text(mv.note, style = MaterialTheme.typography.bodyMedium)
                    if (mv.id > 0 && state.canEditMovement(mv.type, mv.note)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            if (mv.type in EDITABLE_MOVEMENT_TYPES) {
                                TextButton(onClick = { editing = mv }) { Text("수정") }
                            }
                            TextButton(onClick = { deleting = mv }) { Text("삭제") }
                        }
                    }
                }
            }
            if (rows.isEmpty()) {
                item {
                    Text(
                        if (selectedDay == null) "이달 이력이 없습니다." else "그날 이력이 없습니다.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
    editing?.let { line ->
        val mat = materials[line.materialId]
        MovementEditDialog(line, mat?.unit.orEmpty(), state.month, onDismiss = { editing = null }) { qty, date, note ->
            vm.replaceMovement(line, qty, date, note)
        }
    }
    deleting?.let { line ->
        val mat = materials[line.materialId]
        MovementDeleteDialog(line, mat?.name.orEmpty(), mat?.unit.orEmpty(), onDismiss = { deleting = null }) {
            vm.deleteMovement(line)
        }
    }
}
