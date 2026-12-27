package io.github.mangi.eta.ui.components.chat

import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 网络图片加载（支持防盗链 Referer）。
 *
 * 聊天里的图片来自第三方站点，部分站点（Pixiv 的 i.pximg.net 最典型）只认
 * 特定 Referer，缺了就返回 403。这里按 url+referer 组合做进程内缓存，
 * 抓取在 IO 线程完成，失败返回 null 由 UI 兜底。
 */
internal object ChatNetworkImageLoader {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val cache = ConcurrentHashMap<String, ImageBitmap>()

    fun cached(url: String, referer: String?): ImageBitmap? = cache[cacheKey(url, referer)]

    suspend fun load(url: String, referer: String?, maxDimensionPx: Int = 1600): ImageBitmap? {
        if (url.isBlank()) return null
        val key = cacheKey(url, referer)
        cache[key]?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val builder = Request.Builder()
                    .url(url)
                    .header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
                    )
                if (!referer.isNullOrBlank()) builder.header("Referer", referer)
                client.newCall(builder.build()).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val bytes = response.body?.bytes() ?: return@use null
                    decodeScaled(bytes, maxDimensionPx)?.also { cache[key] = it }
                }
            }.getOrNull()
        }
    }

    private fun cacheKey(url: String, referer: String?): String = "${referer.orEmpty()}|$url"

    private fun decodeScaled(bytes: ByteArray, maxDimensionPx: Int): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null
        var sample = 1
        val limit = maxDimensionPx.coerceAtLeast(256)
        while ((w / sample) > limit || (h / sample) > limit) sample *= 2
        return runCatching {
            BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample },
            )?.asImageBitmap()
        }.getOrNull()
    }
}

/** 带 Referer 的远程图片：加载中返回 null，由调用方画占位。 */
@Composable
internal fun rememberNetworkImage(url: String, referer: String?, maxDimensionPx: Int = 1600): ImageBitmap? {
    var bitmap by remember(url, referer) {
        mutableStateOf(ChatNetworkImageLoader.cached(url, referer))
    }
    LaunchedEffect(url, referer) {
        if (bitmap != null || url.isBlank()) return@LaunchedEffect
        bitmap = ChatNetworkImageLoader.load(url, referer, maxDimensionPx)
    }
    return bitmap
}
