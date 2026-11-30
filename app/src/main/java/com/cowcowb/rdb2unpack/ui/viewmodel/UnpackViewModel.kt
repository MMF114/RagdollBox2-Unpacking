package com.cowcowb.rdb2unpack.ui.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cowcowb.rdb2unpack.R
import com.cowcowb.rdb2unpack.ui.screen.unpack.ApkProbe
import com.cowcowb.rdb2unpack.ui.screen.unpack.UnpackUiState
import com.cowcowb.rdb2unpack.unpack.ApkAccess
import com.cowcowb.rdb2unpack.unpack.ApkSource
import com.cowcowb.rdb2unpack.unpack.ProductExport
import com.cowcowb.rdb2unpack.unpack.UnpackRunner
import com.cowcowb.rdb2unpack.unpack.crypto.AesCfb
import com.cowcowb.rdb2unpack.unpack.io.ZipReader
import com.cowcowb.rdb2unpack.unpack.io.copyRange
import com.cowcowb.rdb2unpack.unpack.pck.KeyResolver
import com.cowcowb.rdb2unpack.unpack.pck.PackDirectoryParser
import com.cowcowb.rdb2unpack.unpack.pck.PckHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class UnpackViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(
        UnpackUiState(threads = 4)
    )
    val uiState: StateFlow<UnpackUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            UnpackRunner.state.collect { runner ->
                _uiState.update {
                    it.copy(
                        running = runner.running,
                        progress = runner.progress,
                        result = runner.result ?: it.result,
                        source = runner.source ?: it.source,
                    )
                }
            }
        }
    }

    fun selectDocument(uri: Uri) {
        val context = getApplication<Application>()
        val source = ApkAccess.describe(context, uri)
        _uiState.update {
            it.copy(source = source, probe = null, result = null, message = null)
        }
        probe(source)
    }

    fun selectInstalled() {
        val context = getApplication<Application>()
        val installed = ApkAccess.findInstalled(context)
        if (installed == null) {
            _uiState.update { it.copy(message = "设备上没有找到已安装的 RagdollBox 2") }
            return
        }
        _uiState.update {
            it.copy(source = installed, probe = null, result = null, message = null)
        }
        probe(installed)
    }

    fun start() {
        val state = _uiState.value
        val source = state.source ?: return
        val context = getApplication<Application>()
        val root = File(context.getExternalFilesDir(null) ?: context.filesDir, "out/${source.outputFolderName}")
        _uiState.update { it.copy(result = null, message = null, outputRoot = root) }
        UnpackRunner.start(context, source, root, state.threads)
    }

    fun cancel() = UnpackRunner.cancel()

    fun setThreads(value: Int) {
        _uiState.update { it.copy(threads = value.coerceIn(1, 8)) }
    }

    fun clearResult() {
        UnpackRunner.clear()
        _uiState.update { it.copy(result = null, message = null) }
    }

    /** 把产物打成 zip 放进公共下载目录，这是 Android 11 之后用户少数能直接看到的位置。 */
    fun exportZip() {
        val state = _uiState.value
        val dir = state.result?.outputDir ?: state.outputRoot ?: return
        val app = getApplication<Application>()
        viewModelScope.launch {
            _uiState.update { it.copy(message = app.getString(R.string.unpack_exporting)) }
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    ProductExport.exportZip(context, dir, dir.name)
                }
            }
            _uiState.update {
                it.copy(
                    message = if (outcome.isSuccess) {
                        app.getString(R.string.unpack_export_done)
                    } else {
                        app.getString(
                            R.string.unpack_export_failed,
                            outcome.exceptionOrNull()?.message ?: "unknown",
                        )
                    },
                )
            }
        }
    }

    fun openDownloads() {
        ProductExport.openDownloads(getApplication<Application>())
    }

    private fun probe(source: ApkSource) {
        _uiState.update { it.copy(probing = true) }
        viewModelScope.launch {
            val probe = withContext(Dispatchers.IO) { runProbe(source) }
            _uiState.update { it.copy(probing = false, probe = probe) }
        }
    }

    /** 读包头的轻量探测：不解包，只把引擎版本、文件数和体积先摆出来。 */
    private fun runProbe(source: ApkSource): ApkProbe {
        val context = getApplication<Application>()
        return try {
            ApkAccess.open(context, source).use { apk ->
                val zip = ZipReader(apk)
                val entry = zip.find("assets/assets.sparsepck")
                    ?: zip.allEntries.firstOrNull {
                        it.name.startsWith("assets/") && it.name.endsWith(".pck")
                    }
                    ?: return ApkProbe(note = "这个 APK 里没有资源包")

                val headerBytes = if (entry.isStored) {
                    apk.copyRange(entry.dataOffset, PckHeader.HEADER_SIZE.toLong())
                } else {
                    zip.readEntryBytes(entry, 1L shl 20).copyOf(PckHeader.HEADER_SIZE)
                }
                val header = PckHeader.parse(headerBytes)

                if (!header.isDirectoryEncrypted) {
                    return ApkProbe(
                        engineVersion = header.engineVersion,
                        fileCount = header.fileCount,
                        keyKnown = true,
                        note = "目录未加密",
                    )
                }

                val cipherLength = header.directoryCipherLength
                if (entry.isStored && entry.compressedSize < PckHeader.HEADER_SIZE + cipherLength) {
                    return ApkProbe(engineVersion = header.engineVersion, note = "包结构不完整")
                }
                val cipher = if (entry.isStored) {
                    apk.copyRange(entry.dataOffset + PckHeader.HEADER_SIZE, cipherLength)
                } else {
                    val whole = zip.readEntryBytes(entry, cipherLength + PckHeader.HEADER_SIZE)
                    whole.copyOfRange(PckHeader.HEADER_SIZE, PckHeader.HEADER_SIZE + cipherLength.toInt())
                }

                val found = KeyResolver.matchBuiltin(header, cipher)
                    ?: return ApkProbe(
                        engineVersion = header.engineVersion,
                        fileCount = header.fileCount,
                        keyKnown = false,
                        note = "内置密钥对不上，开始解包时会去引擎库里找",
                    )

                val plain = AesCfb.decrypt(
                    found.key,
                    header.directoryIv,
                    cipher,
                    header.directoryLength.toInt(),
                )
                val entries = PackDirectoryParser.parse(plain, header.fileCount)
                ApkProbe(
                    engineVersion = header.engineVersion,
                    fileCount = entries.size,
                    totalBytes = entries.sumOf { it.size },
                    keyKnown = true,
                    note = found.note,
                )
            }
        } catch (e: Exception) {
            ApkProbe(note = e.message ?: "读取失败")
        }
    }
}
