package io.github.mangi.eta.agent.plugin.js

import org.json.JSONObject

/**
 * 一次 JS 求值的结果。
 *
 * [valueJson] 是**合法 JSON 文本**而非原始字符串：字符串值会被 quote 成 `"..."`，
 * 数字/对象/数组保持原样。调用方若要取字符串内容需要再解一层，这样设计是为了让
 * 插件工具把返回值直接塞进 JSON 响应体时不必再判断类型。
 */
internal data class JsEvalResult(
    val ok: Boolean,
    val valueJson: String? = null,
    val error: String? = null,
    val interrupted: Boolean = false,
)

internal data class JsSyntaxResult(
    val ok: Boolean,
    val error: String? = null,
)

/**
 * 可测试的 JS 沙箱执行接口。
 *
 * 抽成接口是为了让插件运行时能在纯 JVM 单测里替换成假引擎，不必加载原生库。
 */
internal interface PluginJsEngine {
    val isNativeAvailable: Boolean

    fun runSession(
        memoryLimitBytes: Long = DEFAULT_MEMORY_LIMIT_BYTES,
        maxStackBytes: Long = DEFAULT_MAX_STACK_BYTES,
        block: (PluginJsSession) -> Unit,
    )

    fun checkSyntax(code: String, filename: String): JsSyntaxResult

    companion object {
        const val DEFAULT_MEMORY_LIMIT_BYTES = 16L * 1024L * 1024L
        const val DEFAULT_MAX_STACK_BYTES = 1024L * 1024L
        const val DEFAULT_UI_TIMEOUT_MS = 3_000L
        const val DEFAULT_TOOL_TIMEOUT_MS = 15_000L
    }
}

internal interface PluginJsSession {
    fun eval(
        code: String,
        filename: String,
        bridge: QuickJsNativeBridge.HostBridge?,
        timeoutMs: Long = PluginJsEngine.DEFAULT_UI_TIMEOUT_MS,
    ): JsEvalResult
}

/**
 * JS 侧宿主胶水。
 *
 * 原生库只注入了一个全局函数 `__eta_host_call(method, argsJson)`，其余 API 面全部
 * 由这段 prelude 铺开。设计约束：
 * - 全同步阻塞。原生层是单线程同步 eval，没有微任务队列可以排空，任何 Promise
 *   都会在 eval 返回后悬空，因此这里一个 async 都不出现。
 * - 宿主返回信封 `{ok, value}`，prelude 统一拆封：ok=false 抛异常，ok=true 取 value。
 *   这样插件代码里可以直接 `var x = Eta.http.get(url)` 而不用每次判错。
 * - `invoke` 对非 JSON 返回（如原生层降级时直接吐字符串）保持原样返回，避免因为
 *   宿主实现差异把插件整体打挂。
 */
