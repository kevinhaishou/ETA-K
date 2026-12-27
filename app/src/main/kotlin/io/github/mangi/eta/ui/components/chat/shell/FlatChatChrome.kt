package io.github.mangi.eta.ui.components.chat.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.customization.CustomizationStore

/**
 * ETA-K 没有 eta-flat 的聊天背景模型（preset / cardAlpha / dimAlpha），
 * 这里退回「是否启用自定义壁纸」这一个布尔量：有壁纸时给半透明，无壁纸纯色。
 */
internal fun resolveFlatChromeFillAlpha(
    hasCustomBackground: Boolean,
    isDark: Boolean,
): Float = if (!hasCustomBackground) 1f else if (isDark) 0.72f else 0.78f

internal fun resolveFlatInputFillAlpha(
    hasCustomBackground: Boolean,
    isDark: Boolean,
): Float = if (!hasCustomBackground) 1f else if (isDark) 0.84f else 0.88f

internal fun resolveFlatChromeBorderBrush(
    palette: FlatChatPalette,
    hasCustomBg: Boolean,
): Brush {
    if (!hasCustomBg) {
        return Brush.verticalGradient(listOf(palette.borderSubtle, palette.borderSubtle))
    }
    return Brush.verticalGradient(
        0f to Color.White.copy(alpha = if (palette.isDark) 0.24f else 0.78f),
        0.5f to Color.White.copy(alpha = if (palette.isDark) 0.08f else 0.24f),
        1f to if (palette.isDark) Color.White.copy(alpha = 0.04f) else Color.Black.copy(alpha = 0.07f),
    )
}

/**
 * 极简扁平圆形操作钮：无壁纸时纯色底 + 轻柔弥散阴影；启用聊天壁纸且开启自适应时
 * 自动切换为联动壁纸透明度的轻透底色 + 顶部高光渐变描边，去掉“白贴纸”突兀感。
 */
@Composable
internal fun FlatCircleIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    enabled: Boolean = true,
    adaptToChatBackground: Boolean = false,
    contentDescription: String? = null,
    palette: FlatChatPalette = rememberFlatChatPalette(),
    content: @Composable BoxScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val hasCustomBackground = CustomizationStore.hasWallpaper() &&
        CustomizationStore.wallpaperEnabled()
    val useAdaptiveSurface = adaptToChatBackground && hasCustomBackground
    val fillColor = if (useAdaptiveSurface) {
        palette.surfaceElevated.copy(alpha = resolveFlatChromeFillAlpha(true, palette.isDark))
    } else {
        palette.surfaceElevated
    }
    val elevation = when {
        useAdaptiveSurface && palette.isDark -> 1.dp
        useAdaptiveSurface -> 1.5.dp
        palette.isDark -> 2.dp
        else -> 4.dp
    }
    val shadowColor = if (useAdaptiveSurface) {
        palette.shadowColor.copy(alpha = palette.shadowColor.alpha * 0.5f)
    } else {
        palette.shadowColor
    }
    val semanticsModifier = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else {
        Modifier
    }
    val borderModifier = if (useAdaptiveSurface) {
        Modifier.border(0.75.dp, resolveFlatChromeBorderBrush(palette, hasCustomBg = true), CircleShape)
    } else {
        Modifier.border(0.5.dp, palette.borderSubtle, CircleShape)
    }
    Box(
        modifier = modifier
            .size(size)
            .shadow(
                elevation = elevation,
                shape = CircleShape,
                ambientColor = shadowColor,
                spotColor = shadowColor,
            )
            .clip(CircleShape)
            .background(fillColor, CircleShape)
            .then(borderModifier)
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
