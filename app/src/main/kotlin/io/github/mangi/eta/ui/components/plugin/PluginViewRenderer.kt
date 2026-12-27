package io.github.mangi.eta.ui.components.plugin

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.agent.plugin.model.PluginTone
import io.github.mangi.eta.agent.plugin.model.PluginViewNode
import io.github.mangi.eta.ui.components.SettingsTextField
import io.github.mangi.eta.ui.components.chat.rememberNetworkImage
import io.github.mangi.eta.ui.markdown.MarkdownTone
import io.github.mangi.eta.ui.markdown.rememberMarkdownStyle
import io.github.mangi.eta.ui.markdown.rich.EtaChartCard
import io.github.mangi.eta.ui.markdown.rich.EtaTaskStatusCard
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 插件声明式视图渲染器（独立面板）。
 *
 * 输入是 PluginViewParser 产出的不可变节点树，输出原生 Compose。所有交互统一收敛到
 * [onAction]：渲染器不接触 JS 运行时，只把 (actionId, value) 抛给上层，由上层重跑插件
 * 入口并把新的文档推回来。
 *
 * 控件不持有「最终值」：Slider / Options / TextInput 在插件下一次 render 之前只保留本地
 * 乐观状态，文档变化后以插件返回为准，避免界面与插件内部状态长期分叉。
 */
@Composable
internal fun PluginViewRenderer(
    node: PluginViewNode,
    onAction: (actionId: String, value: Any?) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    panelStyle: io.github.mangi.eta.ui.markdown.MarkdownStyle? = null,
) {
    when (node) {
        is PluginViewNode.Column -> PluginColumnNode(node, onAction, modifier, enabled, panelStyle)
        is PluginViewNode.Row -> PluginRowNode(node, onAction, modifier, enabled, panelStyle)
        is PluginViewNode.Text -> Text(
            text = node.text,
            style = MiuixTheme.textStyles.body1.copy(fontSize = node.sizeSp.sp),
            fontWeight = if (node.bold) FontWeight.SemiBold else FontWeight.Normal,
            color = toneColor(node.tone),
            modifier = modifier.padding(vertical = 1.dp),
        )
        is PluginViewNode.Metric -> PluginMetricNode(node, modifier)
        is PluginViewNode.KeyValue -> PluginKeyValueNode(node, modifier)
        is PluginViewNode.Progress -> PluginProgressNode(node, modifier)
        is PluginViewNode.Callout -> PluginCalloutNode(node, modifier)
        is PluginViewNode.ListBlock -> PluginListBlockNode(node, onAction, modifier, enabled)
        is PluginViewNode.Table -> PluginTableNode(node, modifier)
        is PluginViewNode.Chart -> EtaChartCard(
            spec = node.spec,
            style = panelStyle ?: rememberMarkdownStyle(MarkdownTone.Answer),
            modifier = modifier.padding(vertical = 2.dp),
        )
        is PluginViewNode.Steps -> EtaTaskStatusCard(node.spec, modifier.padding(vertical = 2.dp))
        is PluginViewNode.Button -> PluginButtonNode(
            text = node.text,
            primary = node.primary,
            enabled = enabled,
            onClick = { onAction(node.action, null) },
            modifier = modifier,
        )
        is PluginViewNode.Actions -> Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            node.items.forEach { item ->
                PluginButtonNode(
                    text = item.text,
                    primary = item.primary,
                    enabled = enabled,
                    onClick = { onAction(item.action, null) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        is PluginViewNode.Slider -> PluginSliderNode(node, onAction, modifier, enabled)
        is PluginViewNode.Switch -> SwitchPreference(
            title = node.label,
            summary = node.detail,
            checked = node.checked,
            enabled = enabled,
            onCheckedChange = { onAction(node.action, it) },
            modifier = modifier.fillMaxWidth(),
        )
        is PluginViewNode.Options -> PluginOptionsNode(node, onAction, modifier, enabled)
        is PluginViewNode.TextInput -> PluginTextInputNode(node, onAction, modifier, enabled)
        is PluginViewNode.Image -> PluginImageNode(node, modifier)
        PluginViewNode.Divider -> Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
                .height(0.6.dp)
                .background(MiuixTheme.colorScheme.outline.copy(alpha = 0.35f)),
        )
        is PluginViewNode.Spacer -> Spacer(Modifier.height(node.sizeDp.dp))
        is PluginViewNode.Fallback -> PluginCalloutNode(
            node = PluginViewNode.Callout(text = node.message, tone = PluginTone.WARN),
            modifier = modifier,
        )
    }
}

@Composable
private fun PluginColumnNode(
    node: PluginViewNode.Column,
    onAction: (String, Any?) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    panelStyle: io.github.mangi.eta.ui.markdown.MarkdownStyle?,
) {
    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(node.paddingDp.dp),
            verticalArrangement = Arrangement.spacedBy(node.gapDp.dp),
        ) {
            node.children.forEach { child ->
                PluginViewRenderer(
                    node = child,
                    onAction = onAction,
                    enabled = enabled,
                    panelStyle = panelStyle,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    if (node.title.isNullOrBlank()) {
        Box(modifier) { content() }
    } else {
        Card(modifier = modifier.padding(bottom = 2.dp)) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = node.title,
                    style = MiuixTheme.textStyles.title2,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(8.dp))
                content()
            }
        }
    }
}

@Composable
private fun PluginRowNode(
    node: PluginViewNode.Row,
    onAction: (String, Any?) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    panelStyle: io.github.mangi.eta.ui.markdown.MarkdownStyle?,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(node.gapDp.dp),
    ) {
        node.children.forEach { child ->
            val weight = if (child is PluginViewNode.Metric) Modifier.weight(1f) else Modifier
            Box(weight) {
                PluginViewRenderer(
                    node = child,
                    onAction = onAction,
                    enabled = enabled,
                    panelStyle = panelStyle,
                )
            }
        }
    }
}

