package io.github.mangi.eta.ui.components.chat.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Immutable
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 富内容卡片用的扁平色板。
 *
 * 从 Eta Flat 迁入，只保留 rich block 需要的颜色语义；不引入整套扁平外壳与壁纸适配，
 * 避免把聊天主界面重写一并带进来。
 */
@Immutable
internal data class FlatChatPalette(
    val isDark: Boolean,
    val pageBackground: Color,
    val surfaceElevated: Color,
    val surfaceMuted: Color,
    val borderSubtle: Color,
    val shadowColor: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accentBackground: Color,
    val accentForeground: Color,
    val disabledBackground: Color,
    val disabledForeground: Color,
)

@Composable
internal fun rememberFlatChatPalette(): FlatChatPalette {
    val colors = MiuixTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f
    val pureBlack = isDark && colors.surface == Color.Black
    return remember(isDark, pureBlack, colors.surface) {
        if (isDark) {
            FlatChatPalette(
                isDark = true,
                pageBackground = if (pureBlack) Color.Black else Color(0xFF121212),
                surfaceElevated = if (pureBlack) Color(0xFF18191C) else Color(0xFF1E1F22),
                surfaceMuted = if (pureBlack) Color(0xFF222328) else Color(0xFF26272B),
                borderSubtle = Color.White.copy(alpha = 0.10f),
                shadowColor = Color.Black.copy(alpha = 0.42f),
                textPrimary = Color(0xFFF2F2F2),
                textSecondary = Color(0xFF9A9AA6),
                accentBackground = Color(0xFFFFFFFF),
                accentForeground = Color(0xFF0D0D0D),
                disabledBackground = Color.White.copy(alpha = 0.08f),
                disabledForeground = Color.White.copy(alpha = 0.30f),
            )
        } else {
            FlatChatPalette(
                isDark = false,
                pageBackground = Color(0xFFFFFFFF),
                surfaceElevated = Color(0xFFFFFFFF),
                surfaceMuted = Color(0xFFF7F7F8),
                borderSubtle = Color.Black.copy(alpha = 0.08f),
                shadowColor = Color.Black.copy(alpha = 0.08f),
                textPrimary = Color(0xFF0D0D0D),
                textSecondary = Color(0xFF6E6E80),
                accentBackground = Color(0xFF0D0D0D),
                accentForeground = Color(0xFFFFFFFF),
                disabledBackground = Color.Black.copy(alpha = 0.06f),
                disabledForeground = Color.Black.copy(alpha = 0.28f),
            )
        }
    }
}

/**
 * 圆形图标按钮：rich 卡片（视频、图集、Mermaid 全屏）的通用操作按钮。
 *
 * 相对原版去掉了 [adaptToChatBackground]：那个参数是为了让按钮在自定义壁纸上半透明，
 * 依赖 ChatBackgroundSettings/ChatBackgroundType 整套壁纸模型；富内容卡片自身有底色，
 * 不需要跟随壁纸，因此这里用固定描边与阴影，行为更可预期。
 */
@Composable
internal fun FlatCircleIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    enabled: Boolean = true,
    contentDescription: String? = null,
    palette: FlatChatPalette = rememberFlatChatPalette(),
    content: @Composable BoxScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val elevation = if (palette.isDark) 2.dp else 4.dp
    val semanticsModifier = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .size(size)
            .shadow(
                elevation = elevation,
                shape = CircleShape,
                ambientColor = palette.shadowColor,
                spotColor = palette.shadowColor,
            )
            .clip(CircleShape)
            .background(palette.surfaceElevated, CircleShape)
            .border(0.5.dp, palette.borderSubtle, CircleShape)
            .then(semanticsModifier)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
        content = content,
    )
}
