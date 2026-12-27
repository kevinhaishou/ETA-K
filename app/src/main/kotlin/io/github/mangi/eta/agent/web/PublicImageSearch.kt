package io.github.mangi.eta.agent.web

import android.webkit.CookieManager
import java.net.URLEncoder
import java.util.Locale
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import org.jsoup.Jsoup

internal data class ImageSearchItem(
    val title: String,
    val url: String,
    val fallbackUrl: String? = null,
    val sourceSite: String? = null,
    val sourceUrl: String? = null,
    val referer: String? = null,
    val author: String? = null,
    val meta: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val aspectRatio: Float? = null,
)

internal data class ImageSearchPage(
    val provider: String,
    val searchUrl: String,
    val results: List<ImageSearchItem>,
    val limited: Boolean,
    /** 解析诊断：仅在结果为空时回传给调用方，帮助区分“站点返回空页”和“页面结构变了”。 */
    val diagnostics: Map<String, String> = emptyMap(),
)

/**
 * 公共网页图片检索与 Pixiv 登录后优先通道。
 *
 * 默认使用国内直连可用的 Bing 图片公开检索页解析结构化图片元信息；
 * 当用户明确搜索 Pixiv 且本地内置浏览器已登录 Pixiv 时，优先拉取作品与画师热度信息，
 * 失败或未登录时平滑回退到公开网页搜图。
 */
internal object PublicImageSearch {
    const val PROVIDER_BING = "bing_images"
    const val PROVIDER_PIXIV = "pixiv_web"
    // cn.bing.com 在部分网络下整域名不可达（DNS 正常、TCP 能连，但 TLS 握手被对端
    // 掐断，SSL_ERROR_SYSCALL）；www.bing.com 同区域可达。两者结果一致，优先用可达的。
    private const val BING_ENDPOINT = "https://www.bing.com/images/search"

    // 分片结果端点只返回结果卡片本身，体积约为整页的 1/5，也不依赖整页首屏脚本；
    // 整页在匿名请求下会间歇降级成只有十几个结果的精简版，因此优先走这里。
    // 分片端点在匿名请求下会退化成只含 script 标签的空壳（约 900 字节、无 murl），
    // 因此它只作为加速路径，空结果时由 searchBing 回退到完整图片页。
    private const val BING_ASYNC_ENDPOINT = "https://www.bing.com/images/async"
    private const val MAX_QUERY_CHARS = 500
    private const val MAX_HTML_CHARS = 1_500_000
    private const val ANTI_BOT_CHALLENGE_MAX_CHARS = 4_000

    fun search(
        transport: WebHttpTransport,
        query: String,
        maxResults: Int = 6,
        source: String = "web",
        ensureActive: () -> Unit = {},
        cookieProvider: (String) -> String? = ::defaultCookieProvider,
    ): ImageSearchPage {
        val cleanQuery = validateQuery(query)
        val limit = maxResults.coerceIn(1, 10)
        val normalizedSource = source.trim().lowercase(Locale.ROOT)

        if (normalizedSource == "pixiv") {
            val cookie = runCatching { cookieProvider("https://www.pixiv.net/") }.getOrNull().orEmpty()
            if (cookie.contains("PHPSESSID=", ignoreCase = true)) {
                runCatching {
                    searchPixivWithCookie(
                        transport = transport,
                        query = cleanQuery,
                        limit = limit,
                        cookie = cookie,
                        ensureActive = ensureActive,
                    )
                }.getOrNull()?.takeIf { it.results.isNotEmpty() }?.let { return it }
            }
        }

        val effectiveQuery = when {
            normalizedSource == "pixiv" -> "site:pixiv.net $cleanQuery"
            normalizedSource.startsWith("site:") && normalizedSource.length > 5 -> "$normalizedSource $cleanQuery"
            else -> cleanQuery
        }
        val bingPage = searchBing(
            transport = transport,
            query = effectiveQuery,
            limit = limit,
            ensureActive = ensureActive,
        )
        if (bingPage.results.isNotEmpty() && looksRelevant(bingPage, cleanQuery)) return bingPage
        // Bing 结果与查询词对不上（反爬精简页会塞进无关卡片）。与其把脏数据交给
        // 模型让它自己判断"图不相关"，这里直接降级到登录态 Pixiv 通道。
        if (normalizedSource != "pixiv") {
            val cookie = runCatching { cookieProvider("https://www.pixiv.net/") }.getOrNull().orEmpty()
            if (cookie.contains("PHPSESSID=", ignoreCase = true)) {
                runCatching {
                    searchPixivWithCookie(
                        transport = transport,
                        query = cleanQuery,
                        limit = limit,
                        cookie = cookie,
                        ensureActive = ensureActive,
                    )
                }.getOrNull()?.takeIf { it.results.isNotEmpty() && looksRelevant(it, cleanQuery) }
                    ?.let { return it }
            }
        }
        return bingPage
    }

