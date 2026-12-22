package com.trivialabs.taskmaster

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.trivialabs.taskmaster.data.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UiState(
    val loading: Boolean = true,
    val apps: List<AppProcess> = emptyList(),
    val live: Boolean = false,
    val cpuAvailable: Boolean = false,
    val caps: Capabilities = Capabilities(),
    val memory: MemorySnapshot? = null,
    val storage: List<StorageInfo> = emptyList(),
    val showSystem: Boolean = false,
    val query: String = "",
    val sort: SortMode = SortMode.CPU,
    val selected: Set<String> = emptySet(),
    val message: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = SystemRepository(app)
    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    suspend fun refresh() {
        val caps = repo.capabilities()
        val scan = repo.scan(caps)
        val mem = repo.memory(scan.apps)
        val storage = repo.storage()
        _ui.update { s ->
            val present = scan.apps.mapTo(HashSet()) { it.packageName }
            s.copy(
                loading = false,
                apps = scan.apps,
                live = scan.live,
                cpuAvailable = scan.cpuAvailable,
                caps = caps,
                memory = mem,
                storage = storage,
                selected = s.selected.filterTo(HashSet()) { it in present },
            )
        }
    }

    fun setShowSystem(v: Boolean) = _ui.update { it.copy(showSystem = v) }
    fun setQuery(v: String) = _ui.update { it.copy(query = v) }
    fun setSort(v: SortMode) = _ui.update { it.copy(sort = v) }
    fun toggleSelect(pkg: String) = _ui.update {
        it.copy(selected = if (pkg in it.selected) it.selected - pkg else it.selected + pkg)
    }
    fun selectAll(pkgs: Collection<String>) = _ui.update { it.copy(selected = pkgs.toSet()) }
    fun clearSelection() = _ui.update { it.copy(selected = emptySet()) }
    fun say(msg: String) = _ui.update { it.copy(message = msg) }
    fun consumeMessage() = _ui.update { it.copy(message = null) }

    fun quickKill(pkgs: Collection<String>, announce: Boolean = true) {
        if (pkgs.isEmpty()) return
        repo.quickKill(pkgs)
        _ui.update {
            it.copy(
                selected = emptySet(),
                message = if (announce) "Quick-killed ${pkgs.size} app${if (pkgs.size == 1) "" else "s"}" else it.message,
            )
        }
        viewModelScope.launch { delay(700); refresh() }
    }
}
