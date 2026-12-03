package kr.baraplt.material.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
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
import kr.baraplt.material.ui.components.GhostButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    state: AppUiState,
    vm: AppViewModel,
    onBack: () -> Unit
) {
    var type by remember { mutableStateOf<String?>(null) }
    var selectedDay by remember(state.month) { mutableStateOf<Int?>(null) }
    var deleting by remember { mutableStateOf<StockMovementEntity?>(null) }
    val materials = state.workspace?.materials?.associateBy { it.id }.orEmpty()
    val monthRows = state.workspace?.movements.orEmpty()
        .filter { type == null || it.type == type }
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
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = type == null, onClick = { type = null }, label = { Text("전체") })
                    MovementType.entries.forEach { t ->
                        FilterChip(selected = type == t.name, onClick = { type = t.name }, label = { Text(t.label) })
                    }
                }
            }
            item {
                Text(
                    if (selectedDay == null) {
                        "날짜를 누르면 그날 이력만 보입니다. 같은 날짜를 다시 누르면 이달 전체가 나옵니다."
                    } else {
                        "${state.month.month}월 ${selectedDay}일 · ${rows.size}건"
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
                val label = runCatching { MovementType.valueOf(mv.type).label }.getOrDefault(mv.type)
                AppCard {
                    Text("$label  ${mat?.name ?: "?"}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${mv.occurredOn} · ${formatQty(mv.qty)} ${mat?.unit.orEmpty()} · ${mv.createdBy}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (mv.note.isNotBlank()) Text(mv.note, style = MaterialTheme.typography.bodyMedium)
                    if (state.canEditMovement(mv.type, mv.note)) {
                        GhostButton("삭제") { deleting = mv }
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
    val doomed = deleting
    if (doomed != null) {
        val mat = materials[doomed.materialId]
        val label = runCatching { MovementType.valueOf(doomed.type).label }.getOrDefault(doomed.type)
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("삭제할까요?") },
            text = { Text("$label  ${mat?.name ?: "?"} · ${doomed.occurredOn} · ${formatQty(doomed.qty)} ${mat?.unit.orEmpty()}") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteMovement(doomed)
                    deleting = null
                }) { Text("예") }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("아니오") }
            }
        )
    }
}
