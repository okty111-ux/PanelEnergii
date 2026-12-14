package pl.okty.panelenergii.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import pl.okty.panelenergii.DashboardViewModel
import pl.okty.panelenergii.data.Metric
import pl.okty.panelenergii.data.Source
import pl.okty.panelenergii.data.TileConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(vm: DashboardViewModel, isTv: Boolean, onOpenSettings: () -> Unit) {
    var editMode by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    val columns = if (isTv) vm.settings.tvColumns.coerceIn(2, 6) else vm.settings.columns.coerceIn(1, 4)
    val lastUpdate = vm.metrics.values.maxOfOrNull { it.updatedAt }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Panel Energii")
                        Text(
                            if (editMode) (if (isTv) "◀ ▶ przesuwa kafelek, 1/2 zmienia szerokość" else "Przytrzymaj i przeciągnij kafelek")
                            else lastUpdate?.let { "aktualizacja ${timeFmt.format(Date(it))}" } ?: "brak danych",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    if (!editMode) {
                        if (vm.refreshing) {
                            CircularProgressIndicator(Modifier.padding(12.dp).size(22.dp), strokeWidth = 2.dp)
                        } else {
                            IconButton(onClick = { vm.refresh(force = true) }) {
                                Icon(Icons.Default.Refresh, "Odśwież")
                            }
                        }
                    }
                    if (editMode && isTv) IconButton(onClick = { showAdd = true }) {
                        Icon(Icons.Default.Add, "Dodaj kafelek")
                    }
                    IconButton(onClick = { editMode = !editMode }) {
                        Icon(if (editMode) Icons.Default.Check else Icons.Default.Edit, "Edytuj układ")
                    }
                    if (!editMode) IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, "Ustawienia")
                    }
                },
            )
        },
        floatingActionButton = {
            if (editMode && !isTv) ExtendedFloatingActionButton(
                onClick = { showAdd = true },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text("Dodaj kafelek") },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = vm.refreshing,
            onRefresh = { vm.refresh(force = true) },
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            Column(Modifier.fillMaxSize()) {
                vm.errors.forEach { (source, msg) -> ErrorBanner(source, msg) }

                if (vm.layout.isEmpty()) {
                    EmptyState(
                        hasSources = with(vm.settings) { seEnabled || tuyaEnabled || energaEnabled },
                        onSettings = onOpenSettings,
                        onAdd = { editMode = true; showAdd = true },
                    )
                } else {
                    TileGrid(vm, columns, editMode, isTv)
                }
            }
        }
    }

    if (showAdd) {
        AddTileSheet(
            available = vm.availableToAdd(),
            onAdd = { vm.addTile(it) },
            onDismiss = { showAdd = false },
        )
    }
}

@Composable
private fun TileGrid(vm: DashboardViewModel, columns: Int, editMode: Boolean, isTv: Boolean) {
    val gridState = rememberLazyGridState()
    var draggingId by remember { mutableStateOf<String?>(null) }
    var startOffset by remember { mutableStateOf(Offset.Zero) }
    var dragDelta by remember { mutableStateOf(Offset.Zero) }

    val dragModifier = if (editMode && !isTv) Modifier.pointerInput(Unit) {
        detectDragGesturesAfterLongPress(
            onDragStart = { pos ->
                gridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                    pos.x >= info.offset.x && pos.x <= info.offset.x + info.size.width &&
                        pos.y >= info.offset.y && pos.y <= info.offset.y + info.size.height
                }?.let { info ->
                    draggingId = info.key as? String
                    startOffset = Offset(info.offset.x.toFloat(), info.offset.y.toFloat())
                    dragDelta = Offset.Zero
                }
            },
            onDrag = { change, amount ->
                val id = draggingId
                if (id != null) {
                    change.consume()
                    dragDelta += amount
                    val items = gridState.layoutInfo.visibleItemsInfo
                    val me = items.firstOrNull { it.key == id }
                    if (me != null) {
                        val center = startOffset + dragDelta +
                            Offset(me.size.width / 2f, me.size.height / 2f)
                        val target = items.firstOrNull { t ->
                            t.key != id &&
                                center.x >= t.offset.x && center.x <= t.offset.x + t.size.width &&
                                center.y >= t.offset.y && center.y <= t.offset.y + t.size.height
                        }
                        if (target != null) {
                            val from = vm.layout.indexOfFirst { it.metricId == id }
                            val to = vm.layout.indexOfFirst { it.metricId == target.key }
                            vm.move(from, to)
                        }
                    }
                }
            },
            onDragEnd = {
                draggingId = null
                dragDelta = Offset.Zero
                vm.saveLayout()
            },
            onDragCancel = {
                draggingId = null
                dragDelta = Offset.Zero
                vm.saveLayout()
            },
        )
    } else Modifier

    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = gridState,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .then(dragModifier),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(
            items = vm.layout,
            key = { it.metricId },
            span = { GridItemSpan(it.span.coerceIn(1, maxLineSpan)) },
        ) { cfg ->
            val isDragging = cfg.metricId == draggingId
            val itemModifier = if (isDragging) {
                Modifier
                    .zIndex(1f)
                    .graphicsLayer {
                        val info = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == cfg.metricId }
                        if (info != null) {
                            translationX = startOffset.x + dragDelta.x - info.offset.x
                            translationY = startOffset.y + dragDelta.y - info.offset.y
                        }
                        scaleX = 1.04f
                        scaleY = 1.04f
                        shadowElevation = 16f
                    }
            } else Modifier.animateItem()

            Tile(
                metric = vm.metrics[cfg.metricId],
                cfg = cfg,
                columns = columns,
                editMode = editMode,
                isTv = isTv,
                onClick = { vm.toggle(cfg.metricId) },
                onCycleSpan = { vm.cycleSpan(cfg.metricId, columns) },
                onShift = { vm.shift(cfg.metricId, it) },
                onRemove = { vm.removeTile(cfg.metricId) },
                modifier = itemModifier,
            )
        }
    }
}

