package io.github.mangi.eta.ui.components

import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.text.AnnotatedString

/**
 * 取「用户刚选中的那段文字」用于引用。
 *
 * Compose 1.13 的 SelectionContainer 会自己创建 AndroidTextToolbar 并走系统
 * ActionMode，LocalTextToolbar 提供的实例被绕过，所以拿不到选区回调。
 * 可靠做法是读剪贴板：用户选中文字后在系统菜单点「复制」，这里再判断
 * 剪贴板内容是不是本条消息的一部分——是就引用那段，否则回退整条消息。
 *
 * 只在剪贴板文本确实是 messageText 的子串时才采用，避免把无关内容引用进来。
 */
@Suppress("DEPRECATION")
internal fun ClipboardManager.selectedPartOf(messageText: String): String? {
    val clip = runCatching { getText()?.text?.trim().orEmpty() }.getOrDefault("")
    if (clip.isEmpty()) return null
    val whole = messageText.trim()
    if (clip == whole) return null
    if (whole.isEmpty() || !whole.contains(clip)) return null
    return clip
}

/** 引用内容：优先选区，其次整条。 */
@Suppress("DEPRECATION")
internal fun ClipboardManager.quoteTextFor(messageText: String): String =
    selectedPartOf(messageText) ?: messageText

/** 清掉剪贴板，避免下一次引用误用上一次的选区。 */
@Suppress("DEPRECATION")
internal fun ClipboardManager.clearAfterQuote() {
    runCatching { setText(AnnotatedString("")) }
}
