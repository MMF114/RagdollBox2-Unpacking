package com.cowcowb.rdb2unpack.ui.screen.unpack

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cowcowb.rdb2unpack.ui.LocalUiMode
import com.cowcowb.rdb2unpack.ui.UiMode
import com.cowcowb.rdb2unpack.ui.navigation3.Navigator
import com.cowcowb.rdb2unpack.ui.navigation3.Route
import com.cowcowb.rdb2unpack.ui.viewmodel.UnpackViewModel

/**
 * 主页：选包 → 看探测结果 → 解包 → 看结论。
 *
 * 两套界面共用同一个 ViewModel，只是外壳不同。
 */
@Composable
fun UnpackPager(
    navigator: Navigator,
    bottomInnerPadding: Dp,
    isCurrentPage: Boolean = true,
) {
    val viewModel = viewModel<UnpackViewModel>()
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.selectDocument(uri)
    }

    val actions = UnpackActions(
        onPickApk = { picker.launch(arrayOf("*/*")) },
        onUseInstalled = viewModel::selectInstalled,
        onStart = viewModel::start,
        onCancel = viewModel::cancel,
        onClearResult = viewModel::clearResult,
        onExportZip = viewModel::exportZip,
        onOpenDownloads = viewModel::openDownloads,
        onOpenScripts = { navigator.push(Route.Scripts) },
    )

    when (LocalUiMode.current) {
        UiMode.Miuix -> UnpackPagerMiuix(state, actions, bottomInnerPadding)
        UiMode.Material -> UnpackPagerMaterial(state, actions, bottomInnerPadding)
    }
}

data class UnpackActions(
    val onPickApk: () -> Unit,
    val onUseInstalled: () -> Unit,
    val onStart: () -> Unit,
    val onCancel: () -> Unit,
    val onClearResult: () -> Unit,
    val onExportZip: () -> Unit,
    val onOpenDownloads: () -> Unit,
    val onOpenScripts: () -> Unit,
)
