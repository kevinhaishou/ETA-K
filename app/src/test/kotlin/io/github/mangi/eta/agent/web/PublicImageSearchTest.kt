package io.github.mangi.eta.agent.web

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicImageSearchTest {
    @Test
    fun asyncUrlEncodesQueryAndOverFetchesForDeduplication() {
        val url = PublicImageSearch.bingAsyncUrl("猫 + 少女", 6).toHttpUrlOrNull()!!
        assertEquals("www.bing.com", url.host)
        assertEquals("/images/async", url.encodedPath)
        assertEquals("猫 + 少女", url.queryParameter("q"))
        // 6*2=12 会被下限夹到 20：分片端点小于 20 条时 Bing 会回更少的卡片。
        assertEquals("20", url.queryParameter("count"))
        assertEquals("1", url.queryParameter("first"))
        assertEquals("zh-CN", url.queryParameter("mkt"))

        // count 翻倍后仍被夹在合法区间，避免请求过小或过大。
        assertEquals("20", PublicImageSearch.bingAsyncUrl("x", 1).toHttpUrlOrNull()!!.queryParameter("count"))
        assertEquals("20", PublicImageSearch.bingAsyncUrl("x", 10).toHttpUrlOrNull()!!.queryParameter("count"))
        assertEquals("60", PublicImageSearch.bingAsyncUrl("x", 30).toHttpUrlOrNull()!!.queryParameter("count"))
    }

    @Test
    fun fullPageUrlKeepsLegacyShapeForFallback() {
        val url = PublicImageSearch.bingSearchUrl("猫").toHttpUrlOrNull()!!
        assertEquals("cn.bing.com", url.host)
        assertEquals("猫", url.queryParameter("q"))
        assertEquals("1", url.queryParameter("first"))
    }

    @Test
    fun parsesAsyncCardsAndDecodesHtmlEntitiesInJson() {
        val page = PublicImageSearch.parseBingImagesHtml(ASYNC_FIXTURE, "https://www.bing.com/images/async?q=x", 6)
        assertEquals(PublicImageSearch.PROVIDER_BING, page.provider)
        assertEquals(2, page.results.size)

        val first = page.results[0]
        assertEquals("https://nademo.jp/wp-content/uploads/cat_blue.jpg", first.url)
        assertEquals("https://ts2.mm.bing.net/th?id=OIP.NepQP-Yr_5_NZHq3dWX5-gHaFj&pid=15.1", first.fallbackUrl)
        assertEquals("https://nademo.jp/cat_matatabi/", first.sourceUrl)
        assertEquals("nademo.jp", first.sourceSite)
        assertEquals("https://nademo.jp/", first.referer)
        assertTrue(first.title, first.title.startsWith("猫にまたたびは安全"))

        // 非 ASCII 路径经 OkHttp 归一化后仍是合法直链，不能因为含中文被丢弃。
        val second = page.results[1]
        assertEquals("https://i.ytimg.com/vi/fe4kL0ikSw8/maxresdefault.jpg", second.url)
        assertTrue(second.sourceUrl!!.contains("renosbestrock.com"))
    }

    @Test
    fun skipsBrokenCardsAndStopsAtRequestedLimit() {
        val broken = ASYNC_FIXTURE.replaceFirst("<html><body>", "<html><body><a class=\"iusc\" m=\"{not json}\"></a><a class=\"iusc\"></a>")
        assertEquals(2, PublicImageSearch.parseBingImagesHtml(broken, "https://www.bing.com/", 6).results.size)
        assertEquals(1, PublicImageSearch.parseBingImagesHtml(ASYNC_FIXTURE, "https://www.bing.com/", 1).results.size)
    }

    @Test
    fun duplicateImageUrlsCollapseToOneResult() {
        val duplicated = ASYNC_FIXTURE.replaceFirst("<html><body>", "<html><body>" + CARD_ONE)
        assertEquals(2, PublicImageSearch.parseBingImagesHtml(duplicated, "https://www.bing.com/", 6).results.size)
    }

    @Test
    fun fallsBackToThumbnailImagesWhenCardsAreAbsent() {
        val page = PublicImageSearch.parseBingImagesHtml(
            "<html><body><img class=\"cimg mimg\" src=\"https://tse1.mm.bing.net/th?id=A\" alt=\"缩略图\"></body></html>",
            "https://www.bing.com/",
            6,
        )
        assertEquals(1, page.results.size)
        assertEquals("https://tse1.mm.bing.net/th?id=A", page.results[0].url)
        assertEquals("缩略图", page.results[0].title)
    }

    @Test
    fun emptyPageIsReportedAsNoResultsRatherThanFailure() {
        val page = PublicImageSearch.parseBingImagesHtml("<html><body>no cards</body></html>", "https://www.bing.com/", 6)
        assertTrue(page.results.isEmpty())
        assertFalse(page.limited)
        assertNull(page.results.firstOrNull())
    }

    @Test
    fun thumbnailBoxSizeIsNotMistakenForOriginalAspectRatio() {
        // 分片卡片只有缩略图外框尺寸，没有原图尺寸时必须留空，不能算出错误比例。
        val page = PublicImageSearch.parseBingImagesHtml(ASYNC_FIXTURE, "https://www.bing.com/", 6)
        assertEquals(2, page.results.size)
        assertNull(page.results[0].width)
        assertNull(page.results[0].height)
        assertNull(page.results[0].aspectRatio)
    }

    @Test
    fun antiBotChallengePageIsRecognizedNotTreatedAsEmpty() {
        // 真实挑战页形态：正文极短，只挂一个 /rp/ 下的脚本，没有任何结果卡片。
        val challenge = """<script type="text/javascript" crossorigin="anonymous" """ +
            """nonce="8eVXgKZhQEU1Kdot4Q+7B/EaIURunlJLTVZYfzJ2WFo=" src="/rp/nerbQ9MVGBMcWuqfVPaHfsWXqDU.gz.js"></script>"""
        assertTrue(PublicImageSearch.isAntiBotChallenge(challenge))

        // 正常结果页有 iusc 卡片，不是挑战页。
        assertFalse(PublicImageSearch.isAntiBotChallenge(ASYNC_FIXTURE))

        // 站点真的返回空页（长度短但无 /rp/ 脚本）不算挑战，应按空结果处理。
        assertFalse(PublicImageSearch.isAntiBotChallenge("<html><body>no cards</body></html>"))

        // 超长页面即便含 /rp/ 也不当挑战页，避免把正常大页误判。
        val longPage = "<html><body>" + "x".repeat(5_000) + "</body></html>"
        assertFalse(PublicImageSearch.isAntiBotChallenge(longPage))
    }

    @Test
    fun challengePageSurfacesDiagnosticsInsteadOfSilentEmpty() {
        val challenge = """<script src="/rp/abc.gz.js"></script>"""
        val page = PublicImageSearch.parseBingImagesHtml(challenge, "https://www.bing.com/images/async", 6)
        assertTrue(page.results.isEmpty())
        assertEquals("true", page.diagnostics["challenge"])
        assertEquals(challenge.length.toString(), page.diagnostics["html_chars"])
        assertEquals("0", page.diagnostics["anchor_count"])
    }

    private companion object {
        // 取自真实 /images/async 响应的首屏卡片，保留原始 &quot; 实体与内嵌 JSON。
        const val CARD_ONE = """<a aria-label="猫 的图像结果" role="link" class="iusc" style="height:180px;width:214px" m="{&quot;sid&quot;:&quot;&quot;,&quot;cturl&quot;:&quot;&quot;,&quot;cid&quot;:&quot;NepQP+Yr&quot;,&quot;purl&quot;:&quot;https://nademo.jp/cat_matatabi/&quot;,&quot;murl&quot;:&quot;https://nademo.jp/wp-content/uploads/cat_blue.jpg&quot;,&quot;turl&quot;:&quot;https://ts2.mm.bing.net/th?id=OIP.NepQP-Yr_5_NZHq3dWX5-gHaFj&amp;pid=15.1&quot;,&quot;md5&quot;:&quot;abc&quot;,&quot;shkey&quot;:&quot;k&quot;,&quot;t&quot;:&quot;猫にまたたびは安全？効果的な与え方と危険性について詳しく解説&quot;,&quot;desc&quot;:&quot;説明&quot;}" href="/images/search?view=detailV2&amp;ccid=x"><img class="cimg mimg" height="180" width="214" src="https://tse1.mm.bing.net/th?id=OIP.NepQP-Yr_5_NZHq3dWX5-gHaFj" alt="猫 的图像结果"/></a>"""
        const val CARD_TWO = """<a aria-label="猫 的图像结果" role="link" class="iusc" style="height:180px;width:286px" m="{&quot;cid&quot;:&quot;/VrZ/QAp&quot;,&quot;purl&quot;:&quot;https://renosbestrock.com/猫一覧表-猫の図鑑/&quot;,&quot;murl&quot;:&quot;https://i.ytimg.com/vi/fe4kL0ikSw8/maxresdefault.jpg&quot;,&quot;turl&quot;:&quot;https://ts1.mm.bing.net/th?id=OIP._VrZ_QApn6aDZNr8zYRriQHaEK&amp;pid=15.1&quot;,&quot;t&quot;:&quot;【猫の模様・柄の分類】どんな種類がある？&quot;}" href="/images/search?view=detailV2&amp;ccid=y"><img class="cimg mimg" height="180" width="286" src="https://tse1.mm.bing.net/th?id=OIP._VrZ_QApn6aDZNr8zYRriQHaEK" alt="猫 的图像结果"/></a>"""
        const val ASYNC_FIXTURE = "<html><body>$CARD_ONE\n$CARD_TWO</body></html>"
    }
}
