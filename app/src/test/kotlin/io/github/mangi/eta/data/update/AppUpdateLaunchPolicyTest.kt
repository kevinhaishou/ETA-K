package io.github.mangi.eta.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 启动自动更新弹窗的决策规则：冷却、每版本一次、忽略版本。
 *
 * 这三条直接决定「会不会反复骚扰用户」，一旦写错就是每次都弹，所以全部覆盖。
 */
class AppUpdateLaunchPolicyTest {

    private val now = 1_700_000_000_000L
    private val empty = AppUpdateLaunchPolicy.State()

    @Test
    fun `fresh install checks immediately`() {
        assertEquals(
            AppUpdateLaunchPolicy.Verdict.CHECK_AND_PROMPT,
            AppUpdateLaunchPolicy.decide(empty, now),
        )
    }

    @Test
    fun `within cooldown skips check`() {
        val state = empty.copy(lastCheckAtMs = now - 60_000L)
        assertEquals(
            AppUpdateLaunchPolicy.Verdict.SKIP_COOLDOWN,
            AppUpdateLaunchPolicy.decide(state, now),
        )
    }

    @Test
    fun `exactly at cooldown boundary checks again`() {
        val state = empty.copy(lastCheckAtMs = now - AppUpdateLaunchPolicy.CHECK_COOLDOWN_MS)
        assertEquals(
            AppUpdateLaunchPolicy.Verdict.CHECK_AND_PROMPT,
            AppUpdateLaunchPolicy.decide(state, now),
        )
    }

    @Test
    fun `prompts first time for a new version`() {
        assertTrue(AppUpdateLaunchPolicy.shouldPrompt(empty, "4.0.3"))
    }

    @Test
    fun `same version does not prompt twice`() {
        val state = empty.copy(lastPromptedVersion = "4.0.3")
        assertFalse(AppUpdateLaunchPolicy.shouldPrompt(state, "4.0.3"))
    }

    @Test
    fun `ignored version stays silent`() {
        val state = empty.copy(ignoredVersion = "4.0.3")
        assertFalse(AppUpdateLaunchPolicy.shouldPrompt(state, "4.0.3"))
    }

    @Test
    fun `higher version still prompts after ignore`() {
        val state = empty.copy(ignoredVersion = "4.0.3")
        assertTrue(AppUpdateLaunchPolicy.shouldPrompt(state, "4.0.4"))
    }

    @Test
    fun `lower version after ignore stays silent`() {
        val state = empty.copy(ignoredVersion = "4.0.3")
        assertFalse(AppUpdateLaunchPolicy.shouldPrompt(state, "4.0.2"))
    }

    @Test
    fun `blank version never prompts`() {
        assertFalse(AppUpdateLaunchPolicy.shouldPrompt(empty, ""))
    }

    @Test
    fun `ignore records version and timestamp`() {
        val next = AppUpdateLaunchPolicy.stateAfterIgnore(empty, "4.0.3", now)
        assertEquals("4.0.3", next.ignoredVersion)
        assertEquals(now, next.lastCheckAtMs)
        // 忽略后立刻再启动应被冷却拦住，不再打网络。
        assertEquals(
            AppUpdateLaunchPolicy.Verdict.SKIP_COOLDOWN,
            AppUpdateLaunchPolicy.decide(next, now + 1000L),
        )
    }

    @Test
    fun `prompt records version so it does not repeat`() {
        val next = AppUpdateLaunchPolicy.stateAfterPrompt(empty, "4.0.3", now)
        assertEquals("4.0.3", next.lastPromptedVersion)
        assertFalse(AppUpdateLaunchPolicy.shouldPrompt(next, "4.0.3"))
    }

    @Test
    fun `check without update only records timestamp`() {
        val next = AppUpdateLaunchPolicy.stateAfterCheck(empty, now)
        assertEquals(now, next.lastCheckAtMs)
        assertEquals("", next.lastPromptedVersion)
    }
}
