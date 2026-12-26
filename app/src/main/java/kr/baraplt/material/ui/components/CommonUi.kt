package kr.baraplt.material.ui.components

import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.runtime.remember
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kr.baraplt.material.domain.StockStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppScreenScaffold(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
                        }
                    }
                },
                actions = actions,
                windowInsets = WindowInsets(0)
            )
        },
        floatingActionButton = floatingActionButton,
        content = content
    )
}

@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val body: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.padding(16.dp), content = content)
    }
    if (onClick != null) {
        OutlinedCard(onClick = onClick, modifier = modifier.fillMaxWidth(), content = body)
    } else {
        OutlinedCard(modifier = modifier.fillMaxWidth(), content = body)
    }
}

@Composable
fun AppListCard(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    val item: @Composable () -> Unit = {
        ListItem(
            headlineContent = { Text(title) },
            supportingContent = subtitle?.let { { Text(it) } },
            leadingContent = leading,
            trailingContent = trailing,
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )
    }
    if (onClick != null) {
        OutlinedCard(onClick = onClick, modifier = modifier.fillMaxWidth()) { item() }
    } else {
        OutlinedCard(modifier = modifier.fillMaxWidth()) { item() }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.padding(vertical = 8.dp)
    )
}

@Composable
fun KpiTile(
    title: String,
    value: String,
    caption: String? = null,
    modifier: Modifier = Modifier,
    unit: String = "",
    onClick: (() -> Unit)? = null
) {
    val body: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(
                buildAnnotatedString {
                    append(value)
                    if (unit.isNotEmpty()) {
                        withStyle(MaterialTheme.typography.bodyMedium.toSpanStyle()) { append(unit) }
                    }
                },
                // 억 단위 금액이 좁은 칸에서 숫자 중간에 줄이 바뀌지 않게 한다.
                style = if (value.length > 11) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge
            )
            if (caption != null) {
                Spacer(Modifier.height(4.dp))
                Text(caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (onClick != null) {
        ElevatedCard(onClick = onClick, modifier = modifier.fillMaxHeight(), content = body)
    } else {
        ElevatedCard(modifier = modifier.fillMaxHeight(), content = body)
    }
}

@Composable
fun StatusChip(status: StockStatus, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val (label, container, labelColor) = when (status) {
        StockStatus.OK -> Triple("정상", scheme.secondaryContainer, scheme.onSecondaryContainer)
        StockStatus.LOW -> Triple("안전재고", scheme.tertiaryContainer, scheme.onTertiaryContainer)
        StockStatus.CRITICAL -> Triple("재고없음", scheme.errorContainer, scheme.onErrorContainer)
    }
    // 누르는 칩이 아니라 표시다. 칩으로 두면 이 자리를 누를 때 목록 줄이 눌리지 않는다.
    Surface(modifier = modifier, shape = RoundedCornerShape(8.dp), color = container, contentColor = labelColor) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onScan: (() -> Unit)? = null
) {
    val fillScan = rememberBarcodeScan { onQueryChange(it) }
    val scan = onScan ?: fillScan
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = {
            Row {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = "검색어 지우기")
                    }
                }
                IconButton(onClick = scan) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = "바코드 스캔")
                }
            }
        }
    )
}

@Composable
fun NumberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    suffix: String? = null,
    integer: Boolean = false,
    allowNegative: Boolean = false
) {
    val pattern = remember(integer, allowNegative) {
        Regex((if (allowNegative) "-?" else "") + if (integer) "\\d*" else "\\d*[.,]?\\d*")
    }
    OutlinedTextField(
        value = value,
        onValueChange = { raw ->
            if (raw.matches(pattern)) onValueChange(raw.replace(',', '.'))
        },
        label = { Text(label) },
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            // 정수 자판에는 음수 부호가 없는 폰이 있다.
            keyboardType = if (integer && !allowNegative) KeyboardType.Number else KeyboardType.Decimal
        ),
        trailingIcon = if (suffix != null) {
            { Text(suffix, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 8.dp)) }
        } else {
            null
        }
    )
}

@Composable
fun TextFieldPlain(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    singleLine: Boolean = true
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = singleLine
    )
}

@Composable
fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
    )
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
    ) {
        Text(text, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
    }
}

@Composable
fun GhostButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
    ) {
        Text(text, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
    }
}

@Composable
fun MonthSwitcher(
    label: String,
    closed: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        FilledTonalIconButton(onClick = onPrev) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "이전 달")
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.titleLarge)
            if (closed) {
                Text("마감됨", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        FilledTonalIconButton(onClick = onNext) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "다음 달")
        }
    }
}

@Composable
fun TwoCol(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier = modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
fun KeyValue(key: String, value: String, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            key,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Text(
            value,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.End
        )
    }
}

@Composable
fun LockedBanner(visible: Boolean, modifier: Modifier = Modifier) {
    if (!visible) return
    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
        )
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Default.Lock, contentDescription = null)
            Text(
                "마감된 달이라 볼 수만 있습니다. 고치려면 관리책임자가 마감을 해제해야 합니다.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
fun DayGrid(
    year: Int,
    month: Int,
    days: Int,
    qtyByDay: Map<Int, Int>,
    selected: Int?,
    showQty: Boolean = true,
    onSelect: (Int) -> Unit
) {
    val weekLabels = listOf("일", "월", "화", "수", "목", "금", "토")
    Row(Modifier.fillMaxWidth()) {
        weekLabels.forEach {
            Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Spacer(Modifier.height(6.dp))
    val offset = java.time.LocalDate.of(year, month, 1).dayOfWeek.value % 7
    val now = java.time.LocalDate.now()
    val today = if (now.year == year && now.monthValue == month) now.dayOfMonth else 0
    val cells = List(offset) { 0 } + (1..days).toList()
    cells.chunked(7).forEach { week ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            week.forEach { day ->
                if (day == 0) {
                    Spacer(Modifier.weight(1f).aspectRatio(1f))
                } else {
                    val qty = qtyByDay[day] ?: 0
                    val scheme = MaterialTheme.colorScheme
                    val bg = when {
                        selected == day -> scheme.primary
                        qty > 0 -> scheme.primaryContainer
                        else -> scheme.surface
                    }
                    val fg = when {
                        selected == day -> scheme.onPrimary
                        qty > 0 -> scheme.onPrimaryContainer
                        else -> scheme.onSurface
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(bg)
                            .border(
                                if (day == today) 2.dp else 1.dp,
                                if (day == today) scheme.primary else scheme.outlineVariant,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { onSelect(day) },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("$day", color = fg, style = MaterialTheme.typography.labelMedium)
                            if (showQty && qty > 0) {
                                Text(
                                    "$qty",
                                    color = fg,
                                    maxLines = 1,
                                    softWrap = false,
                                    style = if (qty > 9999) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }
            }
            repeat(7 - week.size) { Spacer(Modifier.weight(1f).aspectRatio(1f)) }
        }
        Spacer(Modifier.height(4.dp))
    }
}
