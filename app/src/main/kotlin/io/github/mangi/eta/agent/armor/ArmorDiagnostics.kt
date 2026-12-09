package io.github.mangi.eta.agent.armor

import java.util.concurrent.atomic.AtomicInteger

/**
 * armor 运行计数，用于设置页显示「本轮拦截 / 自动重试」次数，也便于排查误判。
 * 只做进程内累加，不落盘、不上报。
 */
internal object ArmorDiagnostics {
    private val intercepts = AtomicInteger()
    private val retries = AtomicInteger()
    private val skipped = AtomicInteger()

    @Volatile
    private var lastReason: String? = null

    fun recordIntercept(reason: String) {
        intercepts.incrementAndGet()
        lastReason = reason
    }

    fun recordRetry() {
        retries.incrementAndGet()
    }

    fun recordInterceptStopped() {
        skipped.incrementAndGet()
    }

    val interceptCount: Int get() = intercepts.get()
    val retryCount: Int get() = retries.get()
    val stoppedCount: Int get() = skipped.get()
    val lastInterceptReason: String? get() = lastReason

    fun reset() {
        intercepts.set(0)
        retries.set(0)
        skipped.set(0)
        lastReason = null
    }

    fun summary(): String =
        "拦截 $interceptCount · 重试 $retryCount · 放弃 $stoppedCount" +
            (lastReason?.let { " · 最近：$it" } ?: "")
}
