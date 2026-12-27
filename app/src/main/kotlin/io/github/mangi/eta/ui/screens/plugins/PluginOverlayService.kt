package io.github.mangi.eta.ui.screens.plugins

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.mangi.eta.agent.plugin.model.PluginViewDocument
import io.github.mangi.eta.agent.plugin.runtime.PluginManager
import io.github.mangi.eta.data.model.AppearanceSettings
import io.github.mangi.eta.data.repository.AppearanceSettingsRepository
import io.github.mangi.eta.ui.app.AgentAppTheme
import io.github.mangi.eta.ui.components.plugin.PluginViewRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 插件悬浮窗（PluginSurface.OVERLAY）的实际载体。
 *
 * 插件清单里 `contributes.overlay` 只声明了尺寸与交互方式，没有贴图也没有预置内容，
 * 这里复用面板的渲染管线：在插件声明的面板里挑一个（优先 id 为 `overlay` 的，
 * 否则取第一个），跑插件入口拿 `Eta.ui.render` 的节点树，用 [PluginViewRenderer]
 * 画成原生 Compose。因此悬浮窗和独立面板是同一份事实来源，只是宿主窗口不同。
 *
 * 窗口用 TYPE_APPLICATION_OVERLAY；`clickThrough` 为 true 时整窗触摸穿透，
 * 此时只能从插件详情页关闭，这一点在详情页文案里已说明。
 */
