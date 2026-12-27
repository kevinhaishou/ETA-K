package io.github.mangi.eta.ui.icon

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 应用图标的可选款型。
 *
 * 每一款对应 AndroidManifest 里一个 `activity-alias`：同一 App 挂多套 launcher 入口，
 * 切换时只启用目标别名、禁用其余别名，因此桌面上始终只有一个图标，不会重复。
 */
internal enum class AppIconVariant(
    val wireValue: String,
    val aliasClass: String,
) {
    DEFAULT("default", "LauncherDefault"),
    INK("ink", "LauncherInk"),
    AURORA("aurora", "LauncherAurora"),
    MONO("mono", "LauncherMono"),
    SAND("sand", "LauncherSand"),
    MOSS("moss", "LauncherMoss"),
    ;

    companion object {
        fun fromWireValue(raw: String?): AppIconVariant {
            val normalized = raw?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.wireValue == normalized } ?: DEFAULT
        }
    }
}

/**
 * 图标切换器。
 *
 * 切换别名会让系统重新解析 launcher 入口，桌面图标可能延迟几秒才刷新，这是系统行为；
 * 切换期间当前进程不会重启（targetActivity 是同一个 MainActivity）。
 */
internal object AppIconManager {

    /**
     * 别名组件名必须用 Manifest 里展开后的真实类名。
     *
     * 本模块 namespace 是 `io.github.mangi.eta`，而 applicationId 是另一个值；
     * Manifest 中写 `.LauncherXxx` 会按 namespace 展开，因此这里不能用 packageName 拼接，
     * 否则 getComponentEnabledSetting 会因找不到组件而抛异常，表现为「切换失败」。
     */
    private const val ALIAS_PACKAGE = "io.github.mangi.eta"

    private fun component(context: Context, variant: AppIconVariant): ComponentName =
        // 包名必须是 applicationId（组件所属包），类名才是 namespace 展开后的全名；两者不能混用。
        ComponentName(context.packageName, "$ALIAS_PACKAGE.${variant.aliasClass}")

    /** 当前启用的款型：遍历别名，取第一个 enabled 的；都没有时回退默认。 */
    fun currentVariant(context: Context): AppIconVariant {
        val pm = context.packageManager
        AppIconVariant.entries.forEach { variant ->
            val state = pm.getComponentEnabledSetting(component(context, variant))
            val enabled = state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT &&
                    isDeclaredEnabled(pm, component(context, variant)))
            if (enabled) return variant
        }
        return AppIconVariant.DEFAULT
    }

    private fun isDeclaredEnabled(pm: PackageManager, name: ComponentName): Boolean = runCatching {
        @Suppress("DEPRECATION")
        pm.getActivityInfo(name, 0).enabled
    }.getOrDefault(false)

    /**
     * 切换到指定款型。
     *
     * 顺序很关键：先启用目标别名，再禁用其余别名。反过来会出现「短暂零图标」的空窗。
     * 返回 false 表示系统拒绝或没有可切换的别名（例如被 ROM 收起）。
     */
    fun applyVariant(context: Context, target: AppIconVariant): Boolean {
        val pm = context.packageManager
        val targetComponent = component(context, target)
        val enableOk = runCatching {
            pm.setComponentEnabledSetting(
                targetComponent,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
        }.onFailure { error ->
            android.util.Log.w("AppIconManager", "enable $targetComponent failed", error)
        }.isSuccess
        if (!enableOk) return false
        AppIconVariant.entries.filter { it != target }.forEach { other ->
            runCatching {
                pm.setComponentEnabledSetting(
                    component(context, other),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }
        return true
    }

    /**
     * 用相册图片生成一个桌面快捷方式。
     *
     * 走系统的 `requestPinShortcut`：不需要额外权限，是否成功取决于桌面是否支持（多数厂商桌面支持）。
     * 图标由调用方传入位图，这里只负责写进 shortcut 描述。
     */
    fun requestPinnedShortcut(
        context: Context,
        label: String,
    ): Boolean {
        val pm = context.packageManager
        // API 26 起 PackageManager 上的同名字段已移除，改由 ShortcutManager 判定。
        val shortcutManager = context.getSystemService(android.content.pm.ShortcutManager::class.java)
            ?: return false
        if (!shortcutManager.isRequestPinShortcutSupported) return false
        val launcher = component(context, AppIconVariant.DEFAULT)
        val shortcut = android.content.pm.ShortcutInfo.Builder(context, "eta-shortcut-${System.currentTimeMillis()}")
            .setShortLabel(label.take(10))
            .setLongLabel(label.take(24))
            .setIntent(
                android.content.Intent(android.content.Intent.ACTION_MAIN)
                    .setComponent(launcher),
            )
            .build()
        return runCatching {
            shortcutManager.requestPinShortcut(shortcut, null)
        }.getOrDefault(false)
    }
}
