package com.cowcowb.rdb2unpack.unpack.pck

import com.cowcowb.rdb2unpack.unpack.crypto.AesCfb
import com.cowcowb.rdb2unpack.unpack.elf.ElfScanner
import com.cowcowb.rdb2unpack.unpack.io.ByteSource
import com.cowcowb.rdb2unpack.unpack.io.readFully
import java.security.MessageDigest

/**
 * 在引擎 so 里把 AES 密钥找出来。
 *
 * 思路：目录 MD5 在包头里是明文，等于给了一张免费的标准答案。
 * 任何 32 字节候选只要能让 `md5(decrypt(dir)) == header.dirMd5` 成立，它就是真密钥。
 * 于是问题从"破解 AES"退化成"在二进制里筛出那 32 字节"。
 *
 * 三级筛：字节多样性 → CFB 首块形状 → 完整 MD5。
 */
class KeyHunter(
    private val source: ByteSource,
    private val header: PckHeader,
    private val directoryCipher: ByteArray,
) {

    data class Hit(
        val key: ByteArray,
        val fileOffset: Long,
        val region: String,
        val candidatesTried: Long,
        val milliseconds: Long,
    )

    /** 扫描进度回调：已扫字节 / 总字节。 */
    fun hunt(
        stride: Int = 1,
        onProgress: ((scanned: Long, total: Long) -> Unit)? = null,
    ): Hit? {
        val startedAt = System.currentTimeMillis()
        // 小段优先：密钥是编译期常量，几乎总落在 .data / .data.rel.ro 这类小段里，
        // 实测 v1.4.6 的 .data 只有 35 KB、符合形状的候选 9 个，毫秒级就能命中。
        // 只有换到别处时才退到大段（.rodata、.eh_frame）去磨。
        val regions = ElfScanner.dataRegions(source).sortedBy { it.size }
        if (regions.isEmpty()) return null
        val total = regions.sumOf { it.size }

        var scanned = 0L
        var tried = 0L
        val digest = MessageDigest.getInstance("MD5")

        for (region in regions) {
            var offset = region.fileOffset
            var carry = ByteArray(0)
            while (offset < region.end) {
                val len = minOf(CHUNK_SIZE.toLong(), region.end - offset).toInt()
                val block = ByteArray(carry.size + len)
                System.arraycopy(carry, 0, block, 0, carry.size)
                source.readFully(offset, len).copyInto(block, carry.size)

                val base = offset - carry.size
                val limit = block.size - AesCfb.KEY_SIZE
                var i = carry.size - AesCfb.KEY_SIZE
                if (i < 0) i = 0
                while (i <= limit) {
                    val absolute = base + i
                    if (stride == 1 || (absolute % stride).toInt() == 0) {
                        val candidate = block.copyOfRange(i, i + AesCfb.KEY_SIZE)
                        if (looksRandom(candidate)) {
                            tried++
                            if (verify(candidate, digest)) {
                                return Hit(
                                    key = candidate,
                                    fileOffset = absolute,
                                    region = region.name,
                                    candidatesTried = tried,
                                    milliseconds = System.currentTimeMillis() - startedAt,
                                )
                            }
                        }
                    }
                    i++
                }

                carry = block.copyOfRange(maxOf(0, block.size - (AesCfb.KEY_SIZE - 1)), block.size)
                offset += len
                scanned += len
                onProgress?.invoke(scanned, total)
            }
        }
        return null
    }

    /**
     * 便宜的筛子：32 字节里不同取值的个数。
     *
     * 随机字节的期望是 30 个左右，阈值 24 能滤掉代码、字符串和补零区。
     * 用 256 位计数位图，单次判断只有固定几次位运算。
     */
    private fun looksRandom(candidate: ByteArray): Boolean {
        var printable = 0
        var zeros = 0
        for (b in candidate) {
            val v = b.toInt() and 0xFF
            if (v in 0x20..0x7E) printable++
            if (v == 0) zeros++
        }
        // 二进制密钥不该像字符串，也不该像补零区；这两条能先砍掉 .rodata 里的绝大多数窗口
        if (printable >= 28) return false
        if (zeros >= 8) return false

        var seen0 = 0L
        var seen1 = 0L
        var seen2 = 0L
        var seen3 = 0L
        var distinct = 0
        for (b in candidate) {
            val v = b.toInt() and 0xFF
            val word = v ushr 6
            val bit = 1L shl (v and 63)
            val alreadySet = when (word) {
                0 -> seen0 and bit
                1 -> seen1 and bit
                2 -> seen2 and bit
                else -> seen3 and bit
            }
            if (alreadySet == 0L) {
                when (word) {
                    0 -> seen0 = seen0 or bit
                    1 -> seen1 = seen1 or bit
                    2 -> seen2 = seen2 or bit
                    else -> seen3 = seen3 or bit
                }
                distinct++
            }
        }
        return distinct >= MIN_DISTINCT
    }

    /** 先用首块形状排除绝大多数候选，再做完整 MD5。 */
    private fun verify(key: ByteArray, digest: MessageDigest): Boolean {
        if (directoryCipher.size < AesCfb.BLOCK_SIZE) return false

        val firstBlock = try {
            AesCfb.decryptFirstBlock(key, header.directoryIv, directoryCipher)
        } catch (_: Exception) {
            return false
        }

        val pathLen = (firstBlock[0].toInt() and 0xFF) or
            ((firstBlock[1].toInt() and 0xFF) shl 8) or
            ((firstBlock[2].toInt() and 0xFF) shl 16) or
            ((firstBlock[3].toInt() and 0xFF) shl 24)
        if (pathLen < 1 || pathLen > MAX_FIRST_PATH) return false
        // 路径后面跟着 NUL 填充（v1.4.6）或空格填充（更早的包），两种都放行；
        // 只拒绝其他控制字符。真正的判定仍然是完整目录的 MD5。
        val probe = minOf(pathLen, AesCfb.BLOCK_SIZE - 4)
        for (i in 4 until 4 + probe) {
            val c = firstBlock[i].toInt() and 0xFF
            if (c == 0 || c == 0x20) continue
            if (c < 0x20 || c > 0x7E) return false
        }

        val plain = try {
            AesCfb.decrypt(
                key,
                header.directoryIv,
                directoryCipher,
                header.directoryLength.toInt(),
            )
        } catch (_: Exception) {
            return false
        }
        val actual = digest.digest(plain)
        return actual.contentEquals(header.directoryMd5)
    }

    companion object {
        private const val CHUNK_SIZE = 1 shl 20
        private const val MIN_DISTINCT = 28
        private const val MAX_FIRST_PATH = 512
    }
}
