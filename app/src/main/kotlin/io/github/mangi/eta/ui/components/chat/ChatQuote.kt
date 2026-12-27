package io.github.mangi.eta.ui.components.chat

/**
 * 引用回复的数据模型。
 *
 * 引用以「结构化前缀」的形式随正文一起提交，前缀由 [ChatQuoteCodec] 编码成一段
 * Markdown 引用块，模型侧看到的是一条正常带引言的用户消息，不需要任何额外通道。
 * 气泡渲染时再把前缀剥离，还原成独立的引言卡片，正文只显示用户真正写的内容。
 */
internal data class ChatQuote(
    /** 被引用消息的消息 id，用于「跳到原文」定位。 */
    val messageId: String,
    /** 被引用方是用户自己还是 Agent，决定引言卡片上的署名。 */
    val fromUser: Boolean,
    /** 引用片段；整条引用时为被引用消息的全文。 */
    val snippet: String,
    /** 是否只引用了原文的一部分，用于在卡片上标注「片段」。 */
    val partial: Boolean = false,
)

/** 引用片段在气泡里最多展示两行，超出部分折叠，避免引言卡片吃掉正文空间。 */
internal const val ChatQuoteSnippetMaxChars = 240

internal object ChatQuoteCodec {
    private const val Marker = "> "
    private const val AuthorUser = "用户"
    private const val AuthorAgent = "Eta"
    private const val Separator = "\n\n"

    /**
     * 把引用与正文拼成一条待发送的文本。
     *
     * 形如：
     * ```
     * > 用户：昨天说的那个方案先放一放
     *
     * 那我们先做另一个
     * ```
     */
    fun encode(quote: ChatQuote, body: String): String {
        val author = if (quote.fromUser) AuthorUser else AuthorAgent
        val lines = quote.normalizedSnippet().lineSequence()
            .joinToString("\n") { line -> if (line.isEmpty()) ">" else Marker + line }
        return "$lines$Separator${body.trimStart()}"
    }

    /**
     * 从待发送文本中拆出引用前缀与正文。
     *
     * 只认「整行都以 `>` 开头」的连续块，块后必须紧跟空行，否则视为正文自带的
     * Markdown 引用（例如用户自己粘贴的引文），不做剥离。
     */
    fun decode(text: String): Pair<ChatQuote?, String> {
        if (!text.startsWith(">")) return null to text
        val separatorIndex = text.indexOf(Separator)
        if (separatorIndex <= 0) return null to text
        val block = text.substring(0, separatorIndex)
        val body = text.substring(separatorIndex + Separator.length)
        val rawLines = block.split('\n')
        if (rawLines.any { line -> !line.startsWith(">") }) return null to text
        val content = rawLines.joinToString("\n") { line ->
            line.removePrefix(">").removePrefix(" ")
        }.trim()
        if (content.isEmpty()) return null to text
        val (fromUser, snippet) = splitAuthor(content)
        if (snippet.isBlank()) return null to text
        return ChatQuote(
            messageId = "",
            fromUser = fromUser,
            snippet = snippet,
            partial = snippet.length >= ChatQuoteSnippetMaxChars,
        ) to body
    }

    /**
     * 气泡渲染路径：把消息正文拆成「引用卡片 + 正文」。
     *
     * 与 [decode] 的差别是这里接受没有消息 id 的引用（历史消息重启后仍能显示引言），
     * 并且不要求引用块后必须有空行——只要首行是 `> ` 形式就以引用卡呈现。
     */
    fun splitForDisplay(text: String): Pair<ChatQuote?, String> {
        val (quote, body) = decode(text)
        if (quote != null) return quote to body
        val firstLineEnd = text.indexOf('\n')
        if (firstLineEnd <= 0) return null to text
        val head = text.substring(0, firstLineEnd)
        if (!head.startsWith(Marker)) return null to text
        val snippet = head.removePrefix(Marker).trim()
        if (snippet.isEmpty()) return null to text
        val (fromUser, content) = splitAuthor(snippet)
        return ChatQuote(
            messageId = "",
            fromUser = fromUser,
            snippet = content,
            partial = true,
        ) to text.substring(firstLineEnd + 1)
    }

    /** 引用片段压成单行并截断，用于气泡摘要与输入框上方的引用条。 */
    fun flatten(snippet: String, maxChars: Int = ChatQuoteSnippetMaxChars): String {
        val flat = snippet.replace(Regex("\\s+"), " ").trim()
        if (flat.length <= maxChars) return flat
        return flat.take(maxChars).trimEnd() + "…"
    }

    private fun ChatQuote.normalizedSnippet(): String =
        snippet.trim().ifEmpty { "" }.lineSequence()
            .joinToString("\n") { it.trimEnd() }
            .trim()

    private fun splitAuthor(content: String): Pair<Boolean, String> {
        val userPrefix = "$AuthorUser："
        val agentPrefix = "$AuthorAgent："
        return when {
            content.startsWith(userPrefix) -> true to content.removePrefix(userPrefix).trim()
            content.startsWith(agentPrefix) -> false to content.removePrefix(agentPrefix).trim()
            // 没有署名时按用户自己说的处理：历史消息与手动粘贴的引用都走这条。
            else -> false to content
        }
    }
}
