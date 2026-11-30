package com.cowcowb.rdb2unpack.unpack

import android.content.Context
import com.cowcowb.rdb2unpack.ui.screen.unpack.ProgressSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * 进程级的解包执行器。
 *
 * 任务挂在 Application 作用域上，而不是 ViewModel：解一个 400 MB 的包要几十秒，
 * 用户切到别的应用或旋转屏幕都不该把进度丢掉。
 */
object UnpackRunner {

    data class State(
        val running: Boolean = false,
        val source: ApkSource? = null,
        val progress: ProgressSnapshot? = null,
        val result: UnpackResult? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    @Volatile
    private var engine: UnpackEngine? = null
    private var job: Job? = null

    fun start(
        appContext: Context,
        source: ApkSource,
        outputRoot: File,
        threads: Int,
    ): Boolean {
        if (_state.value.running) return false

        val context = appContext.applicationContext
        _state.value = State(running = true, source = source, progress = null)

        job = scope.launch {
            val result = try {
                ApkAccess.open(context, source).use { apk ->
                    val unpackEngine = UnpackEngine(
                        apk = apk,
                        outputDir = outputRoot,
                        options = UnpackOptions(
                            workDir = File(context.cacheDir, "unpack"),
                            threads = threads,
                        ),
                        listener = throttleListener(),
                    )
                    engine = unpackEngine
                    unpackEngine.run()
                }
            } catch (e: Throwable) {
                UnpackResult(
                    success = false,
                    failure = e.message ?: e.javaClass.simpleName,
                    outputDir = outputRoot,
                )
            } finally {
                engine = null
            }
            _state.value = State(
                running = false,
                source = source,
                progress = null,
                result = result,
            )
        }
        return true
    }

    fun cancel() {
        engine?.cancel()
    }

    fun clear() {
        if (!_state.value.running) _state.value = State()
    }

    /** 每 120 ms 最多推一次，块有三千多个，不节流会把主线程刷爆。 */
    private fun throttleListener(): UnpackListener {
        var lastEmit = 0L
        return UnpackListener { progress ->
            val now = System.currentTimeMillis()
            val snapshot = when (progress) {
                is UnpackProgress.Probing -> ProgressSnapshot(
                    title = progress.title,
                    indeterminate = true,
                )

                is UnpackProgress.ResolvingKey -> ProgressSnapshot(
                    title = progress.title,
                    detail = if (progress.totalBytes > 0) {
                        "已扫描 ${progress.scannedBytes / 1048576} MB / ${progress.totalBytes / 1048576} MB"
                    } else {
                        "先试内置密钥"
                    },
                    fraction = progress.fraction,
                    indeterminate = progress.totalBytes <= 0,
                )

                is UnpackProgress.KeyResolved -> ProgressSnapshot(
                    title = progress.title,
                    indeterminate = true,
                )

                is UnpackProgress.Unpacking -> {
                    if (now - lastEmit < 120) return@UnpackListener
                    lastEmit = now
                    ProgressSnapshot(
                        title = "正在解包 ${progress.doneBlocks}/${progress.totalBlocks}",
                        detail = progress.currentFile,
                        fraction = progress.fraction,
                    )
                }
            }
            _state.value = _state.value.copy(progress = snapshot)
        }
    }
}
