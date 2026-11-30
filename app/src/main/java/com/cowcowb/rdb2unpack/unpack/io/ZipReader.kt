package com.cowcowb.rdb2unpack.unpack.io

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.util.zip.CRC32
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/**
 * 只读 ZIP 解析器，直接坐在 [ByteSource] 上。
 *
 * 自己解析而不是用 `java.util.zip.ZipFile`，因为 APK 从 SAF 拿到的是文件描述符而非路径，
 * 而把 460 MB 拷进私有目录再打开既慢又白占空间。
 */
class ZipReader(private val source: ByteSource) : Closeable {

    data class Entry(
        val name: String,
        val method: Int,
        val compressedSize: Long,
        val uncompressedSize: Long,
        val crc32: Long,
        val localHeaderOffset: Long,
        val dataOffset: Long,
    ) {
        val isStored: Boolean get() = method == METHOD_STORED
        val isDeflated: Boolean get() = method == METHOD_DEFLATED
    }

    private val entries: List<Entry>
    private val byName: Map<String, Entry>
    private val caseInsensitiveWarnings: MutableList<String> = mutableListOf()

    init {
        entries = parseCentralDirectory()
        byName = entries.associateBy { it.name }
    }

    val allEntries: List<Entry> get() = entries

    val warnings: List<String> get() = caseInsensitiveWarnings

    fun find(name: String): Entry? = byName[name]

    /** 名字不完全匹配时的兜底：APK 里大小写或目录分隔符偶有出入。 */
    fun findLoose(name: String): Entry? {
        byName[name]?.let { return it }
        val target = name.lowercase().replace('\\', '/')
        return entries.firstOrNull { it.name.lowercase().replace('\\', '/') == target }
    }

    @Throws(IOException::class)
    fun openStream(entry: Entry): InputStream {
        val raw = SourceInputStream(source, entry.dataOffset, entry.dataOffset + entry.compressedSize)
        return when {
            entry.isStored -> raw
            entry.isDeflated -> InflaterInputStream(raw, Inflater(true), BUFFER_SIZE)
            else -> throw IOException("不支持的压缩方式 ${entry.method}：${entry.name}")
        }
    }

    /** 整条读取，超过 [maxBytes] 直接报错，防止误把几百 MB 的块塞进堆里。 */
    @Throws(IOException::class)
    fun readEntryBytes(entry: Entry, maxBytes: Long = DEFAULT_MAX_ENTRY_BYTES): ByteArray {
        if (entry.uncompressedSize > maxBytes) {
            throw IOException("条目 ${entry.name} 大小 ${entry.uncompressedSize} 超过上限 $maxBytes")
        }
        val out = ByteArray(entry.uncompressedSize.toInt())
        openStream(entry).use { stream ->
            var read = 0
            while (read < out.size) {
                val n = stream.read(out, read, out.size - read)
                if (n <= 0) throw IOException("条目 ${entry.name} 提前结束：$read/${out.size}")
                read += n
            }
        }
        return out
    }

    @Throws(IOException::class)
    fun verifyCrc(entry: Entry): Boolean {
        val crc = CRC32()
        val buffer = ByteArray(BUFFER_SIZE)
        openStream(entry).use { stream ->
            while (true) {
                val n = stream.read(buffer)
                if (n <= 0) break
                crc.update(buffer, 0, n)
            }
        }
        return crc.value == entry.crc32
    }

    override fun close() = source.close()

    // ---------------------------------------------------------------- 解析

