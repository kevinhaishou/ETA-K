package io.github.mangi.eta.agent.plugin.runtime

import android.content.Context
import io.github.mangi.eta.agent.plugin.connector.BuiltinConnectors
import io.github.mangi.eta.agent.plugin.js.PluginJsEngine
import io.github.mangi.eta.agent.plugin.js.QuickJsPluginJsEngine
import io.github.mangi.eta.agent.plugin.model.InstalledPluginRecord
import io.github.mangi.eta.agent.plugin.model.PendingPluginInstall
import io.github.mangi.eta.agent.plugin.model.PluginManifest
import io.github.mangi.eta.agent.plugin.model.PluginManifestParser
import io.github.mangi.eta.agent.plugin.model.PluginPermission
import io.github.mangi.eta.agent.plugin.model.PluginSurface
import io.github.mangi.eta.agent.plugin.model.PluginToolDeclaration
import io.github.mangi.eta.agent.plugin.model.PluginViewDocument
import io.github.mangi.eta.agent.plugin.model.PluginViewParser
import io.github.mangi.eta.core.AgentLogger
import io.github.mangi.eta.core.AndroidAgentLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.UUID

/**
 * 插件安装、注册表管理、沙箱运行与面板交互统一入口。
 */
internal class PluginManager private constructor(
    context: Context,
    private val jsEngine: PluginJsEngine = QuickJsPluginJsEngine,
    private val logger: AgentLogger = AndroidAgentLogger,
) {
    private val appContext = context.applicationContext
    private val pluginsRoot = File(appContext.filesDir, "plugins")
    private val storageRoot = File(appContext.filesDir, "plugins_storage")
    private val stagingRoot = File(appContext.cacheDir, "plugin_staging")
    private val registryStore = PluginRegistryStore(File(pluginsRoot, "registry.json"))
    private val validator = PluginValidator(jsEngine)
    val authStore = PluginAuthStore(appContext)
    private val mutationLock = Any()

    private val _plugins = MutableStateFlow<List<InstalledPluginRecord>>(emptyList())
    val plugins: StateFlow<List<InstalledPluginRecord>> = _plugins.asStateFlow()

    init {
        refresh()
    }

    fun refresh(): List<InstalledPluginRecord> = synchronized(mutationLock) {
        val current = registryStore.readAll().filter { pluginDir(it.manifest.id).isDirectory }
            .map(::reparseManifestFromDisk)
        val updated = syncInstalledBuiltinConnectors(current)
        _plugins.value = updated
        updated
    }

    /**
     * 注册表里存的是「解析后的模型」，一旦解析器升级（例如新增了某种 effect 类型），
     * 旧记录会永远缺那块数据。插件目录里保留着原始 manifest.json，这里每次刷新都
     * 用它重新解析一遍，让解析器改动对已装插件直接生效，不必让用户重装。
     */
    private fun reparseManifestFromDisk(record: InstalledPluginRecord): InstalledPluginRecord {
        val manifestFile = File(pluginDir(record.manifest.id), "manifest.json")
        if (!manifestFile.isFile) return record
        val raw = runCatching { manifestFile.readText(Charsets.UTF_8) }.getOrNull() ?: return record
        val parsed = runCatching { PluginManifestParser.parse(raw) }.getOrNull() ?: return record
        val manifest = parsed.manifest ?: return record
        return if (manifest == record.manifest) record else record.copy(manifest = manifest)
    }

    private fun syncInstalledBuiltinConnectors(
        records: List<InstalledPluginRecord>,
    ): List<InstalledPluginRecord> {
        var latest = records
        records.forEach { rec ->
            if (!rec.manifest.builtin) return@forEach
            val template = BuiltinConnectors.findById(rec.manifest.id) ?: return@forEach
            if (rec.manifest.version == template.version) return@forEach
            runCatching {
                installFromFiles(template.files, rec.source.ifBlank { "内置连接器" })
                latest = registryStore.readAll().filter { pluginDir(it.manifest.id).isDirectory }
                logger.info("PluginManager: 自动无损更新内置连接器 ${rec.manifest.id} ${rec.manifest.version} -> ${template.version}")
            }.onFailure { err ->
                logger.warn("PluginManager: 自动更新内置连接器失败 ${rec.manifest.id}: ${err.message}")
            }
        }
        return latest
    }

    fun listPlugins(): List<InstalledPluginRecord> = synchronized(mutationLock) {
        if (_plugins.value.isEmpty() && File(pluginsRoot, "registry.json").isFile) {
            return@synchronized refresh()
        }
        _plugins.value
    }

    fun getPlugin(pluginId: String): InstalledPluginRecord? =
        listPlugins().firstOrNull { it.manifest.id == pluginId }

    fun pluginDir(pluginId: String): File = File(pluginsRoot, pluginId)

    fun storageFile(pluginId: String): File = File(storageRoot, "$pluginId.json")

    fun storageSizeBytes(pluginId: String): Long =
        storageFile(pluginId).takeIf { it.isFile }?.length() ?: 0L

    fun installFromZip(input: InputStream, sourceLabel: String = "本地导入"): InstalledPluginRecord {
        val tempDir = File(stagingRoot, "import-${UUID.randomUUID()}")
        try {
            PluginPackageArchive.unpackToDirectory(input, tempDir)
            val validation = validator.validateDirectory(tempDir)
            if (!validation.ok || validation.manifest == null) {
                throw IllegalArgumentException(validation.errors.joinToString("\n").ifEmpty { "插件校验失败" })
            }
            return commitDirectory(tempDir, validation.manifest, sourceLabel)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    /**
     * 从压缩包暂存待安装项，走与 AI 构建插件一致的确认卡流程。
     *
     * 本地 ZIP 里的 main.js 同样是任意 JS，直接 installFromZip 等于让用户
     * 在没看过权限清单的情况下装上脚本，因此这里只解包 + 校验 + 暂存，
     * 真正落盘由 confirmPendingInstall 在用户点确认后执行。
     */
    fun stageFromZip(input: InputStream, sourceLabel: String = "本地导入"): PendingPluginInstall {
        val tempDir = File(stagingRoot, "stage-${UUID.randomUUID()}")
        try {
            PluginPackageArchive.unpackToDirectory(input, tempDir)
            return stageForUserConfirmation(tempDir, sourceLabel)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    fun installFromFiles(
        files: Map<String, String>,
        sourceLabel: String = "内置连接器",
    ): InstalledPluginRecord {
        val tempDir = File(stagingRoot, "files-${UUID.randomUUID()}")
        try {
            tempDir.mkdirs()
            val rootCanonical = tempDir.canonicalFile
            val rootPrefix = rootCanonical.path.let { if (it.endsWith(File.separator)) it else it + File.separator }
            files.forEach { (relPath, content) ->
                require(PluginManifestParser.isSafeRelativePath(relPath)) { "非法插件文件路径: $relPath" }
                val target = File(rootCanonical, relPath).canonicalFile
                require(target.path.startsWith(rootPrefix)) { "文件路径越出目录: $relPath" }
                target.parentFile?.mkdirs()
                target.writeText(content, Charsets.UTF_8)
            }
            val validation = validator.validateDirectory(tempDir)
            if (!validation.ok || validation.manifest == null) {
                throw IllegalArgumentException(validation.errors.joinToString("\n").ifEmpty { "插件校验失败" })
            }
            return commitDirectory(tempDir, validation.manifest, sourceLabel)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    fun stageForUserConfirmation(sourceDir: File, sourceLabel: String = "AI 构建"): PendingPluginInstall {
        val validation = validator.validateDirectory(sourceDir)
        if (!validation.ok || validation.manifest == null) {
            throw IllegalArgumentException(validation.errors.joinToString("\n").ifEmpty { "插件校验失败" })
        }
        val manifest = validation.manifest
        val stagingId = UUID.randomUUID().toString().take(12)
        stagingRoot.mkdirs()
        val archiveFile = File(stagingRoot, "${manifest.id}-$stagingId.etaplugin")
        PluginPackageArchive.packDirectory(sourceDir, archiveFile)

        val discoveredTools = discoverToolsInDirectory(sourceDir, manifest)
        val manifestPreview = File(sourceDir, "manifest.json")
            .takeIf { it.isFile }
            ?.readText(Charsets.UTF_8)
            ?.take(4000)
            .orEmpty()
        val entryPreview = manifest.entry?.let { rel ->
            File(sourceDir, rel).takeIf { it.isFile }?.readText(Charsets.UTF_8)?.take(8000)
        }.orEmpty()

        val pending = PendingPluginInstall(
            stagingId = stagingId,
            archivePath = archiveFile.absolutePath,
            manifest = manifest,
            sourceLabel = sourceLabel,
            manifestPreview = manifestPreview,
            entryPreview = entryPreview,
            registeredTools = discoveredTools,
            createdAtMs = System.currentTimeMillis(),
        )
        PluginPendingInstallStore.enqueue(pending)
        return pending
    }

    fun confirmPendingInstall(stagingId: String): InstalledPluginRecord {
        val pending = PluginPendingInstallStore.get(stagingId)
            ?: throw IllegalStateException("待安装任务已过期或不存在")
        val archive = File(pending.archivePath)
        if (!archive.isFile) {
            PluginPendingInstallStore.dismiss(stagingId)
            throw IllegalStateException("暂存安装包已丢失")
        }
        val record = archive.inputStream().use { installFromZip(it, pending.sourceLabel) }
        PluginPendingInstallStore.dismiss(stagingId)
        return record
    }

    private fun commitDirectory(
        tempDir: File,
        manifest: PluginManifest,
        sourceLabel: String,
    ): InstalledPluginRecord = synchronized(mutationLock) {
        val targetDir = pluginDir(manifest.id)
        val backupDir = File(pluginsRoot, ".bak-${manifest.id}-${System.currentTimeMillis()}")
        pluginsRoot.mkdirs()

        val tools = discoverToolsInDirectory(tempDir, manifest)

        if (targetDir.exists()) {
            targetDir.renameTo(backupDir)
        }
        try {
            if (!tempDir.renameTo(targetDir)) {
                tempDir.copyRecursively(targetDir, overwrite = true)
            }
            val existing = registryStore.readAll()
            val prev = existing.firstOrNull { it.manifest.id == manifest.id }
            val newRecord = InstalledPluginRecord(
                manifest = manifest,
                enabled = prev?.enabled ?: true,
                disabledSurfaces = prev?.disabledSurfaces ?: emptySet(),
                registeredTools = tools,
                installedAtMs = System.currentTimeMillis(),
                source = sourceLabel,
                lastError = null,
                consecutiveFailures = 0,
                circuitBroken = false,
            )
            val next = existing.filterNot { it.manifest.id == manifest.id } + newRecord
            registryStore.writeAll(next)
            _plugins.value = next
            backupDir.deleteRecursively()
            return newRecord
        } catch (t: Throwable) {
            targetDir.deleteRecursively()
            if (backupDir.exists()) {
                backupDir.renameTo(targetDir)
            }
            throw t
        }
    }

    private fun discoverToolsInDirectory(dir: File, manifest: PluginManifest): List<PluginToolDeclaration> {
        fun diag(reason: String) {
            // 诊断写 filesDir 而不是 cacheDir：cacheDir 可能被系统清理，目录不存在时
            // File.appendText 会静默失败，反而让问题更难查。
            runCatching {
                val f = File(appContext.filesDir, "discover_diag.txt")
                f.parentFile?.mkdirs()
                f.appendText(manifest.id + " | " + reason + "\n")
            }
        }
        val entry = manifest.entry ?: run { diag("no entry"); return emptyList() }
        if (PluginPermission.TOOLS_REGISTER !in manifest.permissions) {
            diag("missing tools.register perm; perms=" + manifest.permissions.map { it.key })
            return emptyList()
        }
        if (!jsEngine.isNativeAvailable) { diag("js native unavailable"); return emptyList() }
        val entryFile = File(dir, entry)
        if (!entryFile.isFile) { diag("entry file missing: " + entryFile.absolutePath); return emptyList() }

        val tempStorage = File(stagingRoot, "discover-${UUID.randomUUID()}.json")
        var discovered = emptyList<PluginToolDeclaration>()
        var diagnostics = ""
        return try {
            jsEngine.runSession { session ->
                lateinit var bridge: PluginHostBridge
                bridge = PluginHostBridge(
                    manifest = manifest,
                    pluginDir = dir,
                    storageFile = tempStorage,
                    logger = logger,
                    onIncludeEval = { code, filename ->
                        val res = session.eval(code, filename, bridge, PluginJsEngine.DEFAULT_UI_TIMEOUT_MS)
                        if (!res.ok) error(res.error ?: "include 执行失败")
                    },
                )
                val res = session.eval(
                    code = entryFile.readText(Charsets.UTF_8),
                    filename = entry,
                    bridge = bridge,
                    timeoutMs = PluginJsEngine.DEFAULT_UI_TIMEOUT_MS,
                )
                if (res.ok) {
                    discovered = bridge.registeredTools()
                } else {
                    diagnostics = "eval failed: " + (res.error ?: "unknown")
                }
            }
            diag("done tools=" + discovered.size + (if (diagnostics.isEmpty()) "" else " " + diagnostics))
            discovered
        } catch (t: Throwable) {
            // 这里吞异常会让「插件装上了但工具列表为空」变成无迹可查的哑失败，
            // 因此把原因落到诊断文件，而不是只记一条 warn。
            diagnostics = "threw " + t::class.java.simpleName + ": " + (t.message ?: "")
            emptyList()
        } finally {
            tempStorage.delete()
            if (discovered.isEmpty() || diagnostics.isNotEmpty()) { runCatching {
                File(appContext.filesDir, "discover_diag.txt").appendText(
                    manifest.id + " | tools=" + discovered.size + " | " + diagnostics.ifEmpty { "ok" } + "\n"
                )
            } }
        }
    }

    /**
     * 重新执行各插件的入口脚本，采集 `Eta.tools.register` 的注册结果并写回注册表。
     *
     * 安装时已经发现过一次；但工具发现失败（例如脚本抛错被吞）会留下空的
     * registeredTools，而版本号没变时 refresh 不会重跑。这个方法提供显式重扫。
     */
    fun rescanTools(): List<InstalledPluginRecord> = synchronized(mutationLock) {
        val current = registryStore.readAll()
        val updated = current.map { rec ->
            if (!pluginDir(rec.manifest.id).isDirectory) return@map rec
            val tools = discoverToolsInDirectory(pluginDir(rec.manifest.id), rec.manifest)
            rec.copy(registeredTools = tools)
        }
        registryStore.writeAll(updated)
        _plugins.value = updated
        updated
    }

    /** 上次工具扫描的诊断摘要，供界面直接展示，省得用户去翻文件。 */
    fun readScanDiagnostics(): String = runCatching {
        File(appContext.filesDir, "discover_diag.txt")
            .takeIf { it.isFile }?.readText()?.trim().orEmpty()
    }.getOrDefault("")

    fun setEnabled(pluginId: String, enabled: Boolean) = synchronized(mutationLock) {
        val next = registryStore.readAll().map { rec ->
            if (rec.manifest.id == pluginId) {
                rec.copy(
                    enabled = enabled,
                    circuitBroken = if (enabled) false else rec.circuitBroken,
                    consecutiveFailures = if (enabled) 0 else rec.consecutiveFailures,
                    lastError = if (enabled) null else rec.lastError,
                )
            } else {
                rec
            }
        }
        registryStore.writeAll(next)
        _plugins.value = next
    }

    fun setSurfaceEnabled(pluginId: String, surface: PluginSurface, enabled: Boolean) = synchronized(mutationLock) {
        val next = registryStore.readAll().map { rec ->
            if (rec.manifest.id == pluginId) {
                val updated = if (enabled) rec.disabledSurfaces - surface.key else rec.disabledSurfaces + surface.key
                rec.copy(disabledSurfaces = updated)
            } else {
                rec
            }
        }
        registryStore.writeAll(next)
        _plugins.value = next
    }

    fun uninstall(pluginId: String) = synchronized(mutationLock) {
        val next = registryStore.readAll().filterNot { it.manifest.id == pluginId }
        registryStore.writeAll(next)
        _plugins.value = next
        pluginDir(pluginId).deleteRecursively()
        storageFile(pluginId).delete()
        authStore.clearTokens(pluginId)
    }

    fun recordExecutionOutcome(pluginId: String, success: Boolean, errorMessage: String? = null) {
        synchronized(mutationLock) {
            val current = registryStore.readAll()
            val target = current.firstOrNull { it.manifest.id == pluginId } ?: return
            val updated = if (success) {
                if (target.consecutiveFailures == 0 && target.lastError == null && !target.circuitBroken) return
                target.copy(consecutiveFailures = 0, lastError = null, circuitBroken = false)
            } else {
                val failures = target.consecutiveFailures + 1
                val broken = failures >= CIRCUIT_BREAKER_THRESHOLD
                target.copy(
                    consecutiveFailures = failures,
                    lastError = (errorMessage ?: "未知运行错误").take(240),
                    circuitBroken = broken,
                )
            }
            val next = current.map { if (it.manifest.id == pluginId) updated else it }
            registryStore.writeAll(next)
            _plugins.value = next
        }
    }

    fun loadPanelView(
        pluginId: String,
        panelId: String,
        actionId: String? = null,
        actionValue: Any? = null,
    ): Result<PluginViewDocument> {
        val record = getPlugin(pluginId)
            ?: return Result.failure(IllegalStateException("未找到插件: $pluginId"))
        val panel = record.manifest.contributes.panels.firstOrNull { it.id == panelId }
            ?: return Result.failure(IllegalStateException("未找到面板: $panelId"))
        val dir = pluginDir(pluginId)

        // 若未声明 entry，尝试静态 view JSON
        val entry = record.manifest.entry
        if (entry == null) {
            val vp = panel.viewPath
                ?: return Result.failure(IllegalStateException("面板未配置静态 view 或 entry 脚本"))
            val vf = File(dir, vp)
            if (!vf.isFile) return Result.failure(IllegalStateException("静态视图文件不存在: $vp"))
            return Result.success(PluginViewParser.parse(vf.readText(Charsets.UTF_8)))
        }

        val entryFile = File(dir, entry)
        if (!entryFile.isFile) {
            return Result.failure(IllegalStateException("找不到插件入口 $entry"))
        }

        return runCatching {
            var latestUi: JSONObject? = null
            jsEngine.runSession { session ->
                lateinit var bridge: PluginHostBridge
                bridge = PluginHostBridge(
                    manifest = record.manifest,
                    pluginDir = dir,
                    storageFile = storageFile(pluginId),
                    logger = logger,
                    onUiRender = { tree -> latestUi = tree },
                    onIncludeEval = { code, filename ->
                        val res = session.eval(code, filename, bridge, PluginJsEngine.DEFAULT_UI_TIMEOUT_MS)
                        if (!res.ok) error(res.error ?: "include 执行失败")
                    },
                    authStore = authStore,
                )
                val initRes = session.eval(
                    code = entryFile.readText(Charsets.UTF_8),
                    filename = entry,
                    bridge = bridge,
                    timeoutMs = PluginJsEngine.DEFAULT_UI_TIMEOUT_MS,
                )
                if (!initRes.ok) {
                    error(initRes.error ?: "插件入口执行失败")
                }
                if (actionId != null) {
                    val payload = JSONObject()
                        .put("id", actionId)
                        .put("panelId", panelId)
                        .apply {
                            if (actionValue != null) put("value", actionValue)
                        }
                    val actCode = "globalThis.__eta_event('action', ${payload});"
                    val actRes = session.eval(actCode, "<panel-action>", bridge, PluginJsEngine.DEFAULT_UI_TIMEOUT_MS)
                    if (!actRes.ok) {
                        error(actRes.error ?: "面板动作执行失败")
                    }
                } else {
                    val openPayload = JSONObject().put("panelId", panelId)
                    session.eval("globalThis.__eta_event('panel.open', ${openPayload});", "<panel-open>", bridge, PluginJsEngine.DEFAULT_UI_TIMEOUT_MS)
                }
            }
            val uiJson = latestUi
            if (uiJson != null) {
                PluginViewParser.parseObject(uiJson)
            } else if (panel.viewPath != null && File(dir, panel.viewPath).isFile) {
                PluginViewParser.parse(File(dir, panel.viewPath).readText(Charsets.UTF_8))
            } else {
                PluginViewDocument(
                    root = io.github.mangi.eta.agent.plugin.model.PluginViewNode.Fallback("插件未调用 Eta.ui.render(...) 输出面板界面"),
                )
            }
        }.onSuccess {
            recordExecutionOutcome(pluginId, success = true)
        }.onFailure { err ->
            recordExecutionOutcome(pluginId, success = false, errorMessage = err.message)
        }
    }

    fun executeRegisteredTool(
        pluginId: String,
        toolName: String,
        argsJson: String,
    ): Result<String> {
        val record = getPlugin(pluginId)
            ?: return Result.failure(IllegalStateException("插件未安装（可能已被卸载）: $pluginId"))
        if (!record.enabled) {
            return Result.failure(IllegalStateException("插件 ${record.manifest.name} 已停用"))
        }
        if (record.circuitBroken) {
            return Result.failure(IllegalStateException("插件 ${record.manifest.name} 因连续出错已熔断，请在插件详情恢复后重试"))
        }
        val entry = record.manifest.entry
            ?: return Result.failure(IllegalStateException("插件缺少入口脚本"))
        val dir = pluginDir(pluginId)
        val entryFile = File(dir, entry)
        if (!entryFile.isFile) {
            return Result.failure(IllegalStateException("找不到插件入口 $entry"))
        }

        return runCatching {
            var toolOutput = ""
            jsEngine.runSession { session ->
                lateinit var bridge: PluginHostBridge
                bridge = PluginHostBridge(
                    manifest = record.manifest,
                    pluginDir = dir,
                    storageFile = storageFile(pluginId),
                    logger = logger,
                    onIncludeEval = { code, filename ->
                        val res = session.eval(code, filename, bridge, PluginJsEngine.DEFAULT_TOOL_TIMEOUT_MS)
                        if (!res.ok) error(res.error ?: "include 执行失败")
                    },
                    authStore = authStore,
                )
                val initRes = session.eval(
                    code = entryFile.readText(Charsets.UTF_8),
                    filename = entry,
                    bridge = bridge,
                    timeoutMs = PluginJsEngine.DEFAULT_UI_TIMEOUT_MS,
                )
                if (!initRes.ok) {
                    error("插件初始化失败: ${initRes.error}")
                }
                val invokeCode = "globalThis.__eta_tool(${JSONObject.quote(toolName)}, ${JSONObject.quote(argsJson)});"
                val execRes = session.eval(
                    code = invokeCode,
                    filename = "<tool:$toolName>",
                    bridge = bridge,
                    timeoutMs = PluginJsEngine.DEFAULT_TOOL_TIMEOUT_MS,
                )
                if (!execRes.ok) {
                    error(execRes.error ?: "插件工具执行失败")
                }
                toolOutput = execRes.valueJson ?: "{\"ok\":true}"
            }
            toolOutput
        }.onSuccess {
            recordExecutionOutcome(pluginId, success = true)
        }.onFailure { err ->
            recordExecutionOutcome(pluginId, success = false, errorMessage = err.message)
        }
    }

    data class PluginMessageActionResult(
        val toast: String? = null,
        val prefill: String? = null,
        val openPanel: Pair<String, String>? = null,
    )

    fun executeMessageAction(
        pluginId: String,
        actionId: String,
        messageId: String,
        role: String,
        content: String,
        surface: PluginSurface = PluginSurface.MESSAGE_ACTIONS,
    ): Result<PluginMessageActionResult> {
        // Both surfaces use the same JS event, but their declarations and switches are separate.
        val isComposer = surface == PluginSurface.COMPOSER_ACTIONS
        if (!isComposer && surface != PluginSurface.MESSAGE_ACTIONS) {
            return Result.failure(IllegalArgumentException("不支持的动作挂载面: ${surface.key}"))
        }
        val actionKind = if (isComposer) "输入框动作" else "消息动作"
        val capability = if (isComposer) "输入框胶囊" else "消息菜单"
        val record = getPlugin(pluginId)
            ?: return Result.failure(IllegalStateException("未找到插件: $pluginId"))
        if (!record.enabled) {
            return Result.failure(IllegalStateException("插件 ${record.manifest.name} 已停用"))
        }
        if (record.circuitBroken) {
            return Result.failure(IllegalStateException("插件 ${record.manifest.name} 因连续出错已熔断，请在插件详情恢复后重试"))
        }
        if (surface.key in record.disabledSurfaces) {
            return Result.failure(IllegalStateException("插件 ${record.manifest.name} 已关闭${capability}能力"))
        }
        val contributions = record.manifest.contributes
        val actions = if (isComposer) contributions.composerActions else contributions.messageActions
        val action = actions.firstOrNull { it.id == actionId }
            ?: return Result.failure(IllegalStateException("未找到${actionKind}: $actionId"))

        action.effect?.let { eff ->
            when (eff.type.lowercase()) {
                "prefill", "fill_input" -> {
                    val replaced = eff.text.replace("{{message}}", content)
                    return Result.success(PluginMessageActionResult(prefill = replaced))
                }
                "open_panel" -> {
                    val panelId = eff.target.ifBlank {
                        record.manifest.contributes.panels.firstOrNull()?.id.orEmpty()
                    }
                    if (panelId.isNotBlank()) {
                        return Result.success(PluginMessageActionResult(openPanel = pluginId to panelId))
                    }
                }
            }
        }

        val entry = record.manifest.entry
            ?: return Result.failure(IllegalStateException("插件缺少入口脚本"))
        val dir = pluginDir(pluginId)
        val entryFile = File(dir, entry)
        if (!entryFile.isFile) {
            return Result.failure(IllegalStateException("找不到插件入口 $entry"))
        }

        return runCatching {
            var parsed = PluginMessageActionResult()
            jsEngine.runSession { session ->
                lateinit var bridge: PluginHostBridge
                bridge = PluginHostBridge(
                    manifest = record.manifest,
                    pluginDir = dir,
                    storageFile = storageFile(pluginId),
                    logger = logger,
                    onIncludeEval = { code, filename ->
                        val res = session.eval(code, filename, bridge, PluginJsEngine.DEFAULT_UI_TIMEOUT_MS)
                        if (!res.ok) error(res.error ?: "include 执行失败")
                    },
                    authStore = authStore,
                )
                val initRes = session.eval(
                    code = entryFile.readText(Charsets.UTF_8),
                    filename = entry,
                    bridge = bridge,
                    timeoutMs = PluginJsEngine.DEFAULT_UI_TIMEOUT_MS,
                )
                if (!initRes.ok) {
                    error(initRes.error ?: "插件入口执行失败")
                }
                val payload = JSONObject()
                    .put("id", actionId)
                    .put(
                        "message",
                        JSONObject()
                            .put("id", messageId)
                            .put("role", role)
                            .put("content", content),
                    )
                val actRes = session.eval(
                    code = "globalThis.__eta_event('message_action', $payload);",
                    filename = "<message_action:$actionId>",
                    bridge = bridge,
                    timeoutMs = PluginJsEngine.DEFAULT_UI_TIMEOUT_MS,
                )
                if (!actRes.ok) {
                    error(actRes.error ?: "${actionKind}执行失败")
                }
                val rawJson = actRes.valueJson?.trim()
                if (!rawJson.isNullOrBlank() && rawJson.startsWith("{")) {
                    val obj = JSONObject(rawJson)
                    val prefill = obj.optString("prefill", "").takeIf { it.isNotBlank() }
                    val toast = obj.optString("toast", "").takeIf { it.isNotBlank() }
                        ?: obj.optString("message", "").takeIf { it.isNotBlank() }
                    val panelTarget = obj.optString("openPanel", "").takeIf { it.isNotBlank() }
                        ?: obj.optString("panelId", "").takeIf { it.isNotBlank() }
                    parsed = PluginMessageActionResult(
                        toast = toast ?: if (prefill == null && panelTarget == null) "已执行「${action.label}」" else null,
                        prefill = prefill,
                        openPanel = panelTarget?.let { pluginId to it },
                    )
                } else {
                    parsed = PluginMessageActionResult(toast = "已执行「${action.label}」")
                }
            }
            parsed
        }.onSuccess {
            recordExecutionOutcome(pluginId, success = true)
        }.onFailure { err ->
            recordExecutionOutcome(pluginId, success = false, errorMessage = err.message)
        }
    }

    companion object {
        private const val CIRCUIT_BREAKER_THRESHOLD = 5

        @Volatile
        private var instance: PluginManager? = null

        fun get(context: Context): PluginManager {
            return instance ?: synchronized(this) {
                instance ?: PluginManager(context.applicationContext).also { instance = it }
            }
        }
    }
}
