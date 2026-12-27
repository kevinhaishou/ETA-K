package io.github.mangi.eta.ui.markdown.rich

import androidx.compose.runtime.compositionLocalOf

/**
 * eta-ui 表单提交通道。
 *
 * 渲染层不认识 AgentAppState，也不该认识：卡片只负责收集值与拼文本，真正的
 * 「填进输入框并发送」由壳层注入。null 表示当前场景（例如历史消息回放、
 * 助手悬浮窗）不接受提交，卡片据此降级为只读预览。
 */
internal val LocalInteractiveUiSubmitter = compositionLocalOf<InteractiveUiSubmitter?> { null }

internal fun interface InteractiveUiSubmitter {
    fun submit(payload: InteractiveUiPayload)
}

/** 一次提交：标题 + 成对的字段名/值 + 渲染好的可发送文本。 */
internal data class InteractiveUiPayload(
    val formId: String?,
    val title: String?,
    val fields: List<Field>,
    val text: String,
) {
    data class Field(val label: String, val value: String)

    /** 拼成一条用户可读、模型也能对齐字段的消息。 */
    fun toPrompt(): String = buildString {
        title?.takeIf { it.isNotBlank() }?.let { append(it).append('\n').append('\n') }
        fields.forEach { field ->
            append("- ").append(field.label).append("：").append(field.value).append('\n')
        }
    }.trim()
}
