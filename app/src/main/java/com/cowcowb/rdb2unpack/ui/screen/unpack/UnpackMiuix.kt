package com.cowcowb.rdb2unpack.ui.screen.unpack

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cowcowb.rdb2unpack.R
import com.cowcowb.rdb2unpack.ui.theme.LocalEnableBlur
import com.cowcowb.rdb2unpack.ui.util.BlurredBar
import com.cowcowb.rdb2unpack.ui.util.rememberBlurBackdrop
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun UnpackPagerMiuix(
    state: UnpackUiState,
    actions: UnpackActions,
    bottomInnerPadding: Dp,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val enableBlur = LocalEnableBlur.current
    val backdrop = rememberBlurBackdrop(enableBlur)
    val blurActive = backdrop != null
    val barColor = if (blurActive) Color.Transparent else colorScheme.surface

    Scaffold(
        topBar = { MiuixTopBar(scrollBehavior, backdrop, barColor) },
        popupHost = { },
        contentWindowInsets = WindowInsets.systemBars
            .add(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Horizontal),
    ) { innerPadding ->
        Box(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxHeight()
                    .scrollEndHaptic()
                    .overScrollVertical()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .padding(horizontal = 12.dp),
                contentPadding = innerPadding,
                overscrollEffect = null,
            ) {
                item {
                    Column(
                        modifier = Modifier.padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SourceCardMiuix(state, actions)
                        ScriptEntryCardMiuix(actions)
                        state.probe?.let { ProbeCardMiuix(it) }
                        state.message?.let { MessageCardMiuix(it) }
                        StartCardMiuix(state, actions)
                        state.progress?.let { ProgressCardMiuix(it) }
                        state.result?.let { ResultCardMiuix(it, actions) }
                        Spacer(Modifier.height(bottomInnerPadding))
                    }
                }
            }
        }
    }
}

@Composable
private fun MiuixTopBar(
    scrollBehavior: ScrollBehavior,
    backdrop: LayerBackdrop?,
    barColor: Color,
) {
    BlurredBar(backdrop) {
        TopAppBar(
            color = barColor,
            title = stringResource(R.string.app_name),
            scrollBehavior = scrollBehavior,
        )
    }
}

@Composable
private fun SourceCardMiuix(state: UnpackUiState, actions: UnpackActions) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp)) {
                Text(
                    text = state.source?.displayName ?: stringResource(R.string.unpack_no_source),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    color = colorScheme.onSurface,
                )
                Text(
                    text = state.source?.let { formatBytes(it.sizeBytes) }
                        ?: stringResource(R.string.unpack_pick_apk_summary),
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            ArrowPreference(
                title = stringResource(R.string.unpack_pick_apk),
                summary = stringResource(R.string.unpack_pick_apk_summary),
                startAction = {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        modifier = Modifier.padding(end = 6.dp).size(24.dp),
                        tint = colorScheme.onBackground,
                        contentDescription = null,
                    )
                },
                onClick = actions.onPickApk,
            )
            ArrowPreference(
                title = stringResource(R.string.unpack_use_installed),
                summary = stringResource(R.string.unpack_use_installed_summary),
                startAction = {
                    Icon(
                        imageVector = Icons.Default.InstallMobile,
                        modifier = Modifier.padding(end = 6.dp).size(24.dp),
                        tint = colorScheme.onBackground,
                        contentDescription = null,
                    )
                },
                onClick = actions.onUseInstalled,
            )
        }
    }
}

@Composable
private fun ScriptEntryCardMiuix(actions: UnpackActions) {
    Card(modifier = Modifier.fillMaxWidth()) {
        ArrowPreference(
            title = "脚本符号",
            summary = "浏览已解包资源里的 .gdc 符号与常量",
            startAction = {
                Icon(
                    imageVector = Icons.Default.Code,
                    modifier = Modifier.padding(end = 6.dp).size(24.dp),
                    tint = colorScheme.onBackground,
                    contentDescription = null,
                )
            },
            onClick = actions.onOpenScripts,
        )
    }
}

@Composable
private fun ProbeCardMiuix(probe: ApkProbe) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            probe.engineVersion?.let {
                InfoRowMiuix(stringResource(R.string.unpack_engine), it)
            }
            probe.fileCount?.let {
                InfoRowMiuix(stringResource(R.string.unpack_files), it.toString())
            }
            probe.totalBytes?.let {
                InfoRowMiuix(stringResource(R.string.unpack_size), formatBytes(it))
            }
            InfoRowMiuix(
                stringResource(R.string.unpack_key),
                if (probe.keyKnown) {
                    stringResource(R.string.unpack_key_builtin)
                } else {
                    stringResource(R.string.unpack_key_hunt)
                },
            )
            probe.note?.let {
                Text(
                    text = it,
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun InfoRowMiuix(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = MiuixTheme.textStyles.body2.fontSize,
            color = colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            fontSize = MiuixTheme.textStyles.body2.fontSize,
            color = colorScheme.onSurface,
        )
    }
}

