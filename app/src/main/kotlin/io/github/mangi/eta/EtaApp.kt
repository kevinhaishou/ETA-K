package io.github.mangi.eta

import io.github.mangi.eta.core.AppStrings
import io.github.mangi.eta.agent.voice.asr.SpeechOssUpload
import android.app.Application
import android.content.ComponentCallbacks2
import android.os.Handler
import android.os.Looper
import android.os.StrictMode
import io.github.mangi.eta.agent.skill.SkillRuntime
import io.github.mangi.eta.agent.browser.BrowserSessionRegistry
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.terminal.TerminalRuntime
import io.github.mangi.eta.core.CrashReportStore
import io.github.mangi.eta.config.Prefs
import io.github.mangi.eta.customization.CustomizationStore
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.core.safeLogType
import io.github.mangi.eta.data.datastore.SettingsDataStore
import io.github.mangi.eta.data.repository.AgentMemoryRepository
import io.github.mangi.eta.data.repository.AppearanceSettingsRepository
import io.github.mangi.eta.data.repository.McpServerRepository
import io.github.mangi.eta.data.repository.ScheduledTaskRepository
import io.github.mangi.eta.data.repository.LinuxEnvironmentSettingsRepository
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.ui.app.PredictiveBackController
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import io.github.mangi.eta.agent.mcp.server.McpServerHostSettingsRepository
import java.util.concurrent.CopyOnWriteArraySet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 模块 UI 进程的 Application。
 *
 * 在进程启动时注册 [XposedServiceHelper] 监听器，框架会通过 XposedProvider 推送 binder，
 * 随后 UI 即可拿到 [XposedService] 写入 RemotePreferences，跨进程同步到各 hook 进程。
 */
class EtaApp : Application(), XposedServiceHelper.OnServiceListener {

    /** 仅主进程创建；`:voice` / `:recognition` 等辅助进程保持为 null。 */
    internal var container: AppContainer? = null
        private set

    /** 主进程后台任务作用域：与 AppContainer 生命周期一致，非主进程保持为 null。 */
    internal val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    interface ServiceStateListener {
        fun onServiceStateChanged(service: XposedService?)
    }

    override fun onCreate() {
        super.onCreate()
        installStrictModeProbeIfRequested()
        Prefs.initLocal(this)
        CustomizationStore.init(this)
        io.github.mangi.eta.agent.armor.ArmorConfig.init(this)
        io.github.mangi.eta.agent.planning.SplitPlanConfig.init(this)
        AppStrings.init(this)
        // 尽早安装崩溃钩子：放在进程分流判断之前，启动期崩溃同样能落盘并拉起自救页
        CrashReportStore.install(this)
        if (!AppProcessPolicy.shouldInitializeFullRuntime(Application.getProcessName(), packageName)) {
            return
        }
        TerminalRuntime.initialize(this)
        RootAccess.initialize(this)
        // QuickJS 原生库自检：加载 .so 并跑一段最小脚本。放后台，避免原生加载拖慢首帧。
        // 结果落盘到 files/quickjs_selftest.txt —— logcat main 环只有 256KB，本机被音频补丁
        // 日志持续刷屏，启动期日志秒级被顶掉，落盘是唯一可靠的验收通道。
        applicationScope.launch(Dispatchers.IO) {
            runCatching {
                io.github.mangi.eta.agent.plugin.js.QuickJsSelfTest.run(filesDir)
            }
        }
        applicationScope.launch { TerminalRuntime.backgroundJobs(this@EtaApp).resume() }
        SettingsDataStore.init(this)
        // 启动路径上不做阻塞读取：预测式返回开关改为后台读取后再应用。
        // 之前用 runBlocking(IO) 读 DataStore，把首帧硬生生拖了几百毫秒。
        applicationScope.launch {
            val enabled = runCatching {
                AppearanceSettingsRepository.settings().predictiveBackEnabled
            }.getOrDefault(true)
            PredictiveBackController.apply(applicationInfo, enabled)
        }
        AgentMemoryRepository.init(this)
        ProviderRepository.init(this)
        McpServerRepository.init(this)
        io.github.mangi.eta.agent.github.GitHubAccountManager.init(this)
        ScheduledTaskRepository.init(this)
        applicationScope.launch {
            runCatching {
                ScheduledTaskRepository.reconcileAfterRestartOrClockChange(
                    recomputeAllSchedules = false,
                    rescheduleAlarm = true,
                    context = this@EtaApp,
                )
            }.onFailure { throwable ->
                AndroidAgentLogger.warn(
                    "Scheduled task reconcile failed: type=${throwable.safeLogType()}"
                )
            }
        }
        XposedServiceHelper.registerListener(this)
        applicationScope.launch {
            delay(4_000)
            try {
                SpeechOssUpload(this@EtaApp).retryPending(this@EtaApp)
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                AndroidAgentLogger.warn("Eta speech cleanup unavailable: type=${error.javaClass.simpleName}")
            }
        }
        applicationScope.launch {
            // 预热与首帧无因果关系，让出启动窗口再跑，减少冷启动竞争。
            delay(2_500)
            LinuxEnvironmentSettingsRepository.initialize(this@EtaApp)
            runCatching {
                SkillRuntime.createIndexService(this@EtaApp).listInstalledSkills()
            }.onFailure { throwable ->
                AndroidAgentLogger.warn(
                    "Agent skill index prewarm failed: type=${throwable.safeLogType()}"
                )
            }
        }
    }

