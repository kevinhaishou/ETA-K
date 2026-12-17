package io.github.mangi.eta.ui.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 待发送的引用。
 *
 * 引用只是一次性的输入上下文：用户长按某条消息选「引用」后存到这里，
 * 输入栏上方显示引用条，发送时把引用块拼在正文前面并入历史；
 * 不引入数据库字段，也不改动运行时读取路径。
 */
internal data class QuotedMessage(
    val messageId: String,
    val author: String,
    val content: String,
) {
    /** 列表里显示的摘要：压缩空白，超长截断。 */
    val snippet: String
        get() {
            val flat = content.replace(Regex("\\s+"), " ").trim()
            return if (flat.length <= 120) flat else flat.take(119) + "…"
        }

    /** 拼进正文的引用块。正文为空时只输出引用块本身。 */
    fun compose(body: String): String {
        val quoted = content.trim().lines().joinToString("\n") { line ->
            if (line.isBlank()) ">" else "> $line"
        }
        val head = "> 引用「$author」：\n$quoted"
        val text = body.trim()
        return if (text.isEmpty()) head else "$head\n\n$text"
    }
}

/** 当前会话的待发送引用；跨页面共享，发送或取消后清空。 */
internal object QuoteDraft {
    var current: QuotedMessage? by mutableStateOf(null)
        private set

    fun set(messageId: String, author: String, content: String) {
        val text = content.trim()
        if (text.isEmpty()) return
        current = QuotedMessage(
            messageId = messageId,
            author = author.ifBlank { "消息" },
            content = text,
        )
    }

    fun clear() {
        current = null
    }
}
