package com.cowcowb.rdb2unpack.script

import io.airlift.compress.zstd.ZstdDecompressor
import java.io.IOException

/** `.gdc` 里的一个常量。类型码沿用 Godot 的 Variant 枚举。 */
sealed interface GdcConstant {
    data object Nil : GdcConstant
    data class Bool(val value: Boolean) : GdcConstant
    data class IntVal(val value: Int) : GdcConstant
    data class FloatVal(val value: Float) : GdcConstant
    data class Text(val value: String) : GdcConstant
    data class Unsupported(val typeCode: Int) : GdcConstant
}

/**
 * 一个已编译的 GDScript 脚本。
 *
 * 只解到「标识符表 + 常量表」为止：这两块是字节码里语义最密集的部分，
 * 幂函数名、变量名、字符串常量、数值参数都在这里，足以回答"这脚本用了什么"。
 */
data class GdcScript(
    val version: Int,
    val identifiers: List<String>,
    val constants: List<GdcConstant>,
    val lineCount: Int,
    val tokenCount: Int,
    val compressedSize: Int,
    val decompressedSize: Int,
) {
    val stringConstants: List<String> get() = constants.filterIsInstance<GdcConstant.Text>().map { it.value }
}

/**
 * `.gdc` 解析器。
 *
 * 文件结构（Godot 4.x）：
 * ```
 * "GDSC" | version u32 | 解压后长度 u32 | zstd 帧
 * ```
 * 解压后：
 * ```
 * identifier_count u32 | constant_count u32 | line_count u32 | token_count u32
 * identifiers: [len u32][len × u32 字符]，每个 u32 与 0xB6B6B6B6 异或
 * constants:   连续的 Variant 编码（type u32 + payload，字符串后按 4 字节对齐）
 * ```
 */
object GdcReader {

    private const val MAGIC = 0x43534447 // "GDSC" 小端
    private const val HEADER_SIZE = 12
    private const val IDENTIFIER_MASK = 0xB6B6B6B6.toInt()
    private const val MAX_DECOMPRESSED = 16 * 1024 * 1024

    @Throws(IOException::class)
    fun parse(bytes: ByteArray): GdcScript {
        if (bytes.size < HEADER_SIZE) throw IOException("文件太短，不是 GDC：${bytes.size} 字节")
        val magic = readU32(bytes, 0)
        if (magic != MAGIC) {
            throw IOException("不是 GDSC 字节码（头部 ${"%08x".format(magic)}）")
        }
        val version = readU32(bytes, 4)
        val declaredSize = readU32(bytes, 8)

        val compressed = bytes.copyOfRange(HEADER_SIZE, bytes.size)
        val payload = try {
            inflate(compressed, declaredSize)
        } catch (e: Exception) {
            throw IOException("zstd 解压失败：${e.message}")
        }
        if (payload.size < 16) throw IOException("解压后数据不足 16 字节")

        var p = 0
        val identifierCount = readU32(payload, 0)
        val constantCount = readU32(payload, 4)
        val lineCount = readU32(payload, 8)
        val tokenCount = readU32(payload, 12)
        p = 16

        if (identifierCount < 0 || identifierCount > payload.size) {
            throw IOException("标识符数量异常：$identifierCount")
        }

        val identifiers = ArrayList<String>(identifierCount)
        repeat(identifierCount) {
            if (p + 4 > payload.size) throw IOException("标识符表被截断")
            val len = readU32(payload, p); p += 4
            if (len < 0 || p + len * 4 > payload.size) throw IOException("标识符长度异常：$len")
            val chars = CharArray(len) { i ->
                (readU32(payload, p + i * 4) xor IDENTIFIER_MASK).toChar()
            }
            p += len * 4
            identifiers += String(chars)
        }
        p = align4(p)

        val constants = ArrayList<GdcConstant>(constantCount.coerceAtLeast(0))
        var parsed = 0
        while (parsed < constantCount && p + 4 <= payload.size) {
            val result = readConstant(payload, p)
            if (result == null) {
                constants += GdcConstant.Unsupported(-1)
                break
            }
            constants += result.first
            p = align4(result.second)
            parsed++
        }

        return GdcScript(
            version = version,
            identifiers = identifiers,
            constants = constants,
            lineCount = lineCount,
            tokenCount = tokenCount,
            compressedSize = compressed.size,
            decompressedSize = payload.size,
        )
    }

    private fun inflate(compressed: ByteArray, declaredSize: Int): ByteArray {
        val decompressor = ZstdDecompressor()
        val size = if (declaredSize in 1..MAX_DECOMPRESSED) {
            declaredSize
        } else {
            decompressor.getDecompressedSize(compressed, 0, compressed.size)
        }
        if (size <= 0 || size > MAX_DECOMPRESSED) {
            throw IOException("解压后长度异常：$size")
        }
        val out = ByteArray(size)
        val written = decompressor.decompress(compressed, 0, compressed.size, out, 0, size)
        return if (written == size) out else out.copyOf(written)
    }

    /** 返回常量与其结束位置；类型不支持时返回 null。 */
    private fun readConstant(payload: ByteArray, offset: Int): Pair<GdcConstant, Int>? {
        if (offset + 4 > payload.size) return null
        val type = readU32(payload, offset)
        var p = offset + 4
        return when (type) {
            0 -> GdcConstant.Nil to p
            1 -> {
                if (p + 4 > payload.size) return null
                GdcConstant.Bool(readU32(payload, p) != 0) to (p + 4)
            }

            2 -> {
                if (p + 4 > payload.size) return null
                GdcConstant.IntVal(readI32(payload, p)) to (p + 4)
            }

            3 -> {
                if (p + 4 > payload.size) return null
                GdcConstant.FloatVal(Float.fromBits(readI32(payload, p))) to (p + 4)
            }

            4 -> {
                if (p + 4 > payload.size) return null
                val len = readU32(payload, p); p += 4
                if (len < 0 || p + len > payload.size) return null
                val text = String(payload, p, len, Charsets.UTF_8)
                GdcConstant.Text(text) to (p + len)
            }

            else -> null
        }
    }

    private fun align4(value: Int): Int = (value + 3) and 3.inv()

    private fun readU32(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or
            ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or
            ((b[o + 3].toInt() and 0xFF) shl 24)

    private fun readI32(b: ByteArray, o: Int): Int = readU32(b, o)
}
