package io.github.mangi.eta.agent.plugin.js

import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * QuickJS 原生库自检。
 *
 * 只做一件事：确认 libeta_quickjs.so 能在当前设备上加载、能创建运行时、
 * 能执行一段最小脚本，并把结果回传。用于移植初期定位问题——如果这里不通，
 * 上层 PluginManager 一律无从谈起。
 *
 * 结果同时写日志与落盘文件。落盘是主通道：logcat main 环只有 256KB，
 * 本机被音频补丁日志（AF::PatchRecord）持续刷屏，秒级就把启动期日志顶掉，
 * 真机排查时几乎抓不到。文件写在应用私有 files 目录，root 可直接读取。
 */
internal object QuickJsSelfTest {
    private const val TAG = "EtaQuickJsSelfTest"

    /** 报告文件名，落在调用方传入的目录下。 */
    const val REPORT_NAME = "quickjs_selftest.txt"

    private const val MEMORY_LIMIT = 16L * 1024 * 1024
    private const val STACK_LIMIT = 1L * 1024 * 1024

    private const val SAMPLE_CODE =
        "JSON.stringify({sum: 1 + 1, upper: 'eta'.toUpperCase(), ok: true})"

    data class Result(
        val ok: Boolean,
        val libraryLoaded: Boolean,
        val detail: String,
    )

    /**
     * 跑一次自检。
     *
     * @param reportDir 报告落盘目录，通常传 Context.filesDir；传 null 则只写日志。
     */
    fun run(reportDir: File? = null): Result {
        val report = StringBuilder()
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        report.append("time=").append(stamp).append('\n')
        report.append("sdk=").append(android.os.Build.VERSION.SDK_INT).append('\n')
        report.append("abi=").append(android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "?").append('\n')

        val result =
            try {
                execute(report)
            } catch (t: Throwable) {
                report
                    .append("fatal=")
                    .append(t::class.java.simpleName)
                    .append(": ")
                    .append(t.message.orEmpty())
                    .append('\n')
                Log.e(TAG, "自检异常终止: ${t::class.java.simpleName}", t)
                Result(ok = false, libraryLoaded = false, detail = "fatal: ${t::class.java.simpleName}")
            }

        report.append("ok=").append(result.ok).append('\n')
        report.append("libraryLoaded=").append(result.libraryLoaded).append('\n')
        report.append("detail=").append(result.detail).append('\n')

        if (reportDir != null) {
            writeReport(reportDir, report.toString())
        }
        return result
    }

    private fun execute(report: StringBuilder): Result {
        if (!QuickJsNativeBridge.isAvailable()) {
            val reason = QuickJsNativeBridge.unavailableReason() ?: "unknown"
            report.append("load=failed:").append(reason).append('\n')
            Log.w(TAG, "libeta_quickjs 加载失败: $reason")
            return Result(ok = false, libraryLoaded = false, detail = reason)
        }
        report.append("load=ok\n")
        Log.i(TAG, "libeta_quickjs 已加载")

        // 语法检查：不进入执行，先验证解析器可用。
        val syntax =
            runCatching { QuickJsNativeBridge.nativeCheckSyntax("1 + 1", "selftest.js") }
                .getOrElse { t ->
                    report
                        .append("checkSyntax=threw:")
                        .append(t::class.java.simpleName)
                        .append(':')
                        .append(t.message.orEmpty())
                        .append('\n')
                    Log.e(TAG, "nativeCheckSyntax 异常: ${t::class.java.simpleName}", t)
                    return Result(false, true, "checkSyntax threw: ${t.message}")
                }
        report.append("checkSyntax=").append(syntax).append('\n')
        Log.i(TAG, "nativeCheckSyntax -> $syntax")

        val handle =
            runCatching { QuickJsNativeBridge.nativeCreate(MEMORY_LIMIT, STACK_LIMIT) }
                .getOrElse { t ->
                    report
                        .append("create=threw:")
                        .append(t::class.java.simpleName)
                        .append(':')
                        .append(t.message.orEmpty())
                        .append('\n')
                    Log.e(TAG, "nativeCreate 异常: ${t::class.java.simpleName}", t)
                    return Result(false, true, "create threw: ${t.message}")
                }
        if (handle == 0L) {
            report.append("create=returned0\n")
            Log.e(TAG, "nativeCreate 返回 0（创建失败）")
            return Result(false, true, "create returned 0")
        }
        report.append("create=handle:").append(handle).append('\n')
        Log.i(TAG, "nativeCreate -> handle=$handle")

        return try {
            QuickJsNativeBridge.nativeSetTimeoutMs(handle, 3_000L)

            val output =
                runCatching {
                    QuickJsNativeBridge.nativeEval(handle, SAMPLE_CODE, "selftest.js", null)
                }.getOrElse { t ->
                    report
                        .append("eval=threw:")
                        .append(t::class.java.simpleName)
                        .append(':')
                        .append(t.message.orEmpty())
                        .append('\n')
                    Log.e(TAG, "nativeEval 异常: ${t::class.java.simpleName}", t)
                    return Result(false, true, "eval threw: ${t.message}")
                }
            report.append("eval=").append(output).append('\n')
            Log.i(TAG, "nativeEval -> $output")

            // 原生层返回的是信封 {"ok":bool,"value":<脚本输出>,"error":<失败原因>}，
            // 脚本输出在 value 里且被 JSON 转义，不能拿原始输出串直接匹配。
            val envelope = QuickJsEnvelope.parse(output)
            report.append("envelope.ok=").append(envelope.ok).append('\n')
            report.append("envelope.value=").append(envelope.value).append('\n')
            if (!envelope.ok) {
                report.append("envelope.error=").append(envelope.error).append('\n')
                return Result(false, true, "eval failed: ${envelope.error}")
            }

            val passed = envelope.value.contains("\"sum\":2") &&
                envelope.value.contains("\"ok\":true") &&
                envelope.value.contains("\"upper\":\"ETA\"")
            Result(
                ok = passed,
                libraryLoaded = true,
                detail = if (passed) "ok: ${envelope.value}" else "unexpected output: ${envelope.value}",
            )
        } finally {
            runCatching { QuickJsNativeBridge.nativeDestroy(handle) }
                .onFailure {
                    report.append("destroy=failed:").append(it::class.java.simpleName).append('\n')
                    Log.w(TAG, "nativeDestroy 异常: ${it::class.java.simpleName}")
                }
        }
    }

    private fun writeReport(dir: File, content: String) {
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            val target = File(dir, REPORT_NAME)
            // 先写临时文件再改名，避免读取方看到半截内容
            val tmp = File(dir, "$REPORT_NAME.tmp")
            tmp.writeText(content)
            if (target.exists() && !target.delete()) {
                // 删不掉就直接覆盖，至少保证内容能落盘
                target.writeText(content)
            } else if (!tmp.renameTo(target)) {
                target.writeText(content)
                tmp.delete()
            }
        }.onFailure { Log.w(TAG, "自检报告落盘失败: ${it::class.java.simpleName}") }
    }
}