    /**
     * 结果相关性自检。
     *
     * 反爬精简页会把无关卡片混进结果，表现为"搜小猫咪却返回水管打压、校徽"。这里
     * 用标题/来源站点是否包含查询词中的任一实词做粗筛，命中一条即认为通道可用，
     * 避免因为个别噪声把整页判死。
     */
    private fun looksRelevant(page: ImageSearchPage, query: String): Boolean {
        val tokens = query.split(' ', '，', ',', '、')
            .map { it.trim() }
            .filter { it.length >= 2 }
            .ifEmpty { listOf(query.trim()) }
        if (tokens.isEmpty()) return true
        return page.results.any { item ->
            val haystack = listOfNotNull(item.title, item.sourceSite, item.sourceUrl, item.author)
                .joinToString(" ")
                .lowercase(Locale.ROOT)
            tokens.any { token -> haystack.contains(token.lowercase(Locale.ROOT)) }
        }
    }

    internal fun searchBing(
        transport: WebHttpTransport,
        query: String,
        limit: Int,
        ensureActive: () -> Unit,
    ): ImageSearchPage {
        // 先试分片端点：命中就省掉一次大页面请求，也不会踩整页降级。
        val asyncPage = runCatching {
            searchBingEndpoint(
                transport = transport,
                url = bingAsyncUrl(query, limit),
                limit = limit,
                ensureActive = ensureActive,
            )
        }
        ensureActive()
        asyncPage.getOrNull()?.takeIf { it.results.size >= limit }?.let { return it }

        val fullPage = runCatching {
            searchBingEndpoint(
                transport = transport,
                url = bingSearchUrl(query),
                limit = limit,
                ensureActive = ensureActive,
            )
        }
        ensureActive()
        fullPage.getOrNull()?.takeIf { it.results.isNotEmpty() }?.let { return it }
        asyncPage.getOrNull()?.takeIf { it.results.isNotEmpty() }?.let { return it }

        // 两条通道都没结果时，优先抛真实错误；都没有错误说明站点确实返回了空页。
        val failure = fullPage.exceptionOrNull() ?: asyncPage.exceptionOrNull()
        if (failure != null) throw failure

        // 两条通道都空：把各自的现场都带回去，否则无法判断是频控、降级还是结构变化。
        val merged = LinkedHashMap<String, String>()
        asyncPage.getOrNull()?.diagnostics?.forEach { (key, value) -> merged["async_$key"] = value }
        asyncPage.exceptionOrNull()?.let { merged["async_error"] = it.message.orEmpty().take(160) }
        fullPage.getOrNull()?.diagnostics?.forEach { (key, value) -> merged["full_$key"] = value }
        fullPage.exceptionOrNull()?.let { merged["full_error"] = it.message.orEmpty().take(160) }
        return (fullPage.getOrNull() ?: asyncPage.getOrThrow()).copy(diagnostics = merged)
    }

