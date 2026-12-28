package io.github.mangi.eta.ui.screens.plugins

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.agent.plugin.model.InstalledPluginRecord
import io.github.mangi.eta.agent.plugin.model.PluginAuthType
import io.github.mangi.eta.agent.plugin.model.PluginSurface
import io.github.mangi.eta.agent.plugin.runtime.PluginManager
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.screens.browser.AgentBrowserActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.mangi.eta.ui.components.SettingsTextField
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 插件详情：清单信息、声明的权限、工具列表，以及各挂载面（输入框胶囊 / 消息菜单 / 面板 / 悬浮窗）的开关。
 *
 * 权限只做只读展示——插件既然已安装，权限在安装确认时已经授予；
 * 这里给出可核对的清单，避免用户忘了自己装了什么能联网的脚本。
 */
@Composable
internal fun PluginDetailScreen(
    pluginId: String,
    onBack: () -> Unit,
    onOpenPanel: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember { PluginManager.get(context) }
    var record by remember { mutableStateOf<InstalledPluginRecord?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var tokenDrafts by remember { mutableStateOf(mapOf<String, String>()) }
    var savingAuth by remember { mutableStateOf(false) }
    var showUninstallDialog by rememberSaveable(pluginId) { mutableStateOf(false) }
    var uninstalling by remember { mutableStateOf(false) }
    // 悬浮窗开关状态只存在于进程内（服务被系统回收即视为已关闭），随 revision 重读。
    val overlayShowing = remember(pluginId, revision) { PluginOverlayService.isShowing(pluginId) }

    LaunchedEffect(pluginId, revision) {
        record = withContext(Dispatchers.IO) {
            runCatching { manager.getPlugin(pluginId) }.getOrNull()
        }
    }
    val authConnected = remember(record?.manifest?.id, revision) {
        val manifest = record?.manifest
        manifest != null && runCatching { manager.authStore.isConnected(manifest) }.getOrDefault(false)
    }

    ScaffoldPage(title = record?.manifest?.name ?: "插件详情", onBack = onBack) {
        val current = record
        if (current == null) {
            item(key = "missing") {
                Card(modifier = Modifier.padding(horizontal = 12.dp).padding(top = 12.dp)) {
                    Text(
                        text = "插件 $pluginId 未安装或已被删除。",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            return@ScaffoldPage
        }

        val manifest = current.manifest

        item(key = "overview") {
            Card(modifier = Modifier.padding(horizontal = 12.dp).padding(top = 12.dp)) {
                Text(
                    text = buildString {
                        append(manifest.description.ifBlank { "（无描述）" })
                        append("\n\n版本 ").append(manifest.version)
                        if (manifest.author.isNotBlank()) append(" · 作者 ").append(manifest.author)
                        append("\nID：").append(manifest.id)
                        if (current.source.isNotBlank()) append("\n来源：").append(current.source)
                    },
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }

        item(key = "enabled") {
            SmallTitle("状态")
            Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                SwitchPreference(
                    title = "启用插件",
                    summary = if (current.circuitBroken) {
                        "已因连续失败熔断：" + (current.lastError ?: "未知原因")
                    } else {
                        "关闭后工具与挂载面全部停用，但保留插件文件与配置"
                    },
                    checked = current.enabled,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                runCatching { manager.setEnabled(pluginId, enabled) }
                            }
                            revision++
                        }
                    },
                )
            }
        }

        val auth = manifest.auth
        if (auth != null && auth.type != PluginAuthType.NONE) {
            item(key = "auth_title") { SmallTitle("登录与凭据") }
            item(key = "auth_status") {
                Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "连接状态：" + if (authConnected) "已连接" else "未连接",
                            style = MiuixTheme.textStyles.body1,
                            color = if (authConnected) {
                                MiuixTheme.colorScheme.primary
                            } else {
                                MiuixTheme.colorScheme.onSurface
                            },
                        )
                        if (auth.hint.isNotBlank()) {
                            Text(
                                text = auth.hint,
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                }
            }
            if (auth.type == PluginAuthType.WEB_LOGIN) {
                item(key = "auth_login") {
                    Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "登录后可在白名单域名内复用登录态：" +
                                    auth.cookieDomains.joinToString("、"),
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            TextButton(
                                text = if (authConnected) "重新登录" else "去登录",
                                onClick = {
                                    val url = auth.loginUrl
                                    if (!url.isNullOrBlank()) {
                                        context.startActivity(
                                            AgentBrowserActivity.createIntent(
                                                context,
                                                "connector_login:" + manifest.id,
                                                initialUrl = url,
                                            ),
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp),
                            )
                        }
                    }
                }
            }
            item(key = "auth_refresh") {
                Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                    ArrowPreference(
                        title = "刷新连接状态",
                        summary = "登录完成后点这里重新检测",
                        onClick = { revision++ },
                    )
                }
            }
            if (authConnected) {
                item(key = "auth_disconnect") {
                    Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                        ArrowPreference(
                            title = "断开连接",
                            summary = "清除已保存的凭据或登录态",
                            onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        runCatching { manager.authStore.disconnect(manifest) }
                                    }
                                    revision++
                                }
                            },
                        )
                    }
                }
            }
            if (auth.type == PluginAuthType.TOKEN && auth.fields.isNotEmpty()) {
                item(key = "auth_token_fields") {
                    Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            auth.fields.forEach { field ->
                                SettingsTextField(
                                    label = field.label + if (field.required) "（必填）" else "（可选）",
                                    value = tokenDrafts[field.key].orEmpty(),
                                    secret = field.secret,
                                    onChange = { value ->
                                        tokenDrafts = tokenDrafts + (field.key to value)
                                    },
                                )
                            }
                            TextButton(
                                text = if (savingAuth) "正在保存…" else "保存凭据",
                                onClick = {
                                    val values = tokenDrafts.filterValues { it.isNotBlank() }
                                    if (values.isEmpty()) return@TextButton
                                    scope.launch {
                                        savingAuth = true
                                        try {
                                            withContext(Dispatchers.IO) {
                                                runCatching { manager.authStore.saveTokenFields(manifest.id, values) }
                                            }
                                            tokenDrafts = emptyMap()
                                            revision++
                                        } finally {
                                            savingAuth = false
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
        }

        if (manifest.permissions.isNotEmpty()) {
            item(key = "permissions_title") { SmallTitle("权限") }
            item(key = "permissions") {
                Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                    manifest.permissions.forEach { permission ->
                        Text(
                            text = (if (permission.isSensitive) "⚠ " else "") + permission.label +
                                "\n" + permission.description,
                            style = MiuixTheme.textStyles.body2,
                            color = if (permission.isSensitive) {
                                MiuixTheme.colorScheme.error
                            } else {
                                MiuixTheme.colorScheme.onSurfaceVariantSummary
                            },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        }

        if (current.registeredTools.isNotEmpty()) {
            item(key = "tools_title") { SmallTitle("注册的工具") }
            item(key = "tools") {
                Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                    current.registeredTools.forEach { tool ->
                        Text(
                            text = tool.name + "\n" + tool.description,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        }

        val panels = manifest.contributes.panels
        if (panels.isNotEmpty()) {
            item(key = "panels_title") { SmallTitle("独立面板") }
            item(key = "panels") {
                Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                    panels.forEach { panel ->
                        ArrowPreference(
                            title = panel.title,
                            summary = if (panel.viewPath != null) {
                                panel.id + " · 静态视图 " + panel.viewPath
                            } else {
                                panel.id + " · 由插件脚本实时渲染"
                            },
                            onClick = { onOpenPanel(panel.id) },
                        )
                    }
                }
            }
        }

        item(key = "surfaces_title") { SmallTitle("挂载面") }
        item(key = "surfaces") {
            Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                PluginSurface.entries.forEach { surface ->
                    SwitchPreference(
                        title = surface.label,
                        summary = surface.key,
                        checked = current.isSurfaceEnabled(surface),
                        onCheckedChange = { enabled ->
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    runCatching { manager.setSurfaceEnabled(pluginId, surface, enabled) }
                                }
                                revision++
                            }
                        },
                    )
                }
            }
        }

        val overlay = manifest.contributes.overlay
        if (overlay != null && overlay.enabled && manifest.contributes.panels.isNotEmpty()) {
            item(key = "overlay_title") { SmallTitle("悬浮窗") }
            item(key = "overlay") {
                Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                    ArrowPreference(
                        title = if (overlayShowing) "关闭悬浮窗" else "显示悬浮窗",
                        summary = buildString {
                            append(overlay.width).append("×").append(overlay.height).append("dp")
                            append(if (overlay.clickThrough) " · 触摸穿透" else " · 可拖动标题栏移动")
                            if (overlay.clickThrough) append("\n触摸穿透模式下只能回到这里关闭")
                        },
                        onClick = {
                            if (overlayShowing) {
                                PluginOverlayService.dismiss(context)
                            } else {
                                if (!Settings.canDrawOverlays(context)) {
                                    Toast.makeText(context, "需要悬浮窗权限", Toast.LENGTH_SHORT).show()
                                    runCatching {
                                        context.startActivity(
                                            Intent(
                                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                Uri.parse("package:${context.packageName}"),
                                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                    return@ArrowPreference
                                }
                                PluginOverlayService.show(context, pluginId, null)
                            }
                            revision++
                        },
                    )
                }
            }
        }
        item(key = "uninstall") {
            TextButton(
                text = if (uninstalling) "正在删除…" else "删除插件",
                enabled = !uninstalling && !current.manifest.builtin,
                onClick = { showUninstallDialog = true },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
        }

    GlassDialog(
        show = showUninstallDialog,
        backdrop = currentGlassOverlayBackdrop(),
        title = "删除插件？",
        summary = "将删除 ${record?.manifest?.name ?: pluginId} 的插件文件、本地配置与保存的登录凭据。此操作不可撤销。",
        onDismissRequest = { if (!uninstalling) showUninstallDialog = false },
    ) {
        GlassDialogButton(
            onClick = { showUninstallDialog = false },
            role = GlassDialogButtonRole.Normal,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = "取消", style = MiuixTheme.textStyles.button)
        }
        GlassDialogButton(
            onClick = {
                if (!uninstalling) {
                    uninstalling = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching { manager.uninstall(pluginId) }
                        }
                        uninstalling = false
                        showUninstallDialog = false
                        if (result.isSuccess) onBack() else revision++
                    }
                }
            },
            role = GlassDialogButtonRole.Primary,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = if (uninstalling) "正在删除…" else "确认删除", style = MiuixTheme.textStyles.button)
        }
    }
}
