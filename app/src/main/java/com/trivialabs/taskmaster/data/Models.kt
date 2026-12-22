package com.trivialabs.taskmaster.data

enum class SortMode(val label: String) {
    CPU("CPU"), MEMORY("Memory"), NAME("Name"), RECENT("Recent")
}

data class AppProcess(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    /** Launcher, keyboard, SystemUI, this app… – never offered for stopping. */
    val isProtected: Boolean,
    /** Percent of one core over the last sample window; null when unavailable. */
    val cpuPercent: Float?,
    val memoryBytes: Long?,
    val lastUsedMs: Long?,
)

data class Capabilities(
    val usageAccess: Boolean = false,
    val dump: Boolean = false,
    val accessibility: Boolean = false,
) {
    val allGranted get() = usageAccess && dump && accessibility
}

data class MemorySnapshot(
    val total: Long,
    val available: Long,
    val userBytes: Long,
    val systemBytes: Long,
) {
    val used get() = (total - available).coerceAtLeast(0)
}

data class StorageInfo(
    val name: String,
    val total: Long,
    val free: Long,
    val removable: Boolean,
) {
    val used get() = (total - free).coerceAtLeast(0)
}

data class ScanResult(
    val apps: List<AppProcess>,
    /** true = real process list from the system, false = estimated from usage stats. */
    val live: Boolean,
    val cpuAvailable: Boolean,
)
