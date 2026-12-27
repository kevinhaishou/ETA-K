package io.github.mangi.eta.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 外链策略：只放行常规 https，其余要么确认要么拒绝。
 *
 * 这些判断直接影响「点击链接会不会被带到钓鱼站」，所以要覆盖各种伪造手法。
 */
class ExternalLinkPolicyTest {

    @Test
    fun `plain https is allowed`() {
        val verdict = ExternalLinkPolicy.evaluate("https://github.com/Mangi-11/Eta")
        assertTrue(verdict is ExternalLinkPolicy.Verdict.Allow)
        assertEquals("github.com", (verdict as ExternalLinkPolicy.Verdict.Allow).host)
    }

    @Test
    fun `http is allowed`() {
        assertTrue(
            ExternalLinkPolicy.evaluate("http://example.com/a?b=1") is ExternalLinkPolicy.Verdict.Allow,
        )
    }

    @Test
    fun `javascript scheme is rejected`() {
        val verdict = ExternalLinkPolicy.evaluate("javascript:alert(1)")
        assertEquals(
            ExternalLinkPolicy.Reason.UNSUPPORTED_SCHEME,
            (verdict as ExternalLinkPolicy.Verdict.Reject).reason,
        )
    }

    @Test
    fun `intent and file schemes are rejected`() {
        listOf("intent://foo#Intent;end", "file:///etc/passwd", "tel:10086").forEach { url ->
            assertTrue(
                "$url should be rejected",
                ExternalLinkPolicy.evaluate(url) is ExternalLinkPolicy.Verdict.Reject,
            )
        }
    }

    @Test
    fun `empty url is rejected as malformed`() {
        assertEquals(
            ExternalLinkPolicy.Reason.MALFORMED,
            (ExternalLinkPolicy.evaluate("   ") as ExternalLinkPolicy.Verdict.Reject).reason,
        )
    }

    @Test
    fun `ip literal requires confirmation`() {
        val verdict = ExternalLinkPolicy.evaluate("http://192.168.1.1/admin")
        assertEquals(
            ExternalLinkPolicy.Reason.IP_LITERAL_HOST,
            (verdict as ExternalLinkPolicy.Verdict.Confirm).reason,
        )
    }

    @Test
    fun `ipv6 literal requires confirmation`() {
        val verdict = ExternalLinkPolicy.evaluate("http://[::1]:8080/")
        assertEquals(
            ExternalLinkPolicy.Reason.IP_LITERAL_HOST,
            (verdict as ExternalLinkPolicy.Verdict.Confirm).reason,
        )
    }

    @Test
    fun `at sign in authority requires confirmation`() {
        val verdict = ExternalLinkPolicy.evaluate("https://github.com@evil.example.com/x")
        assertEquals(
            ExternalLinkPolicy.Reason.SUSPICIOUS_HOST,
            (verdict as ExternalLinkPolicy.Verdict.Confirm).reason,
        )
        assertEquals("evil.example.com", verdict.host)
    }

    @Test
    fun `non ascii host requires confirmation`() {
        val verdict = ExternalLinkPolicy.evaluate("https://\u4f8b\u5b50.\u6d4b\u8bd5/path")
        assertEquals(
            ExternalLinkPolicy.Reason.NON_ASCII_HOST,
            (verdict as ExternalLinkPolicy.Verdict.Confirm).reason,
        )
    }

    @Test
    fun `deeply nested subdomain requires confirmation`() {
        val verdict = ExternalLinkPolicy.evaluate("https://a.b.c.d.example.com/x")
        assertEquals(
            ExternalLinkPolicy.Reason.SUSPICIOUS_HOST,
            (verdict as ExternalLinkPolicy.Verdict.Confirm).reason,
        )
    }

    @Test
    fun `reason text is non blank`() {
        ExternalLinkPolicy.Reason.entries.forEach { reason ->
            assertTrue(ExternalLinkPolicy.describeReason(reason).isNotBlank())
        }
    }
}
