package com.cowcowb.rdb2unpack.unpack

import com.cowcowb.rdb2unpack.unpack.pck.KeyResolver
import com.cowcowb.rdb2unpack.unpack.pck.PckHeader
import java.io.File

/** 一次解包的结论。成功与否都带着可读的原因，失败时不留空目录让人猜。 */
data class UnpackResult(
    val header: PckHeader? = null,
    val success: Boolean,
    val keySource: KeyResolver.Source? = null,
    val keyHex: String? = null,
    val entryCount: Int = 0,
    val filesWritten: Int = 0,
    val bytesWritten: Long = 0,
    val skippedBlocks: Int = 0,
    val failedBlocks: Int = 0,
    val warnings: List<String> = emptyList(),
    val missingFiles: List<String> = emptyList(),
    val outputDir: File? = null,
    val failure: String? = null,
    val elapsedMs: Long = 0,
) {
    val engineVersion: String get() = header?.engineVersion ?: "-"

    val keySourceLabel: String
        get() = when (keySource) {
            KeyResolver.Source.BUILTIN -> "内置密钥"
            KeyResolver.Source.HUNTED -> "自动定位"
            KeyResolver.Source.USER -> "手工"
            null -> "未确定"
        }
}
