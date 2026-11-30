package com.cowcowb.rdb2unpack.unpack

import java.io.ByteArrayOutputStream

/**
 * 生成一个只有段表、没有代码的最小 ELF64，用来验证 [ElfScanner] 和 [KeyHunter]。
 *
 * 真实引擎库里的可执行段要靠 `SHF_EXECINSTR` 排除，这里也按同样的标志搭，
 * 免得测试走了一条真实环境不存在的捷径。
 */
object MinimalElf {

    private const val EHDR_SIZE = 64
    private const val SHDR_SIZE = 64

    private const val SHT_PROGBITS = 1
    private const val SHT_STRTAB = 3
    private const val SHF_ALLOC = 0x2L
    private const val SHF_EXECINSTR = 0x4L

    data class SectionSpec(
        val name: String,
        val data: ByteArray,
        val executable: Boolean = false,
    )

    fun build(sections: List<SectionSpec>): ByteArray {
        // ---- 段名表
        val strtab = ByteArrayOutputStream()
        strtab.write(0)
        val nameOffsets = ArrayList<Int>(sections.size)
        for (section in sections) {
            nameOffsets += strtab.size()
            strtab.write(section.name.toByteArray(Charsets.UTF_8))
            strtab.write(0)
        }
        val shstrtabNameOffset = strtab.size()
        strtab.write(".shstrtab".toByteArray(Charsets.UTF_8))
        strtab.write(0)
        val shstrtab = strtab.toByteArray()

        // ---- 段内容定位
        val offsets = ArrayList<Int>(sections.size)
        var cursor = EHDR_SIZE
        for (section in sections) {
            offsets += cursor
            cursor += align(section.data.size, 16)
        }
        val shstrtabOffset = cursor
        cursor += align(shstrtab.size, 16)
        val shoff = cursor

        val shnum = sections.size + 2 // 空段 + 数据段 + 段名表
        val total = shoff + shnum * SHDR_SIZE
        val out = ByteArray(total)

        // ---- ELF header
        out[0] = 0x7F
        out[1] = 'E'.code.toByte()
        out[2] = 'L'.code.toByte()
        out[3] = 'F'.code.toByte()
        out[4] = 2                                   // ELFCLASS64
        out[5] = 1                                   // little endian
        out[6] = 1                                   // version
        putU16(out, 0x10, 2)                         // e_type = EXEC
        putU16(out, 0x12, 0xB7)                      // e_machine = AArch64
        putU32(out, 0x14, 1)                         // e_version
        putU64(out, 0x20, 0)                         // e_phoff
        putU64(out, 0x28, shoff.toLong())            // e_shoff
        putU16(out, 0x34, EHDR_SIZE)                 // e_ehsize
        putU16(out, 0x3A, SHDR_SIZE)                 // e_shentsize
        putU16(out, 0x3C, shnum)                     // e_shnum
        putU16(out, 0x3E, shnum - 1)                 // e_shstrndx

        // ---- 段内容
        for ((index, section) in sections.withIndex()) {
            section.data.copyInto(out, offsets[index])
        }
        shstrtab.copyInto(out, shstrtabOffset)

        // ---- 段表（第 0 项保持全零）
        for ((index, section) in sections.withIndex()) {
            val base = shoff + (index + 1) * SHDR_SIZE
            putU32(out, base, nameOffsets[index])
            putU32(out, base + 4, SHT_PROGBITS)
            putU64(out, base + 8, SHF_ALLOC or (if (section.executable) SHF_EXECINSTR else 0L))
            putU64(out, base + 0x18, offsets[index].toLong())
            putU64(out, base + 0x20, section.data.size.toLong())
        }
        val strtabBase = shoff + (shnum - 1) * SHDR_SIZE
        putU32(out, strtabBase, shstrtabNameOffset)
        putU32(out, strtabBase + 4, SHT_STRTAB)
        putU64(out, strtabBase + 0x18, shstrtabOffset.toLong())
        putU64(out, strtabBase + 0x20, shstrtab.size.toLong())

        return out
    }

    fun dataOffsetOf(sections: List<SectionSpec>, index: Int): Int {
        var cursor = EHDR_SIZE
        for (i in 0 until index) cursor += align(sections[i].data.size, 16)
        return cursor
    }

    private fun align(value: Int, to: Int): Int = ((value + to - 1) / to) * to

    private fun putU16(b: ByteArray, o: Int, v: Int) {
        b[o] = (v and 0xFF).toByte()
        b[o + 1] = ((v shr 8) and 0xFF).toByte()
    }

    private fun putU32(b: ByteArray, o: Int, v: Int) {
        for (i in 0 until 4) b[o + i] = ((v shr (8 * i)) and 0xFF).toByte()
    }

    private fun putU64(b: ByteArray, o: Int, v: Long) {
        for (i in 0 until 8) b[o + i] = ((v shr (8 * i)) and 0xFF).toByte()
    }
}
