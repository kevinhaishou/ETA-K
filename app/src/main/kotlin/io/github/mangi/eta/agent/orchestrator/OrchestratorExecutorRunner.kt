package io.github.mangi.eta.agent.orchestrator

import io.github.mangi.eta.agent.device.AgentDeviceProfile
import io.github.mangi.eta.agent.memory.AgentMemoryContext
import io.github.mangi.eta.agent.model.AgentLoop
import io.github.mangi.eta.agent.model.AgentLoopGuard
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.runtime.AgentRunCancelledException
import io.github.mangi.eta.agent.runtime.AgentRunController
import io.github.mangi.eta.agent.runtime.ipc.AgentEvent
import io.github.mangi.eta.agent.skill.SkillContext
import io.github.mangi.eta.agent.subagent.SubagentActivitySnapshot
import io.github.mangi.eta.agent.subagent.SubagentStepSnapshot
import io.github.mangi.eta.agent.tasklist.AgentTaskListToolCatalog
import io.github.mangi.eta.agent.tasklist.TaskListItemStatus
import io.github.mangi.eta.agent.tasklist.TaskListSnapshot
import io.github.mangi.eta.agent.terminal.TerminalExecutionContext
import io.github.mangi.eta.agent.tool.AgentToolCapabilities
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray
import org.json.JSONObject

/**
 * 双阶段编排器的执行层（Executor）运行器。
 *
 * 在独立空历史上下文中按冻结计划高速执行，并通过：
 * 1. `SubagentProgress` 复用现有实时活动卡片与详情抽屉；
 * 2. 合成 `update_task_list` 事件实时驱动底部进度条；
 * 3. `earlyStopToolName = report_to_planner`、`externalSteeringPending` 与
 *    `emitLoopGuardHardStopToUser = false` 实现异常、插话或验收完成时精准交回 Planner 复审。
 *
 * 本实现自持一份轻量步骤追踪（[ExecutorTracker]），与 `SubagentExecutor` 的追踪职责相同，
 * 但多了 `report_to_planner` 交回语义与计划清单联动，故不复用后者。
 */