    private fun searchBingEndpoint(
        transport: WebHttpTransport,
        url: String,
        limit: Int,
        ensureActive: () -> Unit,
    ): ImageSearchPage {
        // Bing 对 Android Conscrypt + HTTP/2 的组合会下发反爬挑战页（正文只有
        // <script src="/rp/...gz.js">），而同一请求退回 HTTP/1.1 就能正常返回；
        // 不同 UA 又分别对应完整页 / 挑战页 / 精简页。因此协议与 UA 一起参与试探，
        // 取第一个真正含结果卡片的响应。
        var lastEmpty: ImageSearchPage? = null
        var lastError: WebRequestException? = null
        for (http1Only in listOf(true)) {  // 4.0.2 WebTransport 不再支持 http1Only 开关，只保留单次 UA 试探
            for (ua in USER_AGENTS) {
                ensureActive()
                val response = runCatching {
                    transport.request(
                        rawUrl = url,
                        headers = mapOf(
                            "User-Agent" to ua,
                            "Accept-Language" to "zh-CN,zh;q=0.9,en;q=0.8",
                        ),
                        maxBytes = MAX_HTML_CHARS,
                        // Bing 对 Android Conscrypt + HTTP/2 会下发挑战页/精简页，
                        // 结果卡片与查询词对不上；退回 HTTP/1.1 拿完整结果页。
                        forceHttp1 = true,
                    )
                }.getOrElse { failure ->
                    if (failure is WebRequestException) lastError = failure
                    null
                } ?: continue
                if (response.status == 429) {
                    throw WebRequestException("SEARCH_RATE_LIMITED", "图片搜索站点暂时限制请求，请稍后重试", 429)
                }
                if (response.status !in 200..299) {
                    throw WebRequestException("WEB_HTTP_ERROR", "图片搜索请求失败（HTTP ${response.status}）", response.status)
                }
                val html = WebResponseDecoder.decode(response).text
                val page = parseBingImagesHtml(html, response.finalUrl, limit, ensureActive)
                if (page.results.isNotEmpty()) return page
                if (lastEmpty == null) lastEmpty = page
            }
        }
        lastEmpty?.let { return it }
        lastError?.let { throw it }
        throw WebRequestException("WEB_HTTP_ERROR", "图片搜索未返回可解析内容")
    }

    internal fun bingSearchUrl(query: String): String {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        return "$BING_ENDPOINT?q=$encoded&first=1&FORM=HDRSC2"
    }

    internal fun bingAsyncUrl(query: String, count: Int): String {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        // 多要一倍，去掉重复与无效项后仍能满足调用方的条数要求。
        val want = (count * 2).coerceIn(20, 60)
        return "$BING_ASYNC_ENDPOINT?q=$encoded&first=1&count=$want&mkt=zh-CN&FORM=HDRSC2"
    }

    internal fun parseBingImagesHtml(
        html: String,
        finalUrl: String,
        maxResults: Int = 6,
        ensureActive: () -> Unit = {},
    ): ImageSearchPage {
        ensureActive()
        val doc = Jsoup.parse(html.take(MAX_HTML_CHARS), finalUrl)
        val items = mutableListOf<ImageSearchItem>()
        val seenUrls = hashSetOf<String>()

        val anchors = doc.select("a.iusc[m], a[m]")
        for (anchor in anchors) {
            ensureActive()
            if (items.size >= maxResults) break
            val mRaw = anchor.attr("m").ifBlank { anchor.attr("data-m") }.trim()
            if (mRaw.isEmpty()) continue
            val mJson = runCatching { JSONObject(mRaw) }.getOrNull() ?: continue
            val murl = sanitizeHttpUrl(mJson.optString("murl"))
            val turl = sanitizeHttpUrl(mJson.optString("turl"))
            val primaryUrl = murl ?: turl ?: continue
            if (!seenUrls.add(primaryUrl)) continue

            val fallbackUrl = if (murl != null && turl != null && turl != murl) turl else null
            val purl = sanitizeHttpUrl(mJson.optString("purl"))
            val rawTitle = mJson.optString("t").trim().ifBlank {
                anchor.selectFirst("img")?.attr("alt")?.trim().orEmpty()
            }.ifBlank { "Web Image" }.take(180)

            // 只有 mad 携带原图尺寸；img 上的 width/height 是缩略图外框（如 214×180），
            // 拿它当原图比例会把竖图算成横图，因此宁可不给尺寸也不给错尺寸。
            val madJson = anchor.attr("mad").takeIf { it.isNotBlank() }
                ?.let { runCatching { JSONObject(it) }.getOrNull() }
            val width = madJson?.optInt("w", 0)?.takeIf { it > 0 }
            val height = madJson?.optInt("h", 0)?.takeIf { it > 0 }
            val ratio = if (width != null && height != null) {
                (width.toFloat() / height.toFloat()).coerceIn(0.35f, 3.0f)
            } else {
                null
            }
            val sourceHost = (purl ?: primaryUrl).toHttpUrlOrNull()?.host?.removePrefix("www.")
            val referer = inferReferer(primaryUrl, purl)

            items += ImageSearchItem(
                title = rawTitle,
                url = primaryUrl,
                fallbackUrl = fallbackUrl,
                sourceSite = sourceHost,
                sourceUrl = purl,
                referer = referer,
                meta = sourceHost,
                width = width,
                height = height,
                aspectRatio = ratio,
            )
        }

        // 兜底：部分精简页面只输出带 src 的缩略图 img.mimg
        if (items.isEmpty()) {
            for (img in doc.select("img.mimg[src], img.mimg[data-src]")) {
                ensureActive()
                if (items.size >= maxResults) break
                val src = sanitizeHttpUrl(img.attr("data-src").ifBlank { img.attr("src") }) ?: continue
                if (!seenUrls.add(src)) continue
                val alt = img.attr("alt").trim().ifBlank { "Web Image" }.take(180)
                val host = src.toHttpUrlOrNull()?.host?.removePrefix("www.")
                items += ImageSearchItem(
                    title = alt,
                    url = src,
                    sourceSite = host,
                    referer = inferReferer(src, null),
                    meta = host,
                )
            }
        }

        return ImageSearchPage(
            provider = PROVIDER_BING,
            searchUrl = finalUrl,
            results = items,
            limited = anchors.size > maxResults,
            diagnostics = if (items.isEmpty()) {
                mapOf(
                    "html_chars" to html.length.toString(),
                    "anchor_count" to anchors.size.toString(),
                    "has_iusc" to html.contains("\"iusc\"").toString(),
                    "has_murl" to html.contains("murl").toString(),
                    "challenge" to isAntiBotChallenge(html).toString(),
                    "head" to html.take(160).replace('\n', ' '),
                )
            } else {
                emptyMap()
            },
        )
    }

