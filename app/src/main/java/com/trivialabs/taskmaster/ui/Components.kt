package com.trivialabs.taskmaster.ui

import android.content.Context
import android.text.format.DateUtils
import android.text.format.Formatter
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.trivialabs.taskmaster.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items

fun fmt(ctx: Context, bytes: Long): String = Formatter.formatShortFileSize(ctx, bytes)

// ------------------------------------------------------------------ icons

object IconCache {
    private val cache = LruCache<String, ImageBitmap>(250)
    fun peek(pkg: String): ImageBitmap? = cache.get(pkg)
    fun load(ctx: Context, pkg: String): ImageBitmap? =
        cache.get(pkg) ?: runCatching {
            ctx.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
        }.getOrNull()?.also { cache.put(pkg, it) }
}

@Composable
fun AppIcon(pkg: String, size: Dp) {
    val appCtx = LocalContext.current.applicationContext
    val bmp by produceState<ImageBitmap?>(IconCache.peek(pkg), pkg) {
        if (value == null) value = withContext(Dispatchers.IO) { IconCache.load(appCtx, pkg) }
    }
    val b = bmp
    if (b != null) {
        Image(b, null, Modifier.size(size).clip(RoundedCornerShape(12.dp)))
    } else {
        Icon(Icons.Rounded.Android, null, Modifier.size(size), tint = MaterialTheme.colorScheme.primary)
    }
}

// ------------------------------------------------------------------ pie chart

data class PieSlice(val label: String, val value: Float, val color: Color)