@Composable
private fun StartCardMiuix(state: UnpackUiState, actions: UnpackActions) {
    val enabled = state.canStart || state.running
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.defaultColors(
            color = if (state.running) colorScheme.surface else ACTION_BLUE,
        ),
        onClick = {
            if (state.running) actions.onCancel() else if (state.canStart) actions.onStart()
        },
        showIndication = true,
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = when {
                    state.running -> stringResource(R.string.unpack_cancel)
                    state.source == null -> stringResource(R.string.unpack_need_apk)
                    else -> stringResource(R.string.unpack_start)
                },
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (state.running) colorScheme.onSurface else Color.White,
            )
        }
    }
}

@Composable
private fun ProgressCardMiuix(snapshot: ProgressSnapshot) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                text = snapshot.title,
                fontSize = MiuixTheme.textStyles.headline1.fontSize,
                fontWeight = FontWeight.Medium,
                color = colorScheme.onSurface,
            )
            Spacer(Modifier.height(10.dp))
            ProgressBarMiuix(fraction = snapshot.fraction, indeterminate = snapshot.indeterminate)
            if (snapshot.detail.isNotEmpty()) {
                Text(
                    text = snapshot.detail,
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun ProgressBarMiuix(fraction: Float, indeterminate: Boolean) {
    val track = colorScheme.onSurface.copy(alpha = 0.12f)
    val accent = ACTION_BLUE
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(track),
    ) {
        val width = if (indeterminate) 0.35f else fraction.coerceIn(0f, 1f)
        Box(
            modifier = Modifier
                .fillMaxWidth(width)
                .fillMaxHeight()
                .clip(RoundedCornerShape(3.dp))
                .background(accent),
        )
    }
}

@Composable
private fun ResultCardMiuix(result: com.cowcowb.rdb2unpack.unpack.UnpackResult, actions: UnpackActions) {
    val ok = result.success
    val icon = if (ok) Icons.Rounded.CheckCircleOutline else Icons.Filled.Warning
    val title = when {
        ok -> stringResource(R.string.unpack_result_done)
        result.failure != null -> stringResource(R.string.unpack_result_failed)
        else -> stringResource(R.string.unpack_result_partial)
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = if (ok) Color(0xFF36D167) else Color(0xFFF72727),
                )
                Text(
                    text = title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colorScheme.onSurface,
                    modifier = Modifier.padding(start = 10.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.unpack_written, result.filesWritten),
                fontSize = MiuixTheme.textStyles.body2.fontSize,
                color = colorScheme.onSurface,
            )
            InfoRowMiuix(stringResource(R.string.unpack_size), formatBytes(result.bytesWritten))
            InfoRowMiuix(stringResource(R.string.unpack_elapsed), formatDuration(result.elapsedMs))
            result.outputDir?.let {
                InfoRowMiuix(stringResource(R.string.unpack_output), it.absolutePath)
            }
            result.failure?.let {
                Text(
                    text = it,
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = Color(0xFFF72727),
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (result.warnings.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                result.warnings.take(6).forEach { warning ->
                    Text(
                        text = "· $warning",
                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                        color = colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
            if (result.success || result.filesWritten > 0) {
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ChipMiuix(
                        text = stringResource(R.string.unpack_export_zip),
                        onClick = actions.onExportZip,
                        modifier = Modifier.weight(1f),
                    )
                    ChipMiuix(
                        text = stringResource(R.string.unpack_open_folder),
                        onClick = actions.onOpenDownloads,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChipMiuix(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.defaultColors(color = ACTION_BLUE.copy(alpha = 0.14f)),
        onClick = onClick,
        showIndication = true,
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = text, fontSize = 14.sp, color = ACTION_BLUE)
        }
    }
}

@Composable
private fun MessageCardMiuix(message: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = message,
            fontSize = MiuixTheme.textStyles.body2.fontSize,
            color = colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(16.dp),
        )
    }
}

private val ACTION_BLUE = Color(0xFF2F6FED)

internal fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    return if (index == 0) "${bytes} B" else String.format(java.util.Locale.US, "%.1f %s", value, units[index])
}

internal fun formatDuration(millis: Long): String {
    val seconds = millis / 1000.0
    return when {
        seconds < 60 -> String.format(java.util.Locale.US, "%.1f s", seconds)
        else -> {
            val minutes = (seconds / 60).toInt()
            val rest = (seconds - minutes * 60).toInt()
            "${minutes}m ${rest}s"
        }
    }
}
