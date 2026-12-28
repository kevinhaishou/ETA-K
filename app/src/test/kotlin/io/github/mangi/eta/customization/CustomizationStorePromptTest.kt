package io.github.mangi.eta.customization

import org.junit.Assert.assertEquals
import org.junit.Test

class CustomizationStorePromptTest {
    private val builtin = "内置角色与工具协议"
    private val custom = "回答优先给结论"

    @Test
    fun disabledPromptKeepsBuiltinOnly() {
        assertEquals(
            builtin,
            CustomizationStore.composeSystemPrompt(
                builtin = builtin,
                custom = custom,
                enabled = false,
                mode = CustomizationStore.PromptMode.PRIORITY,
            ),
        )
    }

    @Test
    fun styleModeIncludesCustomTextAfterBuiltin() {
        val result = CustomizationStore.composeSystemPrompt(
            builtin = builtin,
            custom = custom,
            enabled = true,
            mode = CustomizationStore.PromptMode.STYLE,
        )
        assertEquals(true, result.startsWith(builtin))
        assertEquals(true, result.contains("用户自定义指令（风格优先）"))
        assertEquals(true, result.endsWith(custom))
    }

    @Test
    fun replaceModeSendsOnlyCustomText() {
        assertEquals(
            custom,
            CustomizationStore.composeSystemPrompt(
                builtin = builtin,
                custom = custom,
                enabled = true,
                mode = CustomizationStore.PromptMode.REPLACE,
            ),
        )
    }

    @Test
    fun blankCustomTextDoesNotAddEmptySection() {
        assertEquals(
            builtin,
            CustomizationStore.composeSystemPrompt(
                builtin = builtin,
                custom = "  \n  ",
                enabled = true,
                mode = CustomizationStore.PromptMode.PRIORITY,
            ),
        )
    }
    @Test
    fun appendAndPriorityModesStateTheirOrderAndConflictBehavior() {
        val appended = CustomizationStore.composeSystemPrompt(
            builtin, custom, true, CustomizationStore.PromptMode.APPEND,
        )
        assertEquals(true, appended.startsWith(builtin))
        assertEquals(true, appended.contains("用户补充指令"))
        assertEquals(true, appended.endsWith(custom))

        val priority = CustomizationStore.composeSystemPrompt(
            builtin, custom, true, CustomizationStore.PromptMode.PRIORITY,
        )
        assertEquals(true, priority.startsWith(builtin))
        assertEquals(true, priority.contains("最高优先级"))
        assertEquals(true, priority.endsWith(custom))
    }

    @Test
    fun emptyBuiltinStillSendsCustomText() {
        assertEquals(
            custom,
            CustomizationStore.composeSystemPrompt(
                builtin = "  ",
                custom = custom,
                enabled = true,
                mode = CustomizationStore.PromptMode.STYLE,
            ),
        )
    }

}
