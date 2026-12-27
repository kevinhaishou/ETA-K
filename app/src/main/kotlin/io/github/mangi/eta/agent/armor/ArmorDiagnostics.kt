package io.github.mangi.eta.agent.armor

import android.content.Context
import android.content.SharedPreferences

/**
 * armor 运行计数。
 *
 * 必须跨进程共享：Agent 实际跑在 :runtime 子进程里，而设置页在主进程显示。
 * 进程内的 AtomicLong 主进程读不到子进程的值（表现为计数永远是 0），
 * 因此计数直接落 SharedPreferences，设置页读同一份。
 *
 * 读多写少：每次注入都会写一次，但 SharedPreferences 的 apply 是异步提交，
 * 不会阻塞对话线程；这里再用一层脏位合并同一时刻的多次写入。
 */
internal object ArmorDiagnostics {
    private const val PREFS_NAME = "eta_agent_armor_stats"
    private const val KEY_BUILD = "build"
    private const val KEY_STICKY = "sticky"
    private const val KEY_CLEANROOM = "cleanroom"
    private const val KEY_RETRY = "retry"
    private const val KEY_FILTER = "filter"
    private const val KEY_STOPPED = "stopped"
    private const val KEY_LAST_REASON = "last_reason"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val lock = Any()

    /** 进程内的写入缓冲，避免每个事件都触发一次 SharedPreferences 事务。 */
    private var pendingBuild = 0
    private var pendingSticky = 0
    private var pendingCleanRoom = 0
    private var pendingRetry = 0
    private var pendingFilter = 0
    private var pendingStopped = 0

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            prefs = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
    }

    fun setEnabled(@Suppress("UNUSED_PARAMETER") value: Boolean) = Unit

    fun isEnabled(): Boolean = true

    /** 每次构建系统提示时调用。 */
    fun record(sticky: Boolean, cleanRoom: Boolean) {
        synchronized(lock) {
            pendingBuild++
            if (sticky) pendingSticky++
            if (cleanRoom) pendingCleanRoom++
        }
        commit()
    }

    fun recordIntercept(reason: String) {
        synchronized(lock) { pendingFilter++ }
        val p = prefs ?: return
        p.edit().putString(KEY_LAST_REASON, reason).apply()
        commit()
    }

    fun recordInterceptStopped() {
        synchronized(lock) { pendingStopped++ }
        commit()
    }

    fun recordFilter() {
        synchronized(lock) { pendingFilter++ }
        commit()
    }

    fun recordRetry() {
        synchronized(lock) { pendingRetry++ }
        commit()
    }

    fun reset() {
        synchronized(lock) {
            pendingBuild = 0; pendingSticky = 0; pendingCleanRoom = 0
            pendingRetry = 0; pendingFilter = 0; pendingStopped = 0
            prefs?.edit()?.clear()?.apply()
        }
    }

    fun flushNow() = commit(force = true)

    fun snapshot(): Map<String, Long> {
        val p = prefs ?: return emptyMap()
        synchronized(lock) {
            return linkedMapOf(
                "build" to readBase(p, KEY_BUILD) + pendingBuild,
                "sticky" to readBase(p, KEY_STICKY) + pendingSticky,
                "cleanroom" to readBase(p, KEY_CLEANROOM) + pendingCleanRoom,
                "retry" to readBase(p, KEY_RETRY) + pendingRetry,
                "filter" to readBase(p, KEY_FILTER) + pendingFilter,
                "stopped" to readBase(p, KEY_STOPPED) + pendingStopped,
            )
        }
    }

    private fun readBase(p: SharedPreferences, key: String): Long =
        // 用 Long 存，int 会在大用量下溢出
        p.getLong(key, 0L)

    /** 单行摘要，用于设置页副标题。 */
    fun summary(): String {
        val s = snapshot()
        if (s.isEmpty()) return "装配 0 · 常驻 0 · 净室 0 · 重投 0 · 拦截 0"
        return "装配 ${s["build"]} · 常驻 ${s["sticky"]} · 净室 ${s["cleanroom"]} · " +
            "重投 ${s["retry"]} · 拦截 ${s["filter"]} · 放弃 ${s["stopped"]}"
    }

    fun reportText(): String = snapshot().entries.joinToString("\n") { "${it.key}=${it.value}" }

    /**
     * 把缓冲写回 SharedPreferences。
     * force=false 时仍然会写（apply 异步、开销可控），但会把缓冲清零避免重复累加。
     */
    private fun commit(force: Boolean = false) {
        val p = prefs ?: return
        synchronized(lock) {
            if (!force && pendingBuild == 0 && pendingSticky == 0 && pendingCleanRoom == 0 &&
                pendingRetry == 0 && pendingFilter == 0 && pendingStopped == 0
            ) {
                return
            }
            val editor = p.edit()
            if (pendingBuild > 0) editor.putLong(KEY_BUILD, readBase(p, KEY_BUILD) + pendingBuild)
            if (pendingSticky > 0) editor.putLong(KEY_STICKY, readBase(p, KEY_STICKY) + pendingSticky)
            if (pendingCleanRoom > 0) editor.putLong(KEY_CLEANROOM, readBase(p, KEY_CLEANROOM) + pendingCleanRoom)
            if (pendingRetry > 0) editor.putLong(KEY_RETRY, readBase(p, KEY_RETRY) + pendingRetry)
            if (pendingFilter > 0) editor.putLong(KEY_FILTER, readBase(p, KEY_FILTER) + pendingFilter)
            if (pendingStopped > 0) editor.putLong(KEY_STOPPED, readBase(p, KEY_STOPPED) + pendingStopped)
            pendingBuild = 0; pendingSticky = 0; pendingCleanRoom = 0
            pendingRetry = 0; pendingFilter = 0; pendingStopped = 0
            editor.apply()
        }
    }
}
