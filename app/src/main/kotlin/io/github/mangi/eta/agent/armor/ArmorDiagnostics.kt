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
        flush()
    }

    fun snapshot(): Map<String, Long> = linkedMapOf(
        "build" to builds.get(),
        "sticky" to stickies.get(),
        "cleanroom" to cleanRooms.get(),
        "retry" to retries.get(),
        "filter" to filters.get(),
    )

    /** 单行摘要，用于设置页副标题。 */
    fun summary(): String {
        val s = snapshot()
        return "装配 ${s["build"]} · 常驻 ${s["sticky"]} · 净室 ${s["cleanroom"]} · " +
            "重投 ${s["retry"]} · 拦截 ${s["filter"]}"
    }

    fun reportText(): String = snapshot().entries.joinToString("\n") { "${it.key}=${it.value}" }

    private fun flush() {
        if (!enabled) return
        val file = target ?: return
        runCatching { file.writeText(reportText()) }
    }
}
