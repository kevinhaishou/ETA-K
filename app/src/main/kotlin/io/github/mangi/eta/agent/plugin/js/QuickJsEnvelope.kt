package io.github.mangi.eta.agent.plugin.js

import org.json.JSONObject

/**
 * 原生层返回的信封结构。
 *
 * libeta_quickjs.so 的 nativeEval / nativeCheckSyntax 不直接返回脚本结果，
 * 而是包一层：
 * - 成功：`{"ok":true,"value":<脚本返回值>}`
 * - 失败：`{"ok":false,"error":<错误信息>}`
 *
 * value 的类型随脚本返回值而定（字符串/数字/对象），因此这里不假设类型：
 * 能当字符串读就用字符串，否则用 JSON 文本表示，交给调用方再解析。
 */
internal data class QuickJsEnvelope(
    val ok: Boolean,
    val value: String,
    val error: String,
) {
    companion object {
        fun parse(raw: String?): QuickJsEnvelope {
            if (raw.isNullOrBlank()) {
                return QuickJsEnvelope(ok = false, value = "", error = "empty response")
            }
            val json = runCatching { JSONObject(raw) }.getOrNull()
                ?: return QuickJsEnvelope(ok = false, value = "", error = "non-json response: ${raw.take(200)}")

            val ok = json.optBoolean("ok", false)
            if (!ok) {
                val message = when (val e = json.opt("error")) {
                    null, JSONObject.NULL -> "unknown error"
                    is String -> e
                    else -> e.toString()
                }
                return QuickJsEnvelope(ok = false, value = "", error = message)
            }

            val value = when (val v = json.opt("value")) {
                null, JSONObject.NULL -> ""
                is String -> v
                else -> v.toString()
            }
            return QuickJsEnvelope(ok = true, value = value, error = "")
        }
    }
}
