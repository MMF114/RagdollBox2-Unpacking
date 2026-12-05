package com.cowcowb.rdb2unpack.unpack

import com.cowcowb.rdb2unpack.unpack.io.MemoryByteSource
import com.cowcowb.rdb2unpack.unpack.pck.KeyResolver
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UnpackEngineTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun engineFor(apkBytes: ByteArray): Pair<UnpackEngine, File> {
        val out = tmp.newFolder("out-${System.nanoTime()}")
        val work = tmp.newFolder("work-${System.nanoTime()}")
        val engine = UnpackEngine(
            apk = MemoryByteSource(apkBytes),
            outputDir = out,
            options = UnpackOptions(workDir = work, threads = 2),
        )
        return engine to out
    }

    @Test
    fun `解出全部文件且内容逐字节一致`() {
        val files = listOf(
            "build_id.txt" to "1.4.6".toByteArray(),
            "scripts/mods/mods.gdc" to ByteArray(300) { (it * 7).toByte() },
            "addons/rdb2_build/native_export.gdc" to ByteArray(5000) { (it * 13).toByte() },
        )
        val apk = SyntheticPack.build(SyntheticPack.Spec(files))
        val (engine, out) = engineFor(apk)

        val result = engine.run()

        assertTrue(result.failure ?: "", result.success)
        assertEquals(3, result.filesWritten)
        assertEquals(3, result.entryCount)
        assertEquals(KeyResolver.Source.BUILTIN, result.keySource)
        assertEquals("4.7.2", result.engineVersion)
        assertTrue(result.bytesWritten > 0)
        for ((path, content) in files) {
            val file = File(out, path)
            assertTrue("缺少 $path", file.isFile)
            assertArrayEquals("内容不一致：$path", content, file.readBytes())
        }
    }

    @Test
    fun `未压缩的块也能解`() {
        val files = listOf("a/b.txt" to "hello stored block".toByteArray())
        val apk = SyntheticPack.build(
            SyntheticPack.Spec(files = files, compressBlocks = false)
        )
        val (engine, out) = engineFor(apk)

        val result = engine.run()

        assertTrue(result.failure ?: "", result.success)
        assertArrayEquals(files[0].second, File(out, "a/b.txt").readBytes())
    }

    @Test
    fun `目录未加密时跳过密钥校验`() {
        val files = listOf("plain.txt" to "no encryption".toByteArray())
        val apk = SyntheticPack.build(
            SyntheticPack.Spec(
                files = files,
                encryptDirectory = false,
                encryptFiles = false,
            )
        )
        val (engine, out) = engineFor(apk)

        val result = engine.run()

        println("未加密目录用例：success=${result.success} failure=${result.failure} " +
            "warnings=${result.warnings} written=${result.filesWritten} " +
            "failed=${result.failedBlocks} skipped=${result.skippedBlocks}")
        assertTrue(
            "success=${result.success} failure=${result.failure} warnings=${result.warnings}",
            result.success,
        )
        assertArrayEquals(files[0].second, File(out, "plain.txt").readBytes())
    }

    @Test
    fun `路径穿越的条目被拒绝而不是写到目录外`() {
        val files = listOf(
            "../../escape.txt" to "should not escape".toByteArray(),
            "safe.txt" to "ok".toByteArray(),
        )
        val apk = SyntheticPack.build(SyntheticPack.Spec(files = files))
        val (engine, out) = engineFor(apk)

        val result = engine.run()

        assertFalse(File(out.parentFile, "escape.txt").exists())
        assertTrue(File(out, "safe.txt").isFile)
        assertNotNull(result.warnings)
    }

    @Test
    fun `内容相同的多个文件只按真实落盘计数`() {
        // 目录里两条记录共用同一个 md5，也就对应两个内容相同的数据块。
        // 写入次数会是 3 次以上，但文件数和字节数必须按真实文件算。
        val content = ByteArray(64) { 7 }
        val files = listOf("a.bin" to content, "b.bin" to content)
        val apk = SyntheticPack.build(SyntheticPack.Spec(files = files))
        val (engine, out) = engineFor(apk)

        val result = engine.run()

        assertTrue(result.failure ?: "", result.success)
        assertEquals("文件数应按唯一路径统计", 2, result.filesWritten)
        assertEquals("字节数不应因重复块翻倍", 128L, result.bytesWritten)
        assertArrayEquals(content, File(out, "a.bin").readBytes())
        assertArrayEquals(content, File(out, "b.bin").readBytes())
    }

    @Test
    fun `没有资源包时给出明确失败原因`() {
        // 条目名不是任何已知 PCK 形态，模拟"不是 Godot 的 APK"
        val apk = SyntheticPack.build(
            SyntheticPack.Spec(
                files = listOf("x.txt" to ByteArray(4)),
                pckEntryName = "assets/other.bin",
            )
        )
        val (engine, _) = engineFor(apk)

        val result = engine.run()

        assertFalse(result.success)
        assertTrue(result.failure ?: "", (result.failure ?: "").contains("没有资源包"))
    }
}
