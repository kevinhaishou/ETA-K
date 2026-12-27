package io.github.mangi.eta.ui.markdown.rich

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.ui.components.LocalChatImagePreviewer
import io.github.mangi.eta.ui.components.chat.rememberNetworkImage
import io.github.mangi.eta.ui.markdown.MarkdownStyle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * eta-gallery 图片画廊卡片。
 *
 * 模型输出 ```eta-gallery 围栏时渲染这里。图片来自第三方站点，必须带上
 * 解析出来的 referer 才能过防盗链（Pixiv 的 i.pximg.net 尤其严格）。
 *
 * Stack 布局横向滑动一图一屏宽，Grid 布局两列铺开；两者都限制最大高度，
 * 避免一次输出十几张把整条消息撑爆。
 */
@Composable
internal fun EtaImageGalleryCard(
    spec: ImageGridSpec,
    style: MarkdownStyle,
    modifier: Modifier = Modifier,
) {
    val stacked = spec.layout == ImageGalleryLayout.Stack
    val previewer = LocalChatImagePreviewer.current
    // 点任意一张进入全屏查看器，可左右滑动切换同组图片；referer 逐项透传以过防盗链。
    val urls = spec.items.map { it.url }
    val referers = spec.items.map { it.referer }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val title = spec.title
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.title2,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val subtitle = spec.subtitle
        val badge = spec.badge
        if (!subtitle.isNullOrBlank() || !badge.isNullOrBlank()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!badge.isNullOrBlank()) {
                    Text(
                        text = badge,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.primary,
                    )
                }
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (stacked) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(spec.items) { index, item ->
                    GalleryTile(
                        item = item,
                        stacked = true,
                        onClick = previewer?.let { viewer ->
                            {
                                viewer.open(
                                    images = urls,
                                    initialIndex = index,
                                    groupKey = urls,
                                    referers = referers,
                                )
                            }
                        },
                    )
                }
            }
        } else {
            // 两列网格：手写分块，避免额外引入 LazyVerticalGrid 与既有滚动容器冲突。
            spec.items.chunked(2).forEachIndexed { rowIndex, rowItems ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowItems.forEachIndexed { columnIndex, item ->
                        val index = rowIndex * 2 + columnIndex
                        Box(modifier = Modifier.weight(1f)) {
                            GalleryTile(
                                item = item,
                                stacked = false,
                                onClick = previewer?.let { viewer ->
                                    {
                                        viewer.open(
                                            images = urls,
                                            initialIndex = index,
                                            groupKey = urls,
                                            referers = referers,
                                        )
                                    }
                                },
                            )
                        }
                    }
                    if (rowItems.size == 1) Box(modifier = Modifier.weight(1f)) {}
                }
            }
        }

        if (spec.items.size == 8) {
            Text(
                text = "最多展示 8 张，可让模型继续检索下一页",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

@Composable
private fun GalleryTile(
    item: ImageGridItemSpec,
    stacked: Boolean,
    onClick: (() -> Unit)? = null,
) {
    val bitmap = rememberNetworkImage(item.url, item.referer)
    val fallback = item.fallbackUrl?.takeIf { it.isNotBlank() && it != item.url }
    val resolved = bitmap ?: fallback?.let { rememberNetworkImage(it, item.referer) }
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .then(if (stacked) Modifier.fillMaxWidth(0.82f) else Modifier.fillMaxWidth())
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.06f))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp, max = if (stacked) 320.dp else 200.dp)
                .aspectRatio(item.aspectRatio?.takeIf { it > 0.2f && it < 5f } ?: 0.75f),
            contentAlignment = Alignment.Center,
        ) {
            if (resolved != null) {
                Image(
                    bitmap = resolved,
                    contentDescription = item.title ?: item.caption,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(
                        item.aspectRatio?.takeIf { it > 0.2f && it < 5f } ?: 0.75f,
                    ),
                )
            } else {
                Text(
                    text = "图片加载中…",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        val label = item.title ?: item.caption
        if (!label.isNullOrBlank() || !item.author.isNullOrBlank() || !item.meta.isNullOrBlank()) {
            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                if (!label.isNullOrBlank()) {
                    Text(
                        text = label,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val sub = listOfNotNull(item.author?.takeIf { it.isNotBlank() }, item.meta?.takeIf { it.isNotBlank() })
                    .joinToString(" · ")
                if (sub.isNotBlank()) {
                    Text(
                        text = sub,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
