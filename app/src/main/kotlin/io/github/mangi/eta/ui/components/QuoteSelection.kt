package io.github.mangi.eta.ui.components

import androidx.compose.foundation.text.selection.SelectionState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString

/**
 * 可被引用的选区状态。
 *
 * Compose 1.13 的 SelectionContainer 内部会自己创建 AndroidTextToolbar 并走系统
 * ActionMode，LocalTextToolbar 提供的实例被绕过，所以拿不到选区回调。
 * 但 SelectionContainer 有一个接受 SelectionState 的重载，SelectionState
 * 暴露 getSelectedTexts()，可以编程式读到用户选中的文字——不需要复制。
 */
@Composable
internal fun rememberQuoteSelectionState(): SelectionState = remember { SelectionState() }

/**
 * 取选区文本：有选区返回选中的部分，没有则返回 null（调用方回退整条消息）。
 * 多个选择区间时按顺序拼接。
 */
internal fun SelectionState.selectedQuoteText(): String? {
    val parts = runCatching { selectedTexts }.getOrNull().orEmpty()
    val merged = parts.joinToString("") { it.text }.trim()
    return merged.takeIf { it.isNotEmpty() }
}

/** 引用完成后清掉选区，避免下次误用。 */
internal fun SelectionState.clearQuoteSelection() {
    runCatching { clear() }
}

/** 供需要纯文本时使用。 */
internal fun List<AnnotatedString>.joinText(): String = joinToString("") { it.text }
