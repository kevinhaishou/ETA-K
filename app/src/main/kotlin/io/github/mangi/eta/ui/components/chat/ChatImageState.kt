package io.github.mangi.eta.ui.components.chat

import android.content.ContentUris
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import android.util.Base64
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.core.AndroidAgentLogger
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 聊天富内容图片解码。
 *
 * 从 Eta Flat 迁移，作为 rich block（图集 / 视频封面 / 文档卡片 / Mermaid 预览）的图片层。
 * 行为要点：
 * - `data:image/...;base64,...` 同步命中 LRU 缓存，避免预览图首帧闪烁；
 * - 网络图与本地原图在 IO 线程按 maxDimensionPx 采样解码，避免主线程卡顿与 OOM；
 * - 读不到路径时依次回退 MediaStore 与 Root 复制到私有缓存。
 */

/** 解码结果三态，供 UI 决定占位、显示还是错误。 */
internal sealed interface ChatImageLoadState {
    data object Loading : ChatImageLoadState
    data class Loaded(val bitmap: ImageBitmap) : ChatImageLoadState
    data object Failed : ChatImageLoadState
}

/** 48MB 位图 LRU，按实际像素字节计费而不是条目数。 */
private val chatImageBitmapCache = object : LruCache<String, ImageBitmap>(48 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap): Int =
        (value.width * value.height * 4).coerceAtLeast(1)
}

@Composable
internal fun rememberChatImageBitmap(
    source: String,
    maxDimensionPx: Int = 1600,
    referer: String? = null,
    fallbackUrl: String? = null,
): ImageBitmap? =
    (rememberChatImageState(
        source = source,
        maxDimensionPx = maxDimensionPx,
        referer = referer,
        fallbackUrl = fallbackUrl,
    ) as? ChatImageLoadState.Loaded)?.bitmap

@Composable
internal fun rememberDataUrlBitmap(dataUrl: String): ImageBitmap? =
    rememberChatImageBitmap(source = dataUrl, maxDimensionPx = 1600)

@Composable
internal fun rememberChatImageState(
    source: String,
    maxDimensionPx: Int = 1600,
    retryNonce: Int = 0,
    referer: String? = null,
    fallbackUrl: String? = null,
): ChatImageLoadState {
    val cacheKey = remember(source, maxDimensionPx, referer, fallbackUrl) {
        "$maxDimensionPx|$source|${referer.orEmpty()}|${fallbackUrl.orEmpty()}"
    }
    val initialState = remember(cacheKey, retryNonce) {
        if (source.isBlank()) {
            ChatImageLoadState.Failed
        } else if (retryNonce == 0) {
            val cached = chatImageBitmapCache.get(cacheKey)
                ?: if (source.startsWith("data:", ignoreCase = true)) {
                    decodeDataUrlBitmap(source)?.also { chatImageBitmapCache.put(cacheKey, it) }
                } else {
                    null
                }
            when {
                cached != null -> ChatImageLoadState.Loaded(cached)
                source.startsWith("data:", ignoreCase = true) -> ChatImageLoadState.Failed
                else -> ChatImageLoadState.Loading
            }
        } else {
            if (source.startsWith("data:", ignoreCase = true)) {
                decodeDataUrlBitmap(source)?.let {
                    chatImageBitmapCache.put(cacheKey, it)
                    ChatImageLoadState.Loaded(it)
                } ?: ChatImageLoadState.Failed
            } else {
                ChatImageLoadState.Loading
            }
        }
    }
    var state by remember(cacheKey, retryNonce) { mutableStateOf(initialState) }
    val appContext = LocalContext.current.applicationContext
    LaunchedEffect(cacheKey, retryNonce) {
        if (state !is ChatImageLoadState.Loading) return@LaunchedEffect
        val decoded = if (ChatNetworkImageLoader.isHttpUrl(source)) {
            ChatNetworkImageLoader.loadBitmap(
                context = appContext,
                url = source,
                maxDimensionPx = maxDimensionPx,
                forceRefresh = retryNonce > 0,
                referer = referer,
                fallbackUrl = fallbackUrl,
            )
        } else {
            withContext(Dispatchers.IO) {
                decodeLocalFileBitmap(appContext, source, maxDimensionPx)
            }
        }
        state = if (decoded != null) {
            chatImageBitmapCache.put(cacheKey, decoded)
            ChatImageLoadState.Loaded(decoded)
        } else {
            ChatImageLoadState.Failed
        }
    }
    return state
}

