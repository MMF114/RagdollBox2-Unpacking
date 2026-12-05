package com.cowcowb.rdb2unpack.ui.screen.unpack

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.rememberTopAppBarState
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnpackPagerMaterial(
    state: UnpackUiState,
    actions: UnpackActions,
    bottomInnerPadding: Dp,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

    androidx.compose.material3.Scaffold(
        topBar = { MaterialTopBar(scrollBehavior) },
        contentWindowInsets = WindowInsets.safeDrawing
            .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SourceCardMaterial(state, actions)
            ScriptEntryCardMaterial(actions)
            state.probe?.let { ProbeCardMaterial(it) }
            state.message?.let { MessageCardMaterial(it) }
            StartButtonMaterial(state, actions)
            state.progress?.let { ProgressCardMaterial(it) }
            state.result?.let { ResultCardMaterial(it, actions) }
            Spacer(Modifier.height(bottomInnerPadding))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MaterialTopBar(scrollBehavior: TopAppBarScrollBehavior?) {
    LargeFlexibleTopAppBar(
        title = { Text(stringResource(R.string.app_name)) },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            scrolledContainerColor = MaterialTheme.colorScheme.surface,
        ),
        windowInsets = WindowInsets.safeDrawing
            .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        scrollBehavior = scrollBehavior,
    )
}

@Composable
private fun SourceCardMaterial(state: UnpackUiState, actions: UnpackActions) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)) {
                Text(
                    text = state.source?.displayName ?: stringResource(R.string.unpack_no_source),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = state.source?.let { formatBytes(it.sizeBytes) }
                        ?: stringResource(R.string.unpack_pick_apk_summary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            ActionRowMaterial(
                icon = { Icon(Icons.Default.FolderOpen, contentDescription = null) },
                title = stringResource(R.string.unpack_pick_apk),
                summary = stringResource(R.string.unpack_pick_apk_summary),
                onClick = actions.onPickApk,
            )
            ActionRowMaterial(
                icon = { Icon(Icons.Default.InstallMobile, contentDescription = null) },
                title = stringResource(R.string.unpack_use_installed),
                summary = stringResource(R.string.unpack_use_installed_summary),
                onClick = actions.onUseInstalled,
            )
        }
    }
}

@Composable
private fun ActionRowMaterial(
    icon: @Composable () -> Unit,
    title: String,
    summary: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) { icon() }
        Column(modifier = Modifier.padding(start = 14.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ScriptEntryCardMaterial(actions: UnpackActions) {
    Card(modifier = Modifier.fillMaxWidth()) {
        ActionRowMaterial(
            icon = { Icon(Icons.Default.Code, contentDescription = null) },
            title = "脚本符号",
            summary = "浏览已解包资源里的 .gdc 符号与常量",
            onClick = actions.onOpenScripts,
        )
    }
}

@Composable
private fun ProbeCardMaterial(probe: ApkProbe) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            probe.engineVersion?.let { InfoRowMaterial(stringResource(R.string.unpack_engine), it) }
            probe.fileCount?.let { InfoRowMaterial(stringResource(R.string.unpack_files), it.toString()) }
            probe.totalBytes?.let { InfoRowMaterial(stringResource(R.string.unpack_size), formatBytes(it)) }
            InfoRowMaterial(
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
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun InfoRowMaterial(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun StartButtonMaterial(state: UnpackUiState, actions: UnpackActions) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = state.canStart || state.running) {
                if (state.running) actions.onCancel() else actions.onStart()
            },
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = if (state.running) {
                MaterialTheme.colorScheme.surfaceVariant
            } else {
                MaterialTheme.colorScheme.primary
            },
        ),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = when {
                    state.running -> stringResource(R.string.unpack_cancel)
                    state.source == null -> stringResource(R.string.unpack_need_apk)
                    else -> stringResource(R.string.unpack_start)
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (state.running) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onPrimary
                },
            )
        }
    }
}

@Composable
private fun ProgressCardMaterial(snapshot: ProgressSnapshot) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(text = snapshot.title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(if (snapshot.indeterminate) 0.35f else snapshot.fraction.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(3.dp))
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
            if (snapshot.detail.isNotEmpty()) {
                Text(
                    text = snapshot.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun ResultCardMaterial(
    result: com.cowcowb.rdb2unpack.unpack.UnpackResult,
    actions: UnpackActions,
) {
    val ok = result.success
    val title = when {
        ok -> stringResource(R.string.unpack_result_done)
        result.failure != null -> stringResource(R.string.unpack_result_failed)
        else -> stringResource(R.string.unpack_result_partial)
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (ok) Icons.Rounded.CheckCircleOutline else Icons.Filled.Warning,
                    contentDescription = null,
                    modifier = Modifier.size(26.dp),
                    tint = if (ok) Color(0xFF36D167) else MaterialTheme.colorScheme.error,
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 10.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.unpack_written, result.filesWritten),
                style = MaterialTheme.typography.bodyMedium,
            )
            InfoRowMaterial(stringResource(R.string.unpack_size), formatBytes(result.bytesWritten))
            InfoRowMaterial(stringResource(R.string.unpack_elapsed), formatDuration(result.elapsedMs))
            result.outputDir?.let {
                InfoRowMaterial(stringResource(R.string.unpack_output), it.absolutePath)
            }
            result.failure?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (result.warnings.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                result.warnings.take(6).forEach { warning ->
                    Text(
                        text = "· $warning",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (result.success || result.filesWritten > 0) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.OutlinedButton(
                        onClick = actions.onExportZip,
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(R.string.unpack_export_zip)) }
                    androidx.compose.material3.OutlinedButton(
                        onClick = actions.onOpenDownloads,
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(R.string.unpack_open_folder)) }
                }
            }
        }
    }
}

@Composable
private fun MessageCardMaterial(message: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp),
        )
    }
}