internal object EtaJsPrelude {
    val SOURCE: String = """
        (function () {
          "use strict";
          if (globalThis.Eta && globalThis.__eta_prelude_installed) return;
          var listeners = Object.create(null);
          var toolRegistry = Object.create(null);

          function invoke(method, args) {
            var raw = __eta_host_call(String(method), JSON.stringify(args || []));
            if (raw === null || raw === undefined || raw === "") return null;
            var envelope;
            try { envelope = JSON.parse(raw); } catch (e) { return raw; }
            if (envelope && envelope.ok === false) {
              throw new Error(envelope.error || ("宿主调用失败: " + method));
            }
            if (envelope && envelope.ok === true) {
              return envelope.value === undefined ? null : envelope.value;
            }
            return envelope;
          }

          globalThis.Eta = {
            version: 1,
            log: function (message) {
              invoke("log", [String(message)]);
            },
            permission: function (key) {
              return invoke("permission.has", [String(key)]) === true;
            },
            include: function (relPath) {
              return invoke("include", [String(relPath)]);
            },
            storage: {
              get: function (key, fallback) {
                var raw = invoke("storage.get", [String(key)]);
                if (raw === null || raw === undefined) {
                  return fallback === undefined ? null : fallback;
                }
                return raw;
              },
              set: function (key, value) {
                invoke("storage.set", [String(key), value === undefined ? null : value]);
                return true;
              },
              remove: function (key) {
                invoke("storage.remove", [String(key)]);
                return true;
              }
            },
            fs: {
              read: function (path) { return invoke("fs.read", [String(path)]); },
              write: function (path, text) {
                return invoke("fs.write", [String(path), String(text)]) === true;
              },
              exists: function (path) { return invoke("fs.exists", [String(path)]) === true; },
              list: function (path) { return invoke("fs.list", [path ? String(path) : ""]) || []; },
              remove: function (path) { return invoke("fs.remove", [String(path)]) === true; },
              mkdir: function (path) { return invoke("fs.mkdir", [String(path)]) === true; },
              readJson: function (path, fallback) {
                var text = invoke("fs.read", [String(path)]);
                if (text === null || text === undefined) {
                  return fallback === undefined ? null : fallback;
                }
                try { return JSON.parse(text); } catch (e) {
                  return fallback === undefined ? null : fallback;
                }
              },
              writeJson: function (path, value) {
                return invoke("fs.write", [String(path), JSON.stringify(value, null, 2)]) === true;
              }
            },
            http: {
              request: function (options) {
                return invoke("http.request", [options || {}]);
              },
              get: function (url, headers) {
                return invoke("http.request", [{ method: "GET", url: String(url), headers: headers || {} }]);
              },
              post: function (url, body, headers) {
                return invoke("http.request", [{ method: "POST", url: String(url), body: body, headers: headers || {} }]);
              },
              download: function (optionsOrUrl, targetPath) {
                if (typeof optionsOrUrl === "string") {
                  return invoke("http.download", [{ url: optionsOrUrl, path: targetPath || "" }]);
                }
                return invoke("http.download", [optionsOrUrl || {}]);
              }
            },
            auth: {
              isConnected: function () {
                return invoke("auth.isConnected", []) === true;
              },
              getField: function (key) {
                return invoke("auth.getField", [String(key)]);
              }
            },
            tools: {
              register: function (spec, handler) {
                var tool;
                if (typeof spec === "string") {
                  var rest = handler && typeof handler === "object" ? handler : {};
                  tool = {
                    name: String(spec),
                    description: rest.description ? String(rest.description) : "",
                    parameters: rest.parameters
                  };
                  handler = arguments.length > 2 ? arguments[2] : null;
                } else if (spec && typeof spec === "object") {
                  tool = {
                    name: String(spec.name || ""),
                    description: spec.description ? String(spec.description) : "",
                    parameters: spec.parameters
                  };
                  handler = typeof handler === "function" ? handler : spec.handler;
                } else {
                  throw new Error("Eta.tools.register 需要描述对象");
                }
                var name = tool.name.replace(/^\s+|\s+$/g, "");
                if (!name) throw new Error("Eta.tools.register 缺少工具名 name");
                toolRegistry[name] = {
                  handler: typeof handler === "function" ? handler : null
                };
                invoke("tools.register", [{
                  name: name,
                  description: tool.description || "",
                  parameters: tool.parameters || { type: "object", properties: {} }
                }]);
                return true;
              }
            },
            ui: {
              render: function (tree) {
                invoke("ui.render", [tree]);
              }
            },
            on: function (name, fn) {
              var key = String(name);
              if (!listeners[key]) listeners[key] = [];
              if (typeof fn === "function") listeners[key].push(fn);
            }
          };

          globalThis.__eta_prelude_installed = true;

          globalThis.__eta_event = function (name, payload) {
            var list = listeners[String(name)] || [];
            var lastOut = null;
            for (var i = 0; i < list.length; i += 1) {
              lastOut = list[i](payload || {});
            }
            return lastOut === undefined ? null : lastOut;
          };

          globalThis.__eta_tool = function (name, argsJson) {
            var entry = toolRegistry[String(name || "")];
            if (!entry) {
              return { ok: false, error: "插件未注册工具: " + name };
            }
            if (!entry.handler) {
              return { ok: false, error: "工具 " + name + " 缺少处理函数" };
            }
            var input = {};
            if (argsJson && typeof argsJson === "string") {
              input = JSON.parse(argsJson);
            }
            var out = entry.handler(input);
            if (out === undefined || out === null) return { ok: true };
            if (typeof out === "string") return { ok: true, content: out };
            return out;
          };
        })();
    """.trimIndent()
}

