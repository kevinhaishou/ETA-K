package io.github.mangi.eta.agent.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * 工具档位：按使用场景收窄本轮暴露给模型的工具集。
 *
 * 档位是「在用户已有开关之上的进一步收窄」，不会放宽任何权限：
 * 全能保持原样，开发只留读写文件与终端，纯聊则剥掉全部工具只留对话。
 * 权限判定仍在 AgentToolCapabilities 与各工具自己的前置检查里，档位只影响可见性。
 */
internal enum class AgentToolProfile(val wireValue: String) {
    /** 全能：所有已启用工具原样暴露。 */
    FULL("full"),

    /** 开发：文件、终端、技能与记忆；不暴露手机控制与浏览器。 */
    DEV("dev"),

    /** 纯聊：不暴露任何工具，纯对话。 */
    CHAT("chat"),
    ;

    companion object {
        fun fromWireValue(raw: String?): AgentToolProfile {
            val normalized = raw?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.wireValue == normalized } ?: FULL
        }
    }
}

/**
 * 档位过滤逻辑。
 *
 * 只做「按名字裁剪」这一件事，输入输出都是工具 JSON 数组，
 * 便于直接挂到既有 toolFilter 链路上，不侵入工具目录本身的构造。
 */
internal object AgentToolProfileFilter {

    /** 开发档保留的工具；其余手机控制、浏览器、个人数据全部隐藏。 */
    private val DEV_KEEP = setOf(
        "terminal",
        "read_file",
        "write_file",
        "edit_file",
        "list_directory",
        "glob_files",
        "grep_files",
        "stat_file",
        "memory_get",
        "memory_write",
        "skill_read",
        "skills_list",
        "update_task_list",
        "ask_user_question",
    )

    /**
     * 规划只读阶段（双阶段编排的 Planner）可用工具：
     * 只读文件/检索/记忆/技能与只读子代理 + 规划层交接工具，不含任何写操作与终端执行。
     */
    val READ_ONLY_PLAN_TOOLS: Set<String> = setOf(
        "read_file",
        "stat_file",
        "list_directory",
        "glob_files",
        "grep_files",
        "read_image",
        "web_search",
        "fetch_url",
        "image_search",
        "get_current_context",
        "search_apps",
        "device_status",
        "inspect_app",
        "browser_use",
        "memory_get",
        "character_memory_get",
        "skills_list",
        "skills_read",
        "skills_read_resource",
        "skills_list_curated",
        "skills_inspect_github",
        "plugin_list",
        "subagent",
        "update_task_list",
        "search_personal_orders",
        "search_notes",
        "search_system_memories",
        "read_personal_item",
        "summarize_bills",
        "personal_search",
        "personal_activity",
    )

    /** 纯聊档下仍允许的极少数「无副作用」工具；当前刻意留空，保持语义清晰。 */
    private val CHAT_KEEP = emptySet<String>()

    /**
     * 按档位裁剪工具数组。
     *
     * 全能档直接返回原数组，避免无谓的 JSON 复制开销。
     */
    fun apply(profile: AgentToolProfile, tools: JSONArray): JSONArray {
        if (profile == AgentToolProfile.FULL) return tools
        val keep = if (profile == AgentToolProfile.CHAT) CHAT_KEEP else DEV_KEEP
        val filtered = JSONArray()
        for (index in 0 until tools.length()) {
            val item = tools.optJSONObject(index) ?: continue
            val name = item.optJSONObject("function")?.optString("name").orEmpty()
            if (name in keep) {
                filtered.put(JSONObject(item.toString()))
            }
        }
        return filtered
    }
}
