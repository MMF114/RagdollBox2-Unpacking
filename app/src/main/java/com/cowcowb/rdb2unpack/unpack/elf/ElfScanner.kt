package com.cowcowb.rdb2unpack.unpack.elf

import com.cowcowb.rdb2unpack.unpack.io.ByteSource
import com.cowcowb.rdb2unpack.unpack.io.copyRange
import com.cowcowb.rdb2unpack.unpack.io.readFully
import java.io.IOException

/**
 * 只需要一件事：找出 ELF 里"有文件内容、且不是代码"的段。
 *
 * 密钥是编译期常量，落在 `.rodata` 一类只读数据段里；跳过 `.text` 能省掉一半以上的扫描量。
 */
object ElfScanner {

    data class Region(val name: String, val fileOffset: Long, val size: Long) {
        val end: Long get() = fileOffset + size
    }

    private const val ELF_MAGIC = 0x7F454C46
    private const val EI_CLASS = 4
    private const val ELFCLASS64 = 2
    private const val ELFCLASS32 = 1

    private const val SHT_PROGBITS = 1
    private const val SHT_NOBITS = 8
    private const val SHF_EXECINSTR = 0x4L

    @Throws(IOException::class)
    fun dataRegions(source: ByteSource): List<Region> {
        val header = source.readFully(0, 64)
        val magic = ((header[0].toInt() and 0xFF) shl 24) or
            ((header[1].toInt() and 0xFF) shl 16) or
            ((header[2].toInt() and 0xFF) shl 8) or
            (header[3].toInt() and 0xFF)
        if (magic != ELF_MAGIC) throw IOException("不是 ELF 文件")

        val is64 = header[EI_CLASS].toInt() == ELFCLASS64
        val (shoff, shentsize, shnum, shstrndx) = if (is64) {
            Quad(readU64(header, 0x28), readU16(header, 0x3A), readU16(header, 0x3C), readU16(header, 0x3E))
        } else {
            Quad(readU32(header, 0x20), readU16(header, 0x2E), readU16(header, 0x30), readU16(header, 0x32))
        }

        if (shoff <= 0L || shnum <= 0 || shentsize <= 0) {
            return emptyList()
        }
        if (shoff + shnum.toLong() * shentsize > source.size) {
            throw IOException("段表越界：shoff=$shoff shnum=$shnum shentsize=$shentsize")
        }

        val table = source.copyRange(shoff, shnum.toLong() * shentsize)
        val names = readSectionNames(source, table, shentsize, shstrndx, is64)

        val regions = ArrayList<Region>(shnum)
        for (i in 0 until shnum) {
            val base = i * shentsize
            val nameOffset = readU32(table, base)
            val type = readU32(table, base + 4)
            val flags = if (is64) readU64(table, base + 8) else readU32(table, base + 8)
            val offset = if (is64) readU64(table, base + 0x18) else readU32(table, base + 0x10)
            val size = if (is64) readU64(table, base + 0x20) else readU32(table, base + 0x14)

            if (size <= 0L) continue
            if (type == SHT_NOBITS.toLong()) continue
            if (flags and SHF_EXECINSTR != 0L) continue
            // 只认落在文件内的段；有些构建会留出零长度或越界描述符
            if (offset < 0L || offset + size > source.size) continue

            val name = names.getOrNull(nameOffset.toInt()) ?: "section$i"
            regions += Region(name, offset, size)
        }
        return regions
    }

    private fun readSectionNames(
        source: ByteSource,
        table: ByteArray,
        shentsize: Int,
        shstrndx: Int,
        is64: Boolean,
    ): List<String> {
        if (shstrndx <= 0 || shstrndx >= table.size / shentsize) return emptyList()
        val base = shstrndx * shentsize
        val offset = if (is64) readU64(table, base + 0x18) else readU32(table, base + 0x10)
        val size = if (is64) readU64(table, base + 0x20) else readU32(table, base + 0x14)
        if (size <= 0L || offset + size > source.size) return emptyList()
        val raw = source.copyRange(offset, size)
        val out = ArrayList<String>()
        var start = 0
        for (i in raw.indices) {
            if (raw[i].toInt() == 0) {
                out += if (i > start) String(raw, start, i - start, Charsets.UTF_8) else ""
                start = i + 1
            }
        }
        if (start < raw.size) {
            out += String(raw, start, raw.size - start, Charsets.UTF_8)
        }
        return out
    }

    private data class Quad(val a: Long, val b: Int, val c: Int, val d: Int)

    private fun readU16(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

    private fun readU32(b: ByteArray, o: Int): Long =
        ((b[o].toInt() and 0xFF).toLong()) or
            ((b[o + 1].toInt() and 0xFF).toLong() shl 8) or
            ((b[o + 2].toInt() and 0xFF).toLong() shl 16) or
            ((b[o + 3].toInt() and 0xFF).toLong() shl 24)

    private fun readU64(b: ByteArray, o: Int): Long {
        var v = 0L
        for (i in 7 downTo 0) v = (v shl 8) or (b[o + i].toLong() and 0xFF)
        return v
    }
}
