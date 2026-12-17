package io.github.mangi.eta.ui.components.plugin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.agent.plugin.model.PendingPluginInstall
import io.github.mangi.eta.ui.components.coui.CouiConfirmDialog
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 插件安装确认卡。
 *
 * 存在的唯一理由是让用户在安装前看清它要什么：插件脚本是任意 JS，能在宿主
 * 允许的范围内读写网络、文件与存储，所以确认框至少呈现来源、申请权限、入口
 * 脚本内容三件事。上游版本是全屏玻璃弹窗，这里用 CouiConfirmDialog 的 content
 * 槽承载同样信息。
 *
 * 敏感权限（局域网访问、登录态、悬浮窗）单独标红：这三类一旦授予，插件就能
 * 触及本机内网、已登录站点或覆盖在其他应用之上，不是普通读取可比。
 */
@Composable
internal fun PluginInstallConfirmCard(
    pending: PendingPluginInstall,
    busy: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val manifest = pending.manifest
    val hasSensitive = manifest.permissions.any { it.isSensitive }

    CouiConfirmDialog(
        visible = true,
        title = "安装插件",
        message = null,
        confirmText = if (busy) "安装中…" else "确认安装",
        confirmEnabled = !busy,
        cancelEnabled = !busy,
        onConfirm = onConfirm,
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = manifest.name,
                style = MiuixTheme.textStyles.title3,
                color = MiuixTheme.colorScheme.onSurface,
            )
            if (manifest.description.isNotBlank()) {
                Text(
                    text = manifest.description,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MetaText("版本", manifest.version)
                MetaText("来源", pending.sourceLabel)
            }

            SectionTitle("申请权限")
            if (manifest.permissions.isEmpty()) {
                Text(
                    text = "未申请任何权限，只能处理纯文本输入。",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (permission in manifest.permissions) {
                        Column {
                            Text(
                                text = permission.label +
                                    if (permission.isSensitive) "（敏感）" else "",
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
            if (hasSensitive) {
                Text(
                    text = "该插件申请了敏感权限，确认后它可在授权范围内访问对应资源。",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.error,
                )
            }

            if (pending.registeredTools.isNotEmpty()) {
                SectionTitle("将注册 ${pending.registeredTools.size} 个工具")
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (tool in pending.registeredTools) {
                        Text(
                            text = "· ${tool.name}",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }

            if (pending.entryPreview.isNotBlank()) {
                SectionTitle("入口脚本预览")
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MiuixTheme.colorScheme.surfaceContainer)
                        .padding(10.dp),
                ) {
                    Text(
                        text = pending.entryPreview.take(600),
                        style = MiuixTheme.textStyles.footnote1,
                        fontFamily = FontFamily.Monospace,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.footnote1,
        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun MetaText(label: String, value: String) {
    Text(
        text = "$label $value",
        style = MiuixTheme.textStyles.footnote1,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
}
