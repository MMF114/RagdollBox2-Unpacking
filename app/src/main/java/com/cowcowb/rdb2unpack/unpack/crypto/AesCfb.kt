package com.cowcowb.rdb2unpack.unpack.crypto

import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Godot 资源包用的 AES-256-CFB（128 位段）。
 *
 * 目录和每个文件块都各自带 IV，同一个密钥。
 */
object AesCfb {

    const val KEY_SIZE = 32
    const val IV_SIZE = 16
    const val BLOCK_SIZE = 16

    private const val CFB = "AES/CFB/NoPadding"
    private const val ECB = "AES/ECB/NoPadding"

    private val cfbCache = ThreadLocal.withInitial { Cipher.getInstance(CFB) }
    private val ecbCache = ThreadLocal.withInitial { Cipher.getInstance(ECB) }

    @Volatile
    private var providerName: String? = null

    /** 当前 JCE 提供的 CFB 实现名，写进诊断日志用（真机上排障时能看出是不是 provider 差异）。 */
    val provider: String
        get() = providerName ?: run {
            val name = runCatching {
                cfbCache.get()!!.provider.name
            }.getOrDefault("unknown")
            providerName = name
            name
        }

    /**
     * 解密并截到 [plainLength]。
     *
     * [cipherText] 必须至少 [plainLength] 长（尾部可能有对齐补零）。
     */
    fun decrypt(key: ByteArray, iv: ByteArray, cipherText: ByteArray, plainLength: Int): ByteArray {
        requireKeyIv(key, iv)
        require(plainLength >= 0) { "plainLength < 0" }
        require(cipherText.size >= plainLength) {
            "密文不足：${cipherText.size} < $plainLength"
        }
        val cipher = cfbCache.get()!!
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        // 注意：Cipher.update 允许返回 null（输入不足以形成完整块时）。
        // Android 的 Conscrypt 对 9 字节这种短明文就是这么干的，直接取 .size 会 NPE。
        val head = cipher.update(cipherText, 0, plainLength) ?: EMPTY
        val tail = cipher.doFinal() ?: EMPTY
        val combined = when {
            tail.isEmpty() -> head
            head.isEmpty() -> tail
            else -> head + tail
        }
        if (combined.size == plainLength) return combined
        return combined.copyOf(plainLength)
    }

    fun encrypt(key: ByteArray, iv: ByteArray, plain: ByteArray): ByteArray {
        requireKeyIv(key, iv)
        val cipher = cfbCache.get()!!
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val head = cipher.update(plain) ?: EMPTY
        val tail = cipher.doFinal() ?: EMPTY
        return if (head.isEmpty()) tail else head + tail
    }

    /**
     * 只算首块密钥流：`P0 = C0 XOR AES-ECB(K, IV)`。
     *
     * 找密钥时用它做预筛——每次候选只要一次分组加密，不用解完整个目录。
     */
    fun decryptFirstBlock(key: ByteArray, iv: ByteArray, firstCipherBlock: ByteArray): ByteArray {
        requireKeyIv(key, iv)
        require(firstCipherBlock.size >= BLOCK_SIZE) { "首块不足 16 字节" }
        val cipher = ecbCache.get()!!
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        val stream = cipher.doFinal(iv)
        val out = ByteArray(BLOCK_SIZE)
        for (i in 0 until BLOCK_SIZE) {
            out[i] = (firstCipherBlock[i].toInt() xor stream[i].toInt()).toByte()
        }
        return out
    }

    private val EMPTY = ByteArray(0)

    private fun requireKeyIv(key: ByteArray, iv: ByteArray) {
        require(key.size == KEY_SIZE) { "密钥必须是 32 字节，实际 ${key.size}" }
        require(iv.size == IV_SIZE) { "IV 必须是 16 字节，实际 ${iv.size}" }
    }
}
