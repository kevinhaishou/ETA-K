package io.github.mangi.eta.agent.subagent

import io.github.mangi.eta.agent.model.catalog.AgentToolSchema
import org.json.JSONArray
import org.json.JSONObject

/**
 * 声明给主 Agent 的同构 `subagent` 委派工具 Schema。
 *
 * 不预设硬编码职业角色，通过 `readonly` 与 `fork` 两个正交原语控制副作用边界与上下文继承，
 * 使主会话与子分身共享一致的系统提示与工具前缀缓存。
 */
internal object AgentSubagentToolCatalog {
    const val TOOL_NAME = "subagent"
    /** 保留历史工具名常量仅用于旧会话日志摘要兼容渲染，不再向模型发布该工具。 */
    const val LEGACY_PROFILE_TOOL_NAME = "subagent_profile"

    val names = setOf(TOOL_NAME)

    fun appendSchemas(tools: JSONArray) {
        tools.put(schema())
    }

    fun schema(): JSONObject {
        val description = "Delegate a focused subtask to an isolated subagent and return its summary, keeping verbose tool outputs out of the main context. Call multiple independent subtasks in parallel. Use readonly=true for research/evidence gathering; fork=true inherits completed turns and reuses the prefix cache, while fork=false starts clean."
        val properties = JSONObject()
            .put(
                "description",
                JSONObject()
                    .put("type", "string")
                    .put("minLength", 1)
                    .put("maxLength", 120)
                    .put("description", "Short timeline title in the user's language (3-8 words/chars)."),
            )
            .put(
                "name",
                JSONObject()
                    .put("type", "string")
                    .put("maxLength", 32)
                    .put(
                        "description",
                        "Optional unique slug within this conversation: 1-32 lowercase letters, digits, or hyphens starting with a letter (e.g. \"crash-log\", \"ui-fixer\"), cannot be \"lead\"; defaults to \"agent-1\", \"agent-2\".",
                    ),
            )
            .put(
                "prompt",
                JSONObject()
                    .put("type", "string")
                    .put("minLength", 1)
                    .put("maxLength", 24_000)
                    .put("description", "Task instructions: include goal, paths, scope, and done criteria when fork=false; write only incremental instructions when using fork=true or resume."),
            )
            .put(
                "readonly",
                JSONObject()
                    .put("type", "boolean")
                    .put(
                        "description",
                        "Optional (default false). Enables an executor-level read-only sandbox blocking file writes, shell commands, device changes, and screen gestures.",
                    ),
            )
            .put(
                "profile",
                JSONObject()
                    .put("type", "string")
                    .put(
                        "description",
                        "可选。Subagent Profile 名：内置 explore（只读探索）/ coder（工程执行）/ plan（只读规划），" +
                            "或用户在工作区 agents/<name>.md 定义的自定义 Profile。指定后按该 Profile 的系统提示与工具白名单执行；" +
                            "只读 Profile 会强制 readonly。省略时使用通用同构子智能体。",
                    ),
            )
            .put(
                "fork",
                JSONObject()
                    .put("type", "boolean")
                    .put(
                        "description",
                        "Optional (default false). Inherits completed turns from the current conversation and reuses the prefix cache; cannot be combined with resume.",
                    ),
            )
            .put(
                "resume",
                JSONObject()
                    .put("type", "string")
                    .put("maxLength", 64)
                    .put(
                        "description",
                        "Optional subagent_id returned earlier in this conversation (e.g. \"crash-log\" or \"agent-1\") to continue its context.",
                    ),
            )
        val parameters = JSONObject()
            .put("type", "object")
            .put("properties", properties)
            .put("required", JSONArray(listOf("description", "prompt")))
            .put("additionalProperties", false)
        return AgentToolSchema.function(
            name = TOOL_NAME,
            description = description,
            parameters = parameters,
        )
    }
}
