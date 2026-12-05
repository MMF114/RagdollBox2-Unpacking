package com.cowcowb.rdb2unpack.script

import java.io.File

/**
 * 把解包产物里所有 `.gdc` 扫一遍，汇总成可查询的符号视图。
 *
 * 目的是回答"这游戏里有哪些名字"：标识符是内存搜索的词库，字符串常量是提示信息与资源路径，
 * 数值常量往往就是机制参数。
 */
object ScriptScanner {

    data class Entry(
        val path: String,
        val script: GdcScript,
    ) {
        val fileName: String get() = path.substringAfterLast('/')
    }

    data class Result(
        val entries: List<Entry>,
        val failures: List<Pair<String, String>>,
        val allIdentifiers: Map<String, Int>,
        val totalConstants: Int,
        val elapsedMs: Long,
    ) {
        val scriptCount: Int get() = entries.size
        val identifierCount: Int get() = allIdentifiers.size

        /** 出现次数最多的符号，通常就是引擎/框架级的核心名字。 */
        fun topIdentifiers(limit: Int = 60): List<Pair<String, Int>> =
            allIdentifiers.entries.sortedByDescending { it.value }.take(limit)
                    .map { it.key to it.value }
    }

    fun scan(root: File): Result {
        val started = System.currentTimeMillis()
        val entries = ArrayList<Entry>()
        val failures = ArrayList<Pair<String, String>>()
        val identifiers = HashMap<String, Int>(1 shl 15)
        var totalConstants = 0

        if (!root.isDirectory) {
            return Result(emptyList(), emptyList(), emptyMap(), 0, 0)
        }

        root.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".gdc") }
            .forEach { file ->
                val relative = file.relativeTo(root).path.replace('\\', '/')
                try {
                    val script = GdcReader.parse(file.readBytes())
                    entries += Entry(relative, script)
                    totalConstants += script.constants.size
                    for (name in script.identifiers) {
                        identifiers[name] = (identifiers[name] ?: 0) + 1
                    }
                } catch (e: Exception) {
                    failures += relative to (e.message ?: e.javaClass.simpleName)
                }
            }

        entries.sortBy { it.path }
        return Result(
            entries = entries,
            failures = failures,
            allIdentifiers = identifiers,
            totalConstants = totalConstants,
            elapsedMs = System.currentTimeMillis() - started,
        )
    }
}
