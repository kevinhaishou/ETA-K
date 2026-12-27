package io.github.mangi.eta.ui.navigation

import kotlinx.serialization.Serializable
import io.github.mangi.eta.agent.browser.BrowserSessionRegistry
import top.yukonga.miuix.kmp.nav.core.NavKey

@Serializable
sealed interface AppRoute : NavKey {
    @Serializable
    data object Home : AppRoute

    @Serializable
    data class Browser(val sessionKey: String = BrowserSessionRegistry.MANUAL_SESSION_KEY) : AppRoute

    @Serializable
    data object Terminal : AppRoute

    @Serializable
    data object Tools : AppRoute

    @Serializable
    data object WebToolsSettings : AppRoute

    @Serializable
    data object ImageGenSettings : AppRoute

    @Serializable
    data object ImageGenGallery : AppRoute

    @Serializable
    data object Skills : AppRoute

    @Serializable
    data object ScheduledTasks : AppRoute

    @Serializable
    data class ScheduledTaskDetail(val taskId: String) : AppRoute

    @Serializable
    data class ScheduledTaskEditor(
        val taskId: String? = null,
        val presetId: String? = null,
    ) : AppRoute

    @Serializable
    data object Subagents : AppRoute

    @Serializable
    data object ConversationTitleSettings : AppRoute

    @Serializable
    data object AssistantOverlaySettings : AppRoute

    @Serializable
    data object Characters : AppRoute

    @Serializable
    data class CharacterDetail(val characterId: String) : AppRoute

    @Serializable
    data class CharacterEditor(val characterId: String? = null) : AppRoute

    @Serializable
    data object CharacterPersona : AppRoute

    @Serializable
    data class CharacterMemory(val characterId: String) : AppRoute

    @Serializable
    data object Permissions : AppRoute

    @Serializable
    data object SystemEnhance : AppRoute

    @Serializable
    data object Settings : AppRoute

    @Serializable
    data object AppearanceSettings : AppRoute

    /** 应用图标与桌面快捷方式。 */
    @Serializable
    data object AppIconSettings : AppRoute

    /** Token 用量面板。 */
    @Serializable
    data object TokenUsage : AppRoute
    data object AppInspectSettings : AppRoute
    data object SelfHelpDoctor : AppRoute

    /** 自定义系统提示词 / 破甲设置。 */
    @Serializable
    data object CustomSystemPrompt : AppRoute

    /** 技能市场。 */
    @Serializable
    data object SkillMarket : AppRoute

    /** GitHub 账号与终端凭据同步。 */
    @Serializable
    data object GitHubAccount : AppRoute

    /** 分工模式（规划模型先出方案）。 */
    @Serializable
    data object SplitPlanning : AppRoute

    /** 插件中心与插件详情。 */
    @Serializable
    data object AgentPlugins : AppRoute

    @Serializable
    data class PluginDetail(val pluginId: String) : AppRoute

    /** 插件声明的独立原生面板。 */
    @Serializable
    data class PluginPanel(val pluginId: String, val panelId: String) : AppRoute

    /** 通知触发自动化规则与触发记录。 */
    @Serializable
    data object NotificationAutomation : AppRoute

    @Serializable
    data object SpeechSettings : AppRoute

    @Serializable
    data object SpeechRecognition : AppRoute

    @Serializable
    data object SpeechSynthesis : AppRoute

    @Serializable
    data object SpeechOss : AppRoute

    @Serializable
    data object DataBackup : AppRoute

    @Serializable
    data object Memory : AppRoute

    @Serializable
    data object LinuxEnvironment : AppRoute

    @Serializable
    data object LocalMagpie : AppRoute

    @Serializable
    data object SharedFolders : AppRoute

    @Serializable
    data object Workspace : AppRoute

    @Serializable
    data class LinuxFiles(val distribution: String) : AppRoute

    @Serializable
    data object ModelProviders : AppRoute

    @Serializable
    data object CommunityCatalog : AppRoute

    @Serializable
    data class CommunityCatalogProvider(val catalogId: String) : AppRoute

    @Serializable
    data object McpServers : AppRoute

    @Serializable
    data class McpServerDetail(val serverId: String) : AppRoute

    @Serializable
    data object McpServerHost : AppRoute

    @Serializable
    data object McpServerCalls : AppRoute

    @Serializable
    data class ModelProviderDetail(val providerId: String) : AppRoute

    @Serializable
    data class ModelProviderNew(val providerType: NewProviderType = NewProviderType.Custom) : AppRoute

    @Serializable
    data class ModelEditor(val providerId: String, val modelId: String? = null) : AppRoute
}

@Serializable
enum class NewProviderType { Custom, OpenAiCompatible, Anthropic, Gemini }
