package io.github.mangi.eta.agent.model

import io.github.mangi.eta.agent.model.provider.AgentModelClient
import org.json.JSONObject

/**
 * 单次 Agent run 的循环守卫。
 *
 * 只负责「判断这一批工具调用后该不该刹车」，不直接操作消息列表：
 * - 软提醒：把一段极短提示拼到最后一条 tool_result 尾部，模型下一轮能看到，但不进入持久历史；
 * - 硬熔断：连续超时、连续失败、同一失败调用重复出现、以及轮数用尽，都由调用方转成收尾回合。
 *
 * 阈值分两类：轮数与软提醒来自用户可配置的执行轮数预算，
 * 失败/超时/重复签名属于真死循环特征，固定保留且不可调高。
 */
internal class AgentLoopGuard(
    val config: Config = Config(),
) {
    data class Config(
        /** 第几轮开始软提醒；由硬上限按 65% 推导。 */
        val softReminderRound: Int = 8,
        /** 第几轮硬收尾。 */
        val hardStopRound: Int = 18,
        val softConsecutiveFailures: Int = 2,
        val hardConsecutiveFailures: Int = 3,
        val hardConsecutiveTimeouts: Int = 2,
        val hardRepeatedFailureSignature: Int = 2,
    )

    /** 一次工具调用的结果快照，只保留判定需要的字段。 */
    data class ToolObservation(
        val toolName: String,
        val argsSignature: String,
        val ok: Boolean,
        val timedOut: Boolean,
        val errorCode: String? = null,
        val errorSummary: String? = null,
    )

    sealed interface Decision {
        data object Continue : Decision

        /** 软提醒：附加到 tool_result 尾部，不写进持久 transcript。 */
        data class SoftRemind(val reasonCode: String, val reminderText: String) : Decision

        /** 硬熔断：本 run 立即进入收尾，不再允许新的工具调用。 */
        data class HardStop(
            val reasonCode: String,
            val userSummary: String,
            val stopReason: String,
        ) : Decision
    }

    private var consecutiveFailedRounds = 0
    private var consecutiveTimeoutRounds = 0
    private var nonWorkRounds = 0
    private var softRoundReminded = false
    private var softFailureRemindedForStreak = false
    private val repeatedFailureCounts = mutableMapOf<String, Int>()

    /**
     * 在一批工具调用完成后判定下一步。
     *
     * [round] 是当前循环轮次（从 1 起）。纯进度类工具（例如更新任务清单）不计入有效轮次，
     * 否则模型每轮顺手同步一次进度就会把预算吃光。
     */
    fun onToolBatchCompleted(round: Int, observations: List<ToolObservation>): Decision {
        if (observations.isEmpty()) return Decision.Continue
        if (observations.all { it.toolName in NON_WORK_TOOLS }) {
            nonWorkRounds += 1
            return Decision.Continue
        }
        val effectiveRound = (round - nonWorkRounds).coerceAtLeast(1)

        val anySucceeded = observations.any { it.ok }
        val allFailed = observations.all { !it.ok }
        val anyTimedOut = observations.any { it.timedOut }

        // 同一轮内重复的同签名调用只计 1 次，避免单轮抖动被误判成跨轮死循环。
        var triggeredRepeat: ToolObservation? = null
        val failedKeysThisRound = linkedSetOf<String>()
        observations.forEach { obs ->
            val key = "${obs.toolName}|${obs.argsSignature}"
            if (obs.ok) {
                repeatedFailureCounts.remove(key)
            } else if (failedKeysThisRound.add(key)) {
                val count = (repeatedFailureCounts[key] ?: 0) + 1
                repeatedFailureCounts[key] = count
                if (count >= config.hardRepeatedFailureSignature && triggeredRepeat == null) {
                    triggeredRepeat = obs
                }
            }
        }

        if (allFailed) {
            consecutiveFailedRounds += 1
        } else if (anySucceeded) {
            consecutiveFailedRounds = 0
            softFailureRemindedForStreak = false
        }
        if (anyTimedOut) {
            consecutiveTimeoutRounds += 1
        } else if (anySucceeded) {
            consecutiveTimeoutRounds = 0
        }

        val lastFailure = observations.lastOrNull { !it.ok }

        // 硬熔断优先于软提醒：真死循环不必再等轮数用尽。
        if (consecutiveTimeoutRounds >= config.hardConsecutiveTimeouts) {
            return hardStop(
                reasonCode = REASON_CONSECUTIVE_TIMEOUTS,
                headline = "工具已连续 $consecutiveTimeoutRounds 轮超时",
                lastFailure = lastFailure,
            )
        }
        if (consecutiveFailedRounds >= config.hardConsecutiveFailures) {
            return hardStop(
                reasonCode = REASON_CONSECUTIVE_FAILURES,
                headline = "工具已连续失败 $consecutiveFailedRounds 轮",
                lastFailure = lastFailure,
            )
        }
        triggeredRepeat?.let { repeated ->
            return hardStop(
                reasonCode = REASON_REPEATED_FAILURE,
                headline = "同一失败调用已重复 ${config.hardRepeatedFailureSignature} 次（${repeated.toolName}）",
                lastFailure = repeated,
            )
        }
        if (effectiveRound >= config.hardStopRound) {
            return hardStop(
                reasonCode = REASON_MAX_ROUNDS,
                headline = "已连续执行 $effectiveRound 轮工具调用，达到本次执行轮数上限",
                lastFailure = lastFailure,
            )
        }

        if (consecutiveFailedRounds == config.softConsecutiveFailures && !softFailureRemindedForStreak) {
            softFailureRemindedForStreak = true
            return Decision.SoftRemind(
                reasonCode = REASON_SOFT_CONSECUTIVE_FAILURES,
                reminderText = "\n\n[Runtime 提醒] 工具已连续失败 $consecutiveFailedRounds 轮。" +
                    "请先停下来判断根因，换方法或直接向用户确认前提，不要重复同样的调用。",
            )
        }
        if (effectiveRound == config.softReminderRound && !softRoundReminded) {
            softRoundReminded = true
            return Decision.SoftRemind(
                reasonCode = REASON_SOFT_MAX_ROUNDS,
                reminderText = "\n\n[Runtime 提醒] 本次任务已连续执行 $effectiveRound 轮工具调用。" +
                    "请评估是否已有足够信息收敛作答，或先用一句话同步进展。",
            )
        }

        return Decision.Continue
    }

    private fun hardStop(
        reasonCode: String,
        headline: String,
        lastFailure: ToolObservation?,
    ): Decision.HardStop {
        val detail = lastFailure?.let { obs ->
            val parts = buildList {
                add("最近失败工具：${obs.toolName}")
                obs.errorCode?.takeIf { it.isNotBlank() }?.let { add("错误码 $it") }
                obs.errorSummary?.takeIf { it.isNotBlank() }?.let { add(it) }
            }
            "\n- " + parts.joinToString(" · ")
        }.orEmpty()
        return Decision.HardStop(
            reasonCode = reasonCode,
            userSummary = "已自动暂停：$headline。$detail",
            stopReason = STOP_LOOP_GUARD,
        )
    }

    companion object {
        const val REASON_CONSECUTIVE_TIMEOUTS = "CONSECUTIVE_TIMEOUTS"
        const val REASON_CONSECUTIVE_FAILURES = "CONSECUTIVE_FAILURES"
        const val REASON_REPEATED_FAILURE = "REPEATED_FAILURE"
        const val REASON_MAX_ROUNDS = "MAX_ROUNDS"
        const val REASON_SOFT_CONSECUTIVE_FAILURES = "SOFT_CONSECUTIVE_FAILURES"
        const val REASON_SOFT_MAX_ROUNDS = "SOFT_MAX_ROUNDS"

        /** 与 SubagentActivitySnapshot 的停止原因保持同一套字面量，避免上层要额外映射。 */
        const val STOP_LOOP_GUARD = "loop_guard"

        /** 纯进度同步类工具，不消耗有效轮次预算。 */
        private val NON_WORK_TOOLS = setOf("update_task_list")

        private val WHITESPACE = Regex("\\s+")
        private const val MAX_SIGNATURE_CHARS = 256
        private const val MAX_ERROR_SUMMARY_CHARS = 120

        /**
         * 从工具调用与其结果构造观测快照。
         *
         * 结果约定：JSON 里 `ok=false` 或存在非零 `exit_code` 视为失败；
         * `timed_out=true`、`code=FILE_TIMEOUT`、`exit_code=-2` 视为超时。
         */
        fun observe(
            call: AgentModelClient.ToolCall,
            result: AgentModelClient.ToolResult,
        ): ToolObservation {
            val json = runCatching { JSONObject(result.content) }.getOrNull()
            val ok = json?.optBoolean("ok", true) ?: true
            val code = json?.optString("code")?.trim()?.takeIf { it.isNotEmpty() }
            val exitCode = if (json != null && json.has("exit_code") && !json.isNull("exit_code")) {
                json.optInt("exit_code", 0)
            } else {
                null
            }
            val timedOut = json?.optBoolean("timed_out", false) == true ||
                code == "FILE_TIMEOUT" ||
                exitCode == -2
            val rawMessage = json?.optString("message")?.trim().orEmpty()
                .ifBlank { json?.optString("stderr")?.trim().orEmpty() }
                .ifBlank { if (exitCode != null && exitCode != 0) "exit_code=$exitCode" else "" }
            val summary = rawMessage
                .replace(WHITESPACE, " ")
                .trim()
                .take(MAX_ERROR_SUMMARY_CHARS)
                .takeIf { it.isNotEmpty() }
            return ToolObservation(
                toolName = call.name,
                argsSignature = normalizeArgsSignature(call.argumentsJson),
                ok = ok && (exitCode == null || exitCode == 0),
                timedOut = timedOut,
                errorCode = code,
                errorSummary = summary,
            )
        }

        /**
         * 参数签名：键排序后重新拼接，忽略 description 这类纯说明字段。
         *
         * 目的是让「同一工具同一参数」能稳定判等，而不被 JSON 键顺序或说明文案干扰。
         */
        internal fun normalizeArgsSignature(argumentsJson: String): String {
            val trimmed = argumentsJson.trim()
            if (trimmed.isEmpty()) return "{}"
            val parsed = runCatching { JSONObject(trimmed) }.getOrNull()
            val canonical = if (parsed != null) {
                parsed.remove("description")
                val keys = parsed.keys().asSequence().toList().sorted()
                buildString {
                    append('{')
                    keys.forEachIndexed { index, key ->
                        if (index > 0) append(',')
                        append(JSONObject.quote(key)).append(':').append(parsed.opt(key)?.toString().orEmpty())
                    }
                    append('}')
                }
            } else {
                trimmed
            }
            return canonical.replace(WHITESPACE, " ").take(MAX_SIGNATURE_CHARS)
        }
    }
}