internal class PluginOverlayService : Service(), LifecycleOwner, SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var windowManager: WindowManager? = null
    private var windowView: ComposeView? = null
    private var windowParams: WindowManager.LayoutParams? = null

    private var pluginId: String = ""
    private var panelId: String = ""
    private var panelTitle: String = ""

    private var document by mutableStateOf<PluginViewDocument?>(null)
    private var error by mutableStateOf<String?>(null)
    private var loading by mutableStateOf(true)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    override fun onCreate() {
        super.onCreate()
        activeService = this
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        val requestedPlugin = intent?.getStringExtra(EXTRA_PLUGIN_ID).orEmpty()
        if (requestedPlugin.isBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        val requestedPanel = intent?.getStringExtra(EXTRA_PANEL_ID).orEmpty()
        // 同一插件重复启动时只重新拉一次视图，不重建窗口，避免闪一下。
        if (windowView != null && pluginId == requestedPlugin) {
            if (requestedPanel.isNotBlank()) panelId = requestedPanel
            loadView(actionId = null, actionValue = null)
            return START_NOT_STICKY
        }
        pluginId = requestedPlugin
        panelId = requestedPanel
        document = null
        error = null
        loading = true
        showWindow()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        removeWindow()
        scope.cancel()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        if (activeService === this) activeService = null
        super.onDestroy()
    }

    private fun showWindow() {
        removeWindow()
        val manager = PluginManager.get(this)
        val record = manager.getPlugin(pluginId)
        if (record == null) {
            stopSelf()
            return
        }
        val overlay = record.manifest.contributes.overlay
        val panels = record.manifest.contributes.panels
        val resolvedPanel = panels.firstOrNull { it.id == "overlay" }
            ?: panels.firstOrNull { it.id == panelId }
            ?: panels.firstOrNull()
        if (resolvedPanel == null) {
            // 声明了悬浮窗却没声明面板，属于清单问题：不弹空窗，直接在详情页提示。
            stopSelf()
            return
        }
        panelId = resolvedPanel.id
        panelTitle = resolvedPanel.title

        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: run {
            stopSelf()
            return
        }
        val dp: (Int) -> Int = { value ->
            (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)
        }
        val widthPx = dp((overlay?.width ?: DEFAULT_WIDTH_DP).coerceIn(64, 360))
        val heightPx = dp((overlay?.height ?: DEFAULT_HEIGHT_DP).coerceIn(64, 480))
        val view = createComposeView(record.manifest.name)
        val clickThrough = overlay?.clickThrough == true
        val params = WindowManager.LayoutParams(
            widthPx,
            heightPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            buildWindowFlags(clickThrough),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = resources.displayMetrics.widthPixels - widthPx - dp(12)
            y = dp(120)
            if (!clickThrough) {
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED
            }
            title = "EtaPluginOverlay"
        }
        val added = runCatching { wm.addView(view, params) }.isSuccess
        if (!added) {
            stopSelf()
            return
        }
        windowManager = wm
        windowView = view
        windowParams = params
        loadView(actionId = null, actionValue = null)
    }

    /**
     * 窗口标志。
     *
     * 可交互时**不能**加 `FLAG_NOT_FOCUSABLE`：插件面板里有文本输入框，窗口不可获焦
     * 时点输入框不会弹出输入法，用户会以为控件坏了。触摸穿透模式则相反，必须同时
     * 不可触摸且不可获焦，否则会抢走下层应用的焦点。
     */
    private fun buildWindowFlags(clickThrough: Boolean): Int {
        var flags = WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (clickThrough) {
            flags = flags or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        return flags
    }

    private fun createComposeView(pluginName: String): ComposeView = ComposeView(this).apply {
        setLayerType(View.LAYER_TYPE_HARDWARE, null)
        setViewTreeLifecycleOwner(this@PluginOverlayService)
        setViewTreeSavedStateRegistryOwner(this@PluginOverlayService)
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            val appearance by AppearanceSettingsRepository.settingsFlow()
                .collectAsStateWithLifecycle(initialValue = AppearanceSettings())
            AgentAppTheme(appearance = appearance, applyDensityScale = false) {
                PluginOverlayPanel(
                    title = if (panelTitle.isBlank()) pluginName else "$pluginName · $panelTitle",
                    document = document,
                    error = error,
                    loading = loading,
                    onAction = { actionId, value -> loadView(actionId, value) },
                    onClose = { stopSelf() },
                    onDrag = ::moveBy,
                )
            }
        }
    }

    /** 拖动标题栏移动窗口：插件控件区域保持自己的手势，不抢触摸。 */
    private fun moveBy(deltaX: Float, deltaY: Float) {
        val wm = windowManager ?: return
        val view = windowView ?: return
        val params = windowParams ?: return
        params.x += deltaX.toInt()
        params.y += deltaY.toInt()
        runCatching { wm.updateViewLayout(view, params) }
    }

    private fun loadView(actionId: String?, actionValue: Any?) {
        if (pluginId.isBlank() || panelId.isBlank()) return
        if (actionId != null && loading) return
        loading = true
        val targetPlugin = pluginId
        val targetPanel = panelId
        scope.launch {
            val result = runCatching {
                PluginManager.get(this@PluginOverlayService)
                    .loadPanelView(targetPlugin, targetPanel, actionId, actionValue)
            }.getOrElse { Result.failure(it) }
            withContext(Dispatchers.Main) {
                loading = false
                result
                    .onSuccess { doc ->
                        document = doc
                        error = null
                    }
                    .onFailure { throwable ->
                        error = throwable.message ?: "插件悬浮窗加载失败"
                    }
            }
        }
    }

    private fun removeWindow() {
        val wm = windowManager
        val view = windowView
        if (wm != null && view != null) {
            runCatching { wm.removeView(view) }
        }
        windowManager = null
        windowView = null
        windowParams = null
    }

    internal companion object {
        private const val EXTRA_PLUGIN_ID = "plugin_id"
        private const val EXTRA_PANEL_ID = "panel_id"
        private const val DEFAULT_WIDTH_DP = 240
        private const val DEFAULT_HEIGHT_DP = 300

        @Volatile
        private var activeService: PluginOverlayService? = null

        /** 当前是否有该插件的悬浮窗在显示（进程内判断，跨重启不保留）。 */
        fun isShowing(pluginId: String): Boolean {
            val service = activeService ?: return false
            return service.pluginId == pluginId && service.windowView != null
        }

        fun show(context: Context, pluginId: String, panelId: String?) {
            val app = context.applicationContext
            app.startService(
                Intent(app, PluginOverlayService::class.java)
                    .putExtra(EXTRA_PLUGIN_ID, pluginId)
                    .putExtra(EXTRA_PANEL_ID, panelId.orEmpty()),
            )
        }

        fun dismiss(context: Context) {
            val app = context.applicationContext
            app.stopService(Intent(app, PluginOverlayService::class.java))
        }
    }
}

/**
 * 悬浮窗内容：标题栏（可拖动、可关闭）+ 插件视图。
 *
 * 插件视图由插件返回值驱动，任何交互都回灌插件后整体替换，和独立面板一致。
 */
@Composable
private fun PluginOverlayPanel(
    title: String,
    document: PluginViewDocument?,
    error: String?,
    loading: Boolean,
    onAction: (String, Any?) -> Unit,
    onClose: () -> Unit,
    onDrag: (Float, Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(18.dp))
            .background(MiuixTheme.colorScheme.surface)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onDrag(dragAmount.x, dragAmount.y)
                    }
                }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.footnote1,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "关闭",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onClose() }
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            val message = error
            val doc = document
            when {
                message != null -> Text(
                    text = message,
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.error,
                )
                doc != null -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                ) {
                    PluginViewRenderer(
                        node = doc.root,
                        onAction = onAction,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !loading,
                    )
                }
                else -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
        }
    }
}
