package io.github.mangi.eta.agent.planning

import android.content.Context
import android.content.SharedPreferences

/**
 * 分工模式配置。
 *
 * 与上游 SettingsDataStore 分离：这类新功能不修改上游数据类，
 * 上游同步时只需处理调用点，不会产生 merge 冲突。
 */
internal object SplitPlanConfig {
    private const val PREFS_NAME = "eta_split_planning"
    private const val KEY_ENABLED = "split_planning_enabled"
    private const val KEY_PLANNER_PROVIDER = "split_planner_provider_id"
    private const val KEY_PLANNER_MODEL = "split_planner_model_id"

    @Volatile
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            prefs = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    fun enabled(): Boolean = prefs?.getBoolean(KEY_ENABLED, false) ?: false

    fun setEnabled(value: Boolean) {
        prefs?.edit()?.putBoolean(KEY_ENABLED, value)?.apply()
    }

    fun plannerProviderId(): String = prefs?.getString(KEY_PLANNER_PROVIDER, null).orEmpty()

    fun plannerModelId(): String = prefs?.getString(KEY_PLANNER_MODEL, null).orEmpty()

    fun setPlanner(providerId: String, modelId: String) {
        prefs?.edit()
            ?.putString(KEY_PLANNER_PROVIDER, providerId)
            ?.putString(KEY_PLANNER_MODEL, modelId)
            ?.apply()
    }

    fun clearPlanner() {
        prefs?.edit()
            ?.remove(KEY_PLANNER_PROVIDER)
            ?.remove(KEY_PLANNER_MODEL)
            ?.apply()
    }

    /** 规划模型是否已指定。 */
    fun hasPlanner(): Boolean = plannerProviderId().isNotBlank() && plannerModelId().isNotBlank()
}
