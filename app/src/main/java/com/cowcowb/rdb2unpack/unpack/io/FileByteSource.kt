package com.cowcowb.rdb2unpack.unpack.io

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * 本地文件的随机访问源。
 *
 * 用定位读（positional read），不移动通道指针，因此可以被多个解包线程同时使用。
 */
class FileByteSource private constructor(
    private val channel: FileChannel,
    private val closeable: AutoCloseable?,
) : ByteSource {

    override val size: Long = channel.size()

    override fun read(offset: Long, dest: ByteArray, destOffset: Int, length: Int): Int {
        if (length == 0) return 0
        val buffer = ByteBuffer.wrap(dest, destOffset, length)
        var total = 0
        while (buffer.hasRemaining()) {
            val n = channel.read(buffer, offset + total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    override fun close() {
        try {
            channel.close()
        } finally {
            closeable?.close()
        }
    }

    companion object {
        @Throws(IOException::class)
        fun open(file: File): FileByteSource {
            val raf = RandomAccessFile(file, "r")
            return FileByteSource(raf.channel, raf)
        }

        /** 供文件描述符（SAF 的 ParcelFileDescriptor）复用；调用方负责关闭 fd 的所有权。 */
        @Throws(IOException::class)
        fun open(channel: FileChannel, owner: AutoCloseable?): FileByteSource =
            FileByteSource(channel, owner)
    }
}

/** 测试与小型 fixture 用。 */
class MemoryByteSource(private val data: ByteArray) : ByteSource {
    override val size: Long get() = data.size.toLong()

    override fun read(offset: Long, dest: ByteArray, destOffset: Int, length: Int): Int {
        if (offset >= data.size) return 0
        val n = minOf(length.toLong(), data.size - offset).toInt()
        System.arraycopy(data, offset.toInt(), dest, destOffset, n)
        return n
    }

    override fun close() = Unit
}

/**
 * 把 [ByteSource] 的一段区间表现为 [InputStream]。
 *
 * APK 里被 deflate 的条目需要边解压边读，不能整段读进内存。
 */
class SourceInputStream(
    private val source: ByteSource,
    private var position: Long,
    private val end: Long,
) : InputStream() {

    private val single = ByteArray(1)

    override fun read(): Int {
        val n = read(single, 0, 1)
        return if (n <= 0) -1 else single[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (position >= end) return -1
        val want = minOf(len.toLong(), end - position).toInt()
        val n = source.read(position, b, off, want)
        if (n <= 0) return -1
        position += n
        return n
    }

    override fun available(): Int = (end - position).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()

    override fun skip(n: Long): Long {
        val step = minOf(n, end - position).coerceAtLeast(0)
        position += step
        return step
    }

    override fun close() = Unit
}
