package com.cowcowb.rdb2unpack.unpack.pck

import java.io.IOException

/**
 * `GDPC` 包头。
 *
 * 偏移量取自 RagdollBox 2 实测（v1.2.1 / v1.4.1 / v1.4.6 三版一致）：
 * Godot 4.7 的 pack format 4，目录加密位打开，文件数据放在 APK 的独立条目里（sparse bundle）。
 */
data class PckHeader(
    val magic: String,
    val packFormatVersion: Int,
    val engineMajor: Int,
    val engineMinor: Int,
    val enginePatch: Int,
    val flags: Int,
    val fileBase: Long,
    val fileCount: Int,
    val directoryMd5: ByteArray,
    val directoryLength: Long,
    val directoryIv: ByteArray,
) {
    val isDirectoryEncrypted: Boolean get() = flags and FLAG_DIRECTORY_ENCRYPTED != 0
    val isFileBaseRelative: Boolean get() = flags and FLAG_RELATIVE_FILE_BASE != 0
    val isSparseBundle: Boolean get() = flags and FLAG_SPARSE_BUNDLE != 0

    val engineVersion: String get() = "$engineMajor.$engineMinor.$enginePatch"

    /** 密文长度按 16 字节对齐。 */
    val directoryCipherLength: Long get() = (directoryLength + 15) / 16 * 16

    /** 头部结束位置，也就是目录密文起点。 */
    val directoryOffset: Long get() = HEADER_SIZE.toLong()

    companion object {
        const val HEADER_SIZE = 0x94
        const val MAGIC = "GDPC"

        const val FLAG_DIRECTORY_ENCRYPTED = 1
        const val FLAG_RELATIVE_FILE_BASE = 2
        const val FLAG_SPARSE_BUNDLE = 4

        @Throws(IOException::class)
        fun parse(bytes: ByteArray): PckHeader {
            if (bytes.size < HEADER_SIZE) {
                throw IOException("PCK 头部不足 $HEADER_SIZE 字节，实际 ${bytes.size}")
            }
            val magic = String(bytes, 0, 4, Charsets.US_ASCII)
            if (magic != MAGIC) {
                throw IOException("不是 Godot PCK：magic=\"$magic\"")
            }
            return PckHeader(
                magic = magic,
                packFormatVersion = readInt(bytes, 4),
                engineMajor = readInt(bytes, 8),
                engineMinor = readInt(bytes, 12),
                enginePatch = readInt(bytes, 16),
                flags = readInt(bytes, 0x14),
                fileBase = readLong(bytes, 0x20),
                fileCount = readInt(bytes, 0x68),
                directoryMd5 = bytes.copyOfRange(0x6C, 0x7C),
                directoryLength = readLong(bytes, 0x7C),
                directoryIv = bytes.copyOfRange(0x84, 0x94),
            ).also {
                require(it.packFormatVersion in 1..4) { "未支持的 pack format：${it.packFormatVersion}" }
                require(it.fileCount >= 0) { "文件数非法：${it.fileCount}" }
                require(it.directoryLength >= 0) { "目录长度非法：${it.directoryLength}" }
            }
        }

        private fun readInt(b: ByteArray, o: Int): Int =
            (b[o].toInt() and 0xFF) or
                ((b[o + 1].toInt() and 0xFF) shl 8) or
                ((b[o + 2].toInt() and 0xFF) shl 16) or
                ((b[o + 3].toInt() and 0xFF) shl 24)

        private fun readLong(b: ByteArray, o: Int): Long {
            var v = 0L
            for (i in 7 downTo 0) {
                v = (v shl 8) or (b[o + i].toLong() and 0xFF)
            }
            return v
        }
    }
}
