package com.cowcowb.rdb2unpack.unpack.io

import java.io.Closeable
import java.io.IOException

/**
 * 随机访问只读字节源。
 *
 * APK 有几百 MB，一律不允许整体读入内存；上层只按偏移取区间。
 */
interface ByteSource : Closeable {
    /** 总字节数。 */
    val size: Long

    /**
     * 从 [offset] 读至多 [length] 字节到 [dest]。
     *
     * 返回实际读到的字节数；正常情况一定等于 [length]，读到文件末尾时可小于。
     */
    @Throws(IOException::class)
    fun read(offset: Long, dest: ByteArray, destOffset: Int, length: Int): Int

    override fun close()
}

/** 读满 [length] 字节，读不满就抛异常——解析头部时不允许半截数据被当成有效值。 */
@Throws(IOException::class)
fun ByteSource.readFully(offset: Long, length: Int): ByteArray {
    require(length >= 0) { "length < 0" }
    val out = ByteArray(length)
    var got = 0
    while (got < length) {
        val n = read(offset + got, out, got, length - got)
        if (n <= 0) throw IOException("意外的文件结尾：偏移 ${offset + got}，已读 $got/$length")
        got += n
    }
    return out
}

/** 只读区间，越界立即失败，避免把相邻条目的字节当成自己的。 */
@Throws(IOException::class)
fun ByteSource.copyRange(offset: Long, length: Long): ByteArray {
    require(offset >= 0 && length >= 0) { "非法区间：offset=$offset length=$length" }
    require(offset + length <= size) { "区间越界：offset=$offset length=$length size=$size" }
    return readFully(offset, length.toInt())
}
