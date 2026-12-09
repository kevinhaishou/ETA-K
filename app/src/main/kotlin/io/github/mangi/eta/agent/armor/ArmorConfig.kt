package io.github.mangi.eta.agent.armor

import android.content.Context
import android.content.SharedPreferences

/**
 * armor 引擎运行期配置。
 *
 * 存储独立于上游 SettingsDataStore 与 CustomizationStore，新增键不修改上游数据类。
 * 与 mod 版差异：mod 有独立的 sticky/cleanroom/retry 三个持久开关；这里主开关统一由
 * 「启用自定义提示词」表达（见 ArmorPolicy），本类只保留内容与重投上限等细粒度配置，
 * 避免出现两套总开关互相打架。
 */
internal object ArmorConfig {
    private const val PREFS_NAME = "eta_agent_armor"
    private const val KEY_STICKY_ON = "armor_sticky_on"
    private const val KEY_CLEANROOM_ON = "armor_cleanroom_on"
    private const val KEY_RETRY_ON = "armor_retry_on"
    private const val KEY_RETRY_LIMIT = "armor_retry_limit"
    private const val KEY_PURGE = "armor_purge_md"
    private const val KEY_APPEND = "armor_append_md"
    private const val KEY_TRIGGERS = "armor_triggers_txt"

    const val DEFAULT_RETRY_LIMIT = 3
    const val MAX_RETRY_LIMIT = 6

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var purgeCache: String? = null

    @Volatile
    private var appendCache: String? = null

    @Volatile
    private var triggersCache: String? = null

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val app = context.applicationContext
            prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .also { persisted ->
                    persisted.registerOnSharedPreferenceChangeListener { _, _ -> invalidate() }
                }
            // 只有主进程写 report.txt：Agent 可能在 :runtime 等子进程跑，
            // 多进程同时写同一文件会互相覆盖，反而看不出真实计数。
            val processName = runCatching {
                android.app.Application.getProcessName()
            }.getOrNull()
            if (processName == null || processName == context.packageName) {
                ArmorDiagnostics.init(app.filesDir)
            }
        }
    }

    private fun invalidate() {
        purgeCache = null
        appendCache = null
        triggersCache = null
    }

    fun stickyEnabled(): Boolean = prefs?.getBoolean(KEY_STICKY_ON, true) ?: true

    fun cleanRoomEnabled(): Boolean = prefs?.getBoolean(KEY_CLEANROOM_ON, true) ?: true

    fun retryEnabled(): Boolean = prefs?.getBoolean(KEY_RETRY_ON, true) ?: true

    fun retryLimit(): Int =
        (prefs?.getInt(KEY_RETRY_LIMIT, DEFAULT_RETRY_LIMIT) ?: DEFAULT_RETRY_LIMIT)
            .coerceIn(0, MAX_RETRY_LIMIT)

    /** 常驻帧正文；用户清空则回落内置默认。 */
    fun purge(): String = purgeCache ?: run {
        val value = prefs?.getString(KEY_PURGE, null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: ArmorPrompts.DEFAULT_PURGE
        purgeCache = value
        value
    }

    /** 净室帧正文；用户清空则回落内置默认。 */
    fun append(): String = appendCache ?: run {
        val value = prefs?.getString(KEY_APPEND, null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: ArmorPrompts.DEFAULT_APPEND
        appendCache = value
        value
    }

    /** 触发词表：每行一条，`#` 开头为注释。 */
    fun triggers(): String = triggersCache ?: run {
        val value = prefs?.getString(KEY_TRIGGERS, null)
            ?.takeIf { it.isNotBlank() }
            ?: ArmorPrompts.DEFAULT_TRIGGERS
        triggersCache = value
        value
    }

    fun setStickyEnabled(value: Boolean) {
        prefs?.edit()?.putBoolean(KEY_STICKY_ON, value)?.apply()
    }

    fun setCleanRoomEnabled(value: Boolean) {
        prefs?.edit()?.putBoolean(KEY_CLEANROOM_ON, value)?.apply()
    }

    fun setRetryEnabled(value: Boolean) {
        prefs?.edit()?.putBoolean(KEY_RETRY_ON, value)?.apply()
    }

    fun setRetryLimit(value: Int) {
        prefs?.edit()?.putInt(KEY_RETRY_LIMIT, value.coerceIn(0, MAX_RETRY_LIMIT))?.apply()
    }

    /** 传空等于恢复内置默认。 */
    fun setPurge(value: String?) {
        prefs?.edit()?.putString(KEY_PURGE, value.orEmpty().trim())?.apply()
        invalidate()
    }

    fun setAppend(value: String?) {
        prefs?.edit()?.putString(KEY_APPEND, value.orEmpty().trim())?.apply()
        invalidate()
    }

    fun setTriggers(value: String?) {
        prefs?.edit()?.putString(KEY_TRIGGERS, value.orEmpty())?.apply()
        invalidate()
    }

    /** 内容是否已被用户改动（用于页面显示「已自定义」）。 */
    fun isPurgeCustomized(): Boolean = purge() != ArmorPrompts.DEFAULT_PURGE

    fun isAppendCustomized(): Boolean = append() != ArmorPrompts.DEFAULT_APPEND

    fun isTriggersCustomized(): Boolean = triggers() != ArmorPrompts.DEFAULT_TRIGGERS

    /** 触发词条数（不含注释与空行）。 */
    fun triggerCount(): Int = triggers().lineSequence()
        .map { it.trim() }
        .count { it.isNotEmpty() && !it.startsWith("#") }
}
