package com.cowcowb.rdb2unpack.unpack.pck

import com.cowcowb.rdb2unpack.unpack.crypto.AesCfb
import java.security.MessageDigest

/**
 * 密钥的三档来源。
 *
 * 绝大多数情况下内置表命中（同一个密钥从 1.2.1 一直用到 1.4.6），
 * 只有换密钥的版本才走 [KeyHunter] 去 so 里翻。
 */
object KeyResolver {

    data class BuiltinKey(val hex: String, val note: String) {
        val bytes: ByteArray = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

        init {
            require(bytes.size == AesCfb.KEY_SIZE) { "内置密钥长度不对：$hex" }
        }
    }

    /**
     * 已知密钥表。新增版本时只往这里追加，不要改已有条目；顺序即尝试顺序。
     *
     * 到目前为止见过的两次密钥：
     * - v1.1（10.03 / 10.04 两个构建）—— 旧密钥
     * - v1.2 起（1.2 / 1.4.1 / 1.4.6）—— 现用密钥，覆盖面最广，放前面先试
     */
    val BUILTIN_KEYS: List<BuiltinKey> = listOf(
        BuiltinKey(
            "1d79522ca1484681c5a9b93360f6c4073458fcc54771bc7b108ded7838befef2",
            "1.2 / 1.4.1 / 1.4.6",
        ),
        BuiltinKey(
            "bd57d76ecd103c35248b38bb4ec29a3e8b845265dc73bdf08a73ac4a55625b94",
            "1.1",
        ),
    )

    sealed interface Result {
        data class Found(
            val key: ByteArray,
            val source: Source,
            val note: String,
            val fileOffset: Long = -1,
            val milliseconds: Long = 0,
        ) : Result

        data class NotFound(val triedBuiltin: Int, val detail: String) : Result
    }

    enum class Source { BUILTIN, HUNTED, USER }

    /**
     * 试内置密钥。
     *
     * 只解 `dirLen` 字节 + 一次 MD5，1 毫秒量级。
     */
    fun matchBuiltin(header: PckHeader, directoryCipher: ByteArray): Result.Found? {
        for (builtin in BUILTIN_KEYS) {
            if (verify(builtin.bytes, header, directoryCipher)) {
                return Result.Found(
                    key = builtin.bytes,
                    source = Source.BUILTIN,
                    note = builtin.note,
                )
            }
        }
        return null
    }

    /** 完整校验：解目录并比对 MD5。没有误报可能。 */
    fun verify(key: ByteArray, header: PckHeader, directoryCipher: ByteArray): Boolean {
        if (key.size != AesCfb.KEY_SIZE) return false
        if (directoryCipher.size < AesCfb.BLOCK_SIZE) return false
        val plain = try {
            AesCfb.decrypt(key, header.directoryIv, directoryCipher, header.directoryLength.toInt())
        } catch (_: Exception) {
            return false
        }
        val digest = MessageDigest.getInstance("MD5").digest(plain)
        return digest.contentEquals(header.directoryMd5)
    }
}
