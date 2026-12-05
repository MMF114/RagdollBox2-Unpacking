package com.cowcowb.rdb2unpack.script

/**
 * zstd 解压的唯一入口。
 *
 * 为什么不用纯 Java 实现：aircompressor 依赖 `sun.misc.Unsafe.ARRAY_BYTE_BASE_OFFSET`，
 * Android 的 Unsafe 没有这个字段，真机一用就 `NoSuchFieldError`。
 * 自己实现 Huffman + FSE 位流要上千行且极易出错，所以直接链官方 zstd。
 *
 * 这是通用压缩库，不含任何业务逻辑——解包与解析全在 Kotlin 侧。
 */
object ZstdNative {

    @Volatile
    private var loaded = false

    @Volatile
    private var loadError: String? = null

    fun ensureLoaded(): Boolean {
        if (loaded) return true
        if (loadError != null) return false
        synchronized(this) {
            if (loaded) return true
            if (loadError != null) return false
            return try {
                System.loadLibrary("rdb2zstd")
                loaded = true
                true
            } catch (t: Throwable) {
                loadError = t.message ?: t.javaClass.simpleName
                false
            }
        }
    }

    val unavailableReason: String? get() = loadError

    /** 解压；[capacity] 传 0 时向帧头询问长度。失败返回 null。 */
    fun decompress(src: ByteArray, capacity: Int): ByteArray? {
        if (!ensureLoaded()) return null
        return nativeDecompress(src, capacity)
    }

    fun isFrame(src: ByteArray): Boolean {
        if (!ensureLoaded()) return false
        return nativeIsFrame(src)
    }

    @JvmStatic
    private external fun nativeDecompress(src: ByteArray, capacity: Int): ByteArray?

    @JvmStatic
    private external fun nativeIsFrame(src: ByteArray): Boolean
}
