package io.github.mangi.eta.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import io.github.mangi.eta.ui.components.chat.ChatImageLoadState

/**
 * 聊天图片解码的包级转发。
 *
 * 实现已迁到 [io.github.mangi.eta.ui.components.chat]（随 rich 子系统一起引入），
 * 但历史调用方（输入栏、工具活动、生图卡片与画廊）都在 `components` 包里，
 * 原先直接同包引用。这里保留一层薄转发，避免为了改 import 去动一堆无关文件，
 * 同时让新代码统一从 chat 包引用。
 */

@Composable
internal fun rememberChatImageBitmap(
    source: String,
    maxDimensionPx: Int = 1600,
    referer: String? = null,
    fallbackUrl: String? = null,
): ImageBitmap? = io.github.mangi.eta.ui.components.chat.rememberChatImageBitmap(
    source = source,
    maxDimensionPx = maxDimensionPx,
    referer = referer,
    fallbackUrl = fallbackUrl,
)

@Composable
internal fun rememberDataUrlBitmap(dataUrl: String): ImageBitmap? =
    io.github.mangi.eta.ui.components.chat.rememberDataUrlBitmap(dataUrl)

@Composable
internal fun rememberChatImageState(
    source: String,
    maxDimensionPx: Int = 1600,
    retryNonce: Int = 0,
    referer: String? = null,
    fallbackUrl: String? = null,
): ChatImageLoadState = io.github.mangi.eta.ui.components.chat.rememberChatImageState(
    source = source,
    maxDimensionPx = maxDimensionPx,
    retryNonce = retryNonce,
    referer = referer,
    fallbackUrl = fallbackUrl,
)

internal fun decodeDataUrlBitmap(dataUrl: String): ImageBitmap? =
    io.github.mangi.eta.ui.components.chat.decodeDataUrlBitmap(dataUrl)
