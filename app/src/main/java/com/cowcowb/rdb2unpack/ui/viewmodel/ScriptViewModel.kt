package com.cowcowb.rdb2unpack.ui.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cowcowb.rdb2unpack.script.ScriptScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ScriptViewModel(application: Application) : AndroidViewModel(application) {

    /** 一个已解包的版本目录。 */
    data class RootInfo(
        val name: String,
        val path: String,
        val modified: Long,
        val scriptCount: Int,
    )

    data class State(
        val loading: Boolean = false,
        val roots: List<RootInfo> = emptyList(),
        val selected: RootInfo? = null,
        val result: ScriptScanner.Result? = null,
        val error: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var loaded = false

    private val prefs by lazy {
        getApplication<Application>().getSharedPreferences("scripts", Context.MODE_PRIVATE)
    }

    private fun outRoot(): File {
        val app = getApplication<Application>()
        return File(app.getExternalFilesDir(null) ?: app.filesDir, "out")
    }

    fun loadIfNeeded() {
        if (loaded) return
        loaded = true
        refreshRoots()
    }

    /** 重新列出 out/ 下的版本目录，保持当前选择（若还存在）。 */
    fun refreshRoots() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            val roots = withContext(Dispatchers.IO) {
                val base = outRoot()
                base.listFiles()
                    ?.filter { it.isDirectory }
                    ?.map { dir ->
                        RootInfo(
                            name = dir.name,
                            path = dir.absolutePath,
                            modified = dir.lastModified(),
                            scriptCount = countScripts(dir),
                        )
                    }
                    ?.sortedByDescending { it.modified }
                    ?: emptyList()
            }

            if (roots.isEmpty()) {
                _state.update {
                    it.copy(loading = false, roots = emptyList(), error = "还没有解包产物，先解一个 APK")
                }
                return@launch
            }

            // 优先沿用上次的选择，其次是当前选择，最后才是最新的目录
            val remembered = prefs.getString(KEY_LAST_ROOT, null)
            val current = _state.value.selected?.name
            val target = roots.firstOrNull { it.name == current }
                ?: roots.firstOrNull { it.name == remembered }
                ?: roots.first()
            scan(target, roots)
        }
    }

    fun selectRoot(root: RootInfo) {
        if (_state.value.selected?.name == root.name && _state.value.result != null) return
        prefs.edit().putString(KEY_LAST_ROOT, root.name).apply()
        _state.update { it.copy(loading = true, error = null) }
        scan(root, _state.value.roots)
    }

    fun reload() {
        val selected = _state.value.selected
        if (selected == null) refreshRoots() else selectRoot(selected)
    }

    private fun scan(root: RootInfo, roots: List<RootInfo>) {
        viewModelScope.launch {
            val dir = File(root.path)
            val result = withContext(Dispatchers.IO) { ScriptScanner.scan(dir) }
            _state.update {
                it.copy(
                    loading = false,
                    roots = roots,
                    selected = root,
                    result = result,
                    error = null,
                )
            }
        }
    }

    private fun countScripts(dir: File): Int = dir.walkTopDown().count {
        it.isFile && it.name.endsWith(".gdc")
    }

    private companion object {
        const val KEY_LAST_ROOT = "last_root"
    }
}
