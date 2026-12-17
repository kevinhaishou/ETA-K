package io.github.mangi.eta.agent.plugin.js

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 信封解析的契约测试。
 *
 * 真机首次自检时曾因直接对原始返回串做子串匹配而误判失败——原生层返回的是
 * `{"ok":true,"value":"{\"sum\":2,...}"}` 这样的两层结构，脚本结果在 value 里
 * 且被转义。这里把真实抓到的四种返回形态钉成用例，防止后续改动再次踩空。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class QuickJsEnvelopeTest {
    @Test
    fun evalSuccessKeepsEscapedScriptOutput() {
        // 真机 aeea2f0 构建上 nativeEval 的原样返回
        val raw = "{\"ok\":true,\"value\":\"{\\\"sum\\\":2,\\\"upper\\\":\\\"ETA\\\",\\\"ok\\\":true}\"}"
        val envelope = QuickJsEnvelope.parse(raw)

        assertTrue(envelope.ok)
        assertEquals("{\"sum\":2,\"upper\":\"ETA\",\"ok\":true}", envelope.value)
        assertTrue(envelope.value.contains("\"sum\":2"))
        assertTrue(envelope.value.contains("\"upper\":\"ETA\""))
    }

    @Test
    fun checkSyntaxReturnsBooleanValue() {
        val envelope = QuickJsEnvelope.parse("{\"ok\":true,\"value\":true}")

        assertTrue(envelope.ok)
        assertEquals("true", envelope.value)
    }

    @Test
    fun failureCarriesErrorMessage() {
        val envelope = QuickJsEnvelope.parse("{\"ok\":false,\"error\":\"SyntaxError: unexpected token\"}")

        assertFalse(envelope.ok)
        assertEquals("SyntaxError: unexpected token", envelope.error)
        assertEquals("", envelope.value)
    }

    @Test
    fun failureWithoutErrorFieldStillReportsUnknown() {
        val envelope = QuickJsEnvelope.parse("{\"ok\":false}")

        assertFalse(envelope.ok)
        assertEquals("unknown error", envelope.error)
    }

    @Test
    fun blankResponseIsFailureNotCrash() {
        assertFalse(QuickJsEnvelope.parse(null).ok)
        assertFalse(QuickJsEnvelope.parse("").ok)
        assertFalse(QuickJsEnvelope.parse("   ").ok)
        assertEquals("empty response", QuickJsEnvelope.parse(null).error)
    }

    @Test
    fun nonJsonResponseIsFailureWithExcerpt() {
        val envelope = QuickJsEnvelope.parse("Host bridge unavailable")

        assertFalse(envelope.ok)
        assertTrue(envelope.error.startsWith("non-json response"))
        assertTrue(envelope.error.contains("Host bridge unavailable"))
    }

    @Test
    fun numericValueIsStringified() {
        val envelope = QuickJsEnvelope.parse("{\"ok\":true,\"value\":42}")

        assertTrue(envelope.ok)
        assertEquals("42", envelope.value)
    }

    @Test
    fun nullValueBecomesEmptyString() {
        val envelope = QuickJsEnvelope.parse("{\"ok\":true,\"value\":null}")

        assertTrue(envelope.ok)
        assertEquals("", envelope.value)
    }
}