    /** Bing 反爬挑战页：正文极短且只挂一个 /rp/ 下的脚本，没有可见内容。 */
    internal fun isAntiBotChallenge(html: String): Boolean =
        html.length < ANTI_BOT_CHALLENGE_MAX_CHARS && html.contains("/rp/") && !html.contains("\"iusc\"")

    private fun searchPixivWithCookie(
        transport: WebHttpTransport,
        query: String,
        limit: Int,
        cookie: String,
        ensureActive: () -> Unit,
    ): ImageSearchPage {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val headers = mapOf(
            "User-Agent" to DESKTOP_UA,
            "Referer" to "https://www.pixiv.net/",
            "Cookie" to cookie,
            "Accept" to "application/json",
        )
        val popularUrl = "https://www.pixiv.net/ajax/search/artworks/$encoded?word=$encoded&order=popular_d&mode=all&p=1&s_mode=s_tag&type=all"
        var resp = transport.request(rawUrl = popularUrl, headers = headers, maxBytes = MAX_HTML_CHARS)
        if (resp.status == 403 || resp.status == 400) {
            val defaultUrl = "https://www.pixiv.net/ajax/search/artworks/$encoded?word=$encoded&order=date_d&mode=all&p=1&s_mode=s_tag&type=all"
            resp = transport.request(rawUrl = defaultUrl, headers = headers, maxBytes = MAX_HTML_CHARS)
        }
        if (resp.status !in 200..299) {
            throw WebRequestException("PIXIV_HTTP_ERROR", "Pixiv 搜索请求失败（HTTP ${resp.status}）", resp.status)
        }
        val text = WebResponseDecoder.decode(resp).text
        return parsePixivSearchJson(text, resp.finalUrl, limit, ensureActive)
    }

