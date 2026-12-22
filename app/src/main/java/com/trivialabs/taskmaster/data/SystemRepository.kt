package com.trivialabs.taskmaster.data

import android.Manifest
import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import com.trivialabs.taskmaster.ForceStopService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Android does not let normal apps read other apps' process list or CPU usage.
 * This repository therefore works in two tiers:
 *
 *  1. Estimated: UsageStatsManager events since boot + "not in stopped state" flag.
 *  2. Live: if `android.permission.DUMP` was granted once over ADB, we parse
 *     `dumpsys meminfo` (running processes + RAM) and `dumpsys cpuinfo` (CPU %).
 */
class SystemRepository(private val ctx: Context) {

    private val pm: PackageManager = ctx.packageManager
    private val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

    private val labelCache = HashMap<String, String>()
    private val killedAt = ConcurrentHashMap<String, Long>()

    private var memStamp = 0L
    private var cachedRunning: Set<String>? = null
    private var cachedMem: Map<String, Long> = emptyMap()

    private val memRe = Regex("""^\s*([\d,.]+)K:\s+(\S+)\s+\(pid\s+(\d+)""")
    private val cpuRe = Regex("""^\s*[+-]?\s*([\d.]+)%\s+(\d+)/(\S+?):\s""")

    // ---------------------------------------------------------------- capabilities

    fun capabilities() = Capabilities(
        usageAccess = hasUsageAccess(),
        dump = ctx.checkSelfPermission(Manifest.permission.DUMP) == PackageManager.PERMISSION_GRANTED,
        accessibility = ForceStopService.isEnabled(ctx),
    )

    private fun hasUsageAccess(): Boolean {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    // ---------------------------------------------------------------- scanning

    suspend fun scan(caps: Capabilities): ScanResult = withContext(Dispatchers.IO) {
        val installed = pm.getInstalledApplications(0)
        val byPkg = installed.associateBy { it.packageName }
        val procToPkg = HashMap<String, String>().apply {
            installed.forEach { putIfAbsent(it.processName ?: it.packageName, it.packageName) }
        }

        fun resolve(proc: String): String? {
            if (proc == "system" || proc == "system_server") return "android"
            procToPkg[proc]?.let { return it }
            var c = proc.substringBefore(':')
            procToPkg[c]?.let { return it }
            while (true) {
                if (byPkg.containsKey(c)) return c
                val i = c.lastIndexOf('.')
                if (i < 0) return null
                c = c.substring(0, i)
            }
        }

        val usage = if (caps.usageAccess) lastUsedSinceBoot() else emptyMap()
        val protectedPkgs = protectedPackages()
        val now = System.currentTimeMillis()

        var live = false
        var cpuOk = false
        var running: Set<String>? = null
        var memByPkg: Map<String, Long> = emptyMap()
        val cpuByPkg = HashMap<String, Float>()

        if (caps.dump) {
            // meminfo is heavy -> cache for 15 s
            if (cachedRunning == null || now - memStamp > 15_000) {
                val out = exec("dumpsys", "meminfo")
                if (out != null && out.contains("Total PSS by process")) {
                    val mem = HashMap<String, Long>()
                    val run = HashSet<String>()
                    out.lineSequence()
                        .dropWhile { !it.contains("Total PSS by process") }
                        .drop(1)
                        .takeWhile { it.isNotBlank() }
                        .forEach { line ->
                            val m = memRe.find(line) ?: return@forEach
                            val kb = m.groupValues[1].replace(",", "").replace(".", "").toLongOrNull()
                                ?: return@forEach
                            val pkg = resolve(m.groupValues[2]) ?: return@forEach
                            run += pkg
                            mem[pkg] = (mem[pkg] ?: 0L) + kb * 1024
                        }
                    cachedRunning = run
                    cachedMem = mem
                    memStamp = now
                }
            }
            running = cachedRunning
            memByPkg = cachedMem
            live = running != null

            val cpuOut = exec("dumpsys", "cpuinfo")
            if (cpuOut != null && cpuOut.contains("CPU usage")) {
                cpuOk = true
                cpuOut.lineSequence().forEach { l ->
                    val m = cpuRe.find(l) ?: return@forEach
                    val pkg = resolve(m.groupValues[3]) ?: return@forEach
                    cpuByPkg[pkg] = (cpuByPkg[pkg] ?: 0f) + (m.groupValues[1].toFloatOrNull() ?: 0f)
                }
            }
        }

        if (running == null) {
            // Estimated mode: used since boot, not currently in the "stopped" state,
            // and not quick-killed after its last activity.
            running = usage.keys.filter { pkg ->
                val info = byPkg[pkg] ?: return@filter false
                val stopped = (info.flags and FLAG_STOPPED) != 0
                val killed = killedAt[pkg]
                !stopped && (killed == null || (usage[pkg] ?: 0L) > killed)
            }.toSet()
        }

        val apps = running.mapNotNull { pkg ->
            val info = byPkg[pkg] ?: return@mapNotNull null
            if (pkg == ctx.packageName) return@mapNotNull null
            val sys = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            AppProcess(
                packageName = pkg,
                label = labelCache.getOrPut(pkg) { info.loadLabel(pm).toString() },
                isSystem = sys,
                isProtected = pkg in protectedPkgs,
                cpuPercent = if (cpuOk) (cpuByPkg[pkg] ?: 0f) else null,
                memoryBytes = memByPkg[pkg],
                lastUsedMs = usage[pkg],
            )
        }
        ScanResult(apps, live, cpuOk)
    }

    private fun lastUsedSinceBoot(): Map<String, Long> {
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val boot = now - SystemClock.elapsedRealtime()
        val events = runCatching { usm.queryEvents(boot, now) }.getOrNull() ?: return emptyMap()
        val e = UsageEvents.Event()
        val map = HashMap<String, Long>()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            // 1 = ACTIVITY_RESUMED, 2 = ACTIVITY_PAUSED, 19 = FOREGROUND_SERVICE_START
            if (e.eventType == 1 || e.eventType == 2 || e.eventType == 19) {
                map[e.packageName] = maxOf(map[e.packageName] ?: 0L, e.timeStamp)
            }
        }
        return map
    }

