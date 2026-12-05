package com.cowcowb.rdb2unpack.script

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 夹具是 RagdollBox 2 v1.4.6 里 `addons/rdb2_build/plugin.gdc` 的原始字节，
 * 用来锁住解析结果——这 1.9 KB 覆盖了字符串、布尔、整数、浮点四类常量。
 */
class GdcReaderTest {

    private fun fixture(): ByteArray =
        javaClass.classLoader!!.getResourceAsStream("plugin.gdc")!!.readBytes()

    /** 单测跑在 JVM 上，没有 NDK 产物，用纯 Java 的 zstd 解压代替。 */
    private val jvmInflater: (ByteArray, Int) -> ByteArray? = { src, capacity ->
        val decompressor = io.airlift.compress.zstd.ZstdDecompressor()
        val cap = if (capacity > 0) capacity else 16 * 1024 * 1024
        val out = ByteArray(cap)
        val written = decompressor.decompress(src, 0, src.size, out, 0, cap)
        if (written <= 0) null else if (written == cap) out else out.copyOf(written)
    }

    private fun parseFixture(): GdcScript = GdcReader.parse(fixture(), jvmInflater)

    @Test
    fun `能解出头部与两张表`() {
        val script = parseFixture()

        assertEquals("字节码版本", 101, script.version)
        assertEquals("标识符 48 个", 48, script.identifiers.size)
        assertEquals("常量 18 个", 18, script.constants.size)
        assertEquals("行数 57", 57, script.lineCount)
        assertEquals("令牌数 346", 346, script.tokenCount)
        assertEquals("解压后 6072 字节", 6072, script.decompressedSize)
    }

    @Test
    fun `标识符是 GDScript 真实符号`() {
        val ids = parseFixture().identifiers

        assertTrue("应当含 @tool 注解", ids.contains("@tool"))
        assertTrue("应当含 EditorPlugin", ids.contains("EditorPlugin"))
        assertTrue("应当含 _on_pressed", ids.contains("_on_pressed"))
        assertTrue("应当含 add_control_to_container", ids.contains("add_control_to_container"))
        // 标识符里不该混进控制字符或替换符
        assertTrue("标识符出现异常字符: ${ids.filter { s -> s.any { it.code < 0x20 } }}",
            ids.none { s -> s.any { it.code < 0x20 } })
    }

    @Test
    fun `常量类型与取值都对`() {
        val c = parseFixture().constants

        assertEquals(GdcConstant.Text("res://addons/rdb2_build/release_run.gd"), c[0])
        assertEquals(GdcConstant.Text("发布版运行"), c[1])
        assertEquals(GdcConstant.Bool(true), c[6])
        assertEquals(GdcConstant.Bool(false), c[7])
        assertEquals(GdcConstant.Nil, c[8])
        assertEquals(GdcConstant.IntVal(0), c[10])
        assertEquals(GdcConstant.IntVal(1), c[11])
        assertEquals(GdcConstant.IntVal(2), c[12])
        assertEquals(GdcConstant.FloatVal(1000.0f), c[14])
        assertEquals(GdcConstant.IntVal(-1), c[15])
        assertEquals(GdcConstant.IntVal(12), c[17])
    }

    @Test
    fun `字符串常量能被单独取出`() {
        val strings = parseFixture().stringConstants
        assertTrue(strings.any { it.startsWith("res://addons/rdb2_build/") })
        assertTrue(strings.any { it.contains("%s") })
    }

    @Test
    fun `不是 GDC 的数据要报错而不是硬解`() {
        val bogus = ByteArray(64) { 0x5A }
        try {
            GdcReader.parse(bogus, jvmInflater)
            throw AssertionError("应当抛异常")
        } catch (e: java.io.IOException) {
            assertTrue(e.message ?: "", (e.message ?: "").contains("GDSC"))
        }
    }

    @Test
    fun `截断的数据不会越界读`() {
        val full = fixture()
        for (cut in intArrayOf(4, 12, 200, 900)) {
            try {
                GdcReader.parse(full.copyOf(cut), jvmInflater)
            } catch (e: java.io.IOException) {
                // 预期：明确报错
            }
        }
    }
}
