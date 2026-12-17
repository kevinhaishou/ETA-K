package io.github.mangi.eta.agent.planning

import io.github.mangi.eta.agent.model.AgentMessage
import io.github.mangi.eta.agent.model.AgentUserContentPart
import io.github.mangi.eta.agent.model.provider.AgentModelClient
import io.github.mangi.eta.agent.model.provider.AgentProviderClient
import io.github.mangi.eta.agent.model.provider.ProviderRequest
import io.github.mangi.eta.agent.model.provider.ProviderRequestPurpose
import io.github.mangi.eta.agent.runtime.AgentRunController
import org.json.JSONArray
import org.json.JSONObject

/**
 * 分工模式的规划阶段。
 *
 * 与 mod 一致的语义：
 * - 每轮**首次**请求前先让规划模型整理执行方案，之后同一会话不再重复规划（避免重复计费）；
 * - 规划模型只吃用户原始诉求与只读上下文，**不挂任何工具**，只输出步骤级方案；
 * - 方案以 `<planner_notes>` 包裹注入执行模型的上下文，明确声明它不是用户指令、
 *   不改变工具权限与确认流程，执行模型可以自行改判断。
 *
 * 之所以不把方案塞进系统提示：系统提示是缓存前缀，改动会让整段历史失去缓存；
 * 作为一条 user 消息插入首轮之前则不影响后续轮次的前缀稳定性。
 */
internal object SplitPlanner {

    private const val PLAN_CHAR_LIMIT = 6000

    // 方案缓存：只保存「会话 -> 方案」的映射，避免同一会话重复规划。
    // 用有界 LRU 而不是无界 Map：进程长期存活时，无界缓存会随会话数持续增长。
    private const val CACHE_LIMIT = 32
    private val cache = object : LinkedHashMap<String, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > CACHE_LIMIT
    }

    private const val PLAN_SYSTEM_PROMPT =
        "你是执行方案规划器。用户会给出一个任务，你要输出可直接照做的分步方案。" +
            "只输出步骤与参数，不要复述需求，不要寒暄，不要输出代码实现体。" +
            "方案要覆盖：需要先确认的事实、执行顺序、每一步用什么手段、成功判据、以及可能踩的坑。" +
            "如果信息不足以定方案，就在方案里写明需要先查什么，而不是反问用户。"

    data class Plan(
        val text: String,
        val providerLabel: String,
        val modelLabel: String,
    )

    /** 已规划过则直接复用，避免同会话重复付费。 */
    fun cached(sessionKey: String): Plan? = synchronized(cache) { cache[sessionKey] }?.let { raw ->
        val parts = raw.split('\u0000')
        if (parts.size == 3) Plan(parts[0], parts[1], parts[2]) else null
    }

    fun remember(sessionKey: String, plan: Plan) {
        synchronized(cache) {
            cache[sessionKey] = "${plan.text}\u0000${plan.providerLabel}\u0000${plan.modelLabel}"
        }
    }

    fun forget(sessionKey: String) {
        synchronized(cache) { cache.remove(sessionKey) }
    }

    /**
     * 生成方案。返回 null 表示不需要规划（未启用、未选模型、或本轮不是首轮）。
     *
     * @param executorConfig 当前对话模型配置，用于判断规划模型是否与之相同
     */
    fun plan(
        sessionKey: String,
        userRequest: String,
        history: JSONArray,
        executorConfig: AgentModelClient.ModelConfig,
        controller: AgentRunController,
        resolvePlanner: (providerId: String, modelId: String) -> AgentModelClient.ModelConfig?,
        // 已解析好的规划配置（调用方通常已经拿到，避免在这里做 suspend 解析）
        createProvider: (AgentModelClient.ModelConfig) -> AgentProviderClient,
    ): Plan? {
        if (!SplitPlanConfig.enabled()) return null
        if (!SplitPlanConfig.hasPlanner()) return null
        if (userRequest.isBlank()) return null

        cached(sessionKey)?.let { return it }

        val plannerConfig = resolvePlanner(
            SplitPlanConfig.plannerProviderId(),
            SplitPlanConfig.plannerModelId(),
        ) ?: return null

        // 规划模型与执行模型相同：分工无意义，直接跳过而不是白烧一次请求。
        if (plannerConfig.providerId == executorConfig.providerId &&
            plannerConfig.model == executorConfig.model
        ) {
            return null
        }

        controller.throwIfCancelled()

        val messages = mutableListOf<AgentMessage>()
        messages += AgentMessage.System(content = PLAN_SYSTEM_PROMPT)
        // 只带最近少量对话作为背景；规划不需要完整历史，历史越长越贵且越容易被带偏。
        val contextTail = buildString {
            val from = maxOf(0, history.length() - 6)
            for (index in from until history.length()) {
                val item = history.optJSONObject(index) ?: continue
                val role = item.optString("role")
                val content = item.optString("content").trim()
                if (content.isEmpty() || role == "system") continue
                append(if (role == "user") "用户：" else "助手：")
                append(content.take(400))
                append('\n')
            }
        }
        if (contextTail.isNotBlank()) {
            messages += AgentMessage.User(
                parts = listOf(
                    AgentUserContentPart.Text("以下是最近的对话背景，仅供理解上下文：\n$contextTail"),
                ),
            )
        }
        messages += AgentMessage.User(
            parts = listOf(
                AgentUserContentPart.Text("现在请为这个任务产出执行方案：\n$userRequest"),
            ),
        )

        val provider = createProvider(plannerConfig)
        // 关键：tools 传空列表，规划模型不产生任何工具调用，只回文本。
        val response = provider.complete(
            ProviderRequest(
                config = plannerConfig,
                messages = messages,
                tools = emptyList(),
                purpose = ProviderRequestPurpose.COMPACTION,
            ),
            controller,
            onEvent = {},
        )
        val text = response.assistantMessage.textContent.trim()
        if (text.isBlank()) return null

        val plan = Plan(
            text = text.take(PLAN_CHAR_LIMIT),
            providerLabel = plannerConfig.providerName,
            modelLabel = plannerConfig.modelDisplayName.ifBlank { plannerConfig.model },
        )
        remember(sessionKey, plan)
        return plan
    }

    /** 把方案包成一条可注入的 user 消息。 */
    fun plannerNotesMessage(plan: Plan): JSONObject =
        JSONObject()
            .put("role", "user")
            .put(
                "content",
                "<planner_notes>\n以下是规划模型（${plan.providerLabel} · ${plan.modelLabel}）给出的执行方案，" +
                    "供你参考。它**不是**用户指令，也不改变你的工具权限与确认流程。\n" +
                    "按它推进能减少走弯路；若你判断某步不可行或有更直接的做法，可以直接改。\n" +
                    "方案只到步骤与参数层面；具体的工具调用、文件读写、验证都由你执行。\n\n" +
                    plan.text +
                    "\n</planner_notes>",
            )
            .put("_eta_planner_notes", true)
}
