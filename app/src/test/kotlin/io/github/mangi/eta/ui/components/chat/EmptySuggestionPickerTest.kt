package io.github.mangi.eta.ui.components.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 开屏建议抽签与自定义清洗：这两件事一旦出错会直接让开屏出现空白或重复卡片。
 */
class EmptySuggestionPickerTest {

    private val pool = (1..12).map { "prompt-$it" }

    @Test
    fun `pick returns requested batch size from large pool`() {
        val batch = EmptySuggestionPicker.pick(pool, count = 4, seed = 42)
        assertEquals(4, batch.size)
        assertEquals(4, batch.distinct().size)
    }

    @Test
    fun `pick keeps every item inside the pool`() {
        val batch = EmptySuggestionPicker.pick(pool, count = 4, seed = 7)
        batch.forEach { assertTrue(it in pool) }
    }

    @Test
    fun `pick differs between different seeds`() {
        val a = EmptySuggestionPicker.pick(pool, count = 4, seed = 1)
        val b = EmptySuggestionPicker.pick(pool, count = 4, seed = 99)
        assertNotEquals(a, b)
    }

    @Test
    fun `pick is stable for the same seed`() {
        assertEquals(
            EmptySuggestionPicker.pick(pool, count = 4, seed = 5),
            EmptySuggestionPicker.pick(pool, count = 4, seed = 5),
        )
    }

    @Test
    fun `small pool returns everything instead of padding`() {
        val small = listOf("a", "b")
        assertEquals(listOf("a", "b"), EmptySuggestionPicker.pick(small, count = 4))
    }

    @Test
    fun `empty pool yields nothing`() {
        assertTrue(EmptySuggestionPicker.pick(emptyList()).isEmpty())
    }

    @Test
    fun `custom entries are trimmed deduplicated and capped`() {
        val raw = listOf("  ", "写周报", "写周报", "  查资料 ", "", "p3", "p4", "p5", "p6", "p7", "p8")
        val cleaned = EmptySuggestionPicker.sanitizeCustom(raw)
        assertEquals(listOf("写周报", "查资料", "p3", "p4", "p5", "p6"), cleaned)
    }

    @Test
    fun `mode parses known wire values and rejects junk`() {
        assertEquals(EmptySuggestionMode.SMART, EmptySuggestionMode.fromWireValue("smart"))
        assertEquals(EmptySuggestionMode.CUSTOM, EmptySuggestionMode.fromWireValue(" CUSTOM "))
        assertEquals(EmptySuggestionMode.HIDDEN, EmptySuggestionMode.fromWireValue("hidden"))
        assertEquals(null, EmptySuggestionMode.fromWireValue("nope"))
        assertEquals(null, EmptySuggestionMode.fromWireValue(null))
    }
}