    internal fun parsePixivSearchJson(
        rawJson: String,
        searchUrl: String,
        maxResults: Int = 6,
        ensureActive: () -> Unit = {},
    ): ImageSearchPage {
        ensureActive()
        val root = JSONObject(rawJson)
        if (root.optBoolean("error", false)) {
            throw WebSearchException("PIXIV_API_ERROR", root.optString("message").ifBlank { "Pixiv 返回错误" })
        }
        val body = root.optJSONObject("body") ?: return ImageSearchPage(PROVIDER_PIXIV, searchUrl, emptyList(), false)
        val container = body.optJSONObject("illustManga") ?: body.optJSONObject("illust")
        val data = container?.optJSONArray("data") ?: return ImageSearchPage(PROVIDER_PIXIV, searchUrl, emptyList(), false)

        val items = mutableListOf<ImageSearchItem>()
        for (i in 0 until data.length()) {
            ensureActive()
            if (items.size >= maxResults) break
            val obj = data.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            val thumbUrl = sanitizeHttpUrl(obj.optString("url")) ?: continue
            val urlsObj = obj.optJSONObject("urls")
            val regularUrl = sanitizeHttpUrl(urlsObj?.optString("regular"))
            val masterUrl = regularUrl ?: upgradePixivThumbToMaster(thumbUrl)
            val fallbackUrl = if (masterUrl != thumbUrl) thumbUrl else null
            val title = obj.optString("title").trim().ifBlank { "Pixiv #$id" }.take(180)
            val author = obj.optString("userName").trim().takeIf { it.isNotEmpty() }
            val bookmarks = obj.optInt("bookmarkCount", -1)
            val meta = if (bookmarks > 0) "♥ ${formatCompactCount(bookmarks)}" else "Pixiv"
            val w = obj.optInt("width", 0).takeIf { it > 0 }
            val h = obj.optInt("height", 0).takeIf { it > 0 }
            val ratio = if (w != null && h != null) (w.toFloat() / h.toFloat()).coerceIn(0.35f, 3.0f) else null

            items += ImageSearchItem(
                title = title,
                url = masterUrl,
                fallbackUrl = fallbackUrl,
                sourceSite = "pixiv.net",
                sourceUrl = if (id.isNotEmpty()) "https://www.pixiv.net/artworks/$id" else null,
                referer = "https://www.pixiv.net/",
                author = author,
                meta = meta,
                width = w,
                height = h,
                aspectRatio = ratio,
            )
        }
        return ImageSearchPage(
            provider = PROVIDER_PIXIV,
            searchUrl = searchUrl,
            results = items,
            limited = data.length() > maxResults,
        )
    }

    private fun upgradePixivThumbToMaster(thumbUrl: String): String {
        val replaced = thumbUrl
            .replace(Regex("""/c/\d+x\d+[^/]*/img-master/"""), "/img-master/")
            .replace(Regex("""_square1200(\.\w+)$"""), "_master1200$1")
            .replace(Regex("""_custom1200(\.\w+)$"""), "_master1200$1")
        return replaced
    }

    private fun formatCompactCount(count: Int): String = when {
        count >= 10_000 -> String.format(Locale.US, "%.1fw", count / 10_000f)
        count >= 1_000 -> String.format(Locale.US, "%.1fk", count / 1_000f)
        else -> count.toString()
    }

    internal fun inferReferer(imageUrl: String, pageUrl: String?): String? {
        val host = imageUrl.toHttpUrlOrNull()?.host?.lowercase(Locale.ROOT).orEmpty()
        return when {
            host.endsWith("pximg.net") || host.endsWith("pixiv.net") -> "https://www.pixiv.net/"
            host.endsWith("xhscdn.com") || host.endsWith("xiaohongshu.com") -> "https://www.xiaohongshu.com/"
            host.endsWith("hdslb.com") || host.endsWith("bilibili.com") -> "https://www.bilibili.com/"
            host.endsWith("sinaimg.cn") || host.endsWith("weibo.com") -> "https://weibo.com/"
            host.endsWith("zhimg.com") || host.endsWith("zhihu.com") -> "https://www.zhihu.com/"
            host.endsWith("bdimg.com") || host.endsWith("baidu.com") -> "https://image.baidu.com/"
            else -> pageUrl?.toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}/" }
        }
    }

    private fun sanitizeHttpUrl(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val parsed = trimmed.toHttpUrlOrNull() ?: return null
        if (parsed.scheme != "http" && parsed.scheme != "https") return null
        return parsed.toString()
    }

    private fun validateQuery(query: String): String {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_QUERY_CHARS || '\u0000' in trimmed) {
            throw WebSearchException("INVALID_ARGUMENT", "query 必须为 1 到 $MAX_QUERY_CHARS 个字符的有效文本")
        }
        return trimmed
    }

    private fun defaultCookieProvider(url: String): String? =
        runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()

    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    // 国内主流浏览器 UA：TLS 指纹与国内网络环境最匹配，最不容易被判成爬虫。
    private const val CN_BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/122.0.0.0 Safari/537.36 QuarkPC/5.2.1.290"

    private const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 15; ALI-AN00 Build/HONORALI-AN00) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val USER_AGENTS = listOf(DESKTOP_UA, CN_BROWSER_UA, MOBILE_UA)
}
