package io.github.mangi.eta.ui.markdown.rich

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.ui.components.EtaMonospace
import io.github.mangi.eta.ui.markdown.MarkdownStyle
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Annotation
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.FullScreen
import top.yukonga.miuix.kmp.icon.symbol.ListView
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 聊天流内的 Mermaid 预览卡（纯 Compose 绘制，不内嵌 WebView）。
 *
 * 提供图形 / 源码切换、复制源码，以及在独立全屏弹窗里渲染图表。
 * 流式输出尚未结束时只显示摘要行，避免频繁重绘整张图。
 */
@Composable
internal fun MermaidPreviewCard(
    spec: MermaidBlockSpec,
    style: MarkdownStyle,
    isStreamingOpen: Boolean,
    modifier: Modifier = Modifier,
) {
    var showSource by rememberSaveable(spec.code) { mutableStateOf(false) }
    var showFullscreen by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_400L)
            copied = false
        }
    }

    val kindLabel = spec.kind.displayLabel()
    val cardTitle = spec.title ?: kindLabel

    Column(
        modifier = modifier
            .fillMaxWidth()
            .squircleSurface(color = style.codeBackground, cornerRadius = 14.dp)
            .squircleBorder(width = 0.5.dp, color = style.subtleBorderColor, cornerRadius = 14.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 38.dp)
                .background(style.codeHeaderBackground)
                .padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.Annotation),
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = MiuixTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = cardTitle,
                style = MiuixTheme.textStyles.footnote2.copy(
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = style.strongColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "MERMAID",
                style = MiuixTheme.textStyles.footnote2.copy(
                    fontFamily = EtaMonospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = style.secondaryColor,
                modifier = Modifier.padding(end = 4.dp),
            )
            IconButton(
                onClick = { showSource = !showSource },
                minWidth = 32.dp,
                minHeight = 32.dp,
            ) {
                Icon(
                    painter = rememberSymbolPainter(
                        if (showSource) MiuixIcons.Symbol.Annotation else MiuixIcons.Symbol.ListView,
                    ),
                    contentDescription = if (showSource) "查看图形" else "查看源码",
                    modifier = Modifier.size(15.dp),
                    tint = style.secondaryColor,
                )
            }
            IconButton(
                onClick = {
                    @Suppress("DEPRECATION")
                    clipboard.setText(AnnotatedString(spec.code))
                    copied = true
                },
                minWidth = 32.dp,
                minHeight = 32.dp,
            ) {
                Icon(
                    painter = rememberSymbolPainter(
                        if (copied) MiuixIcons.Symbol.Ok else MiuixIcons.Symbol.Copy,
                    ),
                    contentDescription = if (copied) "已复制" else "复制源码",
                    modifier = Modifier.size(14.dp),
                    tint = if (copied) MiuixTheme.colorScheme.primary else style.secondaryColor,
                )
            }
            if (!isStreamingOpen && spec.code.isNotBlank()) {
                IconButton(
                    onClick = { showFullscreen = true },
                    minWidth = 32.dp,
                    minHeight = 32.dp,
                ) {
                    Icon(
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.FullScreen),
                        contentDescription = "全屏查看",
                        modifier = Modifier.size(14.dp),
                        tint = MiuixTheme.colorScheme.primary,
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .background(style.subtleBorderColor),
        )

        if (showSource) {
            val codePalette = rememberCodeHighlightPalette(style.isDark)
            val highlighted = remember(spec.code, codePalette) {
                CodeSyntaxHighlighter.highlight(spec.code, "mermaid", codePalette)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 11.dp),
            ) {
                Text(
                    text = highlighted,
                    style = style.code,
                    softWrap = false,
                )
            }
        } else {
            val previewRows = remember(spec.code) {
                spec.code.lineSequence()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && !it.startsWith("%%") }
                    .take(4)
                    .toList()
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (isStreamingOpen) {
                            "正在生成图表…"
                        } else {
                            "$kindLabel · 约 ${spec.nodeCountHint} 个节点"
                        },
                        style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.5.sp),
                        color = style.secondaryColor,
                    )
                    if (!isStreamingOpen && spec.code.isNotBlank()) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    MiuixTheme.colorScheme.primary.copy(alpha = if (style.isDark) 0.16f else 0.10f),
                                )
                                .border(
                                    width = 0.5.dp,
                                    color = MiuixTheme.colorScheme.primary.copy(alpha = 0.28f),
                                    shape = CircleShape,
                                )
                                .clickable { showFullscreen = true }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                painter = rememberSymbolPainter(MiuixIcons.Symbol.FullScreen),
                                contentDescription = null,
                                modifier = Modifier.size(12.dp),
                                tint = MiuixTheme.colorScheme.primary,
                            )
                            Text(
                                text = "渲染图表",
                                style = MiuixTheme.textStyles.footnote2.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = MiuixTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                if (previewRows.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(style.quoteBackground)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        previewRows.forEach { line ->
                            Text(
                                text = line,
                                style = style.code.copy(fontSize = 11.5.sp, lineHeight = 17.sp),
                                color = style.secondaryColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showFullscreen) {
        MermaidFullscreenDialog(
            spec = spec,
            isDark = style.isDark,
            onDismiss = { showFullscreen = false },
        )
    }
}
