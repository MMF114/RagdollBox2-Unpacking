package com.cowcowb.rdb2unpack.unpack

import com.cowcowb.rdb2unpack.unpack.crypto.AesCfb
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 构造与实测格式一致的小样本，供单测使用。
 *
 * 真机 APK 有 460 MB，不适合进仓库；这里用同一套加密和布局现造一个两三个文件的包，
 * 覆盖"STORED PCK + 加密目录 + deflate 块"这条真实路径。
 */
object SyntheticPack {

    const val KEY_HEX = "1d79522ca1484681c5a9b93360f6c4073458fcc54771bc7b108ded7838befef2"

    val KEY: ByteArray = KEY_HEX.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    data class Spec(
        val files: List<Pair<String, ByteArray>>,
        val compressBlocks: Boolean = true,
        val encryptDirectory: Boolean = true,
        val encryptFiles: Boolean = true,
        val pckEntryName: String = "assets/assets.sparsepck",
    )

    /** 生成一个可以直接喂给 [UnpackEngine] 的 APK 字节流。 */
    fun build(spec: Spec, key: ByteArray = KEY): ByteArray {
        val blocks = ArrayList<ByteArray>()

        for ((_, content) in spec.files) {
            val md5 = md5(content)
            val iv = ByteArray(16) { (0x40 + it).toByte() }
            val cipher = if (spec.encryptFiles) AesCfb.encrypt(key, iv, content) else content
            val padded = if (spec.encryptFiles) padTo16(cipher) else cipher
            blocks += blockHeader(md5, content.size.toLong(), iv) + padded
        }

        val directoryPlain = directoryFor(spec.files, spec.encryptFiles)
        val directoryIv = ByteArray(16) { (0x10 + it).toByte() }
        val directoryCipher = if (spec.encryptDirectory) {
            padTo16(AesCfb.encrypt(key, directoryIv, directoryPlain))
        } else {
            // 未加密的目录同样按 16 字节对齐，与 Godot 写包的方式一致
            padTo16(directoryPlain)
        }

        val pck = ByteArrayOutputStream()
        val header = ByteArray(0x94)
        "GDPC".toByteArray(Charsets.US_ASCII).copyInto(header, 0)
        le32(4).copyInto(header, 4)                        // pack format
        le32(4).copyInto(header, 8)                        // engine major
        le32(7).copyInto(header, 12)
        le32(2).copyInto(header, 16)
        le32(if (spec.encryptDirectory) 7 else 5).copyInto(header, 0x14)
        le64(0x68).copyInto(header, 0x20)
        le32(spec.files.size).copyInto(header, 0x68)
        md5(directoryPlain).copyInto(header, 0x6C)
        le64(directoryPlain.size.toLong()).copyInto(header, 0x7C)
        directoryIv.copyInto(header, 0x84)

        pck.write(header)
        pck.write(directoryCipher)

        val apk = ByteArrayOutputStream()
        ZipOutputStream(apk).use { zip ->
            // PCK 本体按 STORED 存，与真实 APK 一致
            val pckBytes = pck.toByteArray()
            val pckEntry = ZipEntry(spec.pckEntryName).apply {
                method = ZipEntry.STORED
                size = pckBytes.size.toLong()
                compressedSize = pckBytes.size.toLong()
                crc = crc32(pckBytes)
            }
            zip.putNextEntry(pckEntry)
            zip.write(pckBytes)
            zip.closeEntry()

            for ((index, block) in blocks.withIndex()) {
                val name = "assets/" + blockName(index)
                val entry = ZipEntry(name).apply {
                    if (!spec.compressBlocks) {
                        method = ZipEntry.STORED
                        size = block.size.toLong()
                        compressedSize = block.size.toLong()
                        crc = crc32(block)
                    }
                }
                zip.putNextEntry(entry)
                zip.write(block)
                zip.closeEntry()
            }

            // 一个不像块的普通条目，验证过滤器不会误伤
            val noise = "not-a-block".toByteArray()
            zip.putNextEntry(ZipEntry("assets/_cl_").apply {
                method = ZipEntry.STORED
                size = noise.size.toLong()
                compressedSize = noise.size.toLong()
                crc = crc32(noise)
            })
            zip.write(noise)
            zip.closeEntry()
        }
        return apk.toByteArray()
    }

    /** 目录明文，测试里也单独用来构造最小 PCK。 */
    fun directoryFor(files: List<Pair<String, ByteArray>>, encryptFiles: Boolean = true): ByteArray {
        val directory = ByteArrayOutputStream()
        for ((path, content) in files) {
            val pathBytes = path.toByteArray(Charsets.UTF_8)
            // 真实包会把路径长度补齐到 4 字节，v1.4.6 用 \0 填
            val padded = ((pathBytes.size + 3) / 4) * 4
            directory.write(le32(padded))
            directory.write(pathBytes)
            repeat(padded - pathBytes.size) { directory.write(0) }
            directory.write(le64(0))                       // offset：sparse bundle 下恒 0
            directory.write(le64(content.size.toLong()))
            directory.write(md5(content))
            directory.write(le32(if (encryptFiles) 1 else 0))
        }
        return directory.toByteArray()
    }

    fun padTo16Public(data: ByteArray): ByteArray = padTo16(data)

    /** 乱序但可复现的块名，与真实包里"名字和内容无关"的特征一致。 */
    private fun blockName(index: Int): String {
        val base = MessageDigest.getInstance("SHA-256").digest("block-$index".toByteArray())
        return base.joinToString("") { "%02x".format(it) }
    }

    private fun blockHeader(md5: ByteArray, plainLength: Long, iv: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(md5)
        out.write(le64(plainLength))
        out.write(iv)
        return out.toByteArray()
    }

    private fun padTo16(data: ByteArray): ByteArray {
        val pad = (16 - data.size % 16) % 16
        return if (pad == 0) data else data + ByteArray(pad)
    }

    fun md5(data: ByteArray): ByteArray = MessageDigest.getInstance("MD5").digest(data)

    fun le32(v: Int): ByteArray = byteArrayOf(
        (v and 0xFF).toByte(),
        ((v shr 8) and 0xFF).toByte(),
        ((v shr 16) and 0xFF).toByte(),
        ((v shr 24) and 0xFF).toByte(),
    )

    fun le64(v: Long): ByteArray = ByteArray(8) { i -> ((v shr (8 * i)) and 0xFF).toByte() }

    private fun crc32(data: ByteArray): Long {
        val crc = java.util.zip.CRC32()
        crc.update(data)
        return crc.value
    }
}
