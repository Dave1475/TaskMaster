package com.trivialabs.taskmaster.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.trivialabs.taskmaster.ForceStopService
import com.trivialabs.taskmaster.MainViewModel
import com.trivialabs.taskmaster.data.AppProcess
import com.trivialabs.taskmaster.data.SortMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private fun openAppInfo(ctx: Context, pkg: String) {
    ctx.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun TaskManagerApp(vm: MainViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val snackbar = remember { SnackbarHostState() }

    var showSetup by remember { mutableStateOf(false) }
    var sheetTargets by remember { mutableStateOf<List<AppProcess>?>(null) }

    // Auto-refresh while the screen is visible.
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) { vm.refresh(); delay(4000) }
        }
    }
    LaunchedEffect(ui.message) {
        ui.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() }
    }
    BackHandler(ui.selected.isNotEmpty()) { vm.clearSelection() }

    val (userApps, systemApps) = remember(ui.apps, ui.query, ui.sort) {
        val q = ui.query.trim()
        val filtered = ui.apps.filter { q.isEmpty() || it.label.contains(q, true) || it.packageName.contains(q, true) }
        val cmp: Comparator<AppProcess> = when (ui.sort) {
            SortMode.CPU -> compareByDescending<AppProcess> { it.cpuPercent ?: -1f }
                .thenByDescending { it.memoryBytes ?: -1L }.thenBy { it.label.lowercase() }
            SortMode.MEMORY -> compareByDescending<AppProcess> { it.memoryBytes ?: -1L }
                .thenBy { it.label.lowercase() }
            SortMode.NAME -> compareBy { it.label.lowercase() }
            SortMode.RECENT -> compareByDescending<AppProcess> { it.lastUsedMs ?: 0L }
                .thenBy { it.label.lowercase() }
        }
        filtered.sortedWith(cmp).partition { !it.isSystem }
    }
    val selectionMode = ui.selected.isNotEmpty()
    val visible = if (ui.showSystem) userApps + systemApps else userApps

    fun forceStop(targets: List<AppProcess>) {
        val pkgs = targets.filter { !it.isProtected }.map { it.packageName }
        if (pkgs.isEmpty()) return
        vm.quickKill(pkgs, announce = false)
        if (ForceStopService.enqueue(pkgs)) {
            vm.say("Force-stopping ${pkgs.size} app${if (pkgs.size == 1) "" else "s"}…")
        } else {
            openAppInfo(ctx, pkgs.first())
            scope.launch {
                val r = snackbar.showSnackbar(
                    "Tap “Force stop” on the App info screen. Want it automated?",
                    actionLabel = "Set up", duration = SnackbarDuration.Long,
                )
                if (r == SnackbarResult.ActionPerformed) showSetup = true
            }
        }
        vm.clearSelection()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (selectionMode) {
                TopAppBar(
                    title = { Text("${ui.selected.size} selected") },
                    navigationIcon = { IconButton({ vm.clearSelection() }) { Icon(Icons.Rounded.Close, "Cancel") } },
                    actions = {
                        IconButton({ vm.selectAll(visible.filter { !it.isProtected }.map { it.packageName }) }) { Icon(Icons.Rounded.SelectAll, "Select all") }
                        IconButton({ sheetTargets = ui.apps.filter { it.packageName in ui.selected } }) { Icon(Icons.Rounded.PowerSettingsNew, "Stop selected") }
                    },
                )
            } else {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Memory, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Text("Task Master")
                        }
                    },
                    actions = {
                        IconButton({ scope.launch { vm.refresh() } }) { Icon(Icons.Rounded.Refresh, "Refresh") }
                        IconButton({ showSetup = true }) {
                            BadgedBox(badge = { if (!ui.caps.allGranted) Badge() }) { Icon(Icons.Rounded.Tune, "Setup") }
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            if (!selectionMode && userApps.any { !it.isProtected }) {
                ExtendedFloatingActionButton(
                    onClick = {
                        val pkgs = userApps.filter { !it.isProtected }.map { it.packageName }
                        if (pkgs.isEmpty()) return@ExtendedFloatingActionButton
                        if (ForceStopService.enqueue(pkgs)) {
                            vm.say("Force-stopping ${pkgs.size} app${if (pkgs.size == 1) "" else "s"}…")
                        } else {
                            // Helper not enabled — guide the user to set it up.
                            scope.launch {
                                val r = snackbar.showSnackbar(
                                    "Quick clean needs the Force-Stop helper. Enable it to actually end apps.",
                                    actionLabel = "Set up",
                                    duration = SnackbarDuration.Long,
                                )
                                if (r == SnackbarResult.ActionPerformed) showSetup = true
                            }
                        }
                    },
                    icon = { Icon(Icons.Rounded.CleaningServices, null) },
                    text = { Text("Quick clean") },
                )
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad)) {
            ControlsBar(ui.query, vm::setQuery, ui.showSystem, vm::setShowSystem, ui.sort, vm::setSort)

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 100.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item("summary") {
                    SummaryCard(
                        totalApps = ui.apps.size,
                        userApps = ui.apps.count { !it.isSystem },
                        systemApps = ui.apps.count { it.isSystem },
                        live = ui.live, memory = ui.memory, storage = ui.storage,
                    )
                }
                if (!ui.caps.allGranted) item("banner") { SetupBanner { showSetup = true } }

                if (!ui.caps.usageAccess && !ui.caps.dump) {
                    item("nodata") {
                        Text(
                            "Grant usage access (or the ADB permission) so Task Master can see which apps are running.",
                            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(8.dp),
                        )
                    }
                }

                stickyHeader("h_user") { SectionHeader("User apps", userApps.size) }
                if (userApps.isEmpty() && !ui.loading) {
                    item("empty_user") { Text("Nothing running here.", Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                items(userApps, key = { it.packageName }) { app ->
                    AppRow(
                        app, app.packageName in ui.selected, ui.cpuAvailable,
                        onClick = { if (selectionMode) { if (!app.isProtected) vm.toggleSelect(app.packageName) } else sheetTargets = listOf(app) },
                        onLongClick = { if (!app.isProtected) vm.toggleSelect(app.packageName) },
                        onStop = { sheetTargets = listOf(app) },
                        modifier = Modifier.animateItem(),
                    )
                }

                if (ui.showSystem) {
                    stickyHeader("h_sys") { SectionHeader("System apps", systemApps.size) }
                    items(systemApps, key = { it.packageName }) { app ->
                        AppRow(
                            app, app.packageName in ui.selected, ui.cpuAvailable,
                            onClick = { if (selectionMode) { if (!app.isProtected) vm.toggleSelect(app.packageName) } else sheetTargets = listOf(app) },
                            onLongClick = { if (!app.isProtected) vm.toggleSelect(app.packageName) },
                            onStop = { sheetTargets = listOf(app) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
    }

    sheetTargets?.let { targets ->
        StopSheet(
            targets = targets,
            onForceStop = { sheetTargets = null; forceStop(targets) },
            onQuickKill = {
                sheetTargets = null
                val pkgs = targets.filter { !it.isProtected }.map { it.packageName }
                if (pkgs.isEmpty()) return@StopSheet
                if (ForceStopService.enqueue(pkgs)) {
                    vm.say("Force-stopping ${pkgs.size} app${if (pkgs.size == 1) "" else "s"}…")
                } else {
                    scope.launch {
                        val r = snackbar.showSnackbar(
                            "Quick kill needs the Force-Stop helper. Enable it to actually end apps.",
                            actionLabel = "Set up",
                            duration = SnackbarDuration.Long,
                        )
                        if (r == SnackbarResult.ActionPerformed) showSetup = true
                    }
                }
            },
            onAppInfo = if (targets.size == 1) ({ sheetTargets = null; openAppInfo(ctx, targets[0].packageName) }) else null,
            onDismiss = { sheetTargets = null },
        )
    }

    if (showSetup) {
        SetupDialog(
            caps = ui.caps,
            onOpenUsage = {
                runCatching {
                    ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
                }.onFailure { ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            },
            onOpenAccessibility = { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            onCopy = { clipboard.setText(AnnotatedString(it)); vm.say("Command copied") },
            onDismiss = { showSetup = false },
        )
    }
}
