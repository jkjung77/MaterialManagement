package kr.baraplt.material.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kr.baraplt.material.data.entity.StockMovementEntity
import kr.baraplt.material.domain.MovementType
import kr.baraplt.material.domain.YearMonthKey
import kr.baraplt.material.domain.formatQty
import kr.baraplt.material.domain.formatQtyExact
import kr.baraplt.material.domain.parseNumber
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** 날짜는 달력에서만 고른다. 보고 있는 달 밖의 날짜는 고를 수 없다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(
    value: String,
    onValueChange: (String) -> Unit,
    month: YearMonthKey,
    label: String,
    modifier: Modifier = Modifier
) {
    var open by remember { mutableStateOf(false) }
    val presses = remember { MutableInteractionSource() }
    LaunchedEffect(presses) {
        presses.interactions.collect { if (it is PressInteraction.Release) open = true }
    }
    OutlinedTextField(
        value = value,
        onValueChange = {},
        readOnly = true,
        label = { Text(label) },
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        interactionSource = presses,
        trailingIcon = {
            Icon(
                Icons.Default.DateRange,
                contentDescription = "달력에서 고르기",
                modifier = Modifier.clickable { open = true }
            )
        }
    )
    if (!open) return
    val first = LocalDate.of(month.year, month.month, 1)
    val picked = runCatching { LocalDate.parse(value) }.getOrDefault(first)
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = picked.toUtcMillis(),
        initialDisplayedMonthMillis = first.toUtcMillis(),
        yearRange = month.year..month.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                val day = utcTimeMillis.toUtcDate()
                return day.year == month.year && day.monthValue == month.month
            }
        }
    )
    DatePickerDialog(
        onDismissRequest = { open = false },
        confirmButton = {
            TextButton(onClick = {
                picker.selectedDateMillis?.let { onValueChange(it.toUtcDate().toString()) }
                open = false
            }) { Text("확인") }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text("취소") } }
    ) {
        DatePicker(state = picker, showModeToggle = false)
    }
}

private fun LocalDate.toUtcMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private fun Long.toUtcDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

/** 날짜 칸을 눌렀을 때의 입력 창. [locked]가 있으면 입력 대신 그 이유와 [summary]만 보여 준다. */
@Composable
fun EntryDialog(
    title: String,
    locked: String?,
    summary: String,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (locked == null) {
                    content()
                } else {
                    Text(summary)
                    Text(locked)
                }
            }
        },
        confirmButton = {
            if (locked == null) TextButton(onClick = onSave) { Text("저장") }
            else TextButton(onClick = onDismiss) { Text("닫기") }
        },
        dismissButton = if (locked != null) null else {
            { TextButton(onClick = onDismiss) { Text("취소") } }
        }
    )
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } }
    )
}

/** 고치던 내용이 있으면 뒤로 갈 때 한 번 묻는다. 돌려준 함수를 화면의 뒤로 버튼에 쓴다. */
@Composable
fun rememberLeaveGuard(changed: Boolean, onLeave: () -> Unit): () -> Unit {
    var asking by remember { mutableStateOf(false) }
    BackHandler(enabled = changed) { asking = true }
    if (asking) {
        ConfirmDialog(
            title = "저장하지 않고 나갈까요?",
            text = "고친 내용이 저장되지 않습니다.",
            confirm = "나가기",
            onDismiss = { asking = false },
            onConfirm = onLeave
        )
    }
    return { if (changed) asking = true else onLeave() }
}

fun movementLabel(type: String): String =
    runCatching { MovementType.valueOf(type).label }.getOrDefault(type)

/** 재고조사 조정은 실사로만 생기므로 여기서 고치지 않는다. */
val EDITABLE_MOVEMENT_TYPES = setOf(
    MovementType.INBOUND.name,
    MovementType.SCRAP.name,
    MovementType.OUTBOUND.name
)

@Composable
fun MovementEditDialog(
    line: StockMovementEntity,
    unit: String,
    month: YearMonthKey,
    onDismiss: () -> Unit,
    onSave: (qty: Double, date: String, note: String) -> Unit
) {
    var qty by remember(line) { mutableStateOf(formatQtyExact(line.qty)) }
    var date by remember(line) { mutableStateOf(line.occurredOn) }
    var note by remember(line) { mutableStateOf(line.note) }
    val parsed = parseNumber(qty)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${movementLabel(line.type)} 수정") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (line.note.startsWith("생산불량")) {
                    Text("생산 불량으로 생긴 폐기입니다. 그날 생산실적을 다시 저장하면 이 수량이 덮입니다.")
                }
                NumberField(qty, { qty = it }, "수량", suffix = unit)
                DateField(date, { date = it }, month, "일자")
                TextFieldPlain(note, { note = it }, "메모")
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onSave(parsed ?: 0.0, date, note.trim())
                },
                enabled = parsed != null && parsed > 0.0
            ) { Text("저장") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } }
    )
}

@Composable
fun MovementDeleteDialog(
    line: StockMovementEntity,
    materialName: String,
    unit: String,
    onDismiss: () -> Unit,
    onDelete: () -> Unit
) {
    ConfirmDialog(
        title = "이 ${movementLabel(line.type)} 기록을 지울까요?",
        text = "$materialName · ${line.occurredOn} · ${formatQty(line.qty)} $unit",
        confirm = "삭제",
        onDismiss = onDismiss,
        onConfirm = onDelete
    )
}
