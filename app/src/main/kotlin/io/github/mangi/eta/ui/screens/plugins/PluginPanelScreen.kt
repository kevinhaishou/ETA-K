package io.github.mangi.eta.ui.screens.plugins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.ui.app.PluginPanelUiState
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.coui.CouiButton
import io.github.mangi.eta.ui.components.coui.CouiButtonRole
import io.github.mangi.eta.ui.components.coui.CouiPreference
import io.github.mangi.eta.ui.components.coui.CouiPreferenceGroup
import io.github.mangi.eta.ui.components.coui.CouiScaffoldPage
import io.github.mangi.eta.ui.components.plugin.PluginViewRenderer
import java.io.File
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 插件独立面板。
 *
 * 视图由 [PluginViewRenderer] 渲染声明式节点树，交互回调统一走
 * `dispatchPanelAction`——每次点击都把 action 送回插件 JS，由插件返回新的
 * 整棵树，而不是在前端做局部状态变更。这样插件作者只需要写「根据输入算出
 * 新界面」的纯函数，不必维护 UI 状态机。
 *
 * 面板内容含图表、步骤卡等自定义节点，塞不进 CouiPreferenceGroup（其 content
 * 是第三方的 CardListGroupScope，只接受 Preference 行），因此按独立区块排布。
 */
@Composable
internal fun PluginPanelScreen(
    state: PluginPanelUiState,
    pluginDir: File?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onAction: (actionId: String, value: Any?) -> Unit,
    modifier: Modifier = Modifier,
) {
    CouiScaffoldPage(
        title = state.title.ifBlank { "插件面板" },
        onBack = onBack,
        modifier = modifier,
        scrollState = rememberScrollState(),
    ) {
        if (!state.error.isNullOrBlank()) {
            CouiPreferenceGroup(title = "出错了") {
                item {
                    CouiPreference(
                        title = "面板加载失败",
                        summary = state.error,
                        summaryColor = StatusError,
                    )
                }
                if (!state.loading) {
                    item {
                        CouiPreference(
                            title = "重试",
                            onClick = onRefresh,
                        )
                    }
                }
            }
        }

        if (state.loading && state.document == null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "加载中…",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        } else {
            state.document?.let { doc ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PluginViewRenderer(
                        document = doc,
                        pluginDir = pluginDir,
                        onAction = onAction,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        if (!state.loading) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                CouiButton(
                    text = "刷新面板",
                    role = CouiButtonRole.Secondary,
                    onClick = onRefresh,
                )
            }
        }
    }
}