    private fun parseCentralDirectory(): List<Entry> {
        val eocdOffset = locateEndOfCentralDirectory()
        val eocd = source.readFully(eocdOffset, EOCD_SIZE)

        val totalEntries = readU16(eocd, 10)
        val cdSize = readU32(eocd, 12)
        val cdOffset = readU32(eocd, 16)

        if (totalEntries == ZIP64_SENTINEL || cdOffset == ZIP64_SENTINEL_32) {
            throw IOException("不支持 ZIP64 的 APK")
        }
        if (cdOffset + cdSize > source.size) {
            throw IOException("中央目录越界：offset=$cdOffset size=$cdSize file=${source.size}")
        }

        val cd = source.copyRange(cdOffset, cdSize)
        val list = ArrayList<Entry>(totalEntries)
        var p = 0
        repeat(totalEntries) {
            require(cd.size - p >= CD_HEADER_SIZE) { "中央目录被截断" }
            require(readU32(cd, p) == CD_SIGNATURE) {
                "中央目录签名不符于偏移 $p"
            }
            val flags = readU16(cd, p + 8)
            val method = readU16(cd, p + 10)
            val crc = readU32(cd, p + 16).toLong() and 0xFFFFFFFFL
            val compSize = readU32(cd, p + 20).toLong() and 0xFFFFFFFFL
            val uncompSize = readU32(cd, p + 24).toLong() and 0xFFFFFFFFL
            val nameLen = readU16(cd, p + 28)
            val extraLen = readU16(cd, p + 30)
            val commentLen = readU16(cd, p + 32)
            val localOffset = readU32(cd, p + 42).toLong() and 0xFFFFFFFFL

            if (flags and FLAG_ENCRYPTED != 0) {
                throw IOException("条目使用 ZIP 口令加密，不是本工具目标形态")
            }
            if (compSize == 0xFFFFFFFFL || uncompSize == 0xFFFFFFFFL) {
                throw IOException("条目 ${String(cd, p + 46, nameLen)} 使用 ZIP64 字段")
            }

            val nameBytes = cd.copyOfRange(p + CD_HEADER_SIZE, p + CD_HEADER_SIZE + nameLen)
            val name = decodeName(nameBytes, flags)

            val localHeader = source.readFully(localOffset, LOCAL_HEADER_SIZE)
            require(readU32(localHeader, 0) == LOCAL_SIGNATURE) {
                "本地头签名不符：$name @ $localOffset"
            }
            val localNameLen = readU16(localHeader, 26)
            val localExtraLen = readU16(localHeader, 28)
            val dataOffset = localOffset + LOCAL_HEADER_SIZE + localNameLen + localExtraLen

            list += Entry(
                name = name,
                method = method,
                compressedSize = compSize,
                uncompressedSize = uncompSize,
                crc32 = crc,
                localHeaderOffset = localOffset,
                dataOffset = dataOffset,
            )
            p += CD_HEADER_SIZE + nameLen + extraLen + commentLen
        }
        return list
    }

    private fun locateEndOfCentralDirectory(): Long {
        if (source.size < EOCD_SIZE) throw IOException("文件太小，不是 ZIP：${source.size}")
        val window = minOf(source.size, EOCD_SIZE.toLong() + 0xFFFF)
        val tail = source.copyRange(source.size - window, window)
        for (i in tail.size - EOCD_SIZE downTo 0) {
            if (tail[i] == 'P'.code.toByte() && tail[i + 1] == 'K'.code.toByte() &&
                tail[i + 2] == 0x05.toByte() && tail[i + 3] == 0x06.toByte()
            ) {
                val commentLen = readU16(tail, i + 20)
                if (i + EOCD_SIZE + commentLen <= tail.size) {
                    return source.size - window + i
                }
            }
        }
        throw IOException("找不到 ZIP 中央目录结尾记录，可能不是 APK 或文件被截断")
    }

    private fun decodeName(bytes: ByteArray, flags: Int): String =
        if (flags and FLAG_UTF8 != 0) String(bytes, Charsets.UTF_8) else String(bytes, Charsets.UTF_8)

    companion object {
        const val METHOD_STORED = 0
        const val METHOD_DEFLATED = 8
        const val DEFAULT_MAX_ENTRY_BYTES = 64L * 1024 * 1024
        private const val BUFFER_SIZE = 64 * 1024

        private const val EOCD_SIGNATURE = 0x06054b50L
        private const val CD_SIGNATURE = 0x02014b50L
        private const val LOCAL_SIGNATURE = 0x04034b50L
        private const val EOCD_SIZE = 22
        private const val CD_HEADER_SIZE = 46
        private const val LOCAL_HEADER_SIZE = 30
        private const val FLAG_ENCRYPTED = 0x1
        private const val FLAG_UTF8 = 0x800
        private const val ZIP64_SENTINEL = 0xFFFF
        private const val ZIP64_SENTINEL_32 = 0xFFFFFFFFL

        private fun readU16(b: ByteArray, o: Int): Int =
            (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

        private fun readU32(b: ByteArray, o: Int): Long =
            ((b[o].toInt() and 0xFF).toLong()) or
                ((b[o + 1].toInt() and 0xFF).toLong() shl 8) or
                ((b[o + 2].toInt() and 0xFF).toLong() shl 16) or
                ((b[o + 3].toInt() and 0xFF).toLong() shl 24)
    }
}