internal class OrchestratorExecutorRunner(
    private val conversationKey: String,
    private val parentController: AgentRunController,
    private val executorConfigProvider: () -> AgentModelClient.ModelConfig,
    private val capabilitiesProvider: () -> AgentToolCapabilities,
    private val baseToolExecutor: AgentModelClient.ToolExecutor,
    private val skillContext: SkillContext,
    private val memoryContext: AgentMemoryContext,
    private val executorAdditionalTools: JSONArray,
    private val executionContext: TerminalExecutionContext?,
    private val baseExtraSystemContext: String = "",
    private val deviceProfile: AgentDeviceProfile? = null,
    private val onParentEvent: (AgentEvent) -> Unit,
    private val maxCycles: Int = OrchestratorPlannerPolicy.MAX_ORCHESTRATION_CYCLES,
    private val executorGuardConfig: AgentLoopGuard.Config = DEFAULT_EXECUTOR_GUARD_CONFIG,
    private val nanoTime: () -> Long = System::nanoTime,
    private val completeRunner: (ExecutorCompleteArgs) -> AgentModelClient.ModelResponse.Text =
        ::defaultCompleteRunner,
) {
    internal data class ExecutorCompleteArgs(
        val config: AgentModelClient.ModelConfig,
        val prompt: String,
        val toolExecutor: AgentModelClient.ToolExecutor,
        val runController: AgentRunController,
        val skillContext: SkillContext,
        val memoryContext: AgentMemoryContext,
        val additionalTools: JSONArray,
        val executionContext: TerminalExecutionContext?,
        val capabilitiesProvider: () -> AgentToolCapabilities,
        val sessionId: String,
        val operationId: String,
        val extraSystemContext: String,
        val deviceProfile: AgentDeviceProfile?,
        val toolFilter: (JSONArray) -> JSONArray,
        val loopGuardConfig: AgentLoopGuard.Config,
        val emitLoopGuardHardStopToUser: Boolean,
        val externalSteeringPending: () -> Boolean,
        val earlyStopToolName: String,
        val onLoopStopMeta: (AgentLoop.StopMeta) -> Unit,
        val onEvent: (AgentEvent) -> Unit,
    )

    private val cycleCounter = AtomicInteger(0)

    fun execute(
        parentRound: Int,
        toolCall: AgentModelClient.ToolCall,
    ): AgentModelClient.ToolResult {
        parentController.throwIfCancelled()
        val spec = OrchestratorPlanSpec.fromArgumentsJson(toolCall.argumentsJson)
            ?: return errorResult(
                code = "INVALID_ARGUMENTS",
                message = "handoff_to_executor 需要提供非空的 goal、plan（以及建议 2–8 条 steps）。",
            )
        val cycleIndex = cycleCounter.incrementAndGet()
        if (cycleIndex > maxCycles) {
            return errorResult(
                code = "ORCHESTRATION_CYCLE_LIMIT",
                message = "已达本轮最大编排次数（$maxCycles 次），不再派发新执行。请直接汇总已有发现或调用 ask_user_question 请用户拍板。",
            )
        }

        val executorConfig = runCatching { executorConfigProvider() }.getOrElse { throwable ->
            return errorResult(
                code = "EXECUTOR_CONFIG_ERROR",
                message = throwable.message ?: "无法加载执行层模型配置",
            )
        }
        val executorId = "exec_$cycleIndex"
        val modelLabel = executorConfig.modelDisplayName.ifBlank { executorConfig.model }
        val tracker = ExecutorTracker(
            subagentId = executorId,
            subagentType = EXECUTOR_TYPE_LABEL,
            description = spec.goal,
            prompt = spec.toInspectorPromptSummary(),
            model = modelLabel,
        )

        var lastEmitNanos = 0L
        var lastEmittedJson: String? = null
        fun publishSnapshot(force: Boolean): String {
            val now = nanoTime()
            if (!force && lastEmittedJson != null && now - lastEmitNanos < PROGRESS_THROTTLE_NANOS) {
                return lastEmittedJson.orEmpty()
            }
            val encoded = tracker.snapshot().encodeForWire()
            if (!force && encoded == lastEmittedJson) return encoded
            lastEmitNanos = now
            lastEmittedJson = encoded
            onParentEvent(
                AgentEvent.SubagentProgress(
                    round = parentRound,
                    toolCallId = toolCall.id,
                    subagentId = executorId,
                    subagentType = EXECUTOR_TYPE_LABEL,
                    snapshotJson = encoded,
                ),
            )
            return encoded
        }

        val taskSeq = AtomicInteger(0)
        val latestTaskSnapshot = AtomicReference<TaskListSnapshot?>(null)
        fun emitTaskListSnapshot(snapshot: TaskListSnapshot, tag: String) {
            latestTaskSnapshot.set(snapshot)
            val synthId = "orch-task-${toolCall.id}-$tag"
            val encoded = snapshot.encode()
            onParentEvent(
                AgentEvent.ToolStarted(
                    round = parentRound,
                    toolCallId = synthId,
                    name = AgentTaskListToolCatalog.TOOL_NAME,
                    argsPreview = snapshot.title ?: spec.goal,
                    command = encoded,
                ),
            )
            onParentEvent(
                AgentEvent.ToolFinished(
                    round = parentRound,
                    toolCallId = synthId,
                    name = AgentTaskListToolCatalog.TOOL_NAME,
                    resultSummary = "${snapshot.completedCount}/${snapshot.totalCount}",
                    imageCount = 0,
                    imageBytes = 0,
                    success = snapshot.failedCount == 0,
                    command = encoded,
                ),
            )
        }

        publishSnapshot(force = true)
        emitTaskListSnapshot(spec.toInitialTaskListSnapshot(cycleIndex), "init")

        val childController = AgentRunController()
        val controllerBinding = parentController.register(childController::cancel)
        var stopMeta: AgentLoop.StopMeta? = null

        val executorToolExecutor = AgentModelClient.ToolExecutor { subCall ->
            parentController.throwIfCancelled()
            childController.throwIfCancelled()
            when (subCall.name) {
                AgentOrchestratorToolCatalog.REPORT_TOOL_NAME -> {
                    val report = OrchestratorExecutorReport.parseReportToolArguments(subCall.argumentsJson)
                        ?: return@ToolExecutor errorResult(
                            code = "INVALID_ARGUMENTS",
                            message = "report_to_planner 需要提供有效的 status 与非空 summary。",
                        )
                    AgentModelClient.ToolResult(
                        content = JSONObject()
                            .put("ok", true)
                            .put("status", report.status.wireValue)
                            .toString(),
                        command = subCall.argumentsJson,
                    )
                }
                AgentOrchestratorToolCatalog.HANDOFF_TOOL_NAME,
                "ask_user_question",
                "subagent",
                "subagent_profile",
                -> errorResult(
                    code = "EXECUTOR_TOOL_FORBIDDEN",
                    message = "执行层禁止直接调用 ${subCall.name}；如需重新规划或询问用户，请调用 " +
                        "${AgentOrchestratorToolCatalog.REPORT_TOOL_NAME} 交回规划层。",
                )
                else -> baseToolExecutor.execute(subCall)
            }
        }

        val combinedExtraSystem = listOf(
            baseExtraSystemContext.trim(),
            spec.toFrozenSystemPrompt(cycleIndex, maxCycles),
        ).filter { it.isNotBlank() }.joinToString("\n\n")

        val promptText = "请严格按照系统提示中的 <frozen_execution_plan> 执行任务「${spec.goal}」。" +
            "推进关键阶段时调用 update_task_list 同步步骤进度，完成验收或遇到卡点/回交条件时立即调用 " +
            "${AgentOrchestratorToolCatalog.REPORT_TOOL_NAME} 交回规划层。"

        return try {
            val response = completeRunner(
                ExecutorCompleteArgs(
                    config = executorConfig,
                    prompt = promptText,
                    toolExecutor = executorToolExecutor,
                    runController = childController,
                    skillContext = skillContext,
                    memoryContext = memoryContext,
                    additionalTools = executorAdditionalTools,
                    executionContext = executionContext,
                    capabilitiesProvider = capabilitiesProvider,
                    sessionId = "$conversationKey-$executorId",
                    operationId = "${toolCall.id}-$executorId",
                    extraSystemContext = combinedExtraSystem,
                    deviceProfile = deviceProfile,
                    toolFilter = OrchestratorPlannerPolicy::filterExecutorTools,
                    loopGuardConfig = executorGuardConfig,
                    emitLoopGuardHardStopToUser = false,
                    externalSteeringPending = { parentController.hasPendingSteering },
                    earlyStopToolName = AgentOrchestratorToolCatalog.REPORT_TOOL_NAME,
                    onLoopStopMeta = { meta -> stopMeta = meta },
                    onEvent = { childEvent ->
                        val force = tracker.onChildEvent(childEvent)
                        publishSnapshot(force = force)
                        if (childEvent is AgentEvent.ToolFinished &&
                            childEvent.name == AgentTaskListToolCatalog.TOOL_NAME &&
                            !childEvent.command.isNullOrBlank()
                        ) {
                            TaskListSnapshot.decode(childEvent.command)?.let { snap ->
                                emitTaskListSnapshot(snap, "u${taskSeq.incrementAndGet()}")
                            }
                        }
                    },
                ),
            )
            val meta = stopMeta
            val toolCallsCount = tracker.toolCount()
            val report = when (meta?.stopKind) {
                AgentLoop.StopKind.EARLY_TOOL_STOP -> {
                    val rawArgs = meta.earlyStopToolResult?.command.orEmpty()
                    OrchestratorExecutorReport.parseReportToolArguments(rawArgs)?.copy(
                        toolCalls = toolCallsCount,
                        model = modelLabel,
                    ) ?: OrchestratorExecutorReport(
                        status = OrchestratorExecutorReport.Status.COMPLETED,
                        summary = response.content.ifBlank { "执行层已交回控制权。" },
                        toolCalls = toolCallsCount,
                        model = modelLabel,
                    )
                }
                AgentLoop.StopKind.STEERING_INTERRUPTED -> {
                    val headline = response.content
                        .ifBlank { "检测到用户中途补充指令，执行层已暂停并交回规划层。" }
                    OrchestratorExecutorReport(
                        status = OrchestratorExecutorReport.Status.STEERING_INTERRUPTED,
                        summary = buildCheckpointSummary(
                            headline = headline,
                            latestSnapshot = latestTaskSnapshot.get(),
                            tracker = tracker,
                        ),
                        changedFiles = tracker.modifiedFileHints(),
                        toolCalls = toolCallsCount,
                        model = modelLabel,
                    )
                }
                AgentLoop.StopKind.LOOP_GUARD -> {
                    val headline = response.content
                        .ifBlank { "执行层触发循环守卫，已交回规划层复审。" }
                    OrchestratorExecutorReport(
                        status = OrchestratorExecutorReport.Status.GUARD_TRIGGERED,
                        summary = buildCheckpointSummary(
                            headline = headline,
                            latestSnapshot = latestTaskSnapshot.get(),
                            tracker = tracker,
                        ),
                        changedFiles = tracker.modifiedFileHints(),
                        blocker = headline.take(400).takeIf { it.isNotBlank() },
                        toolCalls = toolCallsCount,
                        guardReasonCode = meta.guardReasonCode,
                        model = modelLabel,
                    )
                }
                else -> OrchestratorExecutorReport(
                    status = OrchestratorExecutorReport.Status.COMPLETED,
                    summary = response.content.ifBlank { "执行已完成。" },
                    toolCalls = toolCallsCount,
                    model = modelLabel,
                )
            }

            if (report.status.isOk) {
                tracker.markCompleted(report.summary)
                emitTaskListSnapshot(
                    spec.toTerminalTaskListSnapshot(cycleIndex, succeeded = true, latestTaskSnapshot.get(), null),
                    "done",
                )
            } else {
                tracker.markFailed(report.blocker ?: report.summary, report.summary)
                emitTaskListSnapshot(
                    spec.toTerminalTaskListSnapshot(
                        cycleIndex = cycleIndex,
                        succeeded = false,
                        latestSnapshot = latestTaskSnapshot.get(),
                        failureDetail = report.blocker ?: report.summary,
                    ),
                    "done",
                )
            }
            val terminalSnapshot = publishSnapshot(force = true)
            AgentModelClient.ToolResult(
                content = report.toPlannerToolResultJson(cycleIndex, maxCycles).toString(),
                sensitive = meta?.sensitiveToolCallIds?.isNotEmpty() == true,
                command = terminalSnapshot,
            )
        } catch (throwable: Throwable) {
            val cancelled = parentController.isCancelled ||
                childController.isCancelled ||
                throwable is AgentRunCancelledException
            val partial = tracker.partialOutput()
            val errorMsg = if (cancelled) "已停止" else (throwable.message ?: throwable.javaClass.simpleName)
            if (cancelled) tracker.markCancelled(partial) else tracker.markFailed(errorMsg, partial)
            emitTaskListSnapshot(
                spec.toTerminalTaskListSnapshot(cycleIndex, succeeded = false, latestTaskSnapshot.get(), errorMsg),
                "done",
            )
            val terminalSnapshot = publishSnapshot(force = true)
            if (parentController.isCancelled) throw AgentRunCancelledException()
            val report = OrchestratorExecutorReport(
                status = if (cancelled) {
                    OrchestratorExecutorReport.Status.CANCELLED
                } else {
                    OrchestratorExecutorReport.Status.FAILED
                },
                summary = if (partial.isNotBlank()) "$errorMsg\n已产出：$partial" else errorMsg,
                blocker = errorMsg,
                toolCalls = tracker.toolCount(),
                model = modelLabel,
            )
            AgentModelClient.ToolResult(
                content = report.toPlannerToolResultJson(cycleIndex, maxCycles).toString(),
                command = terminalSnapshot,
            )
        } finally {
            controllerBinding.close()
        }
    }

    private fun buildCheckpointSummary(
        headline: String,
        latestSnapshot: TaskListSnapshot?,
        tracker: ExecutorTracker,
    ): String = buildString {
        appendLine(headline.trim())
        if (latestSnapshot != null && latestSnapshot.items.isNotEmpty()) {
            appendLine()
            appendLine("【任务清单断点】")
            latestSnapshot.items.forEach { item ->
                val stateLabel = when (item.status) {
                    TaskListItemStatus.COMPLETED -> "已完成"
                    TaskListItemStatus.IN_PROGRESS -> "进行中"
                    TaskListItemStatus.FAILED -> "已暂停"
                    TaskListItemStatus.PENDING -> "待办"
                }
                append("- [").append(stateLabel).append("] ").append(item.title)
                item.detail?.trim()?.takeIf { it.isNotBlank() }?.let {
                    append("：").append(it.take(120))
                }
                appendLine()
            }
        }
        val digest = tracker.buildProgressDigest()
        if (digest.isNotBlank()) {
            appendLine()
            appendLine("【最近执行轨迹】")
            appendLine(digest)
        }
    }.trim()

    private fun errorResult(code: String, message: String): AgentModelClient.ToolResult =
        AgentModelClient.ToolResult(
            content = JSONObject()
                .put("ok", false)
                .put("code", code)
                .put("message", message)
                .toString(),
        )

    companion object {
        const val EXECUTOR_TYPE_LABEL = "executor"
        private const val PROGRESS_THROTTLE_NANOS = 200_000_000L

        val DEFAULT_EXECUTOR_GUARD_CONFIG = AgentLoopGuard.Config(
            softReminderRound = 18,
            hardStopRound = 28,
            softConsecutiveFailures = 2,
            hardConsecutiveFailures = 3,
            hardConsecutiveTimeouts = 2,
            hardRepeatedFailureSignature = 2,
        )

        private fun defaultCompleteRunner(args: ExecutorCompleteArgs): AgentModelClient.ModelResponse.Text =
            AgentModelClient.complete(
                config = args.config,
                prompt = args.prompt,
                toolExecutor = args.toolExecutor,
                history = emptyList(),
                runController = args.runController,
                skillContext = args.skillContext,
                memoryContext = args.memoryContext,
                additionalTools = args.additionalTools,
                executionContext = args.executionContext,
                capabilitiesProvider = args.capabilitiesProvider,
                sessionId = args.sessionId,
                operationId = args.operationId,
                extraSystemContext = args.extraSystemContext,
                deviceProfile = args.deviceProfile,
                toolFilter = args.toolFilter,
                onEvent = args.onEvent,
                loopGuardConfig = args.guardConfigForRun(),
                emitLoopGuardHardStopToUser = args.emitLoopGuardHardStopToUser,
                externalSteeringPending = args.externalSteeringPending,
                earlyStopToolName = args.earlyStopToolName,
                onLoopStopMeta = args.onLoopStopMeta,
            )

        private fun ExecutorCompleteArgs.guardConfigForRun(): AgentLoopGuard.Config = loopGuardConfig
    }
}

