package io.github.mangi.eta.ui.screens.browser

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.lifecycle.lifecycleScope
import io.github.mangi.eta.agent.browser.BrowserSessionRegistry
import io.github.mangi.eta.data.repository.AppearanceSettingsRepository
import io.github.mangi.eta.ui.app.AgentAppTheme
import kotlinx.coroutines.launch

/** WebView 保持在固定窗口内，进出动画由系统合成窗口，避免整页绘制裁剪介入网页渲染。 */
class AgentBrowserActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val sessionKey = intent.getStringExtra(EXTRA_SESSION_KEY)?.takeIf { it.isNotBlank() }
        if (sessionKey == null) {
            finish()
            return
        }
        enableEdgeToEdge()
        val session = BrowserSessionRegistry.get(sessionKey)
        // 插件登录入口：把初始地址交给 Screen，由 WebView 挂载完成后再导航。
        // 不能在这里直接 navigate —— attachTo 会 interruptCurrentAction(force=true)
        // 把进行中的导航取消掉（实测返回 CANCELLED 并停在空白页）。
        val initialUrl = intent.getStringExtra(EXTRA_INITIAL_URL)?.trim()?.takeIf { it.isNotEmpty() }
        val desktopMode = intent.getBooleanExtra(EXTRA_DESKTOP_MODE, false)
        lifecycleScope.launch {
            val initialAppearance = AppearanceSettingsRepository.settings()
            setContent {
                val appearance by AppearanceSettingsRepository.settingsFlow().collectAsStateWithLifecycle(initialValue = initialAppearance)
                AgentAppTheme(
                    appearance = appearance,
                    provideGlassHost = true,
                    // 浏览器窗口内嵌硬件加速 WebView，动态挂载/卸载根级 layerBackdrop 离屏录制会引发网页闪烁；
                    // 保留 TopLayer 与弹窗宿主，菜单与对话框使用 Miuix 实色容器 + 描边阴影回退。
                    captureSceneBackdrop = false,
                    onResolvedDarkModeChange = { isDark ->
                        val style = if (isDark) {
                            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                        } else {
                            SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                        }
                        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                    },
                ) {
                    AgentBrowserScreen(
                        session = session,
                        onBack = ::finish,
                        initialUrl = initialUrl,
                        desktopMode = desktopMode,
                    )
                }
            }
        }
    }

    companion object {
        internal const val EXTRA_SESSION_KEY = "io.github.kevinhaishou.etak.extra.BROWSER_SESSION_KEY"

        internal const val EXTRA_INITIAL_URL = "io.github.kevinhaishou.etak.extra.INITIAL_URL"

        internal const val EXTRA_DESKTOP_MODE = "io.github.kevinhaishou.etak.extra.DESKTOP_MODE"

        fun createIntent(context: Context, sessionKey: String): Intent {
            require(sessionKey.isNotBlank())
            return Intent(context, AgentBrowserActivity::class.java).putExtra(EXTRA_SESSION_KEY, sessionKey)
        }

        /**
         * 打开内置浏览器并直接进入登录页。
         *
         * 连接器的登录态来自 CookieManager，必须先由用户在本入口完成真实登录，
         * 插件才能按 manifest 白名单域名取到 Cookie。
         */
        fun createLoginIntent(
            context: Context,
            sessionKey: String,
            initialUrl: String,
            desktopMode: Boolean = false,
        ): Intent {
            require(sessionKey.isNotBlank())
            require(initialUrl.isNotBlank())
            return createIntent(context, sessionKey)
                .putExtra(EXTRA_INITIAL_URL, initialUrl)
                .putExtra(EXTRA_DESKTOP_MODE, desktopMode)
        }
    }
}
