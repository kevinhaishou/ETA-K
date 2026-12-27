package io.github.mangi.eta.ui.components.chat

import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 气泡内的引言卡片：左侧一条主色竖线 + 署名 + 一到两行片段。
 *
 * 不做点击跳转——引用卡片本身是内容的一部分，点击会与「长按选择文字」冲突。
 */
@Composable
internal fun ChatQuoteBubble(
    quote: ChatQuote,
    assistantOverlay: Boolean,
    modifier: Modifier = Modifier,
) {
    val accent = MiuixTheme.colorScheme.primary
    val lineWidth = 2.5.dp
    val snippet = ChatQuoteCodec.flatten(
        quote.snippet,
        if (assistantOverlay) 120 else ChatQuoteSnippetMaxChars,
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .drawBehind {
                val w = lineWidth.toPx()
                drawRoundRect(
                    color = accent.copy(alpha = 0.62f),
                    topLeft = Offset.Zero,
                    size = Size(w, size.height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2f),
                )
            }
            .padding(start = 9.dp, end = 4.dp, top = 1.dp, bottom = 1.dp),
    ) {
        Text(
            text = stringResource(
                if (quote.fromUser) R.string.chat_quote_from_user else R.string.chat_quote_from_agent,
            ),
            style = MiuixTheme.textStyles.footnote2,
            fontWeight = FontWeight.Medium,
            color = accent.copy(alpha = 0.9f),
        )
        Text(
            text = snippet,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 1.dp),
        )
    }
}

/**
 * 输入框上方的待发送引用条。左侧主色竖线，右侧一个取消按钮。
 *
 * 宽度不受气泡最大宽度限制，跟随输入框自身宽度。
 */
@Composable
internal fun ChatQuoteComposerStrip(
    quote: ChatQuote,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = MiuixTheme.colorScheme.primary
    val lineWidth = 2.5.dp
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 34.dp)
            .clip(RoundedCornerShape(8.dp))
            .drawBehind {
                val w = lineWidth.toPx()
                drawRoundRect(
                    color = accent,
                    topLeft = Offset.Zero,
                    size = Size(w, size.height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2f),
                )
            }
            .padding(start = 10.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = stringResource(
                    if (quote.fromUser) R.string.chat_quote_from_user else R.string.chat_quote_from_agent,
                ),
                style = MiuixTheme.textStyles.footnote2,
                fontWeight = FontWeight.Medium,
                color = accent,
            )
            Text(
                text = ChatQuoteCodec.flatten(quote.snippet, 96),
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        QuoteStripClearButton(
            onClick = onClear,
            contentDescription = stringResource(R.string.chat_quote_clear),
        )
    }
}

/** 28dp 触控盒 + 13dp 图标，与输入框内其他紧凑操作手感对齐。 */
@Composable
private fun QuoteStripClearButton(
    onClick: () -> Unit,
    contentDescription: String,
) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = rememberSymbolPainter(MiuixIcons.Symbol.Close1),
            contentDescription = contentDescription,
            modifier = Modifier.size(13.dp),
            tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
        )
    }
}

/** 插件挂载面动作图标，与 ChatActionIcons.Plugin 同一形状，供引用类卡片复用。 */
internal val ChatPluginActionIcon: ImageVector = ChatActionIcons.Plugin

/** 引用入口按钮用的图标：一个带折角的引号气泡。 */
internal val ChatQuoteIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ChatQuote",
        defaultWidth = 16.dp,
        defaultHeight = 16.dp,
        viewportWidth = 16f,
        viewportHeight = 16f,
    )
        .path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = QuoteIconStroke,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            // 气泡外框，左下角留一个小尾巴
            moveTo(2.2f, 3.4f)
            horizontalLineTo(13.8f)
            quadTo(14.8f, 3.4f, 14.8f, 4.4f)
            verticalLineTo(10.6f)
            quadTo(14.8f, 11.6f, 13.8f, 11.6f)
            horizontalLineTo(5.6f)
            lineTo(3.0f, 13.9f)
            verticalLineTo(11.6f)
            horizontalLineTo(2.2f)
            quadTo(1.2f, 11.6f, 1.2f, 10.6f)
            verticalLineTo(4.4f)
            quadTo(1.2f, 3.4f, 2.2f, 3.4f)
            close()
        }
        .path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = QuoteIconStroke,
            strokeLineCap = StrokeCap.Round,
        ) {
            // 引号：两段短折线
            moveTo(5.6f, 6.1f)
            verticalLineTo(7.5f)
            horizontalLineTo(7.0f)
            moveTo(9.2f, 6.1f)
            verticalLineTo(7.5f)
            horizontalLineTo(10.6f)
        }
        .build()
}

private const val QuoteIconStroke = 1.35f

/** 动画规格集中一处，供引用条进出复用。 */
internal val ChatQuoteFadeSpec = tween<Float>(durationMillis = 150)
