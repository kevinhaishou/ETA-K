package io.github.mangi.eta.ui.components.plugin

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.agent.plugin.model.PendingPluginInstall
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 插件安装确认卡。
 *
 * 插件包里的 main.js 是任意 JS，装进来就能联网、读写插件私有目录、注册工具。
 * 所以从 ZIP 导入必须走「暂存 → 展示清单与权限 → 用户确认 → 落盘」，
 * 不能像早期实现那样直接 installFromZip 静默落地。
 *
 * 卡里只展示可核对的客观信息：名称版本作者、权限清单（敏感项标红）、
 * 已注册工具、来源，以及 manifest 原文折叠区。
 */
@Composable
internal fun PluginInstallConfirmCard(
    pending: PendingPluginInstall,
    busy: Boolean = false,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val manifest = pending.manifest
    var showManifest by remember(pending.stagingId) { mutableStateOf(false) }
    val danger = MiuixTheme.colorScheme.error
    val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    val sensitive = manifest.permissions.filter { it.isSensitive }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "确认安装插件",
            style = MiuixTheme.textStyles.title2,
            fontWeight = FontWeight.SemiBold,
            color = MiuixTheme.colorScheme.onSurface,
        )

        Text(
            text = buildString {
                append(manifest.name).append("  v").append(manifest.version)
                if (manifest.author.isNotBlank()) append("  ·  " ).append(manifest.author)
                append("\n").append(manifest.id)
                if (pending.sourceLabel.isNotBlank()) append("\n来源：").append(pending.sourceLabel)
            },
            style = MiuixTheme.textStyles.body2,
            color = secondary,
        )

        if (manifest.description.isNotBlank()) {
            Text(
                text = manifest.description,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (manifest.permissions.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MiuixTheme.colorScheme.surface)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (sensitive.isEmpty()) "申请权限" else "申请权限（含 ${sensitive.size} 项敏感权限）",
                    style = MiuixTheme.textStyles.body2,
                    fontWeight = FontWeight.Medium,
                    color = if (sensitive.isEmpty()) MiuixTheme.colorScheme.onSurface else danger,
                )
                manifest.permissions.forEach { permission ->
                    Text(
                        text = (if (permission.isSensitive) "⚠ " else "· ") + permission.label +
                            "\n   " + permission.description,
                        style = MiuixTheme.textStyles.footnote1,
                        color = if (permission.isSensitive) danger else secondary,
                    )
                }
            }
        }

        if (pending.registeredTools.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MiuixTheme.colorScheme.surface)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "将注册 ${pending.registeredTools.size} 个工具",
                    style = MiuixTheme.textStyles.body2,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                pending.registeredTools.take(8).forEach { tool ->
                    Text(
                        text = "· " + tool.name,
                        style = MiuixTheme.textStyles.footnote1,
                        color = secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (pending.registeredTools.size > 8) {
                    Text(
                        text = "… 还有 ${pending.registeredTools.size - 8} 个",
                        style = MiuixTheme.textStyles.footnote1,
                        color = secondary,
                    )
                }
            }
        }

        Text(
            text = if (showManifest) "收起 manifest.json" else "查看 manifest.json",
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.primary,
            modifier = Modifier.clickable { showManifest = !showManifest },
        )
        if (showManifest) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MiuixTheme.colorScheme.surface)
                    .verticalScroll(rememberScrollState())
                    .padding(10.dp),
            ) {
                Text(
                    text = pending.manifestPreview.ifBlank { "（无 manifest 预览）" },
                    style = MiuixTheme.textStyles.footnote1,
                    color = secondary,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        ) {
            ConfirmButton(
                text = "取消",
                enabled = !busy,
                container = MiuixTheme.colorScheme.surface,
                content = MiuixTheme.colorScheme.onSurface,
                onClick = onCancel,
            )
            ConfirmButton(
                text = if (busy) "安装中…" else "确认安装",
                enabled = !busy,
                container = MiuixTheme.colorScheme.primary,
                content = MiuixTheme.colorScheme.onPrimary,
                onClick = onConfirm,
            )
        }
    }
}

@Composable
private fun ConfirmButton(
    text: String,
    enabled: Boolean,
    container: androidx.compose.ui.graphics.Color,
    content: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.body1,
        color = if (enabled) content else content.copy(alpha = 0.4f),
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (enabled) container else container.copy(alpha = 0.5f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
