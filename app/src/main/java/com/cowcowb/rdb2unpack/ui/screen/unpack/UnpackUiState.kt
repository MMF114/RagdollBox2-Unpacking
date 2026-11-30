package com.cowcowb.rdb2unpack.ui.screen.unpack

import androidx.compose.runtime.Immutable
import com.cowcowb.rdb2unpack.unpack.ApkSource
import com.cowcowb.rdb2unpack.unpack.UnpackResult
import java.io.File

/** 选中 APK 后的轻量探测结果，用来在按下"开始"之前先告诉用户这是什么包。 */
@Immutable
data class ApkProbe(
    val engineVersion: String? = null,
    val fileCount: Int? = null,
    val totalBytes: Long? = null,
    val keyKnown: Boolean = false,
    val note: String? = null,
)

@Immutable
data class ProgressSnapshot(
    val title: String,
    val detail: String = "",
    val fraction: Float = 0f,
    val indeterminate: Boolean = false,
)

@Immutable
data class UnpackUiState(
    val source: ApkSource? = null,
    val probe: ApkProbe? = null,
    val probing: Boolean = false,
    val running: Boolean = false,
    val progress: ProgressSnapshot? = null,
    val result: UnpackResult? = null,
    val message: String? = null,
    val outputRoot: File? = null,
    val threads: Int = 4,
) {
    val canStart: Boolean get() = source != null && !running && !probing
}
