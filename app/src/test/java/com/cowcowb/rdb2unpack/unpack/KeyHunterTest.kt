package com.cowcowb.rdb2unpack.unpack

import com.cowcowb.rdb2unpack.unpack.io.MemoryByteSource
import com.cowcowb.rdb2unpack.unpack.pck.KeyHunter
import com.cowcowb.rdb2unpack.unpack.pck.PckHeader
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class KeyHunterTest {

    private fun headerFor(directory: ByteArray, iv: ByteArray, cipher: ByteArray): PckHeader =
        PckHeader(
            magic = "GDPC",
            packFormatVersion = 4,
            engineMajor = 4,
            engineMinor = 7,
            enginePatch = 2,
            flags = 7,
            fileBase = 0x68,
            fileCount = 1,
            directoryMd5 = SyntheticPack.md5(directory),
            directoryLength = directory.size.toLong(),
            directoryIv = iv,
        )

    @Test
    fun `在数据段里找到埋入的密钥`() {
        val key = SyntheticPack.KEY
        val noise = ByteArray(8192).also { Random(20261130).nextBytes(it) }
        key.copyInto(noise, 1024)

        val sections = listOf(
            MinimalElf.SectionSpec(".text", ByteArray(8192) { 0x1F }, executable = true),
            MinimalElf.SectionSpec(".rodata", ByteArray(2048) { 0x41 }),
            MinimalElf.SectionSpec(".data", noise),
        )
        val elf = MinimalElf.build(sections)

        val directory = SyntheticPack.directoryFor(listOf("a.txt" to "hello".toByteArray()))
        val iv = ByteArray(16) { (0x30 + it).toByte() }
        val cipher = SyntheticPack.padTo16Public(
            com.cowcowb.rdb2unpack.unpack.crypto.AesCfb.encrypt(key, iv, directory)
        )
        val header = headerFor(directory, iv, cipher)

        val regions = com.cowcowb.rdb2unpack.unpack.elf.ElfScanner.dataRegions(MemoryByteSource(elf))
        println("ELF 段： " + regions.joinToString { "${it.name}@${it.fileOffset}+${it.size}" })
        println("期望密钥偏移：" + (MinimalElf.dataOffsetOf(sections, 2) + 1024))

        val hit = KeyHunter(MemoryByteSource(elf), header, cipher).hunt()
        println("hunt 结果：" + hit?.let { "${it.region}@${it.fileOffset}" })

        org.junit.Assert.assertNotNull("应当能在 .data 里找到密钥", hit)
        val found = requireNotNull(hit) { "应当在 .data 里找到密钥" }
        assertArrayEquals(key, found.key)
        assertEquals(".data", found.region)
        assertEquals(
            (MinimalElf.dataOffsetOf(sections, 2) + 1024).toLong(),
            found.fileOffset,
        )
    }

    @Test
    fun `密钥不存在时返回 null 而不是乱猜`() {
        val sections = listOf(
            MinimalElf.SectionSpec(".rodata", ByteArray(4096) { 0x41 }),
            MinimalElf.SectionSpec(".data", ByteArray(4096) { 0x11 }),
        )
        val elf = MinimalElf.build(sections)

        val directory = SyntheticPack.directoryFor(listOf("a.txt" to "hello".toByteArray()))
        val iv = ByteArray(16) { it.toByte() }
        val cipher = SyntheticPack.padTo16Public(
            com.cowcowb.rdb2unpack.unpack.crypto.AesCfb.encrypt(SyntheticPack.KEY, iv, directory)
        )

        val hit = KeyHunter(MemoryByteSource(elf), headerFor(directory, iv, cipher), cipher).hunt()

        assertNull(hit)
    }
}
