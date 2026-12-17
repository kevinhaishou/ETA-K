package io.github.mangi.eta.ui.app

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastRoundToInt
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.browser.BrowserSessionRegistry
import io.github.mangi.eta.agent.device.BoundedRootCommandExecutor
import io.github.mangi.eta.agent.device.DeviceLocationProvider
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.runtime.AgentRuntimeService
import io.github.mangi.eta.agent.skill.SkillRuntime
import io.github.mangi.eta.agent.voice.SystemTtsProbe
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.customization.CustomizationStore
import io.github.mangi.eta.data.model.AppearanceUiStyle
import io.github.mangi.eta.data.repository.AgentMemoryRepository
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.ui.screens.scheduled.ScheduledTaskDetailScreen
import io.github.mangi.eta.ui.screens.scheduled.ScheduledTaskEditorScreen
import io.github.mangi.eta.ui.screens.scheduled.ScheduledTasksScreen
import io.github.mangi.eta.ui.screens.imagegen.ImageGenGalleryScreen
import io.github.mangi.eta.ui.screens.imagegen.ImageGenSettingsScreen
import io.github.mangi.eta.ui.AppearanceSettingsScreen
import io.github.mangi.eta.ui.CustomSystemPromptScreen
import io.github.mangi.eta.ui.IncomingShareRequest
import io.github.mangi.eta.ui.SettingsScreen
import io.github.mangi.eta.ui.components.ChatBackgroundScaffold
import io.github.mangi.eta.ui.components.ChatImagePreviewHost
import io.github.mangi.eta.ui.components.LocalChatImagePreviewer
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.SafeUriHandlerHost
import io.github.mangi.eta.ui.components.coui.CouiConfirmDialog
import io.github.mangi.eta.ui.components.coui.CouiInputDialog
import io.github.mangi.eta.ui.components.coui.CouiNoticeDialog
import io.github.mangi.eta.ui.markdown.MarkdownTone
import io.github.mangi.eta.ui.markdown.rememberMarkdownStyle
import io.github.mangi.eta.ui.markdown.staticMarkdownDocumentCache
import io.github.mangi.eta.data.model.Project
import io.github.mangi.eta.ui.screens.settings.AppearanceSettingsScreen
import io.github.mangi.eta.ui.screens.settings.SettingsScreen
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.layout.DockedConversationPaneMinWidth
import io.github.mangi.eta.ui.layout.DualPaneDividerWidth
import io.github.mangi.eta.ui.layout.DualPaneMinWidth
import io.github.mangi.eta.ui.layout.calculateDualPaneMasterWidth
import io.github.mangi.eta.ui.layout.horizontalCutoutPadding
import io.github.mangi.eta.ui.layout.rememberHorizontalSafeInsets
import io.github.mangi.eta.ui.layout.rememberWindowWidthDp
import io.github.mangi.eta.ui.model.AgentHomeAction
import io.github.mangi.eta.ui.model.AgentMemoryAction
import io.github.mangi.eta.ui.model.AgentMessageUi
import io.github.mangi.eta.ui.model.AgentSkillsAction
import io.github.mangi.eta.ui.model.AgentSystemEnhanceAction
import io.github.mangi.eta.ui.model.AgentToolsAction
import io.github.mangi.eta.ui.model.ConversationSummaryUi
import io.github.mangi.eta.ui.model.LOCAL_NETWORK_PERMISSION_ITEM_ID
import io.github.mangi.eta.ui.model.PermissionHealthAction
import io.github.mangi.eta.ui.model.PermissionStatusUi
import io.github.mangi.eta.ui.model.UserMessageUi
import io.github.mangi.eta.ui.model.roleplayChatUi
import io.github.mangi.eta.ui.navigation.AgentNavigator
import io.github.mangi.eta.ui.navigation.AppRoute
import io.github.mangi.eta.ui.screens.providers.CommunityCatalogProviderScreen
import io.github.mangi.eta.ui.screens.providers.CommunityCatalogScreen
import io.github.mangi.eta.ui.screens.providers.ModelProviderDetailScreen
import io.github.mangi.eta.ui.screens.providers.ModelProviderListScreen
import io.github.mangi.eta.ui.screens.backup.DataBackupScreen
import io.github.mangi.eta.ui.screens.browser.AgentBrowserActivity
import io.github.mangi.eta.ui.screens.characters.CharacterDetailScreen
import io.github.mangi.eta.ui.screens.characters.CharacterEditorScreen
import io.github.mangi.eta.ui.screens.characters.CharacterLibraryScreen
import io.github.mangi.eta.ui.screens.characters.CharacterMemoryScreen
import io.github.mangi.eta.ui.screens.characters.CharacterPersonaScreen
import io.github.mangi.eta.ui.screens.enhance.SystemEnhanceScreen
import io.github.mangi.eta.ui.screens.home.AgentHomeScreen
import io.github.mangi.eta.ui.screens.mcp.McpServerDetailScreen
import io.github.mangi.eta.ui.screens.mcp.McpServerCallsScreen
import io.github.mangi.eta.ui.screens.mcp.McpServerHostScreen
import io.github.mangi.eta.ui.screens.mcp.McpServersScreen
import io.github.mangi.eta.ui.screens.memory.AgentMemoryScreen
import io.github.mangi.eta.ui.screens.permissions.PermissionHealthScreen
import io.github.mangi.eta.ui.screens.projects.MoveToProjectSheet
import io.github.mangi.eta.ui.screens.projects.ProjectEditorSheet
import io.github.mangi.eta.ui.screens.projects.ProjectEmptyChatState
import io.github.mangi.eta.ui.screens.settings.AssistantOverlaySettingsScreen
import io.github.mangi.eta.ui.screens.settings.ConversationTitleSettingsScreen
import io.github.mangi.eta.ui.screens.skills.AgentSkillsScreen
import io.github.mangi.eta.ui.screens.plugins.AgentPluginsScreen
import io.github.mangi.eta.ui.screens.plugins.PluginDetailScreen
import io.github.mangi.eta.ui.screens.plugins.PluginPanelScreen
import io.github.mangi.eta.ui.screens.skills.SkillMarketScreen
import io.github.mangi.eta.ui.screens.subagent.SubagentSettingsScreen
import io.github.mangi.eta.ui.screens.terminal.LinuxEnvironmentScreen
import io.github.mangi.eta.ui.screens.terminal.LinuxFilesScreen
import io.github.mangi.eta.ui.screens.terminal.SharedFoldersScreen
import io.github.mangi.eta.ui.screens.terminal.TerminalEntryScreen
import io.github.mangi.eta.ui.screens.terminal.WorkspaceScreen
import io.github.mangi.eta.ui.screens.tools.AgentToolsScreen
import io.github.mangi.eta.ui.screens.tools.WebToolsSettingsScreen
import io.github.mangi.eta.ui.screens.voice.SpeechOssScreen
import io.github.mangi.eta.ui.screens.voice.SpeechRecognitionScreen
import io.github.mangi.eta.ui.screens.voice.SpeechSettingsScreen
import io.github.mangi.eta.ui.screens.voice.SpeechSynthesisScreen
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.layout.DialogDefaults
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavDisplayEffects
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.core.rememberNavBackStack
import top.yukonga.miuix.kmp.nav.core.rememberNavSystemCornerRadius
import top.yukonga.miuix.kmp.nav.transition.NavMotion
import top.yukonga.miuix.kmp.nav.transition.NavSettleSpec
import top.yukonga.miuix.kmp.nav.transition.NavSwipeDirection
import top.yukonga.miuix.kmp.nav.transition.NavTransitions
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog
import top.yukonga.miuix.kmp.nav.transition.NavTransition
import top.yukonga.miuix.kmp.nav.transition.navGraphicsTransition
import androidx.compose.runtime.getValue
import io.github.mangi.eta.ui.state.TerminalProjectTarget
import io.github.mangi.eta.ui.state.AgentAppState
import io.github.mangi.eta.ui.state.ArchivedConversationRequest
import io.github.mangi.eta.ui.state.CharacterLibraryViewModel
import io.github.mangi.eta.ui.state.CommunityCatalogViewModel
import io.github.mangi.eta.ui.state.ConversationMarkdownExporter
import io.github.mangi.eta.ui.state.buildToolsState

/**
 * Agent App 根组件：持有本地导航栈，并把 Screen actions 交给 [AgentAppState]。
 */