internal fun decodeDataUrlBitmap(dataUrl: String): ImageBitmap? {
    val base64 = dataUrl.substringAfter("base64,", "")
    if (base64.isBlank()) return null
    return runCatching {
        val bytes = Base64.decode(base64, Base64.NO_WRAP)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}

private fun decodeLocalFileBitmap(
    context: Context,
    source: String,
    maxDimensionPx: Int,
): ImageBitmap? {
    val trimmed = source.trim()
    if (trimmed.isEmpty()) return null
    val limit = maxDimensionPx.coerceAtLeast(256)

    if (trimmed.startsWith("content://", ignoreCase = true)) {
        return decodeContentUriBitmap(context, Uri.parse(trimmed), limit)
    }

    val cleanPath = trimmed.removePrefix("file://").trim()
    val file = File(cleanPath)
    if (file.isFile && file.canRead()) {
        ChatNetworkImageLoader.decodeSampledFile(file, limit)?.let { return it }
    }

    // 若缺少直接文件系统读取权限，尝试通过 MediaStore 按 _data 路径查询并解码
    decodeViaMediaStorePath(context, cleanPath, limit)?.let { return it }

    // 若已授予 Root，将外部可读小图安全复制到 App 私有缓存再解码
    if (RootAccess.isGranted && cleanPath.startsWith("/")) {
        decodeViaRootCachedCopy(context, cleanPath, limit)?.let { return it }
    }
    return null
}

private fun decodeContentUriBitmap(context: Context, uri: Uri, maxDimensionPx: Int): ImageBitmap? =
    runCatching {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            if (w > maxDimensionPx || h > maxDimensionPx) {
                val scale = minOf(
                    maxDimensionPx.toFloat() / w.coerceAtLeast(1),
                    maxDimensionPx.toFloat() / h.coerceAtLeast(1),
                )
                decoder.setTargetSize(
                    (w * scale).toInt().coerceAtLeast(1),
                    (h * scale).toInt().coerceAtLeast(1),
                )
            }
        }.asImageBitmap()
    }.getOrNull()

private fun decodeViaMediaStorePath(
    context: Context,
    path: String,
    maxDimensionPx: Int,
): ImageBitmap? = runCatching {
    val projection = arrayOf(MediaStore.Images.Media._ID)
    val selection = "${MediaStore.Images.Media.DATA} = ?"
    context.contentResolver.query(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        projection,
        selection,
        arrayOf(path),
        null,
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            val id = cursor.getLong(0)
            val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
            return@runCatching decodeContentUriBitmap(context, uri, maxDimensionPx)
        }
    }
    null
}.getOrNull()

private fun decodeViaRootCachedCopy(
    context: Context,
    path: String,
    maxDimensionPx: Int,
): ImageBitmap? = runCatching {
    val cacheDir = File(context.cacheDir, "chat_local_images").apply { mkdirs() }
    val cachedFile = File(cacheDir, ChatNetworkImageLoader.sha256Hex(path))
    if (cachedFile.isFile && cachedFile.length() > 0L) {
        ChatNetworkImageLoader.decodeSampledFile(cachedFile, maxDimensionPx)?.let { return@runCatching it }
        cachedFile.delete()
    }
    val quotedPath = "'" + path.replace("'", "'\"'\"'") + "'"
    val quotedOut = "'" + cachedFile.absolutePath.replace("'", "'\"'\"'") + "'"
    val result = BoundedRootCommandExecutor(AndroidAgentLogger).use { exec ->
        exec.execute(
            "test -f $quotedPath && size=$(stat -c %s $quotedPath 2>/dev/null || wc -c < $quotedPath) && " +
                "[ \"\${size:-0}\" -gt 0 ] && [ \"\${size:-0}\" -le 16777216 ] && cp $quotedPath $quotedOut && chmod 644 $quotedOut",
            timeoutMillis = 4_000L,
        )
    }
    if (!result.ok || !cachedFile.isFile) {
        cachedFile.delete()
        return@runCatching null
    }
    ChatNetworkImageLoader.decodeSampledFile(cachedFile, maxDimensionPx)
}.getOrNull()
