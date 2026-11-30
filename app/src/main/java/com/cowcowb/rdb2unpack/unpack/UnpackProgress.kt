package com.cowcowb.rdb2unpack.unpack

import com.cowcowb.rdb2unpack.unpack.pck.KeyResolver

/** 解包过程中的阶段性进度。UI 直接照着画，不用自己推算百分比。 */
sealed interface UnpackProgress {

    val title: String

    data class Probing(override val title: String) : UnpackProgress

    /** 在内置表里找密钥时 total 为 0。 */
    data class ResolvingKey(val scannedBytes: Long, val totalBytes: Long) : UnpackProgress {
        override val title: String get() = "正在定位密钥"
        val fraction: Float
            get() = if (totalBytes <= 0L) 0f else (scannedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
    }

    data class KeyResolved(val source: KeyResolver.Source, val note: String) : UnpackProgress {
        override val title: String get() = "密钥已确认：$note"
    }

    data class Unpacking(
        val doneBlocks: Int,
        val totalBlocks: Int,
        val doneBytes: Long,
        val totalBytes: Long,
        val currentFile: String,
    ) : UnpackProgress {
        override val title: String get() = "正在解包"
        val fraction: Float
            get() = when {
                totalBytes > 0L -> (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
                totalBlocks > 0 -> (doneBlocks.toFloat() / totalBlocks).coerceIn(0f, 1f)
                else -> 0f
            }
    }
}

fun interface UnpackListener {
    fun onProgress(progress: UnpackProgress)

    companion object {
        val None = UnpackListener { }
    }
}
