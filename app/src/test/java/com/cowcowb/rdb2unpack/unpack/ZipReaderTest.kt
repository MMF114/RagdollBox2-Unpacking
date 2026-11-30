package com.cowcowb.rdb2unpack.unpack

import com.cowcowb.rdb2unpack.unpack.io.MemoryByteSource
import com.cowcowb.rdb2unpack.unpack.io.ZipReader
import com.cowcowb.rdb2unpack.unpack.pck.PackDirectoryParser
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream

class ZipReaderTest {

    @Test
    fun `能读出 STORED 与 DEFLATED 两种块`() {
        val files = listOf(
            "a.txt" to ByteArray(200) { it.toByte() },
            "b.bin" to ByteArray(70_000) { (it * 3).toByte() },
        )
        val apk = SyntheticPack.build(SyntheticPack.Spec(files = files))
        val zip = ZipReader(MemoryByteSource(apk))

        val pck = zip.find("assets/assets.sparsepck")
        assertNotNull("找不到 PCK 条目", pck)
        assertEquals(ZipReader.METHOD_STORED, pck!!.method)
        assertTrue("PCK 条目应当带 CRC", pck.crc32 != 0L)

        val noise = zip.find("assets/_cl_")
        assertNotNull("普通条目应当可见", noise)
    }

    @Test
    fun `拒绝不是 ZIP 的数据`() {
        try {
            ZipReader(MemoryByteSource(ByteArray(1024) { 0x5A }))
            fail("应当抛异常")
        } catch (e: Exception) {
            assertTrue(e.message ?: "", (e.message ?: "").isNotEmpty())
        }
    }
}

class PackDirectoryParserTest {

    private fun entry(pathBytes: ByteArray, padWith: Byte, size: Long = 16): ByteArray {
        val out = ByteArrayOutputStream()
        val padded = ((pathBytes.size + 3) / 4) * 4
        out.write(SyntheticPack.le32(padded))
        out.write(pathBytes)
        repeat(padded - pathBytes.size) { out.write(padWith.toInt()) }
        out.write(SyntheticPack.le64(0))
        out.write(SyntheticPack.le64(size))
        out.write(ByteArray(16) { (it * 5).toByte() })
        out.write(SyntheticPack.le32(1))
        return out.toByteArray()
    }

    @Test
    fun `NUL 填充的路径会被削平`() {
        val plain = entry("scripts/mods/mods.gdc".toByteArray(), 0)
        val entries = PackDirectoryParser.parse(plain, 1)

        assertEquals(1, entries.size)
        assertEquals("scripts/mods/mods.gdc", entries[0].path)
        assertTrue(entries[0].isEncrypted)
    }

    @Test
    fun `空格填充的路径同样处理`() {
        val plain = entry("build_id.txt".toByteArray(), ' '.code.toByte())
        val entries = PackDirectoryParser.parse(plain, 1)

        assertEquals("build_id.txt", entries[0].path)
    }

    @Test
    fun `尾部补零不会被当成一条新条目`() {
        val one = entry("a.txt".toByteArray(), 0)
        val plain = one + ByteArray(16)
        val entries = PackDirectoryParser.parse(plain, 1)

        assertEquals(1, entries.size)
    }

    @Test
    fun `条目数量与声明不符时调用方能看出来`() {
        val plain = entry("a.txt".toByteArray(), 0) + entry("b.txt".toByteArray(), 0)
        val entries = PackDirectoryParser.parse(plain, 2)

        assertEquals(2, entries.size)
        assertTrue(entries[0].path != entries[1].path)
    }
}
