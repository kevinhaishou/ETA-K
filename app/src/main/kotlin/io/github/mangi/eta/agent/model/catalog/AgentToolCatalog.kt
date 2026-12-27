package io.github.mangi.eta.agent.model.catalog

import io.github.mangi.eta.agent.inspect.AppInspectToolCatalog
import io.github.mangi.eta.agent.model.AgentAskToolCatalog
import io.github.mangi.eta.agent.question.AgentUserQuestionToolCatalog
import io.github.mangi.eta.agent.tasklist.AgentTaskListToolCatalog
import io.github.mangi.eta.agent.tool.AgentConsolidatedTools
import io.github.mangi.eta.agent.tool.AgentToolCapabilities
import io.github.mangi.eta.config.Prefs
import org.json.JSONArray

/** 声明模型可见的工具及其 JSON Schema；不包含任何执行逻辑。 */
internal object AgentToolCatalog {
    fun build(
        terminalTools: Boolean,
        browserTools: Boolean,
        deviceDirectTools: Boolean = true,
        deviceSensitiveReadTools: Boolean = false,
        deviceSensitiveActionTools: Boolean = false,
        appInspectTools: Boolean = false,
        appInspectAdvanced: Boolean = false,
        skillGitHubDiscovery: Boolean = false,
        skillGitHubInstall: Boolean = false,
        memoryTools: Boolean = false,
        memoryWritable: Boolean = true,
        capabilities: AgentToolCapabilities = AgentToolCapabilities(rootAvailable = true),
        localWebSearch: Boolean = true,
        disabledTools: Set<String> = emptySet(),
    ): JSONArray =
        capabilities.project(JSONArray().also { tools ->
            AgentTaskListToolCatalog.appendTo(tools)
            if (appInspectTools) {
                AppInspectToolCatalog.appendTo(tools, advanced = appInspectAdvanced)
            }
            AgentContextAppToolCatalog.appendTo(tools)
            AgentContextAppToolCatalog.appendAppFunctions(
                tools = tools,
                allowList = deviceDirectTools,
                allowExecute = deviceSensitiveActionTools,
            )
            AgentGestureToolCatalog.appendTo(tools)
            AgentTextSystemToolCatalog.appendTo(tools)
            AgentDeviceToolCatalog.appendTo(
                tools,
                directTools = deviceDirectTools,
                sensitiveReadTools = deviceSensitiveReadTools,
                sensitiveActionTools = deviceSensitiveActionTools,
            )
            // 检索类工具（web_search / image_search）与浏览器工具是两件独立能力：
            // 二者都只发 HTTP，不需要浏览器会话。此前整块挂在 browserTools 分支下，
            // 关掉「后台虚拟屏执行」会连带把图片搜索一起摘掉，调用返回 UNKNOWN_TOOL。
            AgentWebToolCatalog.appendTo(tools, includeSearch = localWebSearch)
            if (browserTools) {
                AgentBrowserToolCatalog.appendTo(tools)
            }
            AgentSkillToolCatalog.appendTo(
                tools,
                githubDiscovery = skillGitHubDiscovery,
                githubInstall = skillGitHubInstall,
            )
            AgentAskToolCatalog.appendTo(tools)
            AgentUserQuestionToolCatalog.appendTo(tools)
            if (memoryTools) {
                AgentMemoryToolCatalog.appendTo(tools, writable = memoryWritable)
                AgentMindToolCatalog.appendTo(tools, writable = memoryWritable)
            }
            if (terminalTools) {
                AgentFileVisionToolCatalog.appendTo(tools)
                AgentTerminalToolCatalog.appendTo(tools)
                AgentFileToolCatalog.appendTo(tools)
            }
        }).let { projected ->
            if (disabledTools.isEmpty()) {
                projected
            } else {
                JSONArray().also { filtered ->
                    for (index in 0 until projected.length()) {
                        val tool = projected.getJSONObject(index)
                        val name = tool.getJSONObject("function").getString("name")
                        if (!Prefs.isToolEnabledInSet(name, disabledTools)) continue
                        if (AgentConsolidatedTools.find(name) != null) {
                            AgentConsolidatedTools.filterTool(tool) { member ->
                                Prefs.isToolEnabledInSet(member.legacyName, disabledTools)
                            }?.let(filtered::put)
                        } else {
                            filtered.put(tool)
                        }
                    }
                }
            }
        }
}
