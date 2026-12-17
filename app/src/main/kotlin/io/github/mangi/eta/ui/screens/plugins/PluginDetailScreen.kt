package io.github.mangi.eta.ui.screens.plugins

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.agent.plugin.model.PluginAuthType
import io.github.mangi.eta.agent.plugin.model.PluginSurface
import io.github.mangi.eta.ui.app.AgentPluginsStore
import io.github.mangi.eta.ui.app.PluginNoticeUi
import io.github.mangi.eta.ui.components.coui.CouiButton
import io.github.mangi.eta.ui.components.coui.CouiButtonRole
import io.github.mangi.eta.ui.components.coui.CouiConfirmDialog
import io.github.mangi.eta.ui.components.coui.CouiNoticeDialog
import io.github.mangi.eta.ui.components.coui.CouiPreference
import io.github.mangi.eta.ui.components.coui.CouiPreferenceFooter
import io.github.mangi.eta.ui.components.coui.CouiPreferenceGroup
import io.github.mangi.eta.ui.components.coui.CouiScaffoldPage
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 插件详情页。
 *
 * 直接持有 [AgentPluginsStore] 而不是把状态与回调全部摊平成参数：本页要读凭据
 * 是否已保存（查询 Keystore）、写凭据、算目录占用，这些都是 store 上的即时方法，
 * 摊平会变成十几个参数，且每加一项都要改两处调用点。
 *
 * 凭据输入用普通 BasicTextField 而非 SecureTextField：etaflat 那套基于
 * `BasicSecureTextField`（实验 API），本仓没有对应封装。凭据落盘时由
 * PluginAuthStore 走 Keystore AES/GCM 加密，屏上短暂明文不降低存储安全等级。
 */