/**
 * 执行层步骤追踪：从子运行事件流中抽取思考块、工具调用、用量与最终汇报，
 * 产出一份可跨进程传输的 [SubagentActivitySnapshot]。
 */
private class ExecutorTracker(
    private val subagentId: String,
    private val subagentType: String,
    private val description: String,
    private val prompt: String,
    private val model: String,
) {
    private val lock = Any()
    private val steps = mutableListOf<SubagentStepSnapshot>()
    private var totalToolSteps = 0
    private var status = SubagentActivitySnapshot.STATUS_RUNNING
    private var currentAction = "正在执行…"
    private val roundTexts = linkedMapOf<Int, StringBuilder>()
    private var finalOutput = ""
    private var errorText: String? = null
    private var inputTokens = 0
    private var outputTokens = 0
    private var cachedTokens = 0
    private var cacheWriteTokens = 0
    private var reasoningTokens = 0
    private var llmMs = 0L

    fun onChildEvent(event: AgentEvent): Boolean = synchronized(lock) {
        when (event) {
            is AgentEvent.RoundStarted -> {
                currentAction = if (event.round <= 1) "正在执行…" else "第 ${event.round} 轮执行…"
                true
            }

            is AgentEvent.AssistantBlockDelta -> when (event.kind) {
                AgentEvent.AssistantBlockKind.THINKING -> {
                    val stepId = "thinking-${event.round}-${event.index}"
                    val existing = steps.indexOfFirst { it.id == stepId }
                    if (existing >= 0) {
                        val current = steps[existing]
                        steps[existing] = current.copy(
                            detail = (current.detail + event.delta).takeLastUtf16Safe(MAX_DETAIL_CHARS),
                            status = SubagentStepSnapshot.STATUS_RUNNING,
                        )
                    } else {
                        appendBounded(
                            SubagentStepSnapshot(
                                id = stepId,
                                kind = SubagentStepSnapshot.KIND_THINKING,
                                title = "思考",
                                detail = event.delta.takeLastUtf16Safe(MAX_DETAIL_CHARS),
                                status = SubagentStepSnapshot.STATUS_RUNNING,
                            ),
                        )
                    }
                    false
                }
                AgentEvent.AssistantBlockKind.TEXT -> {
                    roundTexts.getOrPut(event.round) { StringBuilder() }.append(event.delta)
                    false
                }
                AgentEvent.AssistantBlockKind.TOOL_CALL -> false
            }

            is AgentEvent.AssistantBlockEnd -> when (event.kind) {
                AgentEvent.AssistantBlockKind.THINKING -> {
                    val stepId = "thinking-${event.round}-${event.index}"
                    val existing = steps.indexOfFirst { it.id == stepId }
                    if (existing >= 0) {
                        val current = steps[existing]
                        steps[existing] = current.copy(
                            detail = (event.replacementContent ?: current.detail)
                                .trim()
                                .takeLastUtf16Safe(MAX_DETAIL_CHARS),
                            status = SubagentStepSnapshot.STATUS_SUCCESS,
                        )
                    }
                    true
                }
                AgentEvent.AssistantBlockKind.TEXT -> {
                    if (event.replacementContent != null) {
                        roundTexts[event.round] = StringBuilder(event.replacementContent)
                    }
                    true
                }
                AgentEvent.AssistantBlockKind.TOOL_CALL -> false
            }

            is AgentEvent.ToolStarted -> {
                finishRunningThinking()
                val stepId = "tool-${event.round}-${event.toolCallId}"
                val title = event.argsPreview.ifBlank { event.name }
                if (steps.none { it.id == stepId }) {
                    totalToolSteps += 1
                    appendBounded(
                        SubagentStepSnapshot(
                            id = stepId,
                            kind = SubagentStepSnapshot.KIND_TOOL,
                            title = title,
                            detail = event.command?.trim().orEmpty().takeUtf16Safe(MAX_DETAIL_CHARS),
                            status = SubagentStepSnapshot.STATUS_RUNNING,
                            toolName = event.name,
                        ),
                    )
                }
                currentAction = title
                true
            }

            is AgentEvent.ToolFinished -> {
                val stepId = "tool-${event.round}-${event.toolCallId}"
                val index = steps.indexOfLast { it.id == stepId }
                if (index >= 0) {
                    val current = steps[index]
                    val head = current.detail.takeIf { it.isNotBlank() }
                    val combined = listOfNotNull(
                        head,
                        event.resultSummary.trim().takeIf { it.isNotBlank() },
                    ).joinToString("\n").takeUtf16Safe(MAX_DETAIL_CHARS)
                    steps[index] = current.copy(
                        status = if (event.success == false) {
                            SubagentStepSnapshot.STATUS_FAILED
                        } else {
                            SubagentStepSnapshot.STATUS_SUCCESS
                        },
                        detail = combined,
                    )
                }
                currentAction = "正在分析结果…"
                true
            }

            is AgentEvent.UsageReceived -> {
                event.usage.inputTokens?.let { inputTokens = it }
                event.usage.outputTokens?.let { outputTokens = it }
                event.usage.cachedTokens?.let { cachedTokens = it }
                event.usage.cacheWriteTokens?.let { cacheWriteTokens = it }
                event.usage.reasoningTokens?.let { reasoningTokens = it }
                event.usage.llmMs?.let { llmMs = it }
                false
            }

            is AgentEvent.ModelRetryScheduled -> {
                val seconds = (event.delayMs / 1_000).coerceAtLeast(1)
                currentAction = "模型暂时不可用，${seconds} 秒后重试（${event.attempt}/${event.maxAttempts}）…"
                true
            }

            else -> false
        }
    }

    fun markCompleted(content: String) = synchronized(lock) {
        finishRunningThinking()
        status = SubagentActivitySnapshot.STATUS_COMPLETED
        finalOutput = content.trim().takeUtf16Safe(MAX_OUTPUT_CHARS)
        currentAction = if (totalToolSteps > 0) "完成 · $totalToolSteps 次工具调用" else "完成"
    }

    fun markFailed(error: String, partial: String) = synchronized(lock) {
        finishAllRunning(SubagentStepSnapshot.STATUS_FAILED)
        status = SubagentActivitySnapshot.STATUS_FAILED
        errorText = error.takeUtf16Safe(1_000)
        if (partial.isNotBlank()) finalOutput = partial.takeUtf16Safe(MAX_OUTPUT_CHARS)
        currentAction = error.lineSequence().firstOrNull()?.takeUtf16Safe(80) ?: "执行失败"
    }

    fun markCancelled(partial: String) = synchronized(lock) {
        finishAllRunning(SubagentStepSnapshot.STATUS_FAILED)
        status = SubagentActivitySnapshot.STATUS_CANCELLED
        errorText = "已停止"
        if (partial.isNotBlank()) finalOutput = partial.takeUtf16Safe(MAX_OUTPUT_CHARS)
        currentAction = "已停止"
    }

    fun toolCount(): Int = synchronized(lock) { totalToolSteps }

    fun partialOutput(): String = synchronized(lock) {
        if (finalOutput.isNotBlank()) return finalOutput
        roundTexts.values.map { it.toString().trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n\n")
            .takeLastUtf16Safe(MAX_OUTPUT_CHARS)
    }

    fun buildProgressDigest(maxToolEntries: Int = 12): String = synchronized(lock) {
        val toolSteps = steps
            .filter {
                it.kind == SubagentStepSnapshot.KIND_TOOL &&
                    it.toolName != AgentTaskListToolCatalog.TOOL_NAME &&
                    it.toolName != AgentOrchestratorToolCatalog.REPORT_TOOL_NAME
            }
            .takeLast(maxToolEntries.coerceAtLeast(1))
        if (toolSteps.isEmpty()) return ""
        buildString {
            toolSteps.forEach { step ->
                val mark = when (step.status) {
                    SubagentStepSnapshot.STATUS_SUCCESS -> "✅"
                    SubagentStepSnapshot.STATUS_FAILED -> "❌"
                    else -> "⏳"
                }
                val summary = step.detail.lineSequence()
                    .map(String::trim)
                    .firstOrNull { it.isNotEmpty() }
                    ?.take(80)
                append("- ").append(mark).append(' ').append(step.title.ifBlank { step.toolName })
                if (!summary.isNullOrBlank() && summary != step.title) {
                    append("（").append(summary).append("）")
                }
                appendLine()
            }
        }.trim()
    }

    fun modifiedFileHints(maxEntries: Int = 10): List<String> = synchronized(lock) {
        val fileTools = setOf("write_file", "edit_file", "delete_file", "apply_patch")
        val seen = linkedSetOf<String>()
        for (step in steps) {
            if (step.kind != SubagentStepSnapshot.KIND_TOOL ||
                step.status != SubagentStepSnapshot.STATUS_SUCCESS ||
                step.toolName !in fileTools
            ) continue
            val candidate = step.detail.lineSequence()
                .map(String::trim)
                .firstOrNull { it.isNotEmpty() }
                ?.take(120)
                ?: step.title.trim().take(120)
            if (candidate.isNotEmpty()) {
                seen += candidate
                if (seen.size >= maxEntries) break
            }
        }
        seen.toList()
    }

    fun snapshot(): SubagentActivitySnapshot = synchronized(lock) {
        val liveOutput = if (finalOutput.isNotBlank()) {
            finalOutput
        } else {
            roundTexts.values.lastOrNull()?.toString()?.trim().orEmpty().takeLastUtf16Safe(MAX_OUTPUT_CHARS)
        }
        val usage = if (inputTokens > 0 || outputTokens > 0 || cachedTokens > 0 || llmMs > 0L) {
            io.github.mangi.eta.agent.subagent.SubagentUsageSnapshot(
                inputTokens = inputTokens,
                cachedTokens = cachedTokens,
                cacheWriteTokens = cacheWriteTokens,
                outputTokens = outputTokens,
                reasoningTokens = reasoningTokens,
                llmMs = llmMs,
            )
        } else {
            null
        }
        val retained = steps.takeLast(MAX_STEPS)
        SubagentActivitySnapshot(
            subagentId = subagentId,
            subagentType = subagentType,
            description = description,
            prompt = prompt,
            model = model,
            status = status,
            currentAction = currentAction,
            steps = retained,
            output = liveOutput,
            error = errorText,
            usage = usage,
            totalToolSteps = totalToolSteps,
            omittedSteps = (steps.size - retained.size).coerceAtLeast(0),
        )
    }

    private fun appendBounded(step: SubagentStepSnapshot) {
        if (steps.size >= MAX_STEPS) steps.removeAt(0)
        steps += step
    }

    private fun finishRunningThinking() {
        for (index in steps.indices) {
            val step = steps[index]
            if (step.kind == SubagentStepSnapshot.KIND_THINKING &&
                step.status == SubagentStepSnapshot.STATUS_RUNNING
            ) {
                steps[index] = step.copy(status = SubagentStepSnapshot.STATUS_SUCCESS)
            }
        }
    }

    private fun finishAllRunning(terminalStatus: String) {
        for (index in steps.indices) {
            val step = steps[index]
            if (step.status == SubagentStepSnapshot.STATUS_RUNNING) {
                steps[index] = step.copy(status = terminalStatus)
            }
        }
    }

    companion object {
        private const val MAX_DETAIL_CHARS = 2_000
        private const val MAX_OUTPUT_CHARS = 12_000
        private const val MAX_STEPS = 48
    }
}

/** 按 UTF-16 单元安全截取前缀。 */
private fun String.takeUtf16Safe(max: Int): String {
    if (max <= 0) return ""
    if (length <= max) return this
    val end = if (Character.isHighSurrogate(this[max - 1])) max - 1 else max
    return if (end <= 0) "" else substring(0, end)
}

/** 按 UTF-16 单元安全截取后缀。 */
private fun String.takeLastUtf16Safe(max: Int): String {
    if (max <= 0) return ""
    if (length <= max) return this
    val start = length - max
    val safeStart = if (Character.isLowSurrogate(this[start])) start + 1 else start
    return if (safeStart >= length) "" else substring(safeStart)
}
