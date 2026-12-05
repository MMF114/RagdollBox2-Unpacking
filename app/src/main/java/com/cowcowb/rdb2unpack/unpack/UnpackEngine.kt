package com.cowcowb.rdb2unpack.unpack

import com.cowcowb.rdb2unpack.unpack.crypto.AesCfb
import com.cowcowb.rdb2unpack.unpack.io.ByteSource
import com.cowcowb.rdb2unpack.unpack.io.FileByteSource
import com.cowcowb.rdb2unpack.unpack.io.copyRange
import com.cowcowb.rdb2unpack.unpack.io.ZipReader
import com.cowcowb.rdb2unpack.unpack.pck.KeyHunter
import com.cowcowb.rdb2unpack.unpack.pck.KeyResolver
import com.cowcowb.rdb2unpack.unpack.pck.PackDirectoryParser
import com.cowcowb.rdb2unpack.unpack.pck.PackEntry
import com.cowcowb.rdb2unpack.unpack.pck.PckHeader
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * 解包主线：探测 PCK → 定密钥 → 解目录 → 逐块解密落盘。
 *
 * 引擎只依赖 [ByteSource]，不碰 Android API，方便在 JVM 单测里跑合成样本。
 */
class UnpackEngine(
    private val apk: ByteSource,
    private val outputDir: File,
    private val options: UnpackOptions,
    private val listener: UnpackListener = UnpackListener.None,
) {

    @Volatile
    private var cancelled = false

    fun cancel() {
        cancelled = true
    }

    @Throws(IOException::class)
    fun run(): UnpackResult {
        val startedAt = System.currentTimeMillis()
        val warnings = Collections.synchronizedList(mutableListOf<String>())

        listener.onProgress(UnpackProgress.Probing("读取 APK 目录"))
        val zip = ZipReader(apk)

        val pckEntry = findPckEntry(zip)
            ?: return fail("这个 APK 里没有资源包（既没有 assets/assets.sparsepck，也没有其他 .pck）", startedAt, warnings)

        listener.onProgress(UnpackProgress.Probing("解析 ${pckEntry.name}"))
        val headerBytes = readPrefix(zip, pckEntry, PckHeader.HEADER_SIZE.toLong())
        val header = try {
            PckHeader.parse(headerBytes)
        } catch (e: Exception) {
            return fail("资源包头解析失败：${e.message}", startedAt, warnings)
        }

        listener.onProgress(UnpackProgress.Probing("读取加密目录"))
        val directoryCipher = try {
            readDirectoryCipher(zip, pckEntry, header)
        } catch (e: Exception) {
            return fail("读取目录失败：${e.message}", startedAt, warnings)
        }

        val keyFound = resolveKey(zip, header, directoryCipher, warnings)
            ?: return fail("找不到密钥，目录解不开", startedAt, warnings, header)

        listener.onProgress(UnpackProgress.Probing("解析资源目录"))
        val directoryPlain = try {
            if (header.isDirectoryEncrypted) {
                AesCfb.decrypt(
                    keyFound.key,
                    header.directoryIv,
                    directoryCipher,
                    header.directoryLength.toInt(),
                )
            } else {
                directoryCipher.copyOf(header.directoryLength.toInt())
            }
        } catch (e: Exception) {
            return fail("目录解密失败：${e.message}", startedAt, warnings, header)
        }

        val entries = try {
            PackDirectoryParser.parse(directoryPlain, header.fileCount)
        } catch (e: Exception) {
            return fail("目录结构解析失败：${e.message}", startedAt, warnings, header)
        }
        if (entries.size != header.fileCount) {
            warnings += "目录条目 ${entries.size} 条，与头部声明的 ${header.fileCount} 条不一致"
        }

        val blocks = collectBlocks(zip)
        if (blocks.isEmpty()) {
            return fail("找不到文件块（assets/ 下没有 64 位十六进制命名的条目）", startedAt, warnings, header)
        }
        if (blocks.size != entries.size) {
            warnings += "数据块 ${blocks.size} 个，目录条目 ${entries.size} 条"
        }

        writeAll(zip, header, keyFound.key, entries, blocks, warnings)

        val elapsed = System.currentTimeMillis() - startedAt
        val failed = counters.failedBlocks.get()
        val missing = missingFiles.toList()
        return UnpackResult(
            header = header,
            success = failed == 0 && missing.isEmpty() && !cancelled,
            keySource = keyFound.source,
            keyHex = keyFound.key.toHex(),
            entryCount = entries.size,
            filesWritten = counters.filesWritten.get(),
            bytesWritten = counters.bytesWritten.get(),
            skippedBlocks = counters.skippedBlocks.get(),
            failedBlocks = failed,
            warnings = warnings.toList() + counters.failureMessages.take(12),
            missingFiles = missing,
            outputDir = outputDir,
            failure = when {
                cancelled -> "已取消"
                failed > 0 -> "$failed 个数据块解密失败"
                missing.isNotEmpty() -> "${missing.size} 个条目没有对应数据块"
                else -> null
            },
            elapsedMs = elapsed,
        )
    }

    private fun fail(
        message: String,
        startedAt: Long,
        warnings: List<String>,
        header: PckHeader? = null,
    ): UnpackResult = UnpackResult(
        header = header,
        success = false,
        warnings = warnings.toList(),
        failure = message,
        outputDir = outputDir,
        elapsedMs = System.currentTimeMillis() - startedAt,
    )

    // ------------------------------------------------------------ 探测

    private fun findPckEntry(zip: ZipReader): ZipReader.Entry? {
        zip.find("assets/assets.sparsepck")?.let { return it }
        zip.find("assets/data.pck")?.let { return it }
        return zip.allEntries.firstOrNull {
            it.name.startsWith("assets/") && it.name.endsWith(".pck")
        }
    }

    private fun readPrefix(zip: ZipReader, entry: ZipReader.Entry, length: Long): ByteArray {
        if (entry.isStored) {
            if (entry.compressedSize < length) throw IOException("PCK 条目太小，读不到头部")
            return apk.copyRange(entry.dataOffset, length)
        }
        zip.openStream(entry).use { stream ->
            return stream.readExactly(length.toInt())
                ?: throw IOException("PCK 头读不满 $length 字节")
        }
    }

    private fun readDirectoryCipher(zip: ZipReader, entry: ZipReader.Entry, header: PckHeader): ByteArray {
        val length = header.directoryCipherLength
        if (length <= 0) throw IOException("目录长度非法：${header.directoryLength}")
        if (length > MAX_DIRECTORY_BYTES) {
            throw IOException("目录异常大（$length 字节），可能不是这个引擎的包")
        }
        if (entry.isStored) {
            val available = entry.compressedSize - PckHeader.HEADER_SIZE
            if (available < length) throw IOException("PCK 内目录数据不足：需要 $length，实际 $available")
            return apk.copyRange(entry.dataOffset + PckHeader.HEADER_SIZE, length)
        }
        val whole = zip.readEntryBytes(entry, MAX_DIRECTORY_BYTES + PckHeader.HEADER_SIZE)
        if (whole.size < PckHeader.HEADER_SIZE + length) throw IOException("PCK 内目录数据不足")
        return whole.copyOfRange(PckHeader.HEADER_SIZE, PckHeader.HEADER_SIZE + length.toInt())
    }

    private fun resolveKey(
        zip: ZipReader,
        header: PckHeader,
        directoryCipher: ByteArray,
        warnings: MutableList<String>,
    ): KeyResolver.Result.Found? {
        if (!header.isDirectoryEncrypted) {
            return KeyResolver.Result.Found(
                key = ByteArray(AesCfb.KEY_SIZE),
                source = KeyResolver.Source.USER,
                note = "目录未加密",
            )
        }

        KeyResolver.matchBuiltin(header, directoryCipher)?.let { found ->
            listener.onProgress(UnpackProgress.KeyResolved(found.source, found.note))
            return found
        }
        warnings += "内置密钥对不上，开始在引擎库里找"

        val engineEntry = findEngineLibrary(zip)
        if (engineEntry == null) {
            warnings += "APK 里没有 native 引擎库，无法自动定位密钥"
            return null
        }

        val soFile = extractEngineLibrary(zip, engineEntry)
        try {
            val source = FileByteSource.open(soFile)
            try {
                val hunter = KeyHunter(source, header, directoryCipher)
                val hit = hunter.hunt(stride = 1) { scanned, total ->
                    listener.onProgress(UnpackProgress.ResolvingKey(scanned, total))
                } ?: return null
                listener.onProgress(
                    UnpackProgress.KeyResolved(
                        KeyResolver.Source.HUNTED,
                        "${hit.region} @ 0x${hit.fileOffset.toString(16)}",
                    )
                )
                return KeyResolver.Result.Found(
                    key = hit.key,
                    source = KeyResolver.Source.HUNTED,
                    note = "${hit.region} @ 0x${hit.fileOffset.toString(16)}",
                    fileOffset = hit.fileOffset,
                    milliseconds = hit.milliseconds,
                )
            } finally {
                source.close()
            }
        } finally {
            soFile.delete()
        }
    }

    private fun findEngineLibrary(zip: ZipReader): ZipReader.Entry? {
        listOf(
            "lib/arm64-v8a/libgodot_android.so",
            "lib/armeabi-v7a/libgodot_android.so",
            "lib/x86_64/libgodot_android.so",
        ).forEach { name -> zip.find(name)?.let { return it } }
        return zip.allEntries.firstOrNull { it.name.startsWith("lib/") && it.name.endsWith(".so") }
    }

    private fun extractEngineLibrary(zip: ZipReader, entry: ZipReader.Entry): File {
        val dir = File(options.workDir, "engine")
        dir.mkdirs()
        val target = File(dir, "engine.so")
        if (target.exists()) target.delete()
        zip.openStream(entry).use { input ->
            target.outputStream().use { output ->
                input.copyTo(output, 1 shl 16)
            }
        }
        return target
    }

    // ------------------------------------------------------------ 解包

    private fun collectBlocks(zip: ZipReader): List<ZipReader.Entry> =
        zip.allEntries.filter { entry ->
            entry.name.length == BLOCK_ENTRY_NAME_LENGTH &&
                entry.name.startsWith(BLOCK_PREFIX) &&
                isHex64(entry.name, BLOCK_PREFIX.length)
        }

    private fun isHex64(s: String, from: Int): Boolean {
        if (s.length - from != 64) return false
        for (i in from until s.length) {
            val c = s[i]
            val ok = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'
            if (!ok) return false
        }
        return true
    }

    private val counters = Counters()
    private val missingFiles = Collections.synchronizedList(mutableListOf<String>())

    private fun writeAll(
        zip: ZipReader,
        header: PckHeader,
        key: ByteArray,
        entries: List<PackEntry>,
        blocks: List<ZipReader.Entry>,
        warnings: MutableList<String>,
    ) {
        outputDir.mkdirs()
        if (!outputDir.isDirectory) throw IOException("无法创建输出目录：$outputDir")

        val byMd5 = HashMap<String, MutableList<PackEntry>>(entries.size * 2)
        for (entry in entries) {
            byMd5.getOrPut(entry.md5.toHex()) { mutableListOf() } += entry
        }
        val totalBytes = entries.sumOf { it.size }
        val writtenPaths = ConcurrentHashMap.newKeySet<String>()

        listener.onProgress(UnpackProgress.Unpacking(0, blocks.size, 0, totalBytes, ""))

        val threads = options.threads.coerceIn(1, 8)
        val pool = Executors.newFixedThreadPool(threads)
        try {
            for (block in blocks) {
                if (cancelled) break
                pool.execute {
                    processBlock(zip, block, key, byMd5, writtenPaths, blocks.size, totalBytes)
                }
            }
        } finally {
            pool.shutdown()
            pool.awaitTermination(12, TimeUnit.HOURS)
        }

        for (entry in entries) {
            if (!writtenPaths.contains(entry.path)) missingFiles += entry.path
        }
        if (missingFiles.isNotEmpty()) {
            warnings += "${missingFiles.size} 个目录条目没有对应数据块"
        }
    }

    private fun processBlock(
        zip: ZipReader,
        block: ZipReader.Entry,
        key: ByteArray,
        byMd5: Map<String, MutableList<PackEntry>>,
        writtenPaths: MutableSet<String>,
        totalBlocks: Int,
        totalBytes: Long,
    ) {
        if (cancelled) return
        try {
            zip.openStream(block).use { stream ->
                val head = stream.readExactly(BLOCK_HEADER_SIZE)
                if (head == null) {
                    counters.failedBlocks.incrementAndGet()
                    counters.record("${block.name}: 块头不足 $BLOCK_HEADER_SIZE 字节")
                    return
                }
                val md5Hex = head.copyOfRange(0, 16).toHex()
                val plainLength = readLe64(head, 16)
                val iv = head.copyOfRange(24, 40)

                val targets = byMd5[md5Hex]
                if (targets.isNullOrEmpty()) {
                    counters.skippedBlocks.incrementAndGet()
                    return
                }
                if (plainLength < 0 || plainLength > MAX_BLOCK_BYTES) {
                    counters.failedBlocks.incrementAndGet()
                    counters.record("${block.name}: 长度异常 $plainLength")
                    return
                }

                if (targets.all { writtenPaths.contains(it.path) }) {
                    counters.skippedBlocks.incrementAndGet()
                    return
                }

                val encrypted = targets.any { it.isEncrypted }
                // 加密块按 16 字节对齐存放；未加密的块就是裸数据，长度完全等于明文长度
                val bodyLength = if (encrypted) {
                    ((plainLength + 15) / 16 * 16).toInt()
                } else {
                    plainLength.toInt()
                }
                val cipher = stream.readExactly(bodyLength)
                if (cipher == null) {
                    counters.failedBlocks.incrementAndGet()
                    counters.record("${block.name}: 数据不足 $bodyLength 字节")
                    return
                }
                val plain = if (encrypted) {
                    AesCfb.decrypt(key, iv, cipher, plainLength.toInt())
                } else {
                    cipher.copyOf(plainLength.toInt())
                }

                val actualMd5 = MessageDigest.getInstance("MD5").digest(plain)
                if (!actualMd5.contentEquals(hexToBytes(md5Hex))) {
                    counters.failedBlocks.incrementAndGet()
                    counters.record("${block.name}: 解密后 MD5 不符")
                    return
                }

                for (target in targets) {
                    if (target.size != plainLength) {
                        counters.record("${target.path}: 目录记录 ${target.size} 字节，实际 $plainLength")
                    }
                    // 内容相同的文件会共用同一个 md5，也就会有多个数据块指向同一批路径。
                    // 只有第一次写入才算数：文件数和字节数都按真实落盘算，不按写次数算。
                    if (!writtenPaths.add(target.path)) continue
                    val file = resolveOutputFile(target.path)
                    if (file == null) {
                        counters.record("${target.path}: 路径不安全，已跳过")
                        continue
                    }
                    file.parentFile?.mkdirs()
                    file.writeBytes(plain)
                    counters.filesWritten.incrementAndGet()
                    counters.bytesWritten.addAndGet(plain.size.toLong())
                }

                val done = counters.doneBlocks.incrementAndGet()
                val doneBytes = counters.doneBytes.addAndGet(plainLength)
                listener.onProgress(
                    UnpackProgress.Unpacking(
                        doneBlocks = done,
                        totalBlocks = totalBlocks,
                        doneBytes = doneBytes,
                        totalBytes = totalBytes,
                        currentFile = targets.first().path,
                    )
                )
            }
        } catch (e: Exception) {
            counters.failedBlocks.incrementAndGet()
            counters.record("${block.name}: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** 路径来自包内索引，一律按不可信处理。 */
    private fun resolveOutputFile(path: String): File? {
        val normalized = path.replace('\\', '/').trimStart('/')
        if (normalized.isEmpty()) return null
        if (normalized.contains("..")) return null
        if (normalized.contains('\u0000')) return null
        return File(outputDir, normalized)
    }

    private class Counters {
        val filesWritten = AtomicInteger(0)
        val bytesWritten = AtomicLong(0)
        val skippedBlocks = AtomicInteger(0)
        val failedBlocks = AtomicInteger(0)
        val doneBlocks = AtomicInteger(0)
        val doneBytes = AtomicLong(0)
        val failureMessages = Collections.synchronizedList(mutableListOf<String>())

        fun record(message: String) {
            if (failureMessages.size < 40) failureMessages += message
        }
    }

    companion object {
        const val BLOCK_HEADER_SIZE = 40
        private const val BLOCK_PREFIX = "assets/"
        private const val BLOCK_ENTRY_NAME_LENGTH = BLOCK_PREFIX.length + 64
        private const val MAX_DIRECTORY_BYTES = 64L * 1024 * 1024
        private const val MAX_BLOCK_BYTES = 256L * 1024 * 1024

        private fun readLe64(b: ByteArray, o: Int): Long {
            var v = 0L
            for (i in 7 downTo 0) v = (v shl 8) or (b[o + i].toLong() and 0xFF)
            return v
        }

        internal fun ByteArray.toHex(): String {
            val sb = StringBuilder(size * 2)
            for (b in this) sb.append(HEX[(b.toInt() shr 4) and 0xF]).append(HEX[b.toInt() and 0xF])
            return sb.toString()
        }

        internal fun hexToBytes(hex: String): ByteArray =
            ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

        private const val HEX = "0123456789abcdef"
    }
}

private fun InputStream.readExactly(length: Int): ByteArray? {
    if (length <= 0) return ByteArray(0)
    val out = ByteArray(length)
    var read = 0
    while (read < length) {
        val n = read(out, read, length - read)
        if (n <= 0) return null
        read += n
    }
    return out
}
