package io.github.mangi.eta.ui.markdown.rich

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * eta-list / eta-kv / eta-table 三个围栏的解析约定。
 *
 * 这三类此前根本没有解析分支，模型写出来只会退化成普通代码块；
 * 这里锁住字段兼容性与裁剪规则，防止后续改动把它们悄悄弄丢。
 */
class RichListKeyValueTableParserTest {

    @Test
    fun listParsesObjectsAndBareStrings() {
        val spec = RichBlockParser.parseListCard(
            """
            {"title":"待办","items":[
              {"title":"写周报","subtitle":"今天下班前","trailing":"→","tone":"warn"},
              "买牛奶"
            ]}
            """.trimIndent(),
        )
        requireNotNull(spec)
        assertEquals("待办", spec.title)
        assertEquals(2, spec.rows.size)
        assertEquals("写周报", spec.rows[0].title)
        assertEquals("今天下班前", spec.rows[0].subtitle)
        assertEquals("→", spec.rows[0].trailing)
        assertEquals("warn", spec.rows[0].tone)
        assertEquals("买牛奶", spec.rows[1].title)
        assertNull(spec.rows[1].subtitle)
    }

    @Test
    fun listAcceptsRowsAliasAndDropsEmptyTitles() {
        val spec = RichBlockParser.parseListCard(
            """{"rows":[{"title":"  "},{"title":"有效"}]}""",
        )
        requireNotNull(spec)
        assertEquals(1, spec.rows.size)
        assertEquals("有效", spec.rows.single().title)
    }

    @Test
    fun listRejectsBodyWithoutItems() {
        assertNull(RichBlockParser.parseListCard("""{"title":"只有标题"}"""))
        assertNull(RichBlockParser.parseListCard("不是 json"))
    }

    @Test
    fun keyValueParsesPairsAndObjects() {
        val spec = RichBlockParser.parseKeyValueCard(
            """
            {"items":[
              ["内核","5.10.236"],
              {"label":"型号","value":"ALI-AN00","tone":"info"}
            ]}
            """.trimIndent(),
        )
        requireNotNull(spec)
        assertEquals(2, spec.entries.size)
        assertEquals("内核", spec.entries[0].label)
        assertEquals("5.10.236", spec.entries[0].value)
        assertEquals("ALI-AN00", spec.entries[1].value)
        assertEquals("info", spec.entries[1].tone)
    }

    @Test
    fun keyValueAcceptsPlainObjectMap() {
        val spec = RichBlockParser.parseKeyValueCard("""{"entries":{"端口":"5591"}}""")
        requireNotNull(spec)
        assertEquals(1, spec.entries.size)
        assertEquals("端口", spec.entries.single().label)
        assertEquals("5591", spec.entries.single().value)
    }

    @Test
    fun keyValueRejectsMissingLabel() {
        assertNull(RichBlockParser.parseKeyValueCard("""{"items":[{"value":"x"}]}"""))
    }

    @Test
    fun tablePadsShortRowsAndTrimsExtraCells() {
        val spec = RichBlockParser.parseTableCard(
            """
            {"title":"对比","columns":["项目","旧","新"],"rows":[["体积",1],["耗时",3,5,9]]}
            """.trimIndent(),
        )
        requireNotNull(spec)
        assertEquals(listOf("项目", "旧", "新"), spec.columns)
        assertEquals(2, spec.rows.size)
        assertEquals(listOf("体积", "1", ""), spec.rows[0])
        assertEquals(listOf("耗时", "3", "5"), spec.rows[1])
    }

    @Test
    fun tableSynthesizesColumnNamesWhenMissing() {
        val spec = RichBlockParser.parseTableCard("""{"rows":[["a","b"],["c","d"]]}""")
        requireNotNull(spec)
        assertEquals(listOf("第 1 列", "第 2 列"), spec.columns)
        assertEquals(2, spec.rows.size)
    }

    @Test
    fun tableRejectsEmptyRows() {
        assertNull(RichBlockParser.parseTableCard("""{"columns":["a"],"rows":[]}"""))
        assertNull(RichBlockParser.parseTableCard("""{"columns":["a"]}"""))
    }

    @Test
    fun richFenceLanguageRegistrationCoversNewTypes() {
        assertTrue(RichBlockParser.isRichJsonFence("eta-list"))
        assertTrue(RichBlockParser.isRichJsonFence("eta-kv"))
        assertTrue(RichBlockParser.isRichJsonFence("eta-table"))
    }
}