@Composable
internal fun PluginDetailScreen(
    pluginId: String,
    store: AgentPluginsStore,
    onOpenWebLogin: (url: String, sessionKey: String, desktopMode: Boolean) -> Unit,
    onOpenPanel: (pluginId: String, panelId: String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = store.uiState
    val record = state.plugins.firstOrNull { it.manifest.id == pluginId }

    var retainedNotice by remember { mutableStateOf<PluginNoticeUi?>(null) }
    if (state.notice != null) retainedNotice = state.notice
    var confirmUninstall by remember { mutableStateOf(false) }

    LaunchedEffect(pluginId) { store.refreshAuthStates() }

    if (record == null) {
        CouiScaffoldPage(title = "插件", onBack = onBack, modifier = modifier) {
            CouiPreferenceGroup(title = "未找到") {
                item {
                    CouiPreference(
                        title = "插件不存在或已卸载",
                        summary = "它可能刚被移除，返回列表可查看当前已安装的插件。",
                    )
                }
            }
        }
        return
    }

    val manifest = record.manifest
    val auth = manifest.auth
    val authConnected = state.authConnectedMap[manifest.id] == true

    // 凭据草稿按 key 存，切换插件时整体重建，避免把 A 的输入带到 B
    val tokenDrafts = remember(manifest.id) { mutableStateMapOf<String, String>() }

    CouiScaffoldPage(
        title = manifest.name,
        onBack = onBack,
        modifier = modifier,
        overlay = {
            val activeNotice = state.notice ?: retainedNotice
            CouiNoticeDialog(
                visible = state.notice != null,
                title = activeNotice?.title,
                message = activeNotice?.message,
                onDismissRequest = store::dismissNotice,
                onDismissFinished = { if (state.notice == null) retainedNotice = null },
            )
            CouiConfirmDialog(
                visible = confirmUninstall,
                title = "卸载插件",
                message = "将删除「${manifest.name}」的脚本、数据与凭据。此操作不可撤销。",
                confirmText = "卸载",
                destructive = true,
                onConfirm = {
                    confirmUninstall = false
                    store.uninstallPlugin(manifest.id)
                    onBack()
                },
                onDismissRequest = { confirmUninstall = false },
            )
        },
    ) {
        CouiPreferenceGroup(title = "基本信息") {
          item {
            CouiPreference(title = "版本", value = manifest.version)
            CouiPreference(title = "作者", value = manifest.author)
            if (manifest.description.isNotBlank()) {
                CouiPreference(title = "说明", summary = manifest.description)
            }
            CouiPreference(
                title = "启用",
                summary = "关闭后脚本不再执行，注册的工具也不再出现在模型工具列表",
                trailing = {
                    Switch(
                        checked = record.enabled,
                        onCheckedChange = { store.togglePlugin(manifest.id, it) },
                    )
                },
            )
          }
        }

        PluginPermissionSection(permissions = manifest.permissions)

        if (manifest.contributes.panels.isNotEmpty()) {
            CouiPreferenceGroup(title = "面板") {
                for (panel in manifest.contributes.panels) {
                  item {
                    CouiPreference(
                        title = panel.title,
                        summary = if (panel.viewPath != null) {
                            "声明式视图：${panel.viewPath}"
                        } else {
                            "无静态视图"
                        },
                        onClick = { onOpenPanel(manifest.id, panel.id) },
                    )
                  }
                }
            }
        }

        val surfaces = listOf(
            PluginSurface.COMPOSER_ACTIONS to manifest.contributes.composerActions.size,
            PluginSurface.MESSAGE_ACTIONS to manifest.contributes.messageActions.size,
        ).filter { it.second > 0 }
        if (surfaces.isNotEmpty()) {
            CouiPreferenceGroup(title = "入口") {
                for ((surface, count) in surfaces) {
                  item {
                    CouiPreference(
                        title = surface.label,
                        value = "$count 项",
                        summary = "关闭后这些快捷项不再出现，插件本身仍保持启用",
                        trailing = {
                            Switch(
                                checked = record.isSurfaceEnabled(surface),
                                onCheckedChange = { store.toggleSurface(manifest.id, surface, it) },
                            )
                        },
                    )
                  }
                }
            }
        }

        if (auth != null && auth.type != PluginAuthType.NONE) {
            CouiPreferenceGroup(
                title = "登录与凭据",
                footer = auth.hint.takeIf { it.isNotBlank() },
            ) {
                item {
                    CouiPreference(
                        title = "连接状态",
                        value = if (authConnected) "已连接" else "未连接",
                        summary = when (auth.type) {
                            PluginAuthType.WEB_LOGIN ->
                                "登录后可在白名单域名内复用登录态：" +
                                    auth.cookieDomains.joinToString("、")
                            PluginAuthType.TOKEN -> "凭据经 Android Keystore 加密后保存在本机，不上传"
                            else -> null
                        },
                    )
                }
                if (auth.type == PluginAuthType.WEB_LOGIN) {
                    item {
                        CouiPreference(
                            title = if (authConnected) "重新登录" else "去登录",
                            summary = "打开内置浏览器，登录后返回即可",
                            onClick = {
                                val url = auth.loginUrl
                                if (!url.isNullOrBlank()) {
                                    onOpenWebLogin(url, "connector_login:${manifest.id}", auth.desktopMode)
                                }
                            },
                        )
                    }
                }
                item {
                    CouiPreference(
                        title = "刷新连接状态",
                        summary = "登录完成后点这里重新检测",
                        onClick = { store.refreshAuthStates() },
                    )
                }
                if (authConnected) {
                    item {
                        CouiPreference(
                            title = "断开连接",
                            summary = "清除已保存的凭据或登录态",
                            onClick = { store.disconnectAuth(manifest.id) },
                        )
                    }
                }
            }

            // 凭据输入不能放进 CouiPreferenceGroup：其 content 是第三方库的
            // CardListGroupScope，只接受 Preference 行。这里单独排一张卡片。
            if (auth.type == PluginAuthType.TOKEN && auth.fields.isNotEmpty()) {
                TokenSection(
                    fields = auth.fields,
                    drafts = tokenDrafts,
                    hasSaved = { key -> store.hasSavedTokenField(manifest.id, key) },
                    busy = state.busyPluginId != null,
                    onSave = {
                        val values = tokenDrafts.filterValues { it.isNotBlank() }
                        store.saveTokenAuth(manifest.id, values)
                        tokenDrafts.clear()
                    },
                )
            }
        }

        CouiPreferenceGroup(title = "存储") {
            item {
                val bytes = remember(manifest.id, state.plugins) { store.storageSizeBytes(manifest.id) }
                CouiPreference(
                    title = "已用空间",
                    value = formatBytes(bytes),
                    summary = "插件只能读写自己目录内的文件，上限 256 KB",
                )
            }
        }

        CouiPreferenceGroup(title = "危险操作") {
            item {
                CouiPreference(
                    title = "卸载插件",
                    titleColor = MiuixTheme.colorScheme.error,
                    summary = "删除脚本、数据与凭据，不可撤销",
                    onClick = { confirmUninstall = true },
                )
            }
        }
        CouiPreferenceFooter("卸载后如需恢复，需要重新安装插件包。")
    }
}

/**
 * 凭据输入行。
 *
 * 不用 CouiPreference：它只有 trailing 槽位，塞不下一个整行输入框；把输入框放进
 * trailing 会被右侧宽度约束压成一百多 dp。这里自己排一行，视觉上仍与相邻行对齐。
 */
@Composable
private fun TokenFieldRow(
    label: String,
    placeholder: String,
    secret: Boolean,
    value: String,
    onValueChange: (String) -> Unit,
) {
    var revealed by remember { mutableStateOf(!secret) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(
            text = label,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurface,
        )
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            singleLine = true,
            visualTransformation = if (revealed) {
                androidx.compose.ui.text.input.VisualTransformation.None
            } else {
                androidx.compose.ui.text.input.PasswordVisualTransformation()
            },
            textStyle = MiuixTheme.textStyles.body2.copy(
                color = MiuixTheme.colorScheme.onSurface,
            ),
            cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
            decorationBox = { inner ->
                Column {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(
                            text = placeholder,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    inner()
                }
            },
        )
        if (secret) {
            Text(
                text = if (revealed) "隐藏内容" else "显示内容",
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(top = 6.dp)
                    .clickable { revealed = !revealed },
            )
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes <= 0L -> "0 B"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "${bytes / 1024} KB"
    else -> String.format("%.1f MB", bytes / 1024.0 / 1024.0)
}

/**
 * 权限清单区块。
 *
 * 不能塞进 CouiPreferenceGroup：它的 content 是第三方库的 CardListGroupScope，
 * 只接受 Preference 行，放 Column 直接编译不过。这里自己排一张卡片，与相邻
 * group 的圆角和间距对齐。
 */
@Composable
private fun PluginPermissionSection(
    permissions: Set<io.github.mangi.eta.agent.plugin.model.PluginPermission>,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        Text(
            text = "权限",
            style = MiuixTheme.textStyles.title3,
            modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                .background(MiuixTheme.colorScheme.surfaceContainer)
                .padding(vertical = 8.dp),
        ) {
            PluginPermissionSummary(permissions)
        }
    }
}

/**
 * 凭据输入区块。
 *
 * 独立于 CouiPreferenceGroup：CardListGroupScope 只接受 Preference 行，放不进
 * 整行输入框。视觉上仍排成一张卡片，与相邻 group 的圆角、边距对齐。
 */
@Composable
private fun TokenSection(
    fields: List<io.github.mangi.eta.agent.plugin.model.PluginAuthField>,
    drafts: androidx.compose.runtime.snapshots.SnapshotStateMap<String, String>,
    hasSaved: (String) -> Boolean,
    busy: Boolean,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        Text(
            text = "凭据",
            style = MiuixTheme.textStyles.title3,
            modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                .background(MiuixTheme.colorScheme.surfaceContainer)
                .padding(vertical = 6.dp),
        ) {
            for (field in fields) {
                TokenFieldRow(
                    label = field.label,
                    placeholder = if (hasSaved(field.key)) "已保存，留空则不修改" else field.placeholder,
                    secret = field.secret,
                    value = drafts[field.key].orEmpty(),
                    onValueChange = { drafts[field.key] = it },
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CouiButton(
                    text = "保存凭据",
                    role = CouiButtonRole.Primary,
                    enabled = !busy && drafts.values.any { it.isNotBlank() },
                    onClick = onSave,
                )
            }
        }
    }
}

/**
 * 权限清单逐条展示。
 *
 * 敏感权限单独标红：`network.local` 能打局域网与 127.0.0.1（含 PRoot 服务），
 * `auth` 能读已登录站点的 Cookie。这两类不显式提示，等于骗用户点同意。
 */
@Composable
private fun PluginPermissionSummary(
    permissions: Set<io.github.mangi.eta.agent.plugin.model.PluginPermission>,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        if (permissions.isEmpty()) {
            Text(
                text = "该插件未申请任何权限，只能处理纯文本输入。",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            return@Column
        }
        for (permission in permissions) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            ) {
                Text(
                    text = permission.label + if (permission.isSensitive) "（敏感）" else "",
                    style = MiuixTheme.textStyles.body2,
                    color = if (permission.isSensitive) {
                        MiuixTheme.colorScheme.error
                    } else {
                        MiuixTheme.colorScheme.onSurface
                    },
                )
                Text(
                    text = permission.description,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}
