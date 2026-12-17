package io.github.mangi.eta.ui.screens.plugins

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.mangi.eta.ui.app.AgentPluginsUiState
import io.github.mangi.eta.ui.app.PluginNoticeUi
import io.github.mangi.eta.ui.components.coui.CouiConfirmDialog
import io.github.mangi.eta.ui.components.plugin.PluginInstallConfirmCard
import io.github.mangi.eta.ui.components.coui.CouiNoticeDialog
import io.github.mangi.eta.ui.components.coui.CouiPreference
import io.github.mangi.eta.ui.components.coui.CouiPreferenceFooter
import io.github.mangi.eta.ui.components.coui.CouiPreferenceGroup
import io.github.mangi.eta.ui.components.coui.CouiScaffoldPage
import top.yukonga.miuix.kmp.basic.Switch

/**
 * 插件列表页。
 *
 * 结构对齐 ETA-K 既有设置页：CouiScaffoldPage 打底、CouiPreferenceGroup 分组、
 * CouiPreference 行。没有照搬 Eta Flat 的 827 行版本——那边用的是 Flat* 组件与
 * miuix Card 手写布局，和本仓设计系统不同源，直接搬会造出两套视觉。
 *
 * 页面职责只到「看见 / 开关 / 卸载」：安装入口与凭据填写在详情页，避免列表页
 * 承担过多交互。
 */
@Composable
internal fun AgentPluginsScreen(
    state: AgentPluginsUiState,
    onTogglePlugin: (pluginId: String, enabled: Boolean) -> Unit,
    onOpenDetail: (pluginId: String) -> Unit,
    onUninstallPlugin: (pluginId: String) -> Unit,
    onConfirmInstall: (stagingId: String) -> Unit,
    onInstallBuiltin: (templateId: String) -> Unit,
    onImportArchive: (uri: String) -> Unit,
    onRescanTools: () -> Unit,
    onDismissInstall: (stagingId: String) -> Unit,
    onDismissNotice: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var uninstallTarget by remember { mutableStateOf<String?>(null) }
    var retainedUninstall by remember { mutableStateOf<String?>(null) }
    if (uninstallTarget != null) retainedUninstall = uninstallTarget
    var retainedNotice by remember { mutableStateOf<PluginNoticeUi?>(null) }
    if (state.notice != null) retainedNotice = state.notice

    val installed = state.plugins.filter { it.enabled || it.manifest.id.isNotEmpty() }
    val pending = state.pendingInstalls
    val installedIds = installed.map { it.manifest.id }.toSet()
    // 只展示尚未安装的内置连接器：已装的在「已安装」组里管理，重复列出会让人
    // 以为可以装第二份
    val availableBuiltins = state.builtinConnectors.filter { it.id !in installedIds }

    val zipPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) onImportArchive(uri.toString())
    }

    CouiScaffoldPage(
        title = "插件",
        onBack = onBack,
        modifier = modifier,
        overlay = {
            // 有待安装项时强制走确认卡：插件脚本是任意 JS，权限必须让用户看过
            state.pendingInstalls.firstOrNull()?.let { pending ->
                PluginInstallConfirmCard(
                    pending = pending,
                    busy = state.busyPluginId == pending.stagingId,
                    onConfirm = { onConfirmInstall(pending.stagingId) },
                    onDismiss = { onDismissInstall(pending.stagingId) },
                )
            }
            val activeNotice = state.notice ?: retainedNotice
            CouiNoticeDialog(
                visible = state.notice != null,
                title = activeNotice?.title,
                message = activeNotice?.message,
                onDismissRequest = onDismissNotice,
                onDismissFinished = { if (state.notice == null) retainedNotice = null },
            )

            val activeTarget = uninstallTarget ?: retainedUninstall
            val targetRecord = state.plugins.firstOrNull { it.manifest.id == activeTarget }
            CouiConfirmDialog(
                visible = uninstallTarget != null,
                title = "卸载插件",
                message = targetRecord?.let {
                    "将删除「${it.manifest.name}」的脚本、数据与凭据。此操作不可撤销。"
                },
                confirmText = "卸载",
                confirmEnabled = targetRecord != null,
                destructive = true,
                onConfirm = {
                    val id = activeTarget
                    uninstallTarget = null
                    if (id != null) onUninstallPlugin(id)
                },
                onDismissRequest = { uninstallTarget = null },
                onDismissFinished = { if (uninstallTarget == null) retainedUninstall = null },
            )
        },
    ) {
        CouiPreferenceGroup(
            title = "工具",
            footer = "插件工具在安装时采集。若列表里看不到插件的工具，点下方重新扫描。",
        ) {
            item {
                val toolCount = state.plugins.sumOf { it.registeredTools.size }
                CouiPreference(
                    title = "已注册工具",
                    value = "$toolCount 个",
                    enabled = state.busyPluginId == null,
                )
            }
            item {
                CouiPreference(
                    title = "重新扫描工具",
                    summary = if (state.busyPluginId == "rescan") "扫描中…" else "重新执行插件脚本采集注册的工具",
                    enabled = state.busyPluginId == null,
                    onClick = onRescanTools,
                )
            }
        }

        CouiPreferenceGroup(
            title = "从文件安装",
            footer = "支持 .zip 插件包（内含 manifest.json 与入口脚本）。安装前会先校验规范。",
        ) {
            item {
                CouiPreference(
                    title = "选择插件包",
                    summary = if (state.isImporting) "正在读取…" else "从本地存储中选择 .zip 文件",
                    enabled = !state.isImporting && state.busyPluginId == null,
                    onClick = {
                        zipPicker.launch(
                            arrayOf(
                                "application/zip",
                                "application/x-zip-compressed",
                                "application/octet-stream",
                            ),
                        )
                    },
                )
            }
        }

        if (availableBuiltins.isNotEmpty()) {
            CouiPreferenceGroup(
                title = "内置连接器",
                footer = "一键安装，装好后在列表里点进去完成登录或填凭据。",
            ) {
                for (template in availableBuiltins) {
                  item {
                    CouiPreference(
                        title = template.name,
                        summary = template.description,
                        value = if (state.busyPluginId == template.id) "安装中…" else "可安装",
                        enabled = state.busyPluginId == null && !state.isImporting,
                        onClick = { onInstallBuiltin(template.id) },
                    )
                  }
                }
            }
        }

        if (installed.isEmpty() && pending.isEmpty()) {
            CouiPreferenceGroup(title = "已安装") {
                item {
                    CouiPreference(
                        title = "还没有安装插件",
                        summary = "插件用 JavaScript 扩展 Eta 的能力：自定义网站连接器、把本地脚本注册成模型工具、在聊天里插入声明式面板。",
                    )
                }
            }
        } else if (installed.isNotEmpty()) {
            CouiPreferenceGroup(title = "已安装") {
                for (record in installed) {
                  item {
                    val manifest = record.manifest
                    CouiPreference(
                        title = manifest.name,
                        summary = buildString {
                            append(manifest.description.ifBlank { "无描述" })
                            if (manifest.permissions.isNotEmpty()) {
                                append("\n权限：")
                                append(manifest.permissions.joinToString("、") { it.label })
                            }
                        },
                        value = if (record.enabled) "已启用" else "已停用",
                        onClick = { onOpenDetail(manifest.id) },
                        trailing = {
                            Switch(
                                checked = record.enabled,
                                onCheckedChange = { onTogglePlugin(manifest.id, it) },
                            )
                        },
                    )
                  }
                }
            }
            CouiPreferenceFooter("点击任意插件查看详情、配置凭据或卸载。")
        }
    }
}
