package io.github.mangi.eta.data.update

import android.content.Context
import android.content.SharedPreferences

/**
 * 启动自动检查更新的决策器。
 *
 * 只回答「这次启动该不该自动弹窗」，不负责网络与 UI，便于单测覆盖全部状态组合。
 *
 * 三条规则：
 * - 冷却：距上次检查不足 [CHECK_COOLDOWN_MS] 时不查，避免频繁启动反复打网络；
 * - 每版本一次：同一版本号自动弹过就不再弹（用户可能只是没点）；
 * - 忽略版本：用户点过「忽略此版本」后，该版本永远静默，直到出现更高版本。
 */
internal object AppUpdateLaunchPolicy {

    /** 自动检查冷却：12 小时。 */
    const val CHECK_COOLDOWN_MS = 12L * 60 * 60 * 1000

    /** 持久化状态快照，测试直接构造，不依赖 SharedPreferences。 */
    data class State(
        val lastCheckAtMs: Long = 0L,
        val lastPromptedVersion: String = "",
        val ignoredVersion: String = "",
    )

    enum class Verdict {
        /** 可以自动检查并在有新版本时弹窗。 */
        CHECK_AND_PROMPT,

        /** 冷却中，本次启动不自动检查。 */
        SKIP_COOLDOWN,
    }

    /** 判断是否该在本次启动自动检查。 */
    fun decide(state: State, nowMs: Long): Verdict {
        if (state.lastCheckAtMs > 0L && nowMs - state.lastCheckAtMs < CHECK_COOLDOWN_MS) {
            return Verdict.SKIP_COOLDOWN
        }
        return Verdict.CHECK_AND_PROMPT
    }

    /**
     * 检查到新版本后是否弹窗。
     *
     * [latestVersion] 与 [currentVersion] 已由调用方确认「确实更新」，
     * 这里只叠加「忽略版本」与「本版本已弹过」两条静默规则。
     */
    fun shouldPrompt(state: State, latestVersion: String): Boolean {
        if (latestVersion.isBlank()) return false
        // 忽略的是具体版本：同版本静默，更高版本仍要提示。
        if (state.ignoredVersion.isNotBlank() && !AppUpdateChecker.isNewer(latestVersion, state.ignoredVersion)) {
            return false
        }
        return state.lastPromptedVersion != latestVersion
    }

    /** 用户在弹窗里选「忽略此版本」后，需要同时清掉已弹记录，避免下次又被冷却拦住。 */
    fun stateAfterIgnore(state: State, version: String, nowMs: Long): State = state.copy(
        lastCheckAtMs = nowMs,
        ignoredVersion = version,
    )

    fun stateAfterPrompt(state: State, version: String, nowMs: Long): State = state.copy(
        lastCheckAtMs = nowMs,
        lastPromptedVersion = version,
    )

    fun stateAfterCheck(state: State, nowMs: Long): State = state.copy(lastCheckAtMs = nowMs)
}

/** 状态读写：单文件偏好，键名集中在这里，避免散落。 */
internal object AppUpdateLaunchStore {

    private const val PREF_NAME = "eta_update_launch"
    private const val KEY_LAST_CHECK = "last_check_at"
    private const val KEY_LAST_PROMPTED = "last_prompted_version"
    private const val KEY_IGNORED = "ignored_version"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun read(context: Context): AppUpdateLaunchPolicy.State {
        val p = prefs(context)
        return AppUpdateLaunchPolicy.State(
            lastCheckAtMs = p.getLong(KEY_LAST_CHECK, 0L),
            lastPromptedVersion = p.getString(KEY_LAST_PROMPTED, "").orEmpty(),
            ignoredVersion = p.getString(KEY_IGNORED, "").orEmpty(),
        )
    }

    fun write(context: Context, state: AppUpdateLaunchPolicy.State) {
        prefs(context).edit()
            .putLong(KEY_LAST_CHECK, state.lastCheckAtMs)
            .putString(KEY_LAST_PROMPTED, state.lastPromptedVersion)
            .putString(KEY_IGNORED, state.ignoredVersion)
            .apply()
    }

    fun clearIgnored(context: Context) {
        prefs(context).edit().remove(KEY_IGNORED).apply()
    }
}
