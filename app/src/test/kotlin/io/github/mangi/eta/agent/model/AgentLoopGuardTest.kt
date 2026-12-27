package io.github.mangi.eta.agent.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 循环守卫：三条死循环熔断与轮数软提醒/硬收尾。
 *
 * 这些阈值一旦失灵，模型会无限重试同一失败调用，把额度烧光，所以单独覆盖。
 */
class AgentLoopGuardTest {

    private fun obs(
        name: String = "terminal",
        args: String = "{\"command\":\"ls\"}",
        ok: Boolean = true,
        timedOut: Boolean = false,
    ) = AgentLoopGuard.ToolObservation(
        toolName = name,
        argsSignature = args,
        ok = ok,
        timedOut = timedOut,
    )

    private val config = AgentLoopGuard.Config(
        softReminderRound = 8,
        hardStopRound = 18,
        softConsecutiveFailures = 2,
        hardConsecutiveFailures = 3,
        hardConsecutiveTimeouts = 2,
        hardRepeatedFailureSignature = 2,
    )

    @Test
    fun `empty batch continues`() {
        val guard = AgentLoopGuard(config)
        assertEquals(AgentLoopGuard.Decision.Continue, guard.onToolBatchCompleted(1, emptyList()))
    }

    @Test
    fun `success continues`() {
        val guard = AgentLoopGuard(config)
        assertEquals(AgentLoopGuard.Decision.Continue, guard.onToolBatchCompleted(1, listOf(obs())))
    }

    @Test
    fun `three consecutive failed rounds hard stop`() {
        val guard = AgentLoopGuard(config)
        guard.onToolBatchCompleted(1, listOf(obs(args = "{\"a\":1}", ok = false)))
        guard.onToolBatchCompleted(2, listOf(obs(args = "{\"a\":2}", ok = false)))
        val decision = guard.onToolBatchCompleted(3, listOf(obs(args = "{\"a\":3}", ok = false)))
        assertTrue(decision is AgentLoopGuard.Decision.HardStop)
        assertEquals(
            AgentLoopGuard.REASON_CONSECUTIVE_FAILURES,
            (decision as AgentLoopGuard.Decision.HardStop).reasonCode,
        )
    }

    @Test
    fun `soft reminder fires at configured failure streak once`() {
        val guard = AgentLoopGuard(config)
        guard.onToolBatchCompleted(1, listOf(obs(args = "{\"a\":1}", ok = false)))
        val second = guard.onToolBatchCompleted(2, listOf(obs(args = "{\"a\":2}", ok = false)))
        assertTrue(second is AgentLoopGuard.Decision.SoftRemind)
        // 同一连败阶段不重复提醒。
        val third = guard.onToolBatchCompleted(3, listOf(obs(args = "{\"a\":3}", ok = false)))
        assertTrue(third is AgentLoopGuard.Decision.HardStop)
    }

    @Test
    fun `two consecutive timeouts hard stop`() {
        val guard = AgentLoopGuard(config)
        guard.onToolBatchCompleted(1, listOf(obs(args = "{\"a\":1}", ok = false, timedOut = true)))
        val decision = guard.onToolBatchCompleted(2, listOf(obs(args = "{\"a\":2}", ok = false, timedOut = true)))
        assertEquals(
            AgentLoopGuard.REASON_CONSECUTIVE_TIMEOUTS,
            (decision as AgentLoopGuard.Decision.HardStop).reasonCode,
        )
    }

    @Test
    fun `repeated identical failing call hard stops`() {
        val guard = AgentLoopGuard(config)
        val same = obs(args = "{\"command\":\"broken\"}", ok = false)
        guard.onToolBatchCompleted(1, listOf(same))
        val decision = guard.onToolBatchCompleted(2, listOf(same))
        assertEquals(
            AgentLoopGuard.REASON_REPEATED_FAILURE,
            (decision as AgentLoopGuard.Decision.HardStop).reasonCode,
        )
    }

    @Test
    fun `success resets failure streak`() {
        val guard = AgentLoopGuard(config)
        guard.onToolBatchCompleted(1, listOf(obs(args = "{\"a\":1}", ok = false)))
        guard.onToolBatchCompleted(2, listOf(obs(args = "{\"a\":2}", ok = true)))
        val decision = guard.onToolBatchCompleted(3, listOf(obs(args = "{\"a\":3}", ok = false)))
        assertEquals(AgentLoopGuard.Decision.Continue, decision)
    }

    @Test
    fun `soft round reminder fires once at threshold`() {
        val guard = AgentLoopGuard(config)
        var reminded = 0
        for (round in 1..7) {
            val d = guard.onToolBatchCompleted(round, listOf(obs(args = "{\"r\":$round}")))
            if (d is AgentLoopGuard.Decision.SoftRemind) reminded += 1
        }
        assertEquals(0, reminded)
        val atThreshold = guard.onToolBatchCompleted(8, listOf(obs(args = "{\"r\":8}")))
        assertTrue(atThreshold is AgentLoopGuard.Decision.SoftRemind)
        val after = guard.onToolBatchCompleted(9, listOf(obs(args = "{\"r\":9}")))
        assertEquals(AgentLoopGuard.Decision.Continue, after)
    }

    @Test
    fun `hard stop at round limit`() {
        val guard = AgentLoopGuard(config)
        val decision = guard.onToolBatchCompleted(18, listOf(obs(args = "{\"r\":18}")))
        assertEquals(
            AgentLoopGuard.REASON_MAX_ROUNDS,
            (decision as AgentLoopGuard.Decision.HardStop).reasonCode,
        )
    }

    @Test
    fun `non work tool does not consume round budget`() {
        val guard = AgentLoopGuard(config)
        repeat(20) { i ->
            val d = guard.onToolBatchCompleted(20, listOf(obs(name = "update_task_list", args = "{\"i\":$i}")))
            assertEquals(AgentLoopGuard.Decision.Continue, d)
        }
    }

    @Test
    fun `args signature ignores key order and description`() {
        val a = AgentLoopGuard.normalizeArgsSignature("{\"b\":2,\"a\":1,\"description\":\"x\"}")
        val b = AgentLoopGuard.normalizeArgsSignature("{\"a\":1,\"b\":2}")
        assertEquals(a, b)
    }
}
