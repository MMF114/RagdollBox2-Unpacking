package com.cowcowb.rdb2unpack.unpack

import com.cowcowb.rdb2unpack.unpack.crypto.AesCfb
import org.junit.Assert.assertArrayEquals
import org.junit.Test

class AesCfbTest {

    private val key = SyntheticPack.KEY
    private val iv = ByteArray(16) { (0x20 + it).toByte() }

    /**
     * 覆盖短明文：Android 上 Cipher.update 对「不够一个分组」的输入可能返回 null，
     * 真机解 9 字节的 build_id.txt 时就踩到过，这里把 1..48 全跑一遍。
     */
    @Test
    fun `任意长度都能完整往返`() {
        for (length in 1..48) {
            val plain = ByteArray(length) { (it * 7 + 3).toByte() }
            val cipher = AesCfb.encrypt(key, iv, plain)
            assertArrayEquals(
                "长度 $length 往返失败",
                plain,
                AesCfb.decrypt(key, iv, cipher, length),
            )
        }
    }

    @Test
    fun `密文按 16 字节补齐时仍按明文长度截断`() {
        val plain = ByteArray(9) { it.toByte() }
        val cipher = AesCfb.encrypt(key, iv, plain)
        val padded = cipher + ByteArray(16 - cipher.size % 16)
        assertArrayEquals(plain, AesCfb.decrypt(key, iv, padded, plain.size))
    }
}
