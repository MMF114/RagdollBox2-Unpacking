package com.cowcowb.rdb2unpack.ui.screen.scripts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cowcowb.rdb2unpack.script.GdcConstant
import com.cowcowb.rdb2unpack.script.ScriptScanner
import com.cowcowb.rdb2unpack.ui.navigation3.LocalNavigator
import com.cowcowb.rdb2unpack.ui.viewmodel.ScriptViewModel

/**
 * 脚本符号浏览。
 *
 * 只做「看」：把每个 `.gdc` 的标识符与常量摊开，配合搜索快速定位名字。
 * 反汇编/反编译是下一步的事，这一页先解决"游戏里有哪些名字"。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScriptScreen() {
    val navigator = LocalNavigator.current
    val viewModel = viewModel<ScriptViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { viewModel.loadIfNeeded() }

    var query by rememberSaveable { mutableStateOf("") }
    var expanded by remember { mutableStateOf<Set<String>>(emptySet()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("脚本符号") },
                navigationIcon = {
                    IconButton(onClick = { navigator.pop() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            val result = state.result
            when {
                state.loading -> CenterHint("正在扫描脚本…")
                state.error != null -> CenterHint(state.error!!)
                result == null -> CenterHint("没有可显示的数据")
                else -> {
                    SummaryHeader(result, state.rootName)
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        singleLine = true,
                        label = { Text("搜索脚本名或符号") },
                    )
                    val filtered = remember(query, result) {
                        if (query.isBlank()) {
                            result.entries
                        } else {
                            result.entries.filter { entry ->
                                entry.path.contains(query, ignoreCase = true) ||
                                    entry.script.identifiers.any { it.contains(query, ignoreCase = true) }
                            }
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(filtered, key = { it.path }) { entry ->
                            ScriptCard(
                                entry = entry,
                                expanded = expanded.contains(entry.path),
                                onToggle = {
                                    expanded = if (expanded.contains(entry.path)) {
                                        expanded - entry.path
                                    } else {
                                        expanded + entry.path
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryHeader(result: ScriptScanner.Result, rootName: String?) {
    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text(
            text = rootName ?: "",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "${result.scriptCount} 个脚本 · ${result.identifierCount} 个符号 · " +
                "${result.totalConstants} 个常量 · ${result.elapsedMs} ms",
            style = MaterialTheme.typography.bodyMedium,
        )
        val top = result.topIdentifiers(12)
        if (top.isNotEmpty()) {
            Text(
                text = "高频符号：" + top.joinToString("  ") { "${it.first}(${it.second})" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (result.failures.isNotEmpty()) {
            Text(
                text = "${result.failures.size} 个脚本解析失败",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun ScriptCard(
    entry: ScriptScanner.Entry,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = entry.fileName, fontWeight = FontWeight.Medium)
                    Text(
                        text = entry.path,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "${entry.script.identifiers.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                )
            }
            if (expanded) {
                Column(modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                    Text("标识符", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = entry.script.identifiers.joinToString(", "),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                    )
                    if (entry.script.constants.isNotEmpty()) {
                        Text(
                            "常量",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        Text(
                            text = entry.script.constants.joinToString("\n") { describe(it) },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
}

private fun describe(constant: GdcConstant): String = when (constant) {
    is GdcConstant.Text -> "\"${constant.value.replace("\n", "\\n")}\""
    is GdcConstant.IntVal -> constant.value.toString()
    is GdcConstant.FloatVal -> constant.value.toString()
    is GdcConstant.Bool -> constant.value.toString()
    GdcConstant.Nil -> "null"
    is GdcConstant.Unsupported -> "<type ${constant.typeCode}>"
}

@Composable
private fun CenterHint(text: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
