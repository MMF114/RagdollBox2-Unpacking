package com.cowcowb.rdb2unpack.unpack

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 产物落在应用私有目录（`Android/data/<包名>/files/out/`），Android 11 之后文件管理器进不去，
 * 所以另外给两条出口：打包成 zip 放进 Download，或者直接交给系统去打开。
 */
object ProductExport {

    const val DOWNLOAD_SUBDIR = "RagdollBox2-Unpacking"

    /** 把目录压成一个 zip 写进公共下载目录，返回该文件的 content Uri。 */
    fun exportZip(context: Context, sourceDir: File, zipName: String): Uri? {
        if (!sourceDir.isDirectory) return null
        val fileName = if (zipName.endsWith(".zip")) zipName else "$zipName.zip"

        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$DOWNLOAD_SUBDIR")
            }
        }
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Downloads.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Files.getContentUri("external")
        }

        val uri = resolver.insert(collection, values) ?: return null
        try {
            resolver.openOutputStream(uri)?.use { output ->
                ZipOutputStream(output.buffered()).use { zip ->
                    writeDirectory(zip, sourceDir, "")
                }
            } ?: run {
                resolver.delete(uri, null, null)
                return null
            }
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        return uri
    }

    private fun writeDirectory(zip: ZipOutputStream, dir: File, prefix: String) {
        val children = dir.listFiles() ?: return
        for (child in children) {
            val entryName = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
            if (child.isDirectory) {
                zip.putNextEntry(ZipEntry("$entryName/"))
                zip.closeEntry()
                writeDirectory(zip, child, entryName)
            } else {
                zip.putNextEntry(ZipEntry(entryName))
                child.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /** 在系统文件管理里打开下载目录，让用户看到刚导出的东西。 */
    fun openDownloads(context: Context) {
        val uri = Uri.parse(
            "content://com.android.externalstorage.documents/document/primary%3A" +
                Environment.DIRECTORY_DOWNLOADS + "%2F" + DOWNLOAD_SUBDIR
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "vnd.android.document/directory")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(intent) }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(
                            Uri.parse("content://com.android.externalstorage.documents/root/primary"),
                            "vnd.android.document/root",
                        )
                    }
                )
            }
        }
    }
}