/**
 * 基于 libeta_quickjs.so 的真实实现。
 *
 * 每个 [runSession] 创建一个独立 Runtime，结束时无条件销毁；prelude 在 session
 * 开头求值一次，失败即整段放弃——没有 prelude 的插件代码会以 `__eta_host_call
 * is not defined` 的形式炸在更难读的地方。
 */
internal object QuickJsPluginJsEngine : PluginJsEngine {
    /**
     * 全局串行锁。
     *
     * QuickJS Runtime 的创建/求值/销毁都是同步阻塞调用，取消协程无法打断 native
     * 层的死循环或长耗时计算。面板连续交互时会有多个调用方同时进入，各自创建
     * Runtime，把 IO 线程池与 CPU 拖死。这里串行化整段会话，保证同一时刻只有
     * 一个 Runtime 在跑，后来的请求排队而不是并发开新实例。
     */
    private val sessionLock = Any()

    override val isNativeAvailable: Boolean
        get() = QuickJsNativeBridge.isAvailable()

    override fun runSession(
        memoryLimitBytes: Long,
        maxStackBytes: Long,
        block: (PluginJsSession) -> Unit,
    ) {
        synchronized(sessionLock) {
            runSessionLocked(memoryLimitBytes, maxStackBytes, block)
        }
    }

    private fun runSessionLocked(
        memoryLimitBytes: Long,
        maxStackBytes: Long,
        block: (PluginJsSession) -> Unit,
    ) {
        check(QuickJsNativeBridge.ensureLoaded()) {
            "QuickJS 原生运行库不可用: ${QuickJsNativeBridge.unavailableReason() ?: "未加载"}"
        }
        val handle = QuickJsNativeBridge.nativeCreate(memoryLimitBytes, maxStackBytes)
        check(handle != 0L) { "无法创建 QuickJS Runtime" }
        try {
            val session = object : PluginJsSession {
                override fun eval(
                    code: String,
                    filename: String,
                    bridge: QuickJsNativeBridge.HostBridge?,
                    timeoutMs: Long,
                ): JsEvalResult {
                    QuickJsNativeBridge.nativeSetTimeoutMs(handle, timeoutMs)
                    val raw = QuickJsNativeBridge.nativeEval(handle, code, filename, bridge)
                    return parseEvalEnvelope(raw)
                }
            }
            val preludeRes = session.eval(EtaJsPrelude.SOURCE, "<eta-prelude>", null, 2_000L)
            check(preludeRes.ok) { "JS 胶水初始化失败: ${preludeRes.error}" }
            block(session)
        } finally {
            QuickJsNativeBridge.nativeDestroy(handle)
        }
    }

    override fun checkSyntax(code: String, filename: String): JsSyntaxResult {
        if (!QuickJsNativeBridge.ensureLoaded()) {
            return JsSyntaxResult(ok = true)
        }
        val raw = QuickJsNativeBridge.nativeCheckSyntax(code, filename)
        val parsed = parseEvalEnvelope(raw)
        return JsSyntaxResult(ok = parsed.ok, error = parsed.error)
    }

    /**
     * 拆原生层的返回信封。
     *
     * 形态是 `{ok, value, error, interrupted}`。value 若本身是字符串，必须重新 quote
     * 才能得到合法 JSON；直接 toString 会得到裸文本，调用方 JSON.parse 立刻失败。
     */
    fun parseEvalEnvelope(raw: String): JsEvalResult {
        val obj = runCatching { JSONObject(raw) }.getOrNull()
            ?: return JsEvalResult(ok = false, error = "非法 JS 返回信封")
        val ok = obj.optBoolean("ok", false)
        return if (ok) {
            val valueNode = obj.opt("value")
            val valueJson = when (valueNode) {
                null, JSONObject.NULL -> null
                is String -> JSONObject.quote(valueNode)
                else -> valueNode.toString()
            }
            JsEvalResult(ok = true, valueJson = valueJson)
        } else {
            JsEvalResult(
                ok = false,
                error = obj.optString("error", "JS 执行异常"),
                interrupted = obj.optBoolean("interrupted", false),
            )
        }
    }
}
