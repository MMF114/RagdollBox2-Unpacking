package com.cowcowb.rdb2unpack.unpack

import com.cowcowb.rdb2unpack.unpack.io.MemoryByteSource
import com.cowcowb.rdb2unpack.unpack.pck.KeyResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class KeyResolverTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val v11Key = "bd57d76ecd103c35248b38bb4ec29a3e8b845265dc73bdf08a73ac4a55625b94"

    @Test
    fun `内置表覆盖已见到的两代密钥`() {
        val hexes = KeyResolver.BUILTIN_KEYS.map { it.hex }
        assertTrue("缺少现用密钥", hexes.contains(SyntheticPack.KEY_HEX))
        assertTrue("缺少 v1.1 密钥", hexes.contains(v11Key))
        KeyResolver.BUILTIN_KEYS.forEach { key ->
            assertEquals("密钥长度不对：${key.hex}", 32, key.bytes.size)
        }
    }

    /** v1.1 的包必须靠内置表直解，不能落到 hunt 分支上（那要多花几秒）。 */
    @Test
    fun `v1_1 的包用内置密钥直接命中`() {
        val key = v11Key.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val files = listOf(
            "build_id.txt" to "1.1".toByteArray(),
            "scripts/main.gdc" to ByteArray(128) { it.toByte() },
        )
        val apk = SyntheticPack.build(SyntheticPack.Spec(files), key = key)
        val out = tmp.newFolder("out")
        val engine = UnpackEngine(
            apk = MemoryByteSource(apk),
            outputDir = out,
            options = UnpackOptions(workDir = tmp.newFolder("work"), threads = 2),
        )

        val result = engine.run()

        assertTrue(result.failure ?: "", result.success)
        assertEquals(KeyResolver.Source.BUILTIN, result.keySource)
        assertEquals(2, result.filesWritten)
    }
}