@Composable
private fun Tile(
    metric: Metric?,
    cfg: TileConfig,
    columns: Int,
    editMode: Boolean,
    isTv: Boolean,
    onClick: () -> Unit,
    onCycleSpan: () -> Unit,
    onShift: (Int) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = Color(metric?.source?.color ?: 0xFF90A4AE)
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val border = if (focused) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else null
    val shape = RoundedCornerShape(18.dp)
    val colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    val minH = if (isTv) 132.dp else 112.dp
    val cardModifier = modifier.fillMaxWidth().heightIn(min = minH)

    val content: @Composable () -> Unit = {
        Box {
            Row(Modifier.height(IntrinsicSize.Min)) {
                Box(Modifier.width(5.dp).fillMaxHeight().background(accent))
                Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp)) {
                    Text(
                        metric?.title ?: "Brak danych (${cfg.metricId.substringBefore(':')})",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(end = if (editMode && !isTv) 56.dp else 0.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        val isOn = metric?.toggle
                        Text(
                            metric?.value ?: "—",
                            style = if (cfg.span > 1) MaterialTheme.typography.displaySmall
                            else MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = when (isOn) {
                                true -> Color(0xFF43A047)
                                false -> MaterialTheme.colorScheme.outline
                                null -> MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                        )
                        if (!metric?.unit.isNullOrEmpty()) {
                            Text(
                                " ${metric?.unit}",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 4.dp),
                            )
                        }
                    }
                    val series = metric?.series
                    if (series != null && series.isNotEmpty() && cfg.span > 1) {
                        Spacer(Modifier.height(8.dp))
                        MiniBars(series, accent)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        listOfNotNull(
                            metric?.subtitle?.takeIf { it.isNotBlank() },
                            metric?.toggle?.let { "kliknij, aby przełączyć" },
                            metric?.let { timeFmt.format(Date(it.updatedAt)) },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                        maxLines = 1,
                    )
                    if (editMode && isTv) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            EditChip("◀") { onShift(-1) }
                            EditChip("▶") { onShift(1) }
                            if (columns > 1) EditChip("${cfg.span}/$columns", onCycleSpan)
                            EditChip("✕", onRemove)
                        }
                    }
                }
            }
            if (editMode && !isTv) {
                Row(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                    if (columns > 1) {
                        Box(Modifier.padding(top = 6.dp, end = 2.dp)) {
                            EditChip("${cfg.span}/$columns", onCycleSpan)
                        }
                    }
                    IconButton(onClick = onRemove, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.Close, "Usuń kafelek", Modifier.size(18.dp))
                    }
                }
            }
        }
    }

    if (editMode) {
        Card(modifier = cardModifier, shape = shape, colors = colors, border = border) { content() }
    } else {
        // każdy kafelek jest "klikalny", żeby pilot mógł na nim stanąć; przełącza tylko przełączniki Tuya
        Card(
            onClick = onClick,
            modifier = cardModifier,
            shape = shape,
            colors = colors,
            border = border,
            interactionSource = interaction,
        ) { content() }
    }
}

@Composable
private fun EditChip(label: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
        contentColor = if (focused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
        interactionSource = interaction,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun MiniBars(series: List<Float>, color: Color) {
    Canvas(Modifier.fillMaxWidth().height(48.dp)) {
        val max = series.maxOrNull()?.takeIf { it > 0f } ?: 1f
        val bw = size.width / series.size
        series.forEachIndexed { i, v ->
            val h = (v.coerceAtLeast(0f) / max) * size.height
            drawRect(
                color = color,
                topLeft = Offset(i * bw + bw * 0.15f, size.height - h),
                size = Size(bw * 0.7f, h),
            )
        }
    }
}

@Composable
private fun ErrorBanner(source: Source, msg: String) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(Modifier.width(8.dp))
            Text(
                "${source.label}: $msg",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
}

@Composable
private fun EmptyState(hasSources: Boolean, onSettings: () -> Unit, onAdd: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            if (hasSources) "Nie masz jeszcze kafelków." else "Najpierw podaj dane logowania do chmur.",
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(16.dp))
        if (hasSources) Button(onClick = onAdd) { Text("Dodaj kafelki") }
        else Button(onClick = onSettings) { Text("Otwórz ustawienia") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddTileSheet(available: List<Metric>, onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var added by remember { mutableStateOf(setOf<String>()) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        if (available.isEmpty()) {
            Text(
                "Brak nowych wartości. Odśwież dane albo skonfiguruj kolejne źródło.",
                modifier = Modifier.padding(24.dp),
            )
        } else {
            LazyColumn(Modifier.padding(bottom = 24.dp)) {
                items(available, key = { it.id }) { m ->
                    val done = m.id in added
                    ListItem(
                        overlineContent = { Text(m.source.label, color = Color(m.source.color)) },
                        headlineContent = { Text(m.title) },
                        supportingContent = { Text("${m.value} ${m.unit}".trim()) },
                        trailingContent = {
                            Icon(if (done) Icons.Default.Check else Icons.Default.Add, null)
                        },
                        modifier = Modifier.clickable(enabled = !done) {
                            onAdd(m.id)
                            added = added + m.id
                        },
                    )
                }
            }
        }
    }
}
