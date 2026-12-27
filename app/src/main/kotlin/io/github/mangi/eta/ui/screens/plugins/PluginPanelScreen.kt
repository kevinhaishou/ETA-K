package io.github.mangi.eta.ui.screens.plugins

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.agent.plugin.model.PluginPanelContribution
import io.github.mangi.eta.agent.plugin.model.PluginViewDocument
import io.github.mangi.eta.agent.plugin.runtime.PluginManager
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.plugin.PluginViewRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 插件独立面板：跑一遍插件入口脚本，把 Eta.ui.render() 出来的节点树渲染成原生界面。
 *
 * 每次交互都把 (actionId, value) 回灌给插件，插件重跑后返回新文档，界面整体替换。
 * 因此这里不做局部状态修补——插件的返回值是唯一事实来源。
 */
@Composable
internal fun PluginPanelScreen(
    pluginId: String,
    panelId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val manager = remember { PluginManager.get(context) }
    var document by remember(pluginId, panelId) { mutableStateOf<PluginViewDocument?>(null) }
    var panelTitle by remember(pluginId, panelId) { mutableStateOf<String?>(null) }
    var error by remember(pluginId, panelId) { mutableStateOf<String?>(null) }
    var loading by remember(pluginId, panelId) { mutableStateOf(true) }
    var request by remember(pluginId, panelId) {
        mutableStateOf<PanelRequest?>(PanelRequest.Load)
    }
    var refreshKey by remember(pluginId, panelId) { mutableIntStateOf(0) }

    // 每次交互递增一个序号；原生求值不可取消，回来时若序号已过期就丢弃结果，
    // 避免快速连点把一串排队的结果依次覆盖到界面上。
    LaunchedEffect(pluginId, panelId, refreshKey) {
        val generation = refreshKey
        val action = request ?: PanelRequest.Load
        loading = document == null
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val contribution: PluginPanelContribution? = manager.getPlugin(pluginId)
                    ?.manifest
                    ?.contributes
                    ?.panels
                    ?.firstOrNull { it.id == panelId }
                if (contribution == null) {
                    error("插件未声明面板 $panelId")
                    return@runCatching null
                }
                panelTitle = contribution.title
                manager.loadPanelView(
                    pluginId = pluginId,
                    panelId = panelId,
                    actionId = (action as? PanelRequest.Act)?.actionId,
                    actionValue = (action as? PanelRequest.Act)?.value,
                ).getOrThrow()
            }
        }
        if (generation != refreshKey) return@LaunchedEffect
        loading = false
        result
            .onSuccess { doc ->
                if (doc != null) {
                    document = doc
                    error = null
                }
            }
            .onFailure { throwable -> error = throwable.message ?: "面板执行失败" }
    }

    ScaffoldPage(title = panelTitle ?: "插件面板", onBack = onBack) {
        item(key = "panel") {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
                val message = error
                if (message != null) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = message,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.error,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                val doc = document
                when {
                    doc != null -> {
                        PluginViewRenderer(
                            node = doc.root,
                            onAction = { actionId, value ->
                                // 原生求值阻塞期间不再接收新动作：控件视觉上会短暂禁用，
                                // 避免一次拖动或连点排出多条排队请求。
                                if (!loading && document != null) {
                                    // 首帧加载尚未完成时不接受交互，避免与初始求值竞争。
                                    loading = true
                                    request = PanelRequest.Act(actionId, value)
                                    refreshKey++
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !loading,
                        )
                        if (doc.truncated || doc.warnings.isNotEmpty()) {
                            Text(
                                text = buildString {
                                    if (doc.truncated) append("视图超出节点上限，已截断")
                                    if (doc.warnings.isNotEmpty()) {
                                        if (isNotEmpty()) append("\n")
                                        append(doc.warnings.joinToString("\n"))
                                    }
                                },
                                style = MiuixTheme.textStyles.footnote2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(top = 10.dp, start = 2.dp),
                            )
                        }
                    }
                    loading -> CircularProgressIndicator(modifier = Modifier.padding(24.dp))
                }
            }
        }
    }
}

/** 一次面板求值的输入：首次打开，或某个动作触发的重跑。 */
private sealed interface PanelRequest {
    data object Load : PanelRequest
    data class Act(val actionId: String, val value: Any?) : PanelRequest
}