@Composable
private fun PluginMetricNode(node: PluginViewNode.Metric, modifier: Modifier) {
    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = node.label,
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = node.value,
                style = MiuixTheme.textStyles.title1,
                fontWeight = FontWeight.SemiBold,
                color = toneColor(node.tone, emphasize = true),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
            node.caption?.takeIf { it.isNotBlank() }?.let {
                Text(
                    text = it,
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun PluginKeyValueNode(node: PluginViewNode.KeyValue, modifier: Modifier) {
    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
            node.items.forEach { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = item.label,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = item.value,
                        style = MiuixTheme.textStyles.body2,
                        fontWeight = FontWeight.Medium,
                        color = toneColor(item.tone),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun PluginProgressNode(node: PluginViewNode.Progress, modifier: Modifier) {
    val max = if (node.max <= 0f) 100f else node.max
    val ratio = (node.value / max).coerceIn(0f, 1f)
    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = node.label.orEmpty(),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${(ratio * 100).toInt()}%",
                    style = MiuixTheme.textStyles.body2,
                    fontWeight = FontWeight.Medium,
                    color = toneColor(node.tone, emphasize = true),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(MiuixTheme.colorScheme.surfaceContainerHigh),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(ratio)
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(toneColor(node.tone, emphasize = true)),
                )
            }
            node.caption?.takeIf { it.isNotBlank() }?.let {
                Text(
                    text = it,
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun PluginCalloutNode(node: PluginViewNode.Callout, modifier: Modifier) {
    val accent = toneColor(node.tone, emphasize = true)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(accent.copy(alpha = 0.10f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            text = node.text,
            style = MiuixTheme.textStyles.body2,
            color = accent,
        )
    }
}

@Composable
private fun PluginListBlockNode(
    node: PluginViewNode.ListBlock,
    onAction: (String, Any?) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
) {
    Card(modifier = modifier) {
        Column {
            node.items.forEachIndexed { index, item ->
                if (index > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp)
                            .height(0.6.dp)
                            .background(MiuixTheme.colorScheme.outline.copy(alpha = 0.25f)),
                    )
                }
                val action = item.action
                val itemModifier = if (action != null && enabled) {
                    Modifier.clickable { onAction(action, null) }
                } else {
                    Modifier
                }
                Row(
                    modifier = itemModifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            style = MiuixTheme.textStyles.body1,
                            color = toneColor(item.tone),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        item.subtitle?.takeIf { it.isNotBlank() }?.let {
                            Text(
                                text = it,
                                style = MiuixTheme.textStyles.footnote2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 1.dp),
                            )
                        }
                    }
                    item.trailing?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            text = it,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                            modifier = Modifier.padding(start = 10.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PluginTableNode(node: PluginViewNode.Table, modifier: Modifier) {
    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(vertical = 6.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                node.columns.forEach { column ->
                    Text(
                        text = column,
                        style = MiuixTheme.textStyles.footnote2,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            node.rows.forEachIndexed { index, row ->
                if (index > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .height(0.6.dp)
                            .background(MiuixTheme.colorScheme.outline.copy(alpha = 0.22f)),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    node.columns.indices.forEach { columnIndex ->
                        Text(
                            text = row.getOrNull(columnIndex).orEmpty(),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurface,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PluginButtonNode(
    text: String,
    primary: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    if (primary) {
        TextButton(
            text = text,
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.fillMaxWidth(),
        )
    } else {
        Card(
            modifier = modifier
                .fillMaxWidth()
                .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = text,
                    style = MiuixTheme.textStyles.button,
                    color = if (enabled) {
                        MiuixTheme.colorScheme.primary
                    } else {
                        MiuixTheme.colorScheme.disabledOnSurface
                    },
                )
            }
        }
    }
}

@Composable
private fun PluginSliderNode(
    node: PluginViewNode.Slider,
    onAction: (String, Any?) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
) {
    var draft by remember(node.action, node.value) { mutableFloatStateOf(node.value) }
    val shown = draft.coerceIn(node.min, node.max)
    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = node.label.orEmpty(),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = formatSliderValue(shown, node.step) + node.suffix,
                    style = MiuixTheme.textStyles.body2,
                    fontWeight = FontWeight.Medium,
                    color = MiuixTheme.colorScheme.primary,
                )
            }
            Slider(
                value = shown,
                onValueChange = { draft = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                valueRange = node.min..node.max,
                enabled = enabled,
                // 只在松手时回传，拖动过程中不触发插件重跑。
                onValueChangeFinished = { onAction(node.action, snapToStep(draft, node.min, node.step)) },
            )
        }
    }
}

@Composable
private fun PluginOptionsNode(
    node: PluginViewNode.Options,
    onAction: (String, Any?) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
) {
    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            node.options.forEachIndexed { index, option ->
                val selected = option.value in node.selected
                if (index > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp)
                            .height(0.6.dp)
                            .background(MiuixTheme.colorScheme.outline.copy(alpha = 0.25f)),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (enabled) {
                                Modifier.clickable {
                                    if (node.multi) {
                                        val next = if (selected) {
                                            node.selected - option.value
                                        } else {
                                            node.selected + option.value
                                        }
                                        onAction(node.action, next)
                                    } else {
                                        onAction(node.action, option.value)
                                    }
                                }
                            } else {
                                Modifier
                            },
                        )
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = option.label,
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        option.description?.takeIf { it.isNotBlank() }?.let {
                            Text(
                                text = it,
                                style = MiuixTheme.textStyles.footnote2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(top = 1.dp),
                            )
                        }
                    }
                    SelectionMark(
                        selected = selected,
                        round = !node.multi,
                        color = MiuixTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectionMark(
    selected: Boolean,
    round: Boolean,
    color: Color,
    modifier: Modifier,
) {
    val shape = if (round) CircleShape else RoundedCornerShape(6.dp)
    Box(
        modifier = modifier
            .size(18.dp)
            .clip(shape)
            .background(if (selected) color else MiuixTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(MiuixTheme.colorScheme.onPrimary),
            )
        }
    }
}

@Composable
private fun PluginTextInputNode(
    node: PluginViewNode.TextInput,
    onAction: (String, Any?) -> Unit,
    modifier: Modifier,
    enabled: Boolean,
) {
    var draft by remember(node.action, node.value) { mutableStateOf(node.value) }
    Column(modifier = modifier) {
        SettingsTextField(
            label = node.label.ifBlank { node.placeholder },
            value = draft,
            enabled = enabled,
            onChange = { draft = it },
        )
        TextButton(
            text = node.submitLabel,
            onClick = { onAction(node.action, draft) },
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
        )
    }
}

@Composable
private fun PluginImageNode(node: PluginViewNode.Image, modifier: Modifier) {
    val bitmap = rememberNetworkImage(url = node.src, referer = null)
    Column(modifier = modifier) {
        Card {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(node.heightDp.dp)
                    .background(MiuixTheme.colorScheme.surfaceContainer),
                contentAlignment = Alignment.Center,
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = node.caption,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(node.heightDp.dp),
                    )
                } else {
                    Text(
                        text = "图片加载中…",
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
        node.caption?.takeIf { it.isNotBlank() }?.let {
            Text(
                text = it,
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 4.dp, start = 2.dp),
            )
        }
    }
}

/** 语义色：强调态用于数值与进度这类需要跳出来的场合，常规态用于正文。 */
@Composable
internal fun toneColor(tone: PluginTone, emphasize: Boolean = false): Color {
    val scheme = MiuixTheme.colorScheme
    return when (tone) {
        PluginTone.NORMAL -> if (emphasize) scheme.primary else scheme.onSurface
        PluginTone.MUTED -> scheme.onSurfaceVariantSummary
        PluginTone.GOOD -> if (emphasize) Color(0xFF2E9E5B) else Color(0xFF35A96A)
        PluginTone.WARN -> if (emphasize) Color(0xFFC78500) else Color(0xFFB27A00)
        PluginTone.BAD -> if (emphasize) Color(0xFFD03B3B) else Color(0xFFC24545)
        PluginTone.INFO -> if (emphasize) scheme.primary else scheme.onSurfaceVariantActions
    }
}

private fun snapToStep(value: Float, min: Float, step: Float): Float {
    if (step <= 0f) return value
    val steps = ((value - min) / step).toInt()
    return min + steps * step
}

private fun formatSliderValue(value: Float, step: Float): String =
    if (step >= 1f) {
        value.toInt().toString()
    } else {
        String.format(java.util.Locale.US, "%.1f", value)
    }