@Composable
fun AgentAppRoot(
    assistantConversationKey: String? = null,
    requestedConversationId: String? = null,
    onRequestedConversationOpened: () -> Unit = {},
    requestedArchivedConversation: ArchivedConversationRequest? = null,
    onArchivedConversationOpened: () -> Unit = {},
    requestedScheduledTaskId: String? = null,
    onScheduledTaskOpened: () -> Unit = {},
    sharedContent: IncomingShareRequest? = null,
    onSharedContentAccepted: () -> Unit = {},
    openSpeechSettings: Boolean = false,
    openTerminal: Boolean = false,
    openMcpServerHost: Boolean = false,
    onTerminalOpened: () -> Unit = {},
    onSpeechSettingsOpened: () -> Unit = {},
    onMcpServerHostOpened: () -> Unit = {},
    onAssistantConversationOpened: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val uiScope = rememberCoroutineScope()
    val backStack = rememberNavBackStack<AppRoute>(AppRoute.Home)
    val settingsDetailStack = rememberNavBackStack<AppRoute>()
    val navigator = remember(backStack) { AgentNavigator(backStack) }
    val detailNavigator = remember(settingsDetailStack) { AgentNavigator(settingsDetailStack) }
    val windowWidthDp = rememberWindowWidthDp()
    val isHomeDockedMode = windowWidthDp >= DockedConversationPaneMinWidth
    val safeInsets = rememberHorizontalSafeInsets()
    val isSettingsDualPane = (windowWidthDp - safeInsets.start - safeInsets.end) >= DualPaneMinWidth
    var suppressNavTransition by remember { mutableStateOf(false) }
    var suppressDetailTransition by remember { mutableStateOf(false) }
    LaunchedEffect(suppressNavTransition) {
        if (suppressNavTransition) {
            withFrameNanos { }
            withFrameNanos { }
            suppressNavTransition = false
        }
    }
    LaunchedEffect(suppressDetailTransition) {
        if (suppressDetailTransition) {
            withFrameNanos { }
            withFrameNanos { }
            suppressDetailTransition = false
        }
    }
    // 窗口宽度跨越设置双栏阈值时，在根栈与右栏栈之间无闪烁双向迁移详情路径。
    LaunchedEffect(isSettingsDualPane, backStack.size, backStack.lastOrNull()) {
        val settingsIndex = backStack.indexOfLast { it == AppRoute.Settings }
        if (isSettingsDualPane) {
            if (settingsIndex >= 0 && settingsIndex < backStack.lastIndex) {
                val trailing = backStack.subList(settingsIndex + 1, backStack.size)
                    .mapNotNull { it as? AppRoute }
                val trailingCount = backStack.size - settingsIndex - 1
                if (trailing.size == trailingCount && trailing.all(AppRoute::isSettingsDetailRoute)) {
                    suppressNavTransition = true
                    suppressDetailTransition = true
                    settingsDetailStack.clear()
                    settingsDetailStack.addAll(trailing)
                    while (backStack.lastIndex > settingsIndex) {
                        backStack.removeLastOrNull()
                    }
                }
            }
        } else if (settingsIndex >= 0 && settingsDetailStack.isNotEmpty()) {
            val detailRoutes = settingsDetailStack.mapNotNull { it as? AppRoute }
                .filterNot { it in backStack }
            suppressNavTransition = true
            settingsDetailStack.clear()
            if (detailRoutes.isNotEmpty()) {
                backStack.addAll(settingsIndex + 1, detailRoutes)
            }
        }
    }
    LaunchedEffect(openSpeechSettings) {
        if (openSpeechSettings) {
            if (isSettingsDualPane && backStack.lastOrNull() == AppRoute.Settings) {
                suppressDetailTransition = false
                detailNavigator.push(AppRoute.SpeechSettings)
            } else if (backStack.lastOrNull() != AppRoute.SpeechSettings) {
                suppressNavTransition = false
                backStack.add(AppRoute.SpeechSettings)
            }
            onSpeechSettingsOpened()
        }
    }
    LaunchedEffect(openTerminal) {
        if (openTerminal) {
            if (backStack.lastOrNull() != AppRoute.Terminal) {
                suppressNavTransition = false
                backStack.add(AppRoute.Terminal)
            }
            onTerminalOpened()
        }
    }
    var navigationResetKey by rememberSaveable { mutableIntStateOf(0) }
    val appViewModel = viewModel<AgentAppViewModel>()
    val agentState = appViewModel.state
    val keepScreenOn by AgentRuntimeService.keepScreenOn.collectAsState()
    val view = LocalView.current
    DisposableEffect(view, keepScreenOn) {
        view.keepScreenOn = keepScreenOn
        onDispose { view.keepScreenOn = false }
    }
    val skills = appViewModel.skills
    val memory = appViewModel.memory
    val permissionHealth = appViewModel.permissionHealth
    val sceneBackdrop = currentGlassOverlayBackdrop()
    val configuration = LocalConfiguration.current
    val toolsState = remember(configuration) { buildToolsState(context) }
    val characterStore = viewModel<CharacterLibraryViewModel>().store
    val communityCatalogStore = viewModel<CommunityCatalogViewModel>().store
    val requestExecutionNotifications = rememberExecutionNotificationRequest()
    val requestLocalNetworkPermission = rememberLocalNetworkPermissionRequest(permissionHealth::refreshPermissionHealth)
    var runtimePermissionAttempt by remember { mutableStateOf<Pair<List<String>, Boolean>?>(null) }
    val runtimePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val attempt = runtimePermissionAttempt
        runtimePermissionAttempt = null
        permissionHealth.refreshPermissionHealth()
        if (attempt != null) {
            val (requested, hadRationaleBefore) = attempt
            val stillDenied = requested.any { results[it] != true }
            val activity = context.findActivity()
            val hasRationaleAfter = activity != null &&
                requested.any { activity.shouldShowRequestPermissionRationale(it) }
            // 系统未弹出授权框（已勾选“不再询问”/永久拒绝）时直接跳转应用详情页。
            if (stillDenied && !hadRationaleBefore && !hasRationaleAfter) {
                openAppDetailsSettings(context)
            }
        }
    }
    val requestOrOpenRuntimePermissions: (Array<String>, Boolean) -> Unit = { permissions, alreadyGranted ->
        if (alreadyGranted) {
            openAppDetailsSettings(context)
        } else {
            val activity = context.findActivity()
            val hadRationaleBefore = activity != null &&
                permissions.any { activity.shouldShowRequestPermissionRationale(it) }
            runtimePermissionAttempt = permissions.toList() to hadRationaleBefore
            runtimePermissionLauncher.launch(permissions)
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                RootAccess.refresh(context)
                permissionHealth.refreshPermissionHealth()
                agentState.refreshRuntimeResults()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var conversationPaneOpen by rememberSaveable { mutableStateOf(false) }
    var dockedPaneExpanded by rememberSaveable { mutableStateOf(true) }
    var conversationRenameTarget by remember { mutableStateOf<ConversationSummaryUi?>(null) }
    var conversationDeleteTarget by remember { mutableStateOf<ConversationSummaryUi?>(null) }
    var conversationBatchDeleteTarget by remember { mutableStateOf<BatchConversationDeleteRequest?>(null) }
    var conversationExportTarget by remember { mutableStateOf<ConversationSummaryUi?>(null) }
    var projectEditorRequest by remember { mutableStateOf<ProjectEditorRequest?>(null) }
    var moveToProjectRequest by remember { mutableStateOf<MoveToProjectRequest?>(null) }
    var projectDeleteTarget by remember { mutableStateOf<Project?>(null) }
    var messageDeleteTarget by remember { mutableStateOf<MessageMutationTarget?>(null) }
    var memorySaveDraft by remember { mutableStateOf<String?>(null) }
    var quotePickerMessageId by remember { mutableStateOf<String?>(null) }
    var messageRegenerateTarget by remember { mutableStateOf<MessageMutationTarget?>(null) }
    val conversationExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        val target = conversationExportTarget
        conversationExportTarget = null
        if (uri == null || target == null) return@rememberLauncherForActivityResult
        uiScope.launch {
            try {
                val markdown = agentState.exportConversationMarkdown(target.id)
                    ?: error(resources.getString(R.string.conversation_export_failed))
                val output = context.contentResolver.openOutputStream(uri)
                    ?: error(resources.getString(R.string.conversation_export_failed))
                withContext(Dispatchers.IO) {
                    output.use { it.write(markdown.toByteArray(Charsets.UTF_8)) }
                }
                Toast.makeText(
                    context,
                    resources.getString(R.string.conversation_exported),
                    Toast.LENGTH_SHORT,
                ).show()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                Toast.makeText(
                    context,
                    resources.getString(R.string.conversation_export_failed),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }
    val focusManager = LocalFocusManager.current

    LaunchedEffect(Unit) {
        RuntimeConfigRepository.ensureDefaults(EtaApp.serviceInstance)
    }

    LaunchedEffect(requestedConversationId) {
        val conversationId = requestedConversationId ?: return@LaunchedEffect
        agentState.selectConversation(conversationId)
        conversationPaneOpen = false
        navigator.popToHome()
        onRequestedConversationOpened()
    }

    LaunchedEffect(requestedScheduledTaskId) {
        val taskId = requestedScheduledTaskId ?: return@LaunchedEffect
        conversationPaneOpen = false
        navigator.push(AppRoute.ScheduledTaskDetail(taskId))
        onScheduledTaskOpened()
    }

    LaunchedEffect(requestedArchivedConversation) {
        val request = requestedArchivedConversation ?: return@LaunchedEffect
        // 外部入口的结果要先导入归档才有会话；找不到时停在当前界面，不切到无关的会话。
        if (agentState.openArchivedConversation(request.source, request.conversationKey)) {
            conversationPaneOpen = false
            settingsDetailStack.clear()
            navigator.popToHome()
        }
        onArchivedConversationOpened()
    }

    LaunchedEffect(requestedScheduledTaskId) {
        val taskId = requestedScheduledTaskId ?: return@LaunchedEffect
        conversationPaneOpen = false
        if (isSettingsDualPane && backStack.lastOrNull() == AppRoute.Settings) {
            suppressDetailTransition = false
            detailNavigator.push(AppRoute.ScheduledTaskDetail(taskId))
        } else {
            suppressNavTransition = false
            navigator.push(AppRoute.ScheduledTaskDetail(taskId))
        }
        onScheduledTaskOpened()
    }

    LaunchedEffect(assistantConversationKey) {
        val conversationKey = assistantConversationKey ?: return@LaunchedEffect
        val opened = agentState.openAssistantConversation(conversationKey)
        if (opened) {
            conversationPaneOpen = false
            settingsDetailStack.clear()
            // 接管落到主聊天舞台：与主界面同一页面、同一侧边对话列表，不再开独立对话页。
            navigator.popToHome()
        }
        onAssistantConversationOpened(opened)
    }

    LaunchedEffect(sharedContent) {
        val request = sharedContent ?: return@LaunchedEffect
        focusManager.clearFocus()
        conversationPaneOpen = false
        settingsDetailStack.clear()
        if (backStack.lastOrNull() != AppRoute.Home) {
            navigator.popToHome()
            navigationResetKey++
        }
        agentState.acceptSharedContent(request)
        onSharedContentAccepted()
    }

    fun pushRoute(
        route: AppRoute,
        restoreConversationPaneOnBack: Boolean = conversationPaneOpen,
    ) {
        suppressNavTransition = false
        if (route == AppRoute.Settings && AppRoute.Settings !in backStack) {
            settingsDetailStack.clear()
        }
        conversationPaneOpen = restoreConversationPaneOnBack
        navigator.push(route)
    }

    /** 从项目进入终端时新会话落在项目目录并复用该项目的会话；无项目入口只清除项目上下文。 */
    fun openTerminal(project: Project?) {
        val target = project?.let { TerminalProjectTarget.of(context, it) }
        appViewModel.terminalStore.focusProject(target)
        appViewModel.consoleStore.focusProject(target)
        pushRoute(AppRoute.Terminal)
    }

    fun popRoute() {
        suppressNavTransition = false
        if (!navigator.pop()) {
            (context as? Activity)?.finish()
        }
    }

    fun selectConversation(conversationId: String) {
        focusManager.clearFocus()
        agentState.selectConversation(conversationId)
        settingsDetailStack.clear()
        navigator.popToHome()
        conversationPaneOpen = false
    }

    /** 把一条回复落成技能：写入 skills/<id>/SKILL.md 后刷新技能列表。 */
    fun commitSkillFromMessage(content: String) {
        uiScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val root = SkillRuntime.skillsRoot(context)
                    val id = "from-chat-" + System.currentTimeMillis()
                    val dir = File(root, id).apply { mkdirs() }
                    val title = content.lineSequence().firstOrNull { it.isNotBlank() }
                        .orEmpty().trim().take(60).ifBlank { id }
                    val description = content.replace(Regex("\\s+"), " ").take(120)
                    File(dir, "SKILL.md").writeText(
                        "---\nname: $id\ndescription: $description\n---\n\n# $title\n\n$content\n",
                    )
                    true
                }.getOrDefault(false)
            }
            if (ok) {
                skills.refreshSkills()
                Toast.makeText(context, "已保存为技能", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "保存技能失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** 把审核后的片段追加到记忆末尾，不覆盖原有内容。 */
    fun commitMemorySnippet(snippet: String) {
        uiScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val current = AgentMemoryRepository.snapshot().content
                    val next = if (current.isBlank()) {
                        snippet
                    } else {
                        current.trimEnd() + "\n\n" + snippet
                    }
                    AgentMemoryRepository.replaceAll(next)
                    true
                }.getOrDefault(false)
            }
            Toast.makeText(
                context,
                if (saved) "已追加到记忆（未覆盖原内容）" else "保存记忆失败",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    fun createConversation(projectId: String? = null) {
        focusManager.clearFocus()
        agentState.createConversation(projectId = projectId)
        settingsDetailStack.clear()
        navigator.popToHome()
        conversationPaneOpen = false
    }

    fun removeConversationFromProject(conversation: ConversationSummaryUi) {
        agentState.moveConversationsToProject(listOf(conversation.id), null)
        Toast.makeText(
            context,
            resources.getString(R.string.project_removed_toast),
            Toast.LENGTH_SHORT,
        ).show()
    }

    fun openConversationBrowser() {
        focusManager.clearFocus()
        val sessionKey = agentState.conversationPaneState.selectedConversationId
            ?: BrowserSessionRegistry.MANUAL_SESSION_KEY
        context.startActivity(AgentBrowserActivity.createIntent(context, sessionKey))
    }

    @Composable
    fun RoutedShell(
        route: AppRoute,
        applyShellPadding: Boolean = true,
        content: @Composable (androidx.compose.foundation.layout.PaddingValues) -> Unit,
    ) {
        val isHome = route is AppRoute.Home
        val currentProject = if (isHome) agentState.currentConversationProject else null
        val hasPermissionAttention = permissionHealth.permissionHealthState.items.any { item ->
            item.id in CorePermissionAttentionIds &&
                (item.status == PermissionStatusUi.Missing || item.status == PermissionStatusUi.Warning)
        }
        AgentAppShell(
            currentRoute = route,
            isCurrentRoute = backStack.lastOrNull() == route,
            conversationPaneState = agentState.conversationPaneState,
            isConversationPaneOpen = conversationPaneOpen,
            onBack = { popRoute() },
            onOpenConversationPane = { conversationPaneOpen = true },
            onDismissConversationPane = { conversationPaneOpen = false },
            onSearchConversations = { query -> agentState.updateSearchQuery(query) },
            onNewConversation = { createConversation() },
            onOpenTerminal = { pushRoute(AppRoute.Terminal) },
            onOpenBrowser = { openConversationBrowser() },
            onSelectConversation = { conversationId -> selectConversation(conversationId) },
            onConversationTogglePin = { conversation ->
                agentState.toggleConversationPin(conversation.id)
            },
            onConversationRename = { conversation ->
                conversationRenameTarget = conversation
            },
            onConversationExport = { conversation ->
                conversationExportTarget = conversation
                conversationExportLauncher.launch(
                    ConversationMarkdownExporter.defaultFileName(
                        title = conversation.title.ifBlank { conversation.preview },
                        fallback = resources.getString(R.string.conversation_export_default_name),
                    ),
                )
            },
            onConversationDelete = { conversation ->
                conversationDeleteTarget = conversation
            },
            onConversationsDelete = { conversations, onConfirmed ->
                if (conversations.isNotEmpty()) {
                    conversationBatchDeleteTarget = BatchConversationDeleteRequest(
                        conversations = conversations,
                        onConfirmed = onConfirmed,
                    )
                }
            },
            onCreateProject = {
                projectEditorRequest = ProjectEditorRequest(
                    editingProject = null,
                    openAfterCreate = true,
                )
            },
            onProjectNewConversation = { projectId -> createConversation(projectId = projectId) },
            onProjectEdit = { projectId ->
                agentState.projects.firstOrNull { it.id == projectId }?.let { project ->
                    projectEditorRequest = ProjectEditorRequest(
                        editingProject = project,
                        openAfterCreate = false,
                    )
                }
            },
            onProjectDelete = { projectId ->
                agentState.projects.firstOrNull { it.id == projectId }?.let { project ->
                    projectDeleteTarget = project
                }
            },
            onOpenWorkspaceFiles = { pushRoute(AppRoute.Workspace) },
            onConversationMoveToProject = { conversation ->
                moveToProjectRequest = MoveToProjectRequest(
                    conversations = listOf(conversation),
                    onCompleted = {},
                )
            },
            onConversationRemoveFromProject = { conversation ->
                removeConversationFromProject(conversation)
            },
            onConversationsMoveToProject = { conversations, onCompleted ->
                if (conversations.isNotEmpty()) {
                    moveToProjectRequest = MoveToProjectRequest(
                        conversations = conversations,
                        onCompleted = onCompleted,
                    )
                }
            },
            onOpenTools = { pushRoute(AppRoute.Tools) },
            onOpenSkills = { pushRoute(AppRoute.Skills) },
            onOpenScheduledTasks = { pushRoute(AppRoute.ScheduledTasks) },
            onOpenCharacters = { pushRoute(AppRoute.Characters) },
            onOpenPermissions = { pushRoute(AppRoute.Permissions) },
            onOpenSettings = { pushRoute(AppRoute.Settings) },
            onOpenModelProviders = { pushRoute(AppRoute.ModelProviders) },
            homeTitle = if (isHome) agentState.currentConversationTitle else null,
            homeCharacter = if (isHome) agentState.homeState.roleplayChatUi() else null,
            homeModelPickerState = if (isHome) agentState.modelPickerState else null,
            isHomeStreaming = isHome && agentState.homeState.isStreaming,
            hasPermissionAttention = isHome && hasPermissionAttention,
            onHomeModelSelected = agentState::selectModel,
            onOpenCharacter = {
                agentState.homeState.roleplay?.let { pushRoute(AppRoute.CharacterDetail(it.characterId)) }
            },
            onHomeNewConversationInContext = if (isHome) {
                { createConversation(projectId = currentProject?.id) }
            } else null,
            onEditCurrentProject = currentProject?.let { project ->
                {
                    projectEditorRequest = ProjectEditorRequest(
                        editingProject = project,
                        openAfterCreate = false,
                    )
                }
            },
            isDockedPaneExpanded = dockedPaneExpanded,
            onToggleDockedPane = { dockedPaneExpanded = !dockedPaneExpanded },
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (applyShellPadding) {
                            Modifier
                                .padding(padding)
                                .consumeWindowInsets(padding)
                        } else {
                            Modifier
                        },
                    )
            ) {
                content(padding)
            }
        }
    }

    fun NavEntryBuilder.registerSecondaryEntries(
        swipeDismiss: NavSwipeDirection?,
        currentRoute: () -> NavKey?,
        onPush: (AppRoute) -> Unit,
        onPop: () -> Unit,
        onReplace: (AppRoute) -> Unit,
        showTopBarBackButton: (AppRoute) -> Boolean = { true },
    ) {
        secondaryEntry<AppRoute.Tools>(swipeDismiss, showTopBarBackButton) {
            AgentToolsScreen(
                state = toolsState,
                onAction = { action ->
                    when (action) {
                        AgentToolsAction.NavigateBack -> onPop()
                        AgentToolsAction.OpenBrowser -> openConversationBrowser()
                        AgentToolsAction.OpenWebToolsSettings -> onPush(AppRoute.WebToolsSettings)
                        AgentToolsAction.OpenImageGenSettings -> onPush(AppRoute.ImageGenSettings)
                        AgentToolsAction.OpenEnhancements -> onPush(AppRoute.SystemEnhance)
                        AgentToolsAction.OpenPermissions -> onPush(AppRoute.Permissions)
                    }
                },
            )
        }
        secondaryEntry<AppRoute.WebToolsSettings>(swipeDismiss, showTopBarBackButton) {
            WebToolsSettingsScreen(onBack = onPop)
        }
        secondaryEntry<AppRoute.ImageGenSettings>(swipeDismiss, showTopBarBackButton) {
            ImageGenSettingsScreen(
                onBack = onPop,
                onOpenGallery = { onPush(AppRoute.ImageGenGallery) },
            )
        }
        secondaryEntry<AppRoute.ImageGenGallery>(swipeDismiss, showTopBarBackButton) {
            ImageGenGalleryScreen(onBack = onPop)
        }
        secondaryEntry<AppRoute.Subagents>(swipeDismiss, showTopBarBackButton) {
            SubagentSettingsScreen(onBack = onPop)
        }
        secondaryEntry<AppRoute.ConversationTitleSettings>(swipeDismiss, showTopBarBackButton) {
            ConversationTitleSettingsScreen(onBack = onPop)
        }
        secondaryEntry<AppRoute.AssistantOverlaySettings>(swipeDismiss, showTopBarBackButton) {
            AssistantOverlaySettingsScreen(onBack = onPop)
        }
        secondaryEntry<AppRoute.Skills>(swipeDismiss, showTopBarBackButton) {
            LaunchedEffect(Unit) {
                skills.refreshSkills()
            }
            AgentSkillsScreen(
                state = skills.skillsState,
                onAction = { action ->
                    when (action) {
                        AgentSkillsAction.NavigateBack -> onPop()
                        AgentSkillsAction.OpenMarket -> pushRoute(AppRoute.SkillMarket)
                        is AgentSkillsAction.ImportZip -> skills.importSkillZip(action.uri)
                        is AgentSkillsAction.InstallFromGitHub -> skills.installFromGitHub(action.repository)
                        AgentSkillsAction.ConfirmZipReplacement -> skills.confirmSkillZipReplacement()
                        AgentSkillsAction.CancelZipReplacement -> skills.cancelSkillZipReplacement()
                        AgentSkillsAction.DismissNotice -> skills.dismissSkillNotice()
                        is AgentSkillsAction.ToggleSkill -> skills.toggleSkill(action.skillId, action.enabled)
                        is AgentSkillsAction.SetAllSkillsEnabled ->
                            skills.setAllSkillsEnabled(action.enabled, action.scopeIds)
                        is AgentSkillsAction.DeleteSkill -> skills.deleteSkill(action.skillId)
                        is AgentSkillsAction.ReinstallBuiltin -> skills.reinstallBuiltin(action.skillId)
                    }
                },
            )
        }
        secondaryEntry<AppRoute.Characters>(swipeDismiss, showTopBarBackButton) {
            LaunchedEffect(Unit) {
                characterStore.loadLibrary()
            }
            CharacterLibraryScreen(
                characterStore,
                { if (currentRoute() == AppRoute.Characters) onPush(it) },
                onPop,
            )
        }
        secondaryEntry<AppRoute.CharacterDetail>(swipeDismiss, showTopBarBackButton) { route ->
            LaunchedEffect(route.characterId) {
                characterStore.loadDetail(route.characterId)
            }
            CharacterDetailScreen(
                route.characterId,
                characterStore,
                { if (currentRoute() == route) onPush(it) },
                onPop,
            ) { binding, greeting ->
                if (currentRoute() == route) {
                    agentState.startCharacterConversation(binding, greeting)
                    conversationPaneOpen = false
                    settingsDetailStack.clear()
                    navigator.popToHome()
                    // 开始新故事直接呈现首页；重置导航呈现态，避免多层退栈扫过角色列表。
                    navigationResetKey++
                }
            }
        }
        secondaryEntry<AppRoute.CharacterEditor>(swipeDismiss, showTopBarBackButton) { route ->
            LaunchedEffect(route.characterId) {
                characterStore.loadEditor(route.characterId)
            }
            CharacterEditorScreen(route.characterId, characterStore, onPop) { id ->
                if (currentRoute() == route) onReplace(AppRoute.CharacterDetail(id))
            }
        }
        secondaryEntry<AppRoute.CharacterPersona>(swipeDismiss, showTopBarBackButton) {
            LaunchedEffect(Unit) {
                characterStore.loadPersona()
            }
            CharacterPersonaScreen(characterStore) {
                if (currentRoute() == AppRoute.CharacterPersona) onPop()
            }
        }
        secondaryEntry<AppRoute.CharacterMemory>(swipeDismiss, showTopBarBackButton) { route ->
            LaunchedEffect(route.characterId) {
                characterStore.loadMemory(route.characterId)
            }
            CharacterMemoryScreen(route.characterId, characterStore, onPop)
        }
        secondaryEntry<AppRoute.Permissions>(swipeDismiss, showTopBarBackButton) {
            LaunchedEffect(Unit) {
                permissionHealth.refreshPermissionHealth()
            }
            PermissionHealthScreen(
                state = permissionHealth.permissionHealthState,
                onAction = { action ->
                    when (action) {
                        PermissionHealthAction.NavigateBack -> onPop()
                        is PermissionHealthAction.OpenItemAction -> {
                            when (action.itemId) {
                                LOCAL_NETWORK_PERMISSION_ITEM_ID -> requestLocalNetworkPermission()
                                "all_files" -> {
                                    val opened = startActivityIfAvailable(
                                        context,
                                        Intent(
                                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                            Uri.parse("package:${context.packageName}"),
                                        ),
                                    )
                                    if (!opened && !startActivityIfAvailable(
                                            context,
                                            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
                                        )
                                    ) {
                                        openAppDetailsSettings(context)
                                    }
                                }
                                "exact_alarm" -> {
                                    if (!startActivityIfAvailable(
                                            context,
                                            Intent(
                                                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                                Uri.parse("package:${context.packageName}"),
                                            ),
                                        )
                                    ) {
                                        openAppDetailsSettings(context)
                                    }
                                }
                                "microphone" -> {
                                    val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                                        PackageManager.PERMISSION_GRANTED
                                    requestOrOpenRuntimePermissions(
                                        arrayOf(Manifest.permission.RECORD_AUDIO),
                                        granted,
                                    )
                                }
                                "calendar" -> {
                                    val granted = io.github.mangi.eta.agent.device.CalendarPermissions.granted(context, true)
                                    requestOrOpenRuntimePermissions(
                                        io.github.mangi.eta.agent.device.CalendarPermissions.requested,
                                        granted,
                                    )
                                }
                                "notification_policy" -> context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                                "accessibility" -> {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                    }
                                }
                                "overlay" -> {
                                    runCatching {
                                        context.startActivity(
                                            Intent(
                                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                Uri.parse("package:${context.packageName}")
                                            )
                                        )
                                    }
                                }
                                "background" -> {
                                    if (RootAccess.isGranted && Build.MANUFACTURER.lowercase() in setOf("oppo", "realme", "oneplus")) {
                                        uiScope.launch(Dispatchers.IO) {
                                            BoundedRootCommandExecutor(AndroidAgentLogger).use {
                                                it.execute(
                                                    "am start --user current -n " +
                                                        "com.oplus.battery/com.oplus.powermanager.fuelgaue.PowerControlActivity " +
                                                        "--es title Eta --es pkgName io.github.mangi.eta --es drainType APP",
                                                )
                                            }
                                        }
                                    } else {
                                        runCatching {
                                            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                        }
                                    }
                                }
                                "app_list" -> {
                                    runCatching {
                                        context.startActivity(
                                            Intent(
                                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.parse("package:${context.packageName}")
                                            )
                                        )
                                    }
                                }
                                "location" -> {
                                    when (DeviceLocationProvider.accessState(context)) {
                                        DeviceLocationProvider.AccessState.DENIED -> {
                                            requestOrOpenRuntimePermissions(
                                                arrayOf(
                                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                                ),
                                                false,
                                            )
                                        }
                                        DeviceLocationProvider.AccessState.FOREGROUND_ONLY -> {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(
                                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                        Uri.parse("package:${context.packageName}")
                                                    )
                                                )
                                            }
                                        }
                                        DeviceLocationProvider.AccessState.DISABLED -> {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                                                )
                                            }
                                        }
                                        DeviceLocationProvider.AccessState.AVAILABLE -> {
                                            permissionHealth.refreshPermissionHealth()
                                        }
                                    }
                                }
                                "notification_history" -> {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                    }
                                }
                                "usage_access" -> {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                                    }
                                }
                                "notifications" -> {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                                    )
                                }
                                "root" -> onPush(AppRoute.SystemEnhance)
                            }
                        }
                    }
                },
            )
        }
        secondaryEntry<AppRoute.SystemEnhance>(swipeDismiss, showTopBarBackButton) {
            SystemEnhanceScreen(
                onAction = { action ->
                    when (action) {
                        AgentSystemEnhanceAction.NavigateBack -> onPop()
                        AgentSystemEnhanceAction.RequestRoot -> { RootAccess.request(context) }
                        AgentSystemEnhanceAction.RefreshRoot -> { RootAccess.refresh(context) }
                    }
                },
            )
        }
        secondaryEntry<AppRoute.SpeechSettings>(swipeDismiss, showTopBarBackButton) {
            SpeechSettingsScreen(
                onBack = onPop,
                onNavigate = onPush,
            )
        }
        secondaryEntry<AppRoute.SpeechRecognition>(swipeDismiss, showTopBarBackButton) {
            SpeechRecognitionScreen(
                onBack = onPop,
                onOpenOss = { onPush(AppRoute.SpeechOss) },
            )
        }
        secondaryEntry<AppRoute.SpeechSynthesis>(swipeDismiss, showTopBarBackButton) {
            SpeechSynthesisScreen(onBack = onPop)
        }
        secondaryEntry<AppRoute.SpeechOss>(swipeDismiss, showTopBarBackButton) {
            SpeechOssScreen(onBack = onPop)
        }
        secondaryEntry<AppRoute.AppearanceSettings>(swipeDismiss, showTopBarBackButton) {
            AppearanceSettingsScreen(onBack = onPop)
        }
        secondaryEntry<AppRoute.DataBackup>(swipeDismiss, showTopBarBackButton) {
            DataBackupScreen(
                context = context,
                onBack = onPop,
                onExport = agentState::exportBackup,
                onImport = agentState::importBackup,
            )
        }
        secondaryEntry<AppRoute.Memory>(swipeDismiss, showTopBarBackButton) {
            LaunchedEffect(Unit) {
                memory.refreshMemory()
            }
            AgentMemoryScreen(
                state = memory.memoryState,
                onAction = { action ->
                    when (action) {
                        AgentMemoryAction.NavigateBack -> onPop()
                        is AgentMemoryAction.ToggleEnabled -> memory.setMemoryEnabled(action.enabled)
                        is AgentMemoryAction.DraftChanged -> memory.updateMemoryDraft(action.content)
                        AgentMemoryAction.Save -> memory.saveMemory()
                        AgentMemoryAction.Clear -> memory.clearMemory()
                        AgentMemoryAction.DismissNotice -> memory.dismissMemoryNotice()
                    }
                },
            )
        }
        secondaryEntry<AppRoute.LinuxEnvironment>(swipeDismiss, showTopBarBackButton) {
            LinuxEnvironmentScreen(
                context = context,
                onNavigate = onPush,
                onBack = onPop,
            )
        }
        secondaryEntry<AppRoute.SharedFolders>(swipeDismiss, showTopBarBackButton) {
            SharedFoldersScreen(
                context = context,
                onBack = onPop,
            )
        }
        secondaryEntry<AppRoute.LinuxFiles>(swipeDismiss, showTopBarBackButton) { route ->
            LinuxFilesScreen(
                context = context,
                distribution = route.distribution,
                onBack = onPop,
            )
        }
        secondaryEntry<AppRoute.ModelProviders>(swipeDismiss, showTopBarBackButton) {
            ModelProviderListScreen(
                onNavigate = onPush,
                onBack = onPop,
            )
        }
        secondaryEntry<AppRoute.CommunityCatalog>(swipeDismiss, showTopBarBackButton) {
            CommunityCatalogScreen(
                store = communityCatalogStore,
                onNavigate = onPush,
                onBack = onPop,
            )
        }
        secondaryEntry<AppRoute.CommunityCatalogProvider>(swipeDismiss, showTopBarBackButton) { route ->
            CommunityCatalogProviderScreen(
                catalogId = route.catalogId,
                store = communityCatalogStore,
                onImported = { providerId -> onReplace(AppRoute.ModelProviderDetail(providerId)) },
                onBack = onPop,
            )
        }
        secondaryEntry<AppRoute.McpServers>(swipeDismiss, showTopBarBackButton) {
            McpServersScreen(
                onNavigate = onPush,
                onBack = onPop,
            )
        }
        secondaryEntry<AppRoute.McpServerHost>(swipeDismiss, showTopBarBackButton) {
            McpServerHostScreen(
                onNavigate = onPush,
                onBack = onPop,
            )
        }
        secondaryEntry<AppRoute.McpServerCalls>(swipeDismiss, showTopBarBackButton) {
            McpServerCallsScreen(onBack = onPop)
        }
        secondaryEntry<AppRoute.McpServerDetail>(swipeDismiss, showTopBarBackButton) { route ->
            McpServerDetailScreen(
                serverId = route.serverId,
                onBack = onPop,
            )
        }
        secondaryEntry<AppRoute.ScheduledTasks>(swipeDismiss, showTopBarBackButton) {
            ScheduledTasksScreen(
                onNavigate = onPush,
                onBack = onPop,
            )
        }
        secondaryEntry<AppRoute.ScheduledTaskDetail>(swipeDismiss, showTopBarBackButton) { route ->
            ScheduledTaskDetailScreen(
                taskId = route.taskId,
                onNavigate = onPush,
                onOpenRun = { run, task, isLive ->
                    val archiveKey = run.archiveConversationKey?.takeIf { it.isNotBlank() }
                        ?: return@ScheduledTaskDetailScreen
                    uiScope.launch {
                        val opened = agentState.openScheduledTaskRun(
                            runId = run.id,
                            archiveConversationKey = archiveKey,
                            taskTitle = task.name,
                            taskPrompt = task.prompt,
                            isRunning = isLive,
                        )
                        if (opened) {
                            focusManager.clearFocus()
                            conversationPaneOpen = false
                            settingsDetailStack.clear()
                            navigator.popToHome()
                            navigationResetKey++
                        } else {
                            Toast.makeText(
                                context,
                                resources.getString(R.string.ui_misc_scheduled_run_no_conversation),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                },
                onBack = onPop,
            )
        }
        secondaryEntry<AppRoute.ScheduledTaskEditor>(swipeDismiss, showTopBarBackButton) { route ->
            ScheduledTaskEditorScreen(
                taskId = route.taskId,
                presetId = route.presetId,
                onSaved = { savedId ->
                    if (route.taskId.isNullOrBlank()) {
                        onReplace(AppRoute.ScheduledTaskDetail(savedId))
                    } else {
                        onPop()
                    }
                },
                onBack = onPop,
            )
        }
        secondaryEntry<AppRoute.ModelProviderDetail>(swipeDismiss, showTopBarBackButton) { route ->
            ModelProviderDetailScreen(
                providerId = route.providerId,
                onBack = onPop,
            )
        }
        secondaryEntry<AppRoute.ModelProviderNew>(swipeDismiss, showTopBarBackButton) { route ->
            ModelProviderDetailScreen(
                newType = route.providerType,
                onBack = onPop,
            )
        }
    }

    val swipeBackDirection = if (LocalLayoutDirection.current == LayoutDirection.Rtl) {
        NavSwipeDirection.RightToLeft
    } else {
        NavSwipeDirection.LeftToRight
    }
    // 关闭 entry 级滑动转场：它与全局 NavTransitions.None 叠加时旧页会留在下层绘制
    val swipeDismiss: NavSwipeDirection? = null
    key(navigationResetKey) {
        ChatBackgroundScaffold {
            // 全屏图片预览宿主放在导航外层：生图页与画廊不在 Shell 内，
            // 宿主留在 Shell 里会导致这两处点图无反应。
            val previewer = LocalChatImagePreviewer.current
            LaunchedEffect(backStack.lastOrNull(), navigationResetKey) {
                if (previewer?.request != null) previewer.closeImmediately()
            }
            // 安全链接跳转：全局接管 LocalUriHandler，拦截危险 scheme 并为自定义 App
            // 协议提供确认记忆；放在导航外层，聊天、画廊、生图页都受同一套策略约束。
            SafeUriHandlerHost {
            ChatImagePreviewHost(modifier = Modifier.fillMaxSize()) {
            NavDisplay(
                backStack = backStack,
                onBack = { popRoute() },
                // 无滑动转场：页面直接切换，避免旧页在转场过程中与当前页叠加
                transition = NavTransitions.None,
                effects = NavDisplayEffects(
                    cornerClipRadius = rememberNavSystemCornerRadius(),
                ),
            ) {
                entry<AppRoute.Home>(swipeDismiss = swipeDismiss) {
                    RoutedShell(route = AppRoute.Home, applyShellPadding = false) { shellPadding ->
                        AgentHomeScreen(
                            state = agentState.homeState,
                            modelPickerState = agentState.modelPickerState,
                            isBranching = agentState.isBranchingCurrentConversation,
                            conversationKey = agentState.conversationPaneState.selectedConversationId,
                            topInset = shellPadding.calculateTopPadding(),
                            onAction = { action ->
                                when (action) {
                                    is AgentHomeAction.ReasoningEffortChanged ->
                                        agentState.updateReasoningEffort(action.effort)
                                    AgentHomeAction.CompactContext -> agentState.compactCurrentContext()
                                    AgentHomeAction.LoadEarlierMessages -> agentState.loadEarlierMessages()
                                    is AgentHomeAction.HistoryViewportChanged -> agentState.updateHistoryViewport(action.atLatest)
                                    AgentHomeAction.RetryConversationLoad -> agentState.retryConversationLoad()
                                    is AgentHomeAction.ModelSelected -> agentState.selectModel(action.modelId)
                                    is AgentHomeAction.SubmitMessage -> { requestExecutionNotifications(); agentState.sendCurrentMessage(action.text) }
                                    is AgentHomeAction.FillDraft -> agentState.fillDraft(action.text)
                                    is AgentHomeAction.InterruptAndSubmitMessage -> { requestExecutionNotifications(); agentState.interruptAndSendCurrentMessage(action.text) }
                                    is AgentHomeAction.SteerQueuedMessage -> { requestExecutionNotifications(); agentState.steerQueuedMessage(action.id) }
                                    is AgentHomeAction.RecallQueuedMessage -> agentState.recallQueuedMessage(action.id, action.currentDraftText)
                                    is AgentHomeAction.RemoveQueuedMessage -> agentState.removeQueuedMessage(action.id)
                                    AgentHomeAction.StopRun -> agentState.stopCurrentRun()
                                    is AgentHomeAction.ImageAttached -> agentState.attachImage(action.uri)
                                    is AgentHomeAction.RemoveImage -> agentState.removePendingImage(action.id)
                                    is AgentHomeAction.FilesAttached -> agentState.attachFiles(action.uris)
                                    is AgentHomeAction.FolderAttached -> agentState.attachFolder(action.uri)
                                    is AgentHomeAction.FilePathAttached -> agentState.attachFilePath(action.path)
                                    is AgentHomeAction.RemoveFileReference ->
                                        agentState.removePendingFileReference(action.id)
                                    is AgentHomeAction.EditMessage -> agentState.beginMessageEdit(action.id)
                                    is AgentHomeAction.QuoteMessage -> {
                                        if (action.excerpt != null) {
                                            agentState.quoteMessage(action.id, action.excerpt)
                                        } else {
                                            quotePickerMessageId = action.id
                                        }
                                    }
                                    is AgentHomeAction.SaveMemoryFromMessage -> {
                                        val content = (
                                            agentState.homeState.messages
                                                .firstOrNull { it.id == action.id } as? AgentMessageUi
                                            )?.content.orEmpty().trim()
                                        if (content.isNotEmpty()) {
                                            memorySaveDraft = content.take(4000)
                                        }
                                    }
                                    is AgentHomeAction.SaveSkillFromMessage -> {
                                        val content = (
                                            agentState.homeState.messages
                                                .firstOrNull { it.id == action.id } as? AgentMessageUi
                                            )?.content.orEmpty().trim()
                                        if (content.isNotEmpty()) {
                                            commitSkillFromMessage(content.take(8000))
                                        }
                                    }
                                    AgentHomeAction.CancelMessageEdit -> agentState.cancelMessageEdit()
                                    is AgentHomeAction.DeleteMessage -> {
                                        agentState.messageRevisionImpact(action.id)?.let { impact ->
                                            messageDeleteTarget = MessageMutationTarget(action.id, impact.laterTurnCount)
                                        }
                                    }
                                    is AgentHomeAction.RegenerateMessage -> {
                                        val impact = agentState.messageRevisionImpact(action.id)
                                        if (agentState.homeState.roleplay != null || impact?.laterTurnCount == 0) {
                                            agentState.regenerateMessage(action.id)
                                        } else if (impact != null) {
                                            messageRegenerateTarget = MessageMutationTarget(action.id, impact.laterTurnCount)
                                        }
                                    }
                                    is AgentHomeAction.BranchConversation ->
                                        agentState.branchConversation(action.conversationId, action.messageId)
                                    is AgentHomeAction.SelectReplyCandidate -> agentState.selectReplyCandidate(action.id, action.index)
                                    AgentHomeAction.OpenTools -> pushRoute(AppRoute.Tools)
                                    AgentHomeAction.OpenSkills -> pushRoute(AppRoute.Skills)
                                    AgentHomeAction.OpenPermissions -> pushRoute(AppRoute.Permissions)
                                    AgentHomeAction.OpenSystemEnhance -> pushRoute(AppRoute.SystemEnhance)
                                    AgentHomeAction.OpenSettings -> pushRoute(AppRoute.Settings)
                                    AgentHomeAction.OpenBrowser -> openConversationBrowser()
                                    AgentHomeAction.ExpandRunTrace -> Unit
                                }
                            },
                            isLoadingConversation = agentState.isLoadingConversation,
                            conversationLoadFailed = agentState.conversationLoadFailed,
                            historyLoadState = agentState.historyLoadState,
                            isDrawerOpen = conversationPaneOpen,
                        )
                    }
                }
                entry<AppRoute.Browser> { route ->
                    // 保留已保存路由的恢复入口；新打开操作直接进入原生浏览器窗口。
                    LaunchedEffect(route) {
                        context.startActivity(AgentBrowserActivity.createIntent(context, route.sessionKey))
                        backStack.remove(route)
                        if (backStack.isEmpty()) backStack.add(AppRoute.Home)
                    }
                }
                entry<AppRoute.Terminal>(swipeDismiss = swipeDismiss) {
                    LaunchedEffect(Unit) { requestExecutionNotifications() }
                    RoutedShell(route = AppRoute.Terminal) {
                        TerminalEntryScreen(
                            terminalStore = appViewModel.terminalStore,
                            consoleStore = appViewModel.consoleStore,
                            onOpenEnvironment = { pushRoute(AppRoute.LinuxEnvironment) },
                        )
                    }
                }
                entry<AppRoute.Tools>(swipeDismiss = swipeDismiss) {
                    AgentToolsScreen(
                        state = toolsState,
                        onAction = { action ->
                            when (action) {
                                AgentToolsAction.NavigateBack -> popRoute()
                                AgentToolsAction.OpenBrowser -> openConversationBrowser()
                                AgentToolsAction.OpenWebToolsSettings -> pushRoute(AppRoute.WebToolsSettings)
                                AgentToolsAction.OpenImageGenSettings -> pushRoute(AppRoute.ImageGenSettings)
                                AgentToolsAction.OpenEnhancements -> pushRoute(AppRoute.SystemEnhance)
                                AgentToolsAction.OpenPermissions -> pushRoute(AppRoute.Permissions)
                            }
                        },
                    )
                }
                entry<AppRoute.WebToolsSettings>(swipeDismiss = swipeDismiss) {
                    WebToolsSettingsScreen(onBack = ::popRoute)
                }
                entry<AppRoute.ScheduledTasks>(swipeDismiss = swipeDismiss) {
                    ScheduledTasksScreen(
                        onNavigate = { route -> pushRoute(route) },
                        onBack = ::popRoute,
                    )
                }
                entry<AppRoute.ScheduledTaskDetail>(swipeDismiss = swipeDismiss) { route ->
                    ScheduledTaskDetailScreen(
                        taskId = route.taskId,
                        onNavigate = { target -> pushRoute(target) },
                        // 运行时间线挂载需要 AgentAppState 配套，本次先留空实现
                        onOpenRun = { run, _, _ ->
                            val key = run.archiveConversationKey?.takeIf { it.isNotBlank() }
                            if (key != null) {
                                uiScope.launch {
                                    if (agentState.openScheduledTaskRun(key)) {
                                        conversationPaneOpen = false
                                        navigator.popToHome()
                                    }
                                }
                            }
                        },
                        onBack = ::popRoute,
                    )
                }
                entry<AppRoute.ScheduledTaskEditor>(swipeDismiss = swipeDismiss) { route ->
                    ScheduledTaskEditorScreen(
                        taskId = route.taskId,
                        presetId = route.presetId,
                        onSaved = { id ->
                            popRoute()
                            pushRoute(AppRoute.ScheduledTaskDetail(id))
                        },
                        onBack = ::popRoute,
                    )
                }
                entry<AppRoute.ImageGenSettings>(swipeDismiss = swipeDismiss) {
                    ImageGenSettingsScreen(
                        onBack = ::popRoute,
                        onOpenGallery = { pushRoute(AppRoute.ImageGenGallery) },
                    )
                }
                entry<AppRoute.ImageGenGallery>(swipeDismiss = swipeDismiss) {
                    ImageGenGalleryScreen(onBack = ::popRoute)
                }
                entry<AppRoute.Subagents>(swipeDismiss = swipeDismiss) {
                    SubagentSettingsScreen(onBack = ::popRoute)
                }
                entry<AppRoute.ConversationTitleSettings>(swipeDismiss = swipeDismiss) {
                    ConversationTitleSettingsScreen(onBack = ::popRoute)
                }
                entry<AppRoute.AssistantOverlaySettings>(swipeDismiss = swipeDismiss) {
                    AssistantOverlaySettingsScreen(onBack = ::popRoute)
                }
                entry<AppRoute.Skills>(swipeDismiss = swipeDismiss) {
                    LaunchedEffect(Unit) {
                        skills.refreshSkills()
                    }
                    AgentSkillsScreen(
                        state = skills.skillsState,
                        onAction = { action ->
                            when (action) {
                                AgentSkillsAction.NavigateBack -> popRoute()
                                AgentSkillsAction.OpenMarket -> pushRoute(AppRoute.SkillMarket)
                                is AgentSkillsAction.ImportZip -> skills.importSkillZip(action.uri)
                                is AgentSkillsAction.InstallFromGitHub -> skills.installFromGitHub(action.repository)
                                AgentSkillsAction.ConfirmZipReplacement -> skills.confirmSkillZipReplacement()
                                AgentSkillsAction.CancelZipReplacement -> skills.cancelSkillZipReplacement()
                                AgentSkillsAction.DismissNotice -> skills.dismissSkillNotice()
                                is AgentSkillsAction.ToggleSkill -> skills.toggleSkill(action.skillId, action.enabled)
                                is AgentSkillsAction.SetAllSkillsEnabled ->
                                    skills.setAllSkillsEnabled(action.enabled, action.scopeIds)
                                is AgentSkillsAction.DeleteSkill -> skills.deleteSkill(action.skillId)
                                is AgentSkillsAction.ReinstallBuiltin -> skills.reinstallBuiltin(action.skillId)
                            }
                        },
                    )
                }
                entry<AppRoute.Plugins>(swipeDismiss = swipeDismiss) {
                    val plugins = appViewModel.plugins
                    LaunchedEffect(Unit) { plugins.refresh() }
                    AgentPluginsScreen(
                        state = plugins.uiState,
                        onTogglePlugin = plugins::togglePlugin,
                        onOpenDetail = { id -> pushRoute(AppRoute.PluginDetail(id)) },
                        onUninstallPlugin = plugins::uninstallPlugin,
                        onConfirmInstall = plugins::confirmPendingInstall,
                        onInstallBuiltin = plugins::installBuiltinConnector,
                        onImportArchive = plugins::importArchive,
                        onRescanTools = plugins::rescanTools,
                        onDismissInstall = plugins::dismissPendingInstall,
                        onDismissNotice = plugins::dismissNotice,
                        onBack = ::popRoute,
                    )
                }
                entry<AppRoute.PluginDetail>(swipeDismiss = swipeDismiss) { route ->
                    PluginDetailScreen(
                        pluginId = route.pluginId,
                        store = appViewModel.plugins,
                        onOpenWebLogin = { url, sessionKey, desktopMode ->
                            context.startActivity(
                                io.github.mangi.eta.ui.screens.browser.AgentBrowserActivity.createLoginIntent(
                                    context = context,
                                    sessionKey = sessionKey,
                                    initialUrl = url,
                                    desktopMode = desktopMode,
                                ),
                            )
                        },
                        onOpenPanel = { pluginId, panelId ->
                            pushRoute(AppRoute.PluginPanel(pluginId, panelId))
                        },
                        onBack = ::popRoute,
                    )
                }
                entry<AppRoute.PluginPanel>(swipeDismiss = swipeDismiss) { route ->
                    val plugins = appViewModel.plugins
                    LaunchedEffect(route.pluginId, route.panelId) {
                        plugins.openPanel(route.pluginId, route.panelId)
                    }
                    PluginPanelScreen(
                        state = plugins.panelState,
                        pluginDir = plugins.pluginDir(route.pluginId),
                        onBack = ::popRoute,
                        onRefresh = { plugins.openPanel(route.pluginId, route.panelId) },
                        onAction = { actionId, value -> plugins.dispatchPanelAction(actionId, value) },
                    )
                }
                entry<AppRoute.SkillMarket>(swipeDismiss = swipeDismiss) {
                    LaunchedEffect(Unit) { appViewModel.skillMarket.loadIfNeeded() }
                    SkillMarketScreen(
                        state = appViewModel.skillMarket.state,
                        onBack = ::popRoute,
                        onQueryChange = appViewModel.skillMarket::updateQuery,
                        onRetry = appViewModel.skillMarket::load,
                        onInstall = appViewModel.skillMarket::install,
                        onShowUnavailableChange = appViewModel.skillMarket::setShowUnavailable,
                        onDismissNotice = appViewModel.skillMarket::dismissNotice,
                    )
                }
                entry<AppRoute.Characters>(swipeDismiss = swipeDismiss) {
                    LaunchedEffect(backStack.lastOrNull() == AppRoute.Characters) {
                        if (backStack.lastOrNull() == AppRoute.Characters) characterStore.loadLibrary()
                    }
                    CharacterLibraryScreen(characterStore, { if (navigator.current() == AppRoute.Characters) pushRoute(it) }, ::popRoute)
                }
                entry<AppRoute.CharacterDetail>(swipeDismiss = swipeDismiss) { route ->
                    LaunchedEffect(route.characterId, backStack.lastOrNull() == route) {
                        if (backStack.lastOrNull() == route) characterStore.loadDetail(route.characterId)
                    }
                    CharacterDetailScreen(route.characterId, characterStore, { if (navigator.current() == route) pushRoute(it) }, ::popRoute) { binding, greeting ->
                        if (navigator.current() == route) {
                            agentState.startCharacterConversation(binding, greeting)
                            conversationPaneOpen = false
                            navigator.popToHome()
                            // 开始新故事直接呈现首页；重置导航呈现态，避免多层退栈扫过角色列表。
                            navigationResetKey++
                        }
                    }
                }
                entry<AppRoute.CharacterEditor>(swipeDismiss = swipeDismiss) { route ->
                    LaunchedEffect(route.characterId, backStack.lastOrNull() == route) {
                        if (backStack.lastOrNull() == route) characterStore.loadEditor(route.characterId)
                    }
                    CharacterEditorScreen(route.characterId, characterStore, ::popRoute) { id ->
                        if (navigator.current() == route) navigator.replace(AppRoute.CharacterDetail(id))
                    }
                }
                entry<AppRoute.CharacterPersona>(swipeDismiss = swipeDismiss) {
                    LaunchedEffect(backStack.lastOrNull() == AppRoute.CharacterPersona) {
                        if (backStack.lastOrNull() == AppRoute.CharacterPersona) characterStore.loadPersona()
                    }
                    CharacterPersonaScreen(characterStore) {
                        if (navigator.current() == AppRoute.CharacterPersona) popRoute()
                    }
                }
                entry<AppRoute.CharacterMemory>(swipeDismiss = swipeDismiss) { route ->
                    LaunchedEffect(route.characterId, backStack.lastOrNull() == route) {
                        if (backStack.lastOrNull() == route) characterStore.loadMemory(route.characterId)
                    }
                    CharacterMemoryScreen(route.characterId, characterStore, ::popRoute)
                }
                entry<AppRoute.Permissions>(swipeDismiss = swipeDismiss) {
                    LaunchedEffect(Unit) {
                        permissionHealth.refreshPermissionHealth()
                    }
                    PermissionHealthScreen(
                        state = permissionHealth.permissionHealthState,
                        onAction = { action ->
                            when (action) {
                                PermissionHealthAction.NavigateBack -> popRoute()
                                is PermissionHealthAction.OpenItemAction -> {
                                    when (action.itemId) {
                                        LOCAL_NETWORK_PERMISSION_ITEM_ID -> requestLocalNetworkPermission()
                                        "calendar" -> {
                                            val granted = io.github.mangi.eta.agent.device.CalendarPermissions.granted(context, true)
                                            requestOrOpenRuntimePermissions(
                                                io.github.mangi.eta.agent.device.CalendarPermissions.requested,
                                                granted,
                                            )
                                        }
                                        "notification_policy" -> context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                                        "accessibility" -> {
                                            runCatching {
                                                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                            }
                                        }
                                        "overlay" -> {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(
                                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                        Uri.parse("package:${context.packageName}")
                                                    )
                                                )
                                            }
                                        }
                                        "background" -> {
                                            if (RootAccess.isGranted && Build.MANUFACTURER.lowercase() in setOf("oppo", "realme", "oneplus")) {
                                                uiScope.launch(Dispatchers.IO) {
                                                    BoundedRootCommandExecutor(AndroidAgentLogger).use {
                                                        it.execute(
                                                            "am start --user current -n " +
                                                                "com.oplus.battery/com.oplus.powermanager.fuelgaue.PowerControlActivity " +
                                                                "--es title Eta --es pkgName io.github.mangi.eta --es drainType APP",
                                                        )
                                                    }
                                                }
                                            } else {
                                                runCatching {
                                                    context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                                }
                                            }
                                        }
                                        "app_list" -> {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(
                                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                        Uri.parse("package:${context.packageName}")
                                                    )
                                                )
                                            }
                                        }
                                        "location" -> {
                                            when (DeviceLocationProvider.accessState(context)) {
                                                DeviceLocationProvider.AccessState.DENIED -> {
                                                    requestOrOpenRuntimePermissions(
                                                        arrayOf(
                                                            Manifest.permission.ACCESS_COARSE_LOCATION,
                                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                                        ),
                                                        false,
                                                    )
                                                }
                                                DeviceLocationProvider.AccessState.FOREGROUND_ONLY -> {
                                                    runCatching {
                                                        context.startActivity(
                                                            Intent(
                                                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                                Uri.parse("package:${context.packageName}")
                                                            )
                                                        )
                                                    }
                                                }
                                                DeviceLocationProvider.AccessState.DISABLED -> {
                                                    runCatching {
                                                        context.startActivity(
                                                            Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                                                        )
                                                    }
                                                }
                                                DeviceLocationProvider.AccessState.AVAILABLE -> {
                                                    permissionHealth.refreshPermissionHealth()
                                                }
                                            }
                                        }
                                        "notification_history" -> {
                                            runCatching {
                                                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                            }
                                        }
                                        "usage_access" -> {
                                            runCatching {
                                                context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                                            }
                                        }
                                        "notifications" -> {
                                            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                                        }
                                        "root" -> pushRoute(AppRoute.SystemEnhance)
                                    }
                                }
                            }
                        },
                    )
                }
                entry<AppRoute.SystemEnhance>(swipeDismiss = swipeDismiss) {
                    SystemEnhanceScreen(
                        onAction = { action ->
                            when (action) {
                                AgentSystemEnhanceAction.NavigateBack -> popRoute()
                                AgentSystemEnhanceAction.RequestRoot -> { RootAccess.request(context) }
                                AgentSystemEnhanceAction.RefreshRoot -> { RootAccess.refresh(context) }
                            }
                        },
                    )
                }
                entry<AppRoute.Workspace>(swipeDismiss = swipeDismiss) {
                    WorkspaceScreen(onBack = ::popRoute)
                }
                entry<AppRoute.Settings>(swipeDismiss = swipeDismiss) {
                    val answerInlineStyle = rememberMarkdownStyle(MarkdownTone.Answer).inline
                    val savedMemoryContent = memory.memoryState.savedContent
                    LaunchedEffect(Unit) {
                        memory.refreshMemory()
                    }
                    LaunchedEffect(savedMemoryContent, answerInlineStyle) {
                        if (savedMemoryContent.isNotBlank() &&
                            staticMarkdownDocumentCache.get(savedMemoryContent, answerInlineStyle) == null
                        ) {
                            withContext(Dispatchers.Default) {
                                staticMarkdownDocumentCache.parse(savedMemoryContent, answerInlineStyle)
                            }
                        }
                    }
                    SettingsScreen(
                        context = context,
                        onNavigate = { route -> pushRoute(route) },
                        onBack = ::popRoute
                    )
                }
                entry<AppRoute.SpeechSettings>(swipeDismiss = swipeDismiss) {
                    SpeechSettingsScreen(
                        onBack = ::popRoute,
                        onNavigate = { route -> pushRoute(route) },
                    )
                }
                entry<AppRoute.SpeechRecognition>(swipeDismiss = swipeDismiss) {
                    SpeechRecognitionScreen(
                        onBack = ::popRoute,
                        onOpenOss = { pushRoute(AppRoute.SpeechOss) },
                    )
                }
                entry<AppRoute.SpeechSynthesis>(swipeDismiss = swipeDismiss) {
                    SpeechSynthesisScreen(onBack = ::popRoute)
                }
                entry<AppRoute.SpeechOss>(swipeDismiss = swipeDismiss) {
                    SpeechOssScreen(onBack = ::popRoute)
                }
                entry<AppRoute.AppearanceSettings>(swipeDismiss = swipeDismiss) {
                    AppearanceSettingsScreen(onBack = ::popRoute)
                }
                entry<AppRoute.CustomSystemPrompt>(swipeDismiss = swipeDismiss) {
                    CustomSystemPromptScreen(onBack = ::popRoute)
                }
                entry<AppRoute.SplitPlan>(swipeDismiss = swipeDismiss) {
                    io.github.mangi.eta.ui.SplitPlanScreen(onBack = ::popRoute)
                }
                entry<AppRoute.DataBackup>(swipeDismiss = swipeDismiss) {
                    DataBackupScreen(
                        context = context,
                        onBack = ::popRoute,
                        onExport = agentState::exportBackup,
                        onImport = agentState::importBackup,
                    )
                }
                entry<AppRoute.Memory>(swipeDismiss = swipeDismiss) {
                    LaunchedEffect(Unit) {
                        memory.refreshMemory()
                    }
                    AgentMemoryScreen(
                        state = memory.memoryState,
                        onAction = { action ->
                            when (action) {
                                AgentMemoryAction.NavigateBack -> popRoute()
                                is AgentMemoryAction.ToggleEnabled -> memory.setMemoryEnabled(action.enabled)
                                is AgentMemoryAction.DraftChanged -> memory.updateMemoryDraft(action.content)
                                AgentMemoryAction.Save -> memory.saveMemory()
                                AgentMemoryAction.Clear -> memory.clearMemory()
                                AgentMemoryAction.DismissNotice -> memory.dismissMemoryNotice()
                            }
                        },
                    )
                }
                entry<AppRoute.LinuxEnvironment>(swipeDismiss = swipeDismiss) {
                    LinuxEnvironmentScreen(
                        context = context,
                        onNavigate = { route -> pushRoute(route) },
                        onBack = ::popRoute,
                    )
                }
                entry<AppRoute.SharedFolders>(swipeDismiss = swipeDismiss) {
                    SharedFoldersScreen(
                        context = context,
                        onBack = ::popRoute,
                    )
                }
                entry<AppRoute.LinuxFiles>(swipeDismiss = swipeDismiss) { route ->
                    LinuxFilesScreen(
                        context = context,
                        distribution = route.distribution,
                        onBack = ::popRoute,
                    )
                }
                entry<AppRoute.ModelProviders>(swipeDismiss = swipeDismiss) {
                    ModelProviderListScreen(
                        onNavigate = { route -> pushRoute(route) },
                        onBack = ::popRoute
                    )
                }
                entry<AppRoute.CommunityCatalog>(swipeDismiss = swipeDismiss) {
                    CommunityCatalogScreen(
                        store = communityCatalogStore,
                        onNavigate = { route -> pushRoute(route) },
                        onBack = ::popRoute,
                    )
                }
                entry<AppRoute.CommunityCatalogProvider>(swipeDismiss = swipeDismiss) { route ->
                    CommunityCatalogProviderScreen(
                        catalogId = route.catalogId,
                        store = communityCatalogStore,
                        onImported = { providerId -> navigator.replace(AppRoute.ModelProviderDetail(providerId)) },
                        onBack = ::popRoute,
                    )
                }
                entry<AppRoute.McpServers>(swipeDismiss = swipeDismiss) {
                    McpServersScreen(
                        onNavigate = { route -> pushRoute(route) },
                        onBack = ::popRoute,
                    )
                }
                entry<AppRoute.GitHubAccount>(swipeDismiss = swipeDismiss) {
                    io.github.mangi.eta.ui.screens.github.GitHubAccountScreen(
                        onBack = ::popRoute,
                    )
                }
                entry<AppRoute.McpServerDetail>(swipeDismiss = swipeDismiss) { route ->
                    McpServerDetailScreen(
                        serverId = route.serverId,
                        onBack = ::popRoute,
                    )
                }
                entry<AppRoute.ModelProviderDetail>(swipeDismiss = swipeDismiss) { route ->
                    ModelProviderDetailScreen(
                        providerId = route.providerId,
                        onBack = ::popRoute
                    )
                }
                entry<AppRoute.ModelProviderNew>(swipeDismiss = swipeDismiss) { route ->
                    ModelProviderDetailScreen(
                        newType = route.providerType,
                        onBack = ::popRoute
                    )
                }
            }
            }
            }
        }

        characterStore.notice?.let { notice ->
            when (LocalUiStyle.current) {
                AppearanceUiStyle.COUI -> {
                    CouiNoticeDialog(
                        visible = true,
                        title = "角色",
                        message = notice,
                        confirmText = "知道了",
                        onDismissRequest = characterStore::dismissNotice,
                    )
                }
                AppearanceUiStyle.MIUIX -> {
                    WindowDialog(
                        show = true,
                        title = "角色",
                        summary = notice,
                        cornerRadius = DialogDefaults.CornerRadius,
                        onDismissRequest = characterStore::dismissNotice,
                    ) {
                        top.yukonga.miuix.kmp.basic.TextButton(
                            text = "知道了", onClick = characterStore::dismissNotice, modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        conversationRenameTarget?.let { conversation ->
            var renameInput by remember(conversation.id) { mutableStateOf(conversation.title) }
            when (LocalUiStyle.current) {
                AppearanceUiStyle.COUI -> {
                    val renameState = remember(conversation.id) {
                        TextFieldState(conversation.title)
                    }
                    CouiInputDialog(
                        visible = true,
                        title = stringResource(R.string.conversation_rename_title),
                        state = renameState,
                        placeholder = stringResource(R.string.conversation_rename_hint),
                        confirmText = stringResource(R.string.action_save),
                        confirmEnabled = renameState.text.isNotBlank(),
                        onConfirm = {
                            agentState.renameConversation(conversation.id, renameState.text.toString())
                            conversationRenameTarget = null
                        },
                        onDismissRequest = { conversationRenameTarget = null },
                    )
                }
                AppearanceUiStyle.MIUIX -> {
                    WindowDialog(
                        show = true,
                        cornerRadius = DialogDefaults.CornerRadius,
                        title = stringResource(R.string.conversation_rename_title),
                        onDismissRequest = { conversationRenameTarget = null },
                    ) {
                        Column {
                            TextField(
                                value = renameInput,
                                onValueChange = { renameInput = it },
                                label = stringResource(R.string.conversation_rename_hint),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            DialogActions(
                                confirmText = stringResource(R.string.action_save),
                                confirmEnabled = renameInput.isNotBlank(),
                                onCancel = { conversationRenameTarget = null },
                                onConfirm = {
                                    agentState.renameConversation(conversation.id, renameInput)
                                    conversationRenameTarget = null
                                },
                                modifier = Modifier.padding(top = 16.dp),
                            )
                        }
                    }
                }
            }
        }

        conversationDeleteTarget?.let { conversation ->
            val message = stringResource(
                if (conversation.isActiveRun) R.string.conversation_stop_and_delete_message else R.string.conversation_delete_message,
            )
            val confirmText = stringResource(
                if (conversation.isActiveRun) R.string.conversation_stop_and_delete else R.string.action_delete,
            )
            val onConfirmDelete: () -> Unit = {
                if ((backStack.lastOrNull() as? AppRoute.Browser)?.sessionKey == conversation.id) {
                    navigator.popToHome()
                }
                agentState.deleteConversation(conversation.id)
                conversationDeleteTarget = null
            }
            when (LocalUiStyle.current) {
                AppearanceUiStyle.COUI -> {
                    CouiConfirmDialog(
                        visible = true,
                        title = stringResource(R.string.conversation_delete_title),
                        message = message,
                        confirmText = confirmText,
                        destructive = true,
                        onConfirm = onConfirmDelete,
                        onDismissRequest = { conversationDeleteTarget = null },
                    )
                }
                AppearanceUiStyle.MIUIX -> {
                    WindowDialog(
                        show = true,
                        cornerRadius = DialogDefaults.CornerRadius,
                        title = stringResource(R.string.conversation_delete_title),
                        summary = message,
                        onDismissRequest = { conversationDeleteTarget = null },
                    ) {
                        DialogActions(
                            confirmText = confirmText,
                            destructive = true,
                            onCancel = { conversationDeleteTarget = null },
                            onConfirm = onConfirmDelete,
                        )
                    }
                }
            }
        }

        messageDeleteTarget?.let { target ->
            val summary = if (target.laterTurnCount == 0) {
                stringResource(R.string.conversation_delete_message_body)
            } else {
                pluralStringResource(
                    R.plurals.conversation_delete_later_turns,
                    target.laterTurnCount,
                    target.laterTurnCount,
                )
            }
            val onConfirmDeleteMessage: () -> Unit = {
                agentState.deleteMessageTurn(target.messageId)
                messageDeleteTarget = null
            }
            when (LocalUiStyle.current) {
                AppearanceUiStyle.COUI -> {
                    CouiConfirmDialog(
                        visible = true,
                        title = stringResource(R.string.conversation_delete_message_title),
                        message = summary,
                        confirmText = stringResource(R.string.action_delete),
                        destructive = true,
                        onConfirm = onConfirmDeleteMessage,
                        onDismissRequest = { messageDeleteTarget = null },
                    )
                }
                AppearanceUiStyle.MIUIX -> {
                    WindowDialog(
                        show = true,
                        cornerRadius = DialogDefaults.CornerRadius,
                        title = stringResource(R.string.conversation_delete_message_title),
                        summary = summary,
                        onDismissRequest = { messageDeleteTarget = null },
                    ) {
                        DialogActions(
                            confirmText = stringResource(R.string.action_delete),
                            destructive = true,
                            onCancel = { messageDeleteTarget = null },
                            onConfirm = onConfirmDeleteMessage,
                        )
                    }
                }
            }
        }

        messageRegenerateTarget?.let { target ->
            val summary = if (target.laterTurnCount == 0) {
                stringResource(R.string.conversation_regenerate_current_turn)
            } else {
                pluralStringResource(
                    R.plurals.conversation_regenerate_later_turns,
                    target.laterTurnCount,
                    target.laterTurnCount,
                )
            }
            val onConfirmRegenerate: () -> Unit = {
                agentState.regenerateMessage(target.messageId)
                messageRegenerateTarget = null
            }
            when (LocalUiStyle.current) {
                AppearanceUiStyle.COUI -> {
                    CouiConfirmDialog(
                        visible = true,
                        title = stringResource(R.string.conversation_regenerate_title),
                        message = summary,
                        confirmText = stringResource(R.string.action_regenerate),
                        destructive = true,
                        onConfirm = onConfirmRegenerate,
                        onDismissRequest = { messageRegenerateTarget = null },
                    )
                }
                AppearanceUiStyle.MIUIX -> {
                    WindowDialog(
                        show = true,
                        cornerRadius = DialogDefaults.CornerRadius,
                        title = stringResource(R.string.conversation_regenerate_title),
                        summary = summary,
                        onDismissRequest = { messageRegenerateTarget = null },
                    ) {
                        DialogActions(
                            confirmText = stringResource(R.string.action_regenerate),
                            destructive = true,
                            onCancel = { messageRegenerateTarget = null },
                            onConfirm = onConfirmRegenerate,
                        )
                    }
                }
            }
        }
    }
    memorySaveDraft?.let { draft ->
        val snippetPreview = if (draft.length > 300) draft.take(300) + "…" else draft
        when (LocalUiStyle.current) {
            AppearanceUiStyle.COUI -> {
                CouiConfirmDialog(
                    visible = true,
                    title = "保存到记忆",
                    message = "确认后追加到记忆末尾，不覆盖原有内容：\n\n$snippetPreview",
                    confirmText = stringResource(R.string.action_confirm),
                    onConfirm = {
                        commitMemorySnippet(draft)
                        memorySaveDraft = null
                    },
                    onDismissRequest = { memorySaveDraft = null },
                )
            }
            AppearanceUiStyle.MIUIX -> {
                WindowDialog(
                    show = true,
                    cornerRadius = DialogDefaults.CornerRadius,
                    title = "保存到记忆",
                    summary = "确认后追加到记忆末尾，不覆盖原有内容。",
                    onDismissRequest = { memorySaveDraft = null },
                ) {
                    DialogActions(
                        confirmText = stringResource(R.string.action_confirm),
                        onCancel = { memorySaveDraft = null },
                        onConfirm = {
                            commitMemorySnippet(draft)
                            memorySaveDraft = null
                        },
                    )
                }
            }
        }
    }

    val activeEditor = projectEditorRequest
    ProjectEditorSheet(
        show = activeEditor != null,
        editingProject = activeEditor?.editingProject,
        onDismiss = { projectEditorRequest = null },
        onSave = { draft ->
            val request = projectEditorRequest
            projectEditorRequest = null
            if (request == null) return@ProjectEditorSheet
            val editing = request.editingProject
            if (editing == null) {
                agentState.createProject(
                    name = draft.name,
                    workingDirKind = draft.workingDirKind,
                    workingDirPath = draft.workingDirPath,
                    createDirIfMissing = draft.createDirIfMissing,
                    openAfterCreate = request.openAfterCreate,
                    moveConversationIds = request.moveConversationIdsAfterCreate,
                    onCreated = { created ->
                        if (request.openAfterCreate) {
                            settingsDetailStack.clear()
                            navigator.popToHome()
                            conversationPaneOpen = false
                        }
                        if (request.moveConversationIdsAfterCreate.isNotEmpty()) {
                            Toast.makeText(
                                context,
                                resources.getString(R.string.project_moved_toast, created.name),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                        request.onCompleted()
                    },
                )
            } else {
                agentState.updateProject(
                    project = editing.copy(
                        name = draft.name,
                        workingDirKind = draft.workingDirKind,
                        workingDirPath = draft.workingDirPath,
                    ),
                    createDirIfMissing = draft.createDirIfMissing,
                )
                request.onCompleted()
            }
        },
    )

    val activeMove = moveToProjectRequest
    val moveCurrentProjectId = activeMove?.conversations
        ?.map { it.projectId }
        ?.distinct()
        ?.singleOrNull()
    val moveCanRemove = activeMove?.conversations?.any { it.projectId != null } == true
    MoveToProjectSheet(
        show = activeMove != null,
        projects = agentState.conversationPaneState.projects,
        currentProjectId = moveCurrentProjectId,
        canRemoveFromProject = moveCanRemove,
        onDismiss = { moveToProjectRequest = null },
        onSelectProject = { targetProjectId ->
            val request = moveToProjectRequest
            moveToProjectRequest = null
            if (request == null) return@MoveToProjectSheet
            val ids = request.conversations.map { it.id }
            agentState.moveConversationsToProject(ids, targetProjectId)
            val targetName = agentState.projects.firstOrNull { it.id == targetProjectId }?.name
            if (!targetName.isNullOrBlank()) {
                Toast.makeText(
                    context,
                    resources.getString(R.string.project_moved_toast, targetName),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            request.onCompleted()
        },
        onRemoveFromProject = {
            val request = moveToProjectRequest
            moveToProjectRequest = null
            if (request == null) return@MoveToProjectSheet
            val ids = request.conversations.map { it.id }
            agentState.moveConversationsToProject(ids, null)
            Toast.makeText(
                context,
                resources.getString(R.string.project_removed_toast),
                Toast.LENGTH_SHORT,
            ).show()
            request.onCompleted()
        },
        onCreateProjectAndMove = {
            val request = moveToProjectRequest
            moveToProjectRequest = null
            if (request == null) return@MoveToProjectSheet
            projectEditorRequest = ProjectEditorRequest(
                editingProject = null,
                openAfterCreate = false,
                moveConversationIdsAfterCreate = request.conversations.map { it.id },
                onCompleted = request.onCompleted,
            )
        },
    )

    var retainedProjectDelete by remember { mutableStateOf<Project?>(null) }
    projectDeleteTarget?.let { retainedProjectDelete = it }
    GlassDialog(
        show = projectDeleteTarget != null,
        backdrop = sceneBackdrop,
        title = retainedProjectDelete?.let {
            stringResource(R.string.project_delete_confirm_title, it.name)
        }.orEmpty(),
        summary = stringResource(R.string.project_delete_confirm_message),
        onDismissRequest = { projectDeleteTarget = null },
        onDismissFinished = { if (projectDeleteTarget == null) retainedProjectDelete = null },
    ) {
        DialogActions(
            confirmText = stringResource(R.string.action_delete),
            destructive = true,
            onCancel = { projectDeleteTarget = null },
            onConfirm = {
                retainedProjectDelete?.let { project ->
                    agentState.deleteProject(project.id)
                }
                projectDeleteTarget = null
            },
        )
    }
    quotePickerMessageId?.let { messageId ->
        val quotedContent = when (
            val message = agentState.homeState.messages.firstOrNull { it.id == messageId }
        ) {
            is UserMessageUi -> message.content
            is AgentMessageUi -> message.content
            else -> ""
        }
        val paragraphs = quotedContent
            .split(Regex("\n\\s*\n"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        WindowDialog(
            show = true,
            cornerRadius = DialogDefaults.CornerRadius,
            title = "选择要引用的段落",
            summary = "点某一段，把它的摘录加到输入框顶部",
            onDismissRequest = { quotePickerMessageId = null },
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                paragraphs.forEach { paragraph ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = paragraph.take(100) + if (paragraph.length > 100) "…" else "",
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    agentState.quoteMessage(messageId, paragraph)
                                    quotePickerMessageId = null
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        // 系统选区工具条被厂商接管，读某一段走段落粒度。
                        Text(
                            text = "朗读",
                            modifier = Modifier
                                .clickable { SystemTtsProbe.speak(context, paragraph, onResult = { }) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
}
}

private val CorePermissionAttentionIds = setOf(
    "background",
    "overlay",
    "accessibility",
    "notifications",
)

private fun startActivityIfAvailable(context: Context, intent: Intent): Boolean =
    try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

private fun openAppDetailsSettings(context: Context) {
    startActivityIfAvailable(
        context,
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        ),
    )
}

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private data class BatchConversationDeleteRequest(
    val conversations: List<ConversationSummaryUi>,
    val onConfirmed: () -> Unit,
)

private data class ProjectEditorRequest(
    val editingProject: Project?,
    val openAfterCreate: Boolean = true,
    val moveConversationIdsAfterCreate: List<String> = emptyList(),
    val onCompleted: () -> Unit = {},
)

private data class MoveToProjectRequest(
    val conversations: List<ConversationSummaryUi>,
    val onCompleted: () -> Unit,
)

private data class MessageMutationTarget(
    val messageId: String,
    val laterTurnCount: Int,
)

// 保持根路由被覆盖页 alpha 恒为 1f（由 NavDisplayEffects.dimAmount 统一叠加黑幕压暗）：
// 若对含 LayerBackdrop + AGSL 渐进模糊的首页施加 0.9~1.0 alpha，转场结束拆除离屏层会导致深色侧栏颜色/亮度轻微闪跳。
private val RootOpaqueSlideTransition: NavTransition = navGraphicsTransition(opaqueDepth = 1f) { scope ->
    val width = scope.layoutSize.width.toFloat()
    val d = scope.relativeDepth
    val rtl = scope.layoutDirection == LayoutDirection.Rtl
    if (d <= 0f) {
        translationX = ((if (rtl) -1f else 1f) * (-d).coerceIn(0f, 1f) * width).fastRoundToInt().toFloat()
    } else {
        translationX = (if (rtl) 1f else -1f) * d.coerceIn(0f, 1f) * width * 0.25f
    }
}

private val InstantNavTransition: NavTransition = navGraphicsTransition(
    opaqueDepth = 1f,
    dismissDirection = NavSwipeDirection.None,
    motion = NavMotion(
        programmatic = NavSettleSpec.Tween(durationMillis = 0, easing = LinearEasing),
    ),
) {}

private inline fun <reified T : AppRoute> NavEntryBuilder.secondaryEntry(
    swipeDismiss: NavSwipeDirection?,
    noinline showTopBarBackButton: (AppRoute) -> Boolean,
    noinline content: @Composable (T) -> Unit,
) {
    entry<T>(swipeDismiss = swipeDismiss) { route ->
        CompositionLocalProvider(
            LocalShowTopBarBackButton provides showTopBarBackButton(route),
        ) {
            content(route)
        }
    }
}

internal fun AppRoute.isSettingsDetailRoute(): Boolean = when (this) {
    AppRoute.Home,
    is AppRoute.Browser,
    AppRoute.Terminal,
    AppRoute.Workspace,
    AppRoute.Settings,
    -> false

    AppRoute.Tools,
    AppRoute.WebToolsSettings,
    AppRoute.ImageGenSettings,
    AppRoute.ImageGenGallery,
    AppRoute.Skills,
    AppRoute.ScheduledTasks,
    is AppRoute.ScheduledTaskDetail,
    is AppRoute.ScheduledTaskEditor,
    AppRoute.Subagents,
    AppRoute.ConversationTitleSettings,
    AppRoute.AssistantOverlaySettings,
    AppRoute.Characters,
    is AppRoute.CharacterDetail,
    is AppRoute.CharacterEditor,
    AppRoute.CharacterPersona,
    is AppRoute.CharacterMemory,
    AppRoute.Permissions,
    AppRoute.SystemEnhance,
    AppRoute.AppearanceSettings,
    AppRoute.SpeechSettings,
    AppRoute.SpeechRecognition,
    AppRoute.SpeechSynthesis,
    AppRoute.SpeechOss,
    AppRoute.DataBackup,
    AppRoute.Memory,
    AppRoute.LinuxEnvironment,
    AppRoute.SharedFolders,
    is AppRoute.LinuxFiles,
    AppRoute.ModelProviders,
    AppRoute.CommunityCatalog,
    is AppRoute.CommunityCatalogProvider,
    AppRoute.McpServers,
    is AppRoute.McpServerDetail,
    AppRoute.McpServerHost,
    AppRoute.McpServerCalls,
    is AppRoute.ModelProviderDetail,
    is AppRoute.ModelProviderNew,
    // ETA-K 定制路由
    AppRoute.Plugins,
    is AppRoute.PluginDetail,
    is AppRoute.PluginPanel,
    AppRoute.SkillMarket,
    AppRoute.GitHubAccount,
    AppRoute.CustomSystemPrompt,
    AppRoute.SplitPlan,
    -> true
}
