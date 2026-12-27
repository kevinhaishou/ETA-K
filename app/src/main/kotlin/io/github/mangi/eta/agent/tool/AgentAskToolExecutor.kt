package io.github.mangi.eta.agent.tool

import io.github.mangi.eta.agent.model.provider.AgentModelClient
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * ask_user 工具执行器：把模型的问题发布到 [AgentQuestionBus] 并阻塞等待用户应答。
 *
 * 返回给模型的结果是 JSON：
 * - `{"ok":true,"answer":"..."}` 用户在选项里选了或自由输入；
 * - `{"ok":true,"answer":"","skipped":true}` 用户跳过；
 * - `{"ok":false,"code":"ASK_CANCELLED"}` run 被取消，挂起点被唤醒。
 *
 * 执行线程是 Runtime 的阻塞工具线程，因此可以直接按条件变量挂起，
 * 不需要协程桥接；用户提交后由 UI 线程 [AgentQuestionBus.submit] 唤醒。
 */
internal class AgentAskToolExecutor(
    private val isCancelled: () -> Boolean,
) {

    fun execute(call: AgentModelClient.ToolCall): AgentModelClient.ToolResult {
        val args = runCatching { JSONObject(call.argumentsJson.ifBlank { "{}" }) }
            .getOrElse {
                return AgentModelClient.ToolResult(
                    JSONObject()
                        .put("ok", false)
                        .put("code", "INVALID_ARGUMENT")
                        .put("message", "参数不是合法 JSON")
                        .toString(),
                )
            }
        val question = args.optString("question").trim()
        if (question.isBlank()) {
            return AgentModelClient.ToolResult(
                JSONObject()
                    .put("ok", false)
                    .put("code", "INVALID_ARGUMENT")
                    .put("message", "缺少 question")
                    .toString(),
            )
        }
        val title = args.optString("title").trim().ifBlank { "需要你的输入" }
        val options = args.optJSONArray("options")?.let { array ->
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optString(index).trim()
                    if (item.isNotEmpty()) add(item)
                }
            }
        }.orEmpty().take(6)
        val multiSelect = args.optBoolean("multi_select", false) && options.size > 1

        val id = "ask-${UUID.randomUUID()}"
        val answer = try {
            AgentQuestionBus.ask(
                AgentQuestionBus.PendingQuestion(
                    id = id,
                    kind = AgentQuestionBus.Kind.ASK_USER,
                    title = title,
                    question = question,
                    options = options,
                    multiSelect = multiSelect,
                ),
                isCancelled = isCancelled,
            )
        } catch (_: InterruptedException) {
            return AgentModelClient.ToolResult(
                JSONObject()
                    .put("ok", false)
                    .put("code", "ASK_CANCELLED")
                    .put("message", "本次运行已终止，用户未作答")
                    .toString(),
            )
        }

        val skipped = answer.isBlank() || answer == "__SKIPPED__"
        return AgentModelClient.ToolResult(
            JSONObject()
                .put("ok", true)
                .put("answer", if (skipped) "" else answer)
                .put("skipped", skipped)
                .apply {
                    if (multiSelect && !skipped) {
                        // 多选答案是 JSON 数组字符串，原样透传给模型，同时给一份可读列表。
                        put("answer_array", runCatching { JSONArray(answer) }.getOrNull() ?: JSONArray())
                    }
                }
                .toString(),
        )
    }
}