    /**
     * 主线程 IO 取证开关。默认关闭，关闭时只多一次 Settings 读取，不产生 StrictMode 开销。
     *
     * 排查启动卡顿或掉帧时执行：
     *   settings put global eta_strict_mode 1
     * 冷启一次，命中主线程磁盘读写的方法会以 StrictMode tag 打进 logcat；
     * 采集完改回 settings put global eta_strict_mode 0 再冷启，恢复零开销。
     */
    private fun installStrictModeProbeIfRequested() {
        val requested = runCatching {
            android.provider.Settings.Global.getInt(contentResolver, STRICT_MODE_KEY, 0) == 1
        }.getOrDefault(false)
        if (!requested) return
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectDiskReads()
                .detectDiskWrites()
                .detectCustomSlowCalls()
                .penaltyLog()
                .build()
        )
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            BrowserSessionRegistry.releaseIdlePages()
        }
    }

    override fun onServiceBind(service: XposedService) {
        serviceInstance = service
        Prefs.reconcileAgentPreferences(service)
        dispatch(service)
    }

    override fun onServiceDied(service: XposedService) {
        // 只有当前持有的 service 死亡时才清空并派发 null；
        // 多 framework 场景下死掉的可能是已被替换的旧实例，无需影响 UI。
        if (serviceInstance === service) {
            serviceInstance = null
            dispatch(null)
        }
    }

    companion object {
        private const val STRICT_MODE_KEY = "eta_strict_mode"

        @Volatile
        var serviceInstance: XposedService? = null
            private set

        private val listeners = CopyOnWriteArraySet<ServiceStateListener>()
        private val mainHandler = Handler(Looper.getMainLooper())

        fun addServiceStateListener(listener: ServiceStateListener, notifyImmediately: Boolean) {
            listeners.add(listener)
            if (notifyImmediately) {
                dispatchTo(listener, serviceInstance)
            }
        }

        fun removeServiceStateListener(listener: ServiceStateListener) {
            listeners.remove(listener)
        }

        private fun dispatch(service: XposedService?) {
            listeners.forEach { dispatchTo(it, service) }
        }

        private fun dispatchTo(listener: ServiceStateListener, service: XposedService?) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                listener.onServiceStateChanged(service)
            } else {
                mainHandler.post {
                    if (listeners.contains(listener)) {
                        listener.onServiceStateChanged(service)
                    }
                }
            }
        }
    }
}
