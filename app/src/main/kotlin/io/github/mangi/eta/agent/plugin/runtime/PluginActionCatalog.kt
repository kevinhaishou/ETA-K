package io.github.mangi.eta.agent.plugin.runtime

import android.content.Context
import io.github.mangi.eta.agent.plugin.model.InstalledPluginRecord
import io.github.mangi.eta.agent.plugin.model.PluginActionContribution
import io.github.mangi.eta.agent.plugin.model.PluginSurface

/** 一个可执行挂载面动作：归属插件 + 动作声明。 */
internal data class PluginSurfaceAction(
    val pluginId: String,
    val pluginName: String,
    val action: PluginActionContribution,
) {
    /** 稳定 key：同一插件内动作 id 唯一，跨插件用包名前缀区分。 */
    val key: String get() = "$pluginId/${action.id}"
}

/**
 * 挂载面动作目录。
 *
 * 输入框快捷胶囊与消息长按菜单共用同一份投影：只取「插件已启用 + 该挂载面未被关闭」
 * 且声明了动作的项。UI 只需读这个列表，不用自己拼过滤条件。
 */
internal object PluginActionCatalog {
    fun actionsFor(
        context: Context,
        surface: PluginSurface,
    ): List<PluginSurfaceAction> = runCatching {
        PluginManager.get(context).listPlugins()
            .asSequence()
            .filter { record -> record.isSurfaceEnabled(surface) }
            .flatMap { record ->
                val declared = when (surface) {
                    PluginSurface.COMPOSER_ACTIONS -> record.manifest.contributes.composerActions
                    PluginSurface.MESSAGE_ACTIONS -> record.manifest.contributes.messageActions
                    else -> emptyList()
                }
                declared.asSequence().map { action ->
                    PluginSurfaceAction(
                        pluginId = record.manifest.id,
                        pluginName = record.manifest.name,
                        action = action,
                    )
                }
            }
            .take(MAX_ACTIONS)
            .toList()
    }.getOrDefault(emptyList())

    /**
     * 纯投影：从已加载的插件快照里挑出某挂载面的可用动作。
     *
     * UI 层订阅 PluginManager.plugins（StateFlow）后调用它，插件启停、卸载、挂载面
     * 开关变化都会自动反映，不需要额外维护刷新计数。
     */
    fun project(
        plugins: List<InstalledPluginRecord>,
        surface: PluginSurface,
    ): List<PluginSurfaceAction> = plugins
        .asSequence()
        .filter { record -> record.isSurfaceEnabled(surface) }
        .flatMap { record ->
            val declared = when (surface) {
                PluginSurface.COMPOSER_ACTIONS -> record.manifest.contributes.composerActions
                PluginSurface.MESSAGE_ACTIONS -> record.manifest.contributes.messageActions
                else -> emptyList()
            }
            declared.asSequence().map { action ->
                PluginSurfaceAction(
                    pluginId = record.manifest.id,
                    pluginName = record.manifest.name,
                    action = action,
                )
            }
        }
        .take(MAX_ACTIONS)
        .toList()

    /** 一次挂载面动作的结算结果，交给调用方决定 toast / 填输入框 / 开面板。 */
    data class Outcome(
        val toast: String? = null,
        val prefill: String? = null,
        val openPanel: Pair<String, String>? = null,
    )

    /**
     * 执行输入框胶囊动作。
     *
     * 胶囊没有具体消息上下文，把当前草稿当作 message.content 传进去，插件可以据此
     * 改写或补充。
     */
    fun runComposerAction(
        context: Context,
        item: PluginSurfaceAction,
        draft: String,
    ): Result<Outcome> = runCatching {
        val manager = PluginManager.get(context)
        val effect = item.action.effect
        when (effect?.type?.lowercase()) {
            "prefill", "fill_input", "insert", "copy" -> Outcome(
                prefill = effect.text.replace("{{draft}}", draft).replace("{{message}}", draft),
            )
            "toast" -> Outcome(toast = effect.text)
            "open_panel" -> {
                val panelId = effect.target.ifBlank {
                    manager.getPlugin(item.pluginId)
                        ?.manifest?.contributes?.panels?.firstOrNull()?.id
                        .orEmpty()
                }
                if (panelId.isBlank()) {
                    Outcome(toast = "插件未声明可用面板")
                } else {
                    Outcome(openPanel = item.pluginId to panelId)
                }
            }
            else -> {
                val result = manager.executeMessageAction(
                    pluginId = item.pluginId,
                    actionId = item.action.id,
                    messageId = "composer",
                    role = "user",
                    content = draft,
                    surface = PluginSurface.COMPOSER_ACTIONS,
                ).getOrThrow()
                Outcome(
                    toast = result.toast,
                    prefill = result.prefill,
                    openPanel = result.openPanel,
                )
            }
        }
    }

    /** 执行消息长按动作。 */
    fun runMessageAction(
        context: Context,
        item: PluginSurfaceAction,
        messageId: String,
        role: String,
        content: String,
    ): Result<Outcome> = runCatching {
        val result = PluginManager.get(context)
            .executeMessageAction(
                pluginId = item.pluginId,
                actionId = item.action.id,
                messageId = messageId,
                role = role,
                content = content,
            )
            .getOrThrow()
        Outcome(toast = result.toast, prefill = result.prefill, openPanel = result.openPanel)
    }

    private const val MAX_ACTIONS = 8
}
