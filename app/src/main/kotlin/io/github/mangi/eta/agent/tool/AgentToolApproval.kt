package io.github.mangi.eta.agent.tool

import io.github.mangi.eta.config.Prefs
import java.util.concurrent.ConcurrentHashMap

/**
 * 敏感工具执行前的会话内审批。
 *
 * 命中的工具在聊天界面弹出审批卡（[AgentQuestionBus.Kind.TOOL_APPROVAL]），执行线程挂起
 * 直到用户允许/拒绝或 run 终止。审批结果由 [Outcome] 表达：
 *  - Approved：本次放行；若用户勾选「本次会话不再询问」，同会话后续同名工具直接放行。
 *  - Denied：拒绝或 run 已终止，工具不执行。
 *
 * 定时任务、后台等没有聊天界面的场景用 [skipUnlessSessionAllowed] 判定，绝不挂起等一张
 * 永远没人看见的卡。
 */
internal object AgentToolApproval {

    /** 需要人工确认才能执行的高影响工具。 */
    private val SENSITIVE_TOOLS = setOf(
        "terminal",
        "terminal_job",
        "terminal_daemon",
        "write_file",
        "edit_file",
        "app_state_control",
        "set_device_state",
        "set_alarm",
        "set_timer",
        "delete_calendar_event",
        "create_calendar_event",
        "create_calendar_events",
        "update_calendar_event",
    )

    private val sessionAllow = ConcurrentHashMap<String, MutableSet<String>>()

    sealed interface Outcome {
        data object Approved : Outcome
        data class Denied(val code: String, val message: String) : Outcome
    }

    /** 是否属于需要审批的工具。 */
    fun requiresApproval(toolName: String): Boolean = toolName in SENSITIVE_TOOLS

    /** 当前会话是否已对同名工具放行。 */
    fun isAllowedForSession(conversationId: String?, toolName: String): Boolean {
        if (conversationId == null) return false
        return sessionAllow[conversationId]?.contains(toolName) == true
    }

    /** 记录「本次会话放行」。 */
    fun allowForSession(conversationId: String?, toolName: String) {
        if (conversationId == null) return
        sessionAllow.getOrPut(conversationId) { mutableSetOf() }.add(toolName)
    }

    /** run 结束时释放该会话的放行记录，避免跨轮次无限累积。 */
    fun clearSession(conversationId: String?) {
        if (conversationId == null) return
        sessionAllow.remove(conversationId)
    }

    /**
     * 请求审批并阻塞等待，直到用户应答或 run 终止。
     *
     * @param isCancelled run 是否已终止；终止后立即按拒绝返回，不留悬挂点。
     */
    fun request(
        conversationId: String?,
        toolName: String,
        argsSummary: String?,
        allowSession: Boolean,
        isCancelled: () -> Boolean,
    ): Outcome {
        if (!requiresApproval(toolName)) return Outcome.Approved
        if (isAllowedForSession(conversationId, toolName)) return Outcome.Approved
        // 审批开关关闭时直接放行，不打扰用户。
        if (!Prefs.toolApprovalEnabled()) return Outcome.Approved

        val id = "approval-${System.nanoTime()}-$toolName"
        val answer = try {
            AgentQuestionBus.ask(
                AgentQuestionBus.PendingQuestion(
                    id = id,
                    kind = AgentQuestionBus.Kind.TOOL_APPROVAL,
                    title = "需要确认：$toolName",
                    question = "模型请求执行 $toolName，确认后才会真正运行。",
                    toolName = toolName,
                    toolArgsSummary = argsSummary,
                    approvalSessionOption = allowSession,
                ),
                isCancelled = isCancelled,
            )
        } catch (_: InterruptedException) {
            return Outcome.Denied("CANCELLED", "本次运行已终止，工具 $toolName 未执行")
        }
        return when {
            answer.startsWith("APPROVE_SESSION") -> {
                allowForSession(conversationId, toolName)
                Outcome.Approved
            }
            answer.startsWith("APPROVE") -> Outcome.Approved
            else -> Outcome.Denied("USER_DENIED", "用户拒绝了工具 $toolName 的执行")
        }
    }

    /** 没有聊天界面（定时任务/后台）时的判定：按配置放行或拒绝，绝不挂起。 */
    fun skipUnlessSessionAllowed(conversationId: String?, toolName: String): Outcome {
        if (!requiresApproval(toolName)) return Outcome.Approved
        if (isAllowedForSession(conversationId, toolName)) return Outcome.Approved
        if (!Prefs.toolApprovalEnabled()) return Outcome.Approved
        return Outcome.Denied(
            "APPROVAL_REQUIRES_CHAT",
            "工具 $toolName 需要人工确认，当前没有可交互的聊天界面，本次未执行",
        )
    }
}
