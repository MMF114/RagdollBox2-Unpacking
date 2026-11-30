package com.cowcowb.rdb2unpack.unpack.pck

import java.io.IOException

/** 目录里的一条资源记录。 */
data class PackEntry(
    val path: String,
    val offset: Long,
    val size: Long,
    val md5: ByteArray,
    val flags: Int,
) {
    val isEncrypted: Boolean get() = flags and FLAG_ENCRYPTED != 0

    val md5Hex: String get() = md5.joinToString("") { "%02x".format(it) }

    companion object {
        const val FLAG_ENCRYPTED = 1
    }
}

/**
 * 解密后的目录条目流。
 *
 * 记录是紧密排列的可变长结构，字段顺序见 [parse]。
 * 注意 `pathLen` 是**含填充**的长度：v1.4.6 用 `\0` 填充，早期版本用空格，
 * 解析时必须两种都削，否则会写出带 NUL 的文件名。
 */
object PackDirectoryParser {

    @Throws(IOException::class)
    fun parse(plain: ByteArray, expectedCount: Int): List<PackEntry> {
        val out = ArrayList<PackEntry>(expectedCount.coerceAtLeast(16))
        var p = 0
        while (p < plain.size) {
            // 目录尾部可能补零到 16 字节边界
            if (plain.size - p < 4) {
                if (isAllZero(plain, p, plain.size)) break
                throw IOException("目录尾部出现 ${plain.size - p} 字节残缺数据")
            }
            val pathLenLong = readU32Long(plain, p)
            if (pathLenLong == 0L && isAllZero(plain, p, plain.size)) break
            p += 4
            if (pathLenLong <= 0 || pathLenLong > MAX_PATH_LENGTH) {
                throw IOException("目录路径长度异常：$pathLenLong @ ${p - 4}")
            }
            val pathLen = pathLenLong.toInt()
            if (p + pathLen + 36 > plain.size) {
                throw IOException("目录条目被截断 @ $p")
            }
            val rawPath = plain.copyOfRange(p, p + pathLen)
            p += pathLen
            val path = String(rawPath, Charsets.UTF_8).trimEnd('\u0000', ' ')
            if (path.isEmpty()) {
                throw IOException("目录里出现空路径 @ $p")
            }

            val offset = readU64(plain, p)
            val size = readU64(plain, p + 8)
            val md5 = plain.copyOfRange(p + 16, p + 32)
            val flags = readU32Long(plain, p + 32).toInt()
            p += 36

            out += PackEntry(path = path, offset = offset, size = size, md5 = md5, flags = flags)
        }
        return out
    }

    private const val MAX_PATH_LENGTH = 4096

    private fun isAllZero(b: ByteArray, from: Int, to: Int): Boolean {
        for (i in from until to) if (b[i].toInt() != 0) return false
        return true
    }

    private fun readU32Long(b: ByteArray, o: Int): Long =
        ((b[o].toInt() and 0xFF).toLong()) or
            ((b[o + 1].toInt() and 0xFF).toLong() shl 8) or
            ((b[o + 2].toInt() and 0xFF).toLong() shl 16) or
            ((b[o + 3].toInt() and 0xFF).toLong() shl 24)

    private fun readU64(b: ByteArray, o: Int): Long {
        var v = 0L
        for (i in 7 downTo 0) {
            v = (v shl 8) or (b[o + i].toLong() and 0xFF)
        }
        return v
    }
}
