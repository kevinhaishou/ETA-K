package io.github.mangi.eta.ui.components.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.agent.plugin.runtime.PluginSurfaceAction
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 插件挂载面在聊天层的接线。
 *
 * 状态层把「当前可用的输入框胶囊动作」与「执行并把结果落到对应位置」两件事注入，
 * 聊天组件只负责渲染与转发点击，不认识 PluginManager。
 */
internal data class PluginSurfacesState(
    val composerActions: List<PluginSurfaceAction> = emptyList(),
    val messageActions: List<PluginSurfaceAction> = emptyList(),
    /** 执行输入框胶囊动作；draft 为当前输入框文本。 */
    val runComposerAction: (PluginSurfaceAction, String) -> Unit = { _, _ -> },
    /** 执行消息长按动作。 */
    val runMessageAction: (PluginSurfaceAction, String, String, String) -> Unit = { _, _, _, _ -> },
)

internal val LocalPluginSurfaces = compositionLocalOf { PluginSurfacesState() }

/**
 * 输入框上方的插件快捷胶囊行。
 *
 * 横向可滚，避免插件多了把输入框挤高；每颗胶囊只显示动作 label，点击把当前草稿
 * 交给插件，结果由状态层决定填回输入框还是弹提示。
 */
@Composable
internal fun PluginComposerChips(
    actions: List<PluginSurfaceAction>,
    enabled: Boolean,
    onRun: (PluginSurfaceAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        actions.forEach { item ->
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(MiuixTheme.colorScheme.surfaceContainerHigh)
                    .then(
                        if (enabled) {
                            Modifier.clickable { onRun(item) }
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = ChatActionIcons.Plugin,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                    tint = if (enabled) {
                        MiuixTheme.colorScheme.primary
                    } else {
                        MiuixTheme.colorScheme.disabledOnSurface
                    },
                )
                Text(
                    text = item.action.label,
                    style = MiuixTheme.textStyles.footnote2,
                    color = if (enabled) {
                        MiuixTheme.colorScheme.onSurface
                    } else {
                        MiuixTheme.colorScheme.disabledOnSurface
                    },
                    maxLines = 1,
                )
            }
        }
    }
}
