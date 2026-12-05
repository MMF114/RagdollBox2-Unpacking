package com.cowcowb.rdb2unpack.ui.viewmodel

import android.app.Application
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

    data class State(
        val loading: Boolean = false,
        val rootName: String? = null,
        val result: ScriptScanner.Result? = null,
        val error: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var loaded = false

    fun loadIfNeeded() {
        if (loaded || _state.value.loading) return
        loaded = true
        load()
    }

    fun reload() {
        loaded = true
        load()
    }

    private fun load() {
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            val app = getApplication<Application>()
            val outRoot = File(app.getExternalFilesDir(null) ?: app.filesDir, "out")
            val target = withContext(Dispatchers.IO) {
                outRoot.listFiles()
                    ?.filter { it.isDirectory }
                    ?.maxByOrNull { it.lastModified() }
            }
            if (target == null) {
                _state.update {
                    it.copy(loading = false, error = "还没有解包产物，先解一个 APK")
                }
                return@launch
            }
            val result = withContext(Dispatchers.IO) { ScriptScanner.scan(target) }
            _state.update {
                it.copy(loading = false, rootName = target.name, result = result, error = null)
            }
        }
    }
}
