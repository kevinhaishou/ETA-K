package io.github.mangi.eta.data.model

import java.net.URI

/**
 * 外链打开策略。
 *
 * 聊天里的链接可能来自模型输出或网页正文，属于不可信内容；点击后若直接交给 ACTION_VIEW，
 * 可能被 `tel:` / `intent:` 之类的 scheme 或同形字域名利用。这里只做两件事：
 * - 判定能否直接打开（只放行 http/https，且主机名不是明显伪装）；
 * - 需要时要求用户二次确认，并把真实主机名展示出来。
 */
internal object ExternalLinkPolicy {

    /** 判定结果。 */
    sealed interface Verdict {
        /** 安全，可直接打开。 */
        data class Allow(val url: String, val host: String) : Verdict

        /** 需要用户确认，附带要展示给用户看的主机名。 */
        data class Confirm(val url: String, val host: String, val reason: Reason) : Verdict

        /** 直接拒绝：非 http/https，或解析不出主机。 */
        data class Reject(val reason: Reason) : Verdict
    }

    enum class Reason {
        /** 非 http/https 协议（file、intent、javascript 等）。 */
        UNSUPPORTED_SCHEME,

        /** URL 无法解析或缺少主机。 */
        MALFORMED,

        /** 主机名是 IP 字面量。 */
        IP_LITERAL_HOST,

        /** 主机名含非 ASCII 字符（可能是同形字钓鱼）。 */
        NON_ASCII_HOST,

        /** 主机名含多个连续子域或用 @ 伪造前缀（user@evil.com 这类）。 */
        SUSPICIOUS_HOST,
    }

    /** 需要二次确认才打开的可信度较低的主机后缀数量阈值。 */
    private const val MAX_SUBDOMAIN_DEPTH = 3

    fun evaluate(rawUrl: String): Verdict {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return Verdict.Reject(Reason.MALFORMED)

        // @ 用于把真实主机藏在后面（https://trusted.com@evil.com），直接要求确认。
        val authorityPart = trimmed.substringAfter("://", "").substringBefore('/')

        val uri = runCatching { URI(trimmed) }.getOrNull()
            ?: return Verdict.Reject(Reason.MALFORMED)
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return Verdict.Reject(Reason.UNSUPPORTED_SCHEME)
        }
        // URI.host 对非 ASCII 域名返回 null，此时不能直接判死：这恰恰是最需要提示用户的情况。
        val rawHost = uri.host ?: uri.authority?.substringAfterLast('@')?.substringBefore(':')
        if (rawHost.isNullOrBlank()) return Verdict.Reject(Reason.MALFORMED)
        val host = rawHost.lowercase()
        if (host.any { it.code > 127 }) {
            return Verdict.Confirm(trimmed, host, Reason.NON_ASCII_HOST)
        }

        if (authorityPart.contains('@')) {
            return Verdict.Confirm(trimmed, host, Reason.SUSPICIOUS_HOST)
        }
        if (host.any { it.code > 127 }) {
            return Verdict.Confirm(trimmed, host, Reason.NON_ASCII_HOST)
        }
        if (isIpLiteral(host)) {
            return Verdict.Confirm(trimmed, host, Reason.IP_LITERAL_HOST)
        }
        if (host.split('.').count { it.isNotBlank() } > MAX_SUBDOMAIN_DEPTH + 1) {
            return Verdict.Confirm(trimmed, host, Reason.SUSPICIOUS_HOST)
        }
        return Verdict.Allow(trimmed, host)
    }

    /** IPv4 点分字面量或带方括号的 IPv6。 */
    private fun isIpLiteral(host: String): Boolean {
        if (host.startsWith('[') && host.endsWith(']')) return true
        val parts = host.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            part.isNotEmpty() && part.length <= 3 && part.all(Char::isDigit) &&
                part.toIntOrNull()?.let { it in 0..255 } == true
        }
    }

    /** 把原因转成给用户看的一句话；放在策略里保证 UI 与逻辑口径一致。 */
    fun describeReason(reason: Reason): String = when (reason) {
        Reason.UNSUPPORTED_SCHEME -> "该链接不是网页地址，已拦截"
        Reason.MALFORMED -> "该链接格式不合法，无法打开"
        Reason.IP_LITERAL_HOST -> "该链接直接指向 IP 地址，可能是临时站点"
        Reason.NON_ASCII_HOST -> "该链接域名包含非英文字符，可能是仿冒站点"
        Reason.SUSPICIOUS_HOST -> "该链接的域名结构可疑，请确认后再打开"
    }
}