    private fun protectedPackages(): Set<String> {
        val s = mutableSetOf(
            ctx.packageName, "android", "com.android.systemui", "com.android.phone",
            "com.android.settings", "com.android.providers.telephony",
        )
        runCatching {
            pm.resolveActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                PackageManager.MATCH_DEFAULT_ONLY,
            )?.activityInfo?.packageName?.let(s::add)
        }
        Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')?.let(s::add)
        return s
    }

    // ---------------------------------------------------------------- actions

    fun quickKill(pkgs: Collection<String>) {
        val now = System.currentTimeMillis()
        pkgs.forEach {
            // killBackgroundProcesses only works on our own app on Android 14+.
            // For other apps this is a no-op; real termination goes through ForceStopService.
            if (it == ctx.packageName) runCatching { am.killBackgroundProcesses(it) }
            killedAt[it] = now
        }
        memStamp = 0 // force a fresh process list
    }

    // ---------------------------------------------------------------- memory & storage

    fun memory(apps: List<AppProcess>): MemorySnapshot {
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        return MemorySnapshot(
            total = mi.totalMem,
            available = mi.availMem,
            userBytes = apps.filter { !it.isSystem }.sumOf { it.memoryBytes ?: 0L },
            systemBytes = apps.filter { it.isSystem }.sumOf { it.memoryBytes ?: 0L },
        )
    }

    fun storage(): List<StorageInfo> {
        val out = mutableListOf<StorageInfo>()
        runCatching {
            val s = StatFs(Environment.getDataDirectory().path)
            out += StorageInfo("Internal storage", s.totalBytes, s.availableBytes, false)
        }
        var sdIndex = 0
        ctx.getExternalFilesDirs(null).drop(1).forEach { dir ->
            if (dir == null) return@forEach
            runCatching {
                if (Environment.isExternalStorageRemovable(dir) &&
                    Environment.getExternalStorageState(dir) == Environment.MEDIA_MOUNTED
                ) {
                    val s = StatFs(dir.path)
                    sdIndex++
                    out += StorageInfo(if (sdIndex == 1) "SD card" else "SD card $sdIndex", s.totalBytes, s.availableBytes, true)
                }
            }
        }
        return out
    }

    // ---------------------------------------------------------------- shell

    private suspend fun exec(vararg cmd: String): String? = withContext(Dispatchers.IO) {
        val p = try {
            ProcessBuilder(*cmd).redirectErrorStream(true).start()
        } catch (e: Exception) {
            return@withContext null
        }
        val reader = async { runCatching { p.inputStream.bufferedReader().readText() }.getOrNull() }
        val out = withTimeoutOrNull(10_000) { reader.await() }
        if (out == null) p.destroy()
        if (out != null && (out.contains("Permission Denial") || out.contains("Can't find service"))) null else out
    }

    private companion object {
        /** ApplicationInfo.FLAG_STOPPED (hidden constant) */
        const val FLAG_STOPPED = 1 shl 21
    }
}
