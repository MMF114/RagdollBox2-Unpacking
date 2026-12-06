package com.cowcowb.rdb2unpack.ui.screen.scripts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 脚本符号浏览。
 *
 * 可以切换查看任意一个已解包的版本：out/ 下每个目录都是一个候选。
 * 选择会记在 SharedPreferences 里，下次进来沿用。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScriptScreen() {
    val navigator = LocalNavigator.current
    val viewModel = viewModel<ScriptViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { viewModel.loadIfNeeded() }

    var pickerOpen by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("脚本符号") },
                navigationIcon = {
                    IconButton(onClick = { navigator.pop() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.reload() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "重新扫描")
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            SourceSelector(
                selected = state.selected,
                count = state.roots.size,
                onClick = { pickerOpen = true },
            )

            Box(modifier = Modifier.fillMaxSize()) {
                val result = state.result
                val error = state.error
                when {
                    state.loading -> CenterHint("正在扫描脚本…")
                    error != null -> CenterHint(error)
                    result == null -> CenterHint("没有可显示的数据")
                    else -> ScriptContent(result, state.selected?.name)
                }
            }
        }
    }

    if (pickerOpen) {
        RootPickerDialog(
            roots = state.roots,
            selectedName = state.selected?.name,
            onDismiss = { pickerOpen = false },
            onPick = { root ->
                pickerOpen = false
                viewModel.selectRoot(root)
            },
        )
    }
}

@Composable
private fun SourceSelector(
    selected: ScriptViewModel.RootInfo?,
    count: Int,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clickable(enabled = count > 0, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "查看资源",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = selected?.name ?: "没有可选的版本",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
            }
            Text(
                text = if (count > 0) "$count 个版本" else "",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Icon(Icons.Default.ExpandMore, contentDescription = null)
        }
    }
}

@Composable
private fun RootPickerDialog(
    roots: List<ScriptViewModel.RootInfo>,
    selectedName: String?,
    onDismiss: () -> Unit,
    onPick: (ScriptViewModel.RootInfo) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择已解包版本") },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                items(roots, key = { it.name }) { root ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(root) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = root.name == selectedName,
                            onClick = { onPick(root) },
                        )
                        Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                            Text(root.name, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "${root.scriptCount} 个脚本 · ${formatTime(root.modified)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

private fun formatTime(millis: Long): String =
    if (millis <= 0) "" else SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(millis))

@Composable
private fun ScriptContent(result: ScriptScanner.Result, rootName: String?) {
    var query by rememberSaveable { mutableStateOf("") }
    var expanded by remember { mutableStateOf<Set<String>>(emptySet()) }

    Column(modifier = Modifier.fillMaxSize()) {
        SummaryHeader(result, rootName)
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
            contentPadding = PaddingValues(12.dp),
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

@Composable
private fun SummaryHeader(result: ScriptScanner.Result, rootName: String?) {
    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        if (!rootName.isNullOrBlank()) {
            Text(
                text = rootName,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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
