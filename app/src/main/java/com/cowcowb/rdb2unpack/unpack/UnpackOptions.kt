package com.cowcowb.rdb2unpack.unpack

import java.io.File

/**
 * 解包参数。
 *
 * [workDir] 只用来放临时解出的引擎库；[threads] 是块级并发度，
 * 块之间互不共享状态，纯粹受内存（单块最大十几 MB）和闪存带宽限制。
 */
data class UnpackOptions(
    val workDir: File,
    val threads: Int = Runtime.getRuntime().availableProcessors().coerceIn(1, 4),
    val extractEngineLibrary: Boolean = true,
)
