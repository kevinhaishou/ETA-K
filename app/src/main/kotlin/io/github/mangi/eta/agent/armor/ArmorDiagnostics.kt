package io.github.mangi.eta.agent.armor

import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * armor 运行计数与诊断。
 *
 * 与 mod 版对齐：累计「装配次数 / 常驻帧 / 净室帧 / 重投 / 命中过滤」五项，
 * 每次变更把快照写到 filesDir/armor/report.txt，便于离线核对是否真的在注入。
 */
internal object ArmorDiagnostics {
    private const val DIR = "armor"
    private const val FILE = "report.txt"

    private val builds = AtomicLong()
    private val stickies = AtomicLong()
    private val cleanRooms = AtomicLong()
    private val retries = AtomicLong()
    private val filters = AtomicLong()
    private val stopped = AtomicLong()

    @Volatile
    private var lastReason: String? = null

    @Volatile
    private var target: File? = null

    @Volatile
    private var enabled: Boolean = true

    fun init(filesDir: File) {
        val dir = File(filesDir, DIR)
        runCatching { dir.mkdirs() }
        target = File(dir, FILE)
        flush()
    }

    fun setEnabled(value: Boolean) {
        enabled = value
        flush()
    }

    fun isEnabled(): Boolean = enabled

    /** 每次构建系统提示时调用：sticky 表示常驻帧进了，cleanRoom 表示净室帧进了。 */
    fun record(sticky: Boolean, cleanRoom: Boolean) {
        builds.incrementAndGet()
        if (sticky) stickies.incrementAndGet()
        if (cleanRoom) cleanRooms.incrementAndGet()
        flush()
    }

    /** 判定为被拦（服务商过滤或拒绝话术）。 */
    fun recordIntercept(reason: String) {
        filters.incrementAndGet()
        lastReason = reason
        flush()
    }

    /** 被拦但重试次数已用尽，本次 run 终止。 */
    fun recordInterceptStopped() {
        stopped.incrementAndGet()
        flush()
    }

    fun recordFilter() {
        filters.incrementAndGet()
        flush()
    }

    fun recordRetry() {
        retries.incrementAndGet()
        flush()
    }

    fun reset() {
        builds.set(0)
        stickies.set(0)
        cleanRooms.set(0)
        retries.set(0)
        filters.set(0)
        stopped.set(0)
        lastReason = null
        // 重置是用户显式动作，直接落盘，免得还要等下一次合并窗口
        flushNow()
    }

    fun snapshot(): Map<String, Long> = linkedMapOf(
        "build" to builds.get(),
        "sticky" to stickies.get(),
        "cleanroom" to cleanRooms.get(),
        "retry" to retries.get(),
        "filter" to filters.get(),
        "stopped" to stopped.get(),
    )

    /** 单行摘要，用于设置页副标题。 */
    fun summary(): String {
        val s = snapshot()
        return "装配 ${s["build"]} · 常驻 ${s["sticky"]} · 净室 ${s["cleanroom"]} · " +
            "重投 ${s["retry"]} · 拦截 ${s["filter"]}" + (s["stopped"]?.let { " · 放弃 $it" } ?: "")
    }

    fun reportText(): String = snapshot().entries.joinToString("\n") { "${it.key}=${it.value}" }

    /**
     * 写盘节流：framesFor 每轮都会调用 record，若每次都同步写文件会把对话线程拖进磁盘 IO。
     * 这里只置脏位并交给单线程执行器合并落盘，写失败也不影响主流程。
     */
    @Volatile
    private var dirty = false

    private val writeLock = Any()

    private val executor by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "armor-diag").apply { isDaemon = true }
        }
    }

    private fun flush() {
        if (!enabled) return
        if (target == null) return
        dirty = true
        runCatching {
            executor.execute {
                // 一次任务把窗口内累计的更新全部写完；期间再有新写入会重新置脏位并排队下一个任务。
                val shouldWrite = synchronized(writeLock) {
                    if (!dirty) false else { dirty = false; true }
                }
                if (!shouldWrite) return@execute
                val file = target ?: return@execute
                runCatching { file.writeText(reportText()) }
            }
        }
    }

    /** 供页面主动落盘（例如用户点了重置）。 */
    fun flushNow() {
        if (!enabled) return
        val file = target ?: return
        runCatching { file.writeText(reportText()) }
    }
}
