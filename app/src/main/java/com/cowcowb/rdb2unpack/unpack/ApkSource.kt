package com.cowcowb.rdb2unpack.unpack

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.cowcowb.rdb2unpack.unpack.io.ByteSource
import com.cowcowb.rdb2unpack.unpack.io.FileByteSource
import java.io.File
import java.io.FileInputStream
import java.io.IOException

/** APK 的两种来源：用户用 SAF 选的文件，或者设备上已安装的游戏。 */
sealed interface ApkSource {

    val displayName: String
    val sizeBytes: Long

    data class Document(
        val uri: Uri,
        override val displayName: String,
        override val sizeBytes: Long,
    ) : ApkSource

    data class Installed(
        val packageName: String,
        val versionName: String,
        val versionCode: Long,
        val apkFile: File,
        override val displayName: String,
        override val sizeBytes: Long,
    ) : ApkSource

    /** 输出目录名，跟着来源走，方便用户区分不同版本。 */
    val outputFolderName: String
        get() = when (this) {
            is Document -> displayName.substringBeforeLast('.').sanitizeForPath()
            is Installed -> "$versionName-${versionCode}".sanitizeForPath()
        }
}

private fun String.sanitizeForPath(): String {
    val cleaned = filter { it.isLetterOrDigit() || it in "-_." }.trim('.', ' ')
    return if (cleaned.isEmpty()) "apk" else cleaned.take(64)
}

/** 把 [ApkSource] 变成随机访问源。调用方负责关闭。 */
object ApkAccess {

    @Throws(IOException::class)
    fun open(context: Context, source: ApkSource): ByteSource = when (source) {
        is ApkSource.Installed -> FileByteSource.open(source.apkFile)
        is ApkSource.Document -> {
            val pfd = context.contentResolver.openFileDescriptor(source.uri, "r")
                ?: throw IOException("打不开这个文件，可能已被移动或没有读取权限")
            try {
                val stream = FileInputStream(pfd.fileDescriptor)
                FileByteSource.open(
                    channel = stream.channel,
                    owner = AutoCloseable {
                        runCatching { stream.close() }
                        runCatching { pfd.close() }
                    },
                )
            } catch (e: Exception) {
                runCatching { pfd.close() }
                throw e
            }
        }
    }

    /** 从 SAF 的 Uri 里取文件名与大小。取不到时给个兜底名。 */
    fun describe(context: Context, uri: Uri): ApkSource.Document {
        var name: String? = null
        var size = -1L
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0) name = cursor.getString(nameIndex)
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
                }
            }
        }
        return ApkSource.Document(
            uri = uri,
            displayName = name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "selected.apk",
            sizeBytes = size,
        )
    }

    /** 找出设备上装了哪个 RagdollBox 2。 */
    fun findInstalled(context: Context): ApkSource.Installed? {
        val pm = context.packageManager

        val direct = KNOWN_PACKAGES.firstNotNullOfOrNull { packageName ->
            runCatching { pm.getPackageInfo(packageName, 0) }.getOrNull()?.let { packageName to it }
        }
        if (direct != null) {
            return toInstalled(context, direct.first, direct.second)
        }

        // 渠道包可能换了包名，退一步按应用名模糊找
        val candidates = runCatching {
            pm.getInstalledApplications(0).filter { app ->
                val label = runCatching { pm.getApplicationLabel(app).toString() }.getOrDefault("")
                label.contains("RagdollBox", ignoreCase = true) ||
                    app.packageName.contains("ragdoll", ignoreCase = true)
            }
        }.getOrDefault(emptyList())

        for (app in candidates) {
            val info = runCatching { pm.getPackageInfo(app.packageName, 0) }.getOrNull() ?: continue
            return toInstalled(context, app.packageName, info)
        }
        return null
    }

    private fun toInstalled(
        context: Context,
        packageName: String,
        info: android.content.pm.PackageInfo,
    ): ApkSource.Installed? {
        val apkPath = info.applicationInfo?.sourceDir ?: return null
        val file = File(apkPath)
        if (!file.isFile) return null
        val label = runCatching {
            context.packageManager.getApplicationLabel(info.applicationInfo!!).toString()
        }.getOrDefault(packageName)
        val versionCode = if (android.os.Build.VERSION.SDK_INT >= 28) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        return ApkSource.Installed(
            packageName = packageName,
            versionName = info.versionName ?: "unknown",
            versionCode = versionCode,
            apkFile = file,
            displayName = label,
            sizeBytes = file.length(),
        )
    }

    /** 已知包名。新渠道出现了就加在这里。 */
    val KNOWN_PACKAGES = listOf(
        "com.ragdollbox.rdb2",
        "com.ragdollbox.ragdollbox2",
        "com.godot.ragdollbox2",
    )
}