@Composable
fun PieChart(
    slices: List<PieSlice>,
    centerTop: String,
    centerBottom: String,
    modifier: Modifier = Modifier,
) {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val anim by animateFloatAsState(if (started) 1f else 0f, tween(1100), label = "pie")
    val total = slices.sumOf { it.value.toDouble() }.toFloat().coerceAtLeast(1f)
    val track = MaterialTheme.colorScheme.surfaceContainerHigh

    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = size.minDimension * 0.2f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            val topLeft = Offset(stroke / 2, stroke / 2)
            drawArc(track, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
            var start = -90f
            slices.forEach { s ->
                val sweep = s.value / total * 360f * anim
                if (sweep > 0.5f) {
                    drawArc(s.color, start, (sweep - 1.5f).coerceAtLeast(0.1f), false, topLeft, arcSize, style = Stroke(stroke))
                }
                start += sweep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(centerTop, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(centerBottom, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ------------------------------------------------------------------ summary header

private val Blue = Color(0xFF4F8CFF)
private val Purple = Color(0xFFB06CFF)
private val Amber = Color(0xFFFFB74D)
private val Green = Color(0xFF3DDC97)
private val Red = Color(0xFFE5484D)

@Composable
fun SummaryCard(
    totalApps: Int,
    userApps: Int,
    systemApps: Int,
    live: Boolean,
    memory: MemorySnapshot?,
    storage: List<StorageInfo>,
) {
    val ctx = LocalContext.current
    Card(
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Launched apps", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(.75f))
                    Text("$totalApps", fontSize = 52.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text("$userApps user  •  $systemApps system", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(.8f))
                }
                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surface.copy(.55f)) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(if (live) Green else Amber))
                        Spacer(Modifier.width(6.dp))
                        Text(if (live) "LIVE" else "ESTIMATED", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (memory != null) {
                        Text("Memory (RAM)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        val slices = buildList {
                            val other = (memory.used - memory.userBytes - memory.systemBytes).coerceAtLeast(0)
                            if (memory.userBytes + memory.systemBytes > 0) {
                                add(PieSlice("User apps", memory.userBytes.toFloat(), Blue))
                                add(PieSlice("System apps", memory.systemBytes.toFloat(), Purple))
                                add(PieSlice("Other / cache", other.toFloat(), Amber))
                            } else {
                                add(PieSlice("Used", memory.used.toFloat(), Blue))
                            }
                            add(PieSlice("Available", memory.available.toFloat(), Green))
                        }
                        val pct = if (memory.total > 0) (memory.used * 100 / memory.total).toInt() else 0
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            PieChart(slices, "$pct%", "used", Modifier.size(138.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                slices.forEach { LegendRow(it.color, it.label, fmt(ctx, it.value.toLong())) }
                                Text("Total ${fmt(ctx, memory.total)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }

                    HorizontalDivider()
                    Text("Storage", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    storage.forEach { StorageRow(it) }
                    if (storage.none { it.removable }) {
                        Text("No SD card detected", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (storage.isNotEmpty()) {
                        Text(
                            "Total free: ${fmt(ctx, storage.sumOf { it.free })} of ${fmt(ctx, storage.sumOf { it.total })}",
                            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendRow(color: Color, label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(84.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun StorageRow(s: StorageInfo) {
    val ctx = LocalContext.current
    val frac = if (s.total > 0) s.used.toFloat() / s.total else 0f
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (s.removable) Icons.Rounded.SdCard else Icons.Rounded.Storage, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(s.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text("${fmt(ctx, s.free)} free of ${fmt(ctx, s.total)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LinearProgressIndicator(
            progress = { frac },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
            color = if (frac > .9f) Red else MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    }
}

// ------------------------------------------------------------------ controls

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ControlsBar(
    query: String, onQuery: (String) -> Unit,
    showSystem: Boolean, onShowSystem: (Boolean) -> Unit,
    sort: SortMode, onSort: (SortMode) -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            onClick = { onShowSystem(!showSystem) },
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Settings, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Show system apps", fontWeight = FontWeight.SemiBold)
                    Text("Include running system processes", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(showSystem, onShowSystem)
            }
        }
        OutlinedTextField(
            value = query, onValueChange = onQuery, singleLine = true,
            placeholder = { Text("Search apps") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton({ onQuery("") }) { Icon(Icons.Rounded.Close, "Clear") } },
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("Sort", Modifier.padding(top = 8.dp, end = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(SortMode.entries.toList()) { m ->
                FilterChip(selected = sort == m, onClick = { onSort(m) }, label = { Text(m.label) })
            }
        }
    }
}

@Composable
fun SectionHeader(title: String, count: Int, modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.background, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.secondaryContainer) {
                Text("$count", Modifier.padding(horizontal = 10.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

// ------------------------------------------------------------------ app row

@Composable
private fun MetricChip(text: String, color: Color) {
    Surface(shape = RoundedCornerShape(8.dp), color = color.copy(alpha = .16f)) {
        Text(text, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), color = color,
            style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun AppRow(
    app: AppProcess,
    selected: Boolean,
    cpuAvailable: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val shape = RoundedCornerShape(20.dp)
    val container = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
    Surface(shape = shape, color = container, modifier = modifier.fillMaxWidth().clip(shape).combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box {
                AppIcon(app.packageName, 46.dp)
                if (selected) {
                    Icon(Icons.Rounded.CheckCircle, null, Modifier.align(Alignment.BottomEnd).size(20.dp).background(MaterialTheme.colorScheme.surface, CircleShape), tint = MaterialTheme.colorScheme.primary)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(app.packageName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(2.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val cpu = app.cpuPercent
                    if (cpu != null) {
                        val c = when { cpu < 10f -> Color(0xFF2E9E5B); cpu < 40f -> Color(0xFFD08A00); else -> Color(0xFFD93A3A) }
                        MetricChip("CPU %.1f%%".format(cpu), c)
                    } else if (!cpuAvailable) {
                        MetricChip("CPU n/a", MaterialTheme.colorScheme.outline)
                    }
                    app.memoryBytes?.let { MetricChip("RAM ${fmt(ctx, it)}", MaterialTheme.colorScheme.primary) }
                    app.lastUsedMs?.let {
                        MetricChip(
                            DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString(),
                            MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
            }
            if (app.isProtected) {
                Icon(Icons.Rounded.Lock, "Protected", Modifier.padding(8.dp), tint = MaterialTheme.colorScheme.outline)
            } else {
                FilledTonalIconButton(
                    onClick = onStop,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = Red.copy(.15f), contentColor = Red),
                ) { Icon(Icons.Rounded.PowerSettingsNew, "Stop ${app.label}") }
            }
        }
    }
}

// ------------------------------------------------------------------ banner + dialogs + sheet

@Composable
fun SetupBanner(onClick: () -> Unit) {
    Card(
        onClick = onClick, shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Speed, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Unlock live CPU, RAM & auto force-stop", fontWeight = FontWeight.SemiBold)
                Text("Tap to see the 3 quick setup steps", style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.Rounded.Tune, null)
        }
    }
}

@Composable
private fun SetupItem(
    title: String, desc: String, done: Boolean,
    actionLabel: String? = null, onAction: (() -> Unit)? = null,
    extra: @Composable (() -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (done) Icons.Rounded.CheckCircle else Icons.Rounded.Warning, null,
                tint = if (done) Green else Amber, modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(title, fontWeight = FontWeight.SemiBold)
        }
        Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        extra?.invoke()
        if (!done && actionLabel != null && onAction != null) {
            FilledTonalButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@Composable
fun SetupDialog(
    caps: Capabilities,
    onOpenUsage: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onCopy: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val cmd = "adb shell pm grant ${ctx.packageName} android.permission.DUMP"
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onDismiss) { Text("Done") } },
        title = { Text("Unlock full features") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                SetupItem(
                    "1 · Usage access", "Lets the app see which apps were launched since boot.",
                    caps.usageAccess, "Open settings", onOpenUsage,
                )
                SetupItem(
                    "2 · Live processes, CPU & RAM",
                    "Android hides other apps' CPU from normal apps. Grant this one-time permission from a PC (USB debugging on), then reopen the app:",
                    caps.dump, "Copy ADB command", { onCopy(cmd) },
                ) {
                    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Text(cmd, Modifier.padding(10.dp), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    }
                }
                SetupItem(
                    "3 · Auto force-stop (optional)",
                    "Android doesn't allow apps to force-stop others. Enable “Task Master Force-Stop Helper” and the app will tap Force stop + OK on the App info screen for you.",
                    caps.accessibility, "Open accessibility settings", onOpenAccessibility,
                )
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StopSheet(
    targets: List<AppProcess>,
    onForceStop: () -> Unit,
    onQuickKill: () -> Unit,
    onAppInfo: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val stoppable = targets.filter { !it.isProtected }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (targets.size == 1) {
                val a = targets[0]
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    AppIcon(a.packageName, 56.dp)
                    Column {
                        Text(a.label, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(a.packageName, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val bits = listOfNotNull(
                            a.cpuPercent?.let { "CPU %.1f%%".format(it) },
                            a.memoryBytes?.let { "RAM ${fmt(ctx, it)}" },
                            if (a.isSystem) "System app" else "User app",
                        )
                        Text(bits.joinToString("  •  "), style = MaterialTheme.typography.bodySmall)
                    }
                }
            } else {
                Text("Stop ${targets.size} apps", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }

            if (targets.any { it.isSystem } && stoppable.isNotEmpty()) {
                Surface(shape = RoundedCornerShape(14.dp), color = Amber.copy(.18f)) {
                    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.Warning, null, tint = Amber)
                        Text("System apps may restart immediately or cause notifications, calls or sync to misbehave until they restart.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (stoppable.isEmpty()) {
                Text("This is a protected app (launcher, keyboard, system UI or Task Master itself) and can't be stopped from here.", style = MaterialTheme.typography.bodyMedium)
            } else {
                Button(onClick = onForceStop, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Red)) {
                    Icon(Icons.Rounded.PowerSettingsNew, null); Spacer(Modifier.width(8.dp)); Text("Force stop")
                }
                FilledTonalButton(onClick = onQuickKill, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.CleaningServices, null); Spacer(Modifier.width(8.dp)); Text("Quick kill (background)")
                }
                Text(
                    "Quick kill ends cached/background processes instantly. Force stop fully stops the app using the system App info screen (automatic when the helper is enabled).",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (onAppInfo != null) {
                OutlinedButton(onClick = onAppInfo, modifier = Modifier.fillMaxWidth()) { Text("Open App info") }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
        }
    }
}
