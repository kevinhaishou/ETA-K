# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# libxposed 通过 META-INF/xposed/java_init.list 中的类名字符串加载模块入口；
# 允许入口类混淆时，需要同步改写 java_init.list，避免 release 裁剪后模块失效。
-dontwarn io.github.libxposed.annotation.**
-adaptresourcefilecontents META-INF/xposed/java_init.list
-keep,allowoptimization,allowobfuscation class io.github.mangi.eta.ModuleMain {
    public <init>();
}

# R8 默认规则已覆盖 Compose 运行时；Miuix 图标是普通 Kotlin 代码，允许 R8 裁掉未使用图标。
# -dontwarn 仅抑制 KMP 依赖在 Android 侧可能出现的可选平台 warning，不阻止裁剪。
-dontwarn top.yukonga.miuix.**

# libxposed service 通过静态调用和 manifest provider 接入，交给 R8/Android 默认规则保留可达代码。
-dontwarn io.github.libxposed.service.**

# 配置 key 是字符串常量并通过静态调用访问，不需要保留类名或成员名。

# ── Release 日志策略 ────────────────────────────────────────────────────────
# 仅删除 Eta 自有代码中的 Android VERBOSE/DEBUG 调用；INFO/WARN/ERROR 必须保留，
# 第三方依赖的日志策略由依赖自身决定。
-maximumremovedandroidloglevel 3 class io.github.mangi.eta.** { *; }

# XposedModule.log 不是 android.util.Log，R8 无法通过上面的规则识别。
# debug supplier 是纯观察 API；禁止在 supplier 内执行任何业务副作用。
-assumenosideeffects interface io.github.mangi.eta.core.AgentLogger {
    public abstract void debug(kotlin.jvm.functions.Function0);
}
-assumenosideeffects class io.github.mangi.eta.core.AndroidAgentLogger {
    public void debug(kotlin.jvm.functions.Function0);
}
-assumenosideeffects class io.github.mangi.eta.core.ModuleLogger {
    public void debug(kotlin.jvm.functions.Function0);
}

# ── 序列化与网络依赖 ─────────────────────────────────────────────────────────
# DataStore、kotlinx.serialization、OkHttp 与 Okio 均自带精确的 consumer rules；
# 不在 App 层重复保留整个类或包，避免阻断裁剪、内联和混淆。
# Nimbus 内嵌 Gson 携带此 CLASS 级静态检查注解，运行时不依赖它。
-dontwarn com.google.errorprone.annotations.CanIgnoreReturnValue

# 保留源码与行号属性，便于使用 release mapping 还原线上堆栈。
-keepattributes SourceFile,LineNumberTable

# app_process 通过固定类名启动受控的一方应用与虚拟屏操作入口。
-keep class io.github.mangi.eta.agent.phone.PhoneCommandMain {
    public static void main(java.lang.String[]);
}
-keep class io.github.mangi.eta.agent.virtualdisplay.VirtualDisplayCommandMain {
    public static void main(java.lang.String[]);
}

# ── Room ───────────────────────────────────────────────────────────────────
# RoomDatabase 通过 Class.forName("<db>_Impl") 反射加载 KSP 生成的实现类，
# R8 无法从字节码推断引用，必须显式保留类名，否则 release 启动即崩溃：
# Cannot find implementation for ... EtaDatabase. EtaDatabase_Impl does not exist.
-keep class io.github.mangi.eta.data.db.** { *; }
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# ── 本机离线识别的 JNA / Vosk 保留规则 ───────────────────────────────────────
# vosk-android 通过 JNA 绑定 libvosk，JNA 在运行时用反射读取 com.sun.jna.Pointer.peer
# 的字段 ID。R8 混淆该字段后，原生侧拿不到 field ID，实测抛：
#   UnsatisfiedLinkError: Can't obtain peer field ID for class com.sun.jna.Pointer
# 表现为「本机模型加载失败」（session-error=CONFIGURATION），语音点击后立刻报错。
-keep class com.sun.jna.** { *; }
-keepclassmembers class com.sun.jna.** { *; }
-dontwarn com.sun.jna.**
# org.vosk 的 JNI 方法与类名字符串由原生库反向查找，同样不能混淆或裁剪。
-keep class org.vosk.** { *; }
-keepclassmembers class org.vosk.** { *; }
-dontwarn org.vosk.**

# ── QuickJS JNI 绑定 ─────────────────────────────────────────────────────────
# libeta_quickjs.so 导出的符号名是固定的 Java_io_github_mangi_eta_agent_plugin_js_
# QuickJsNativeBridge_nativeXxx，类名或方法名一旦被 R8 改写，JNI 反查就会失败并抛
# UnsatisfiedLinkError。AGP 默认规则已覆盖「含 native 方法的类」，这里再显式钉一次，
# 避免后续调整默认 proguard 配置时被静默打破。
-keep class io.github.mangi.eta.agent.plugin.js.QuickJsNativeBridge { *; }
-keepclasseswithmembernames class io.github.mangi.eta.agent.plugin.js.** {
    native <methods>;
}

# nativeEval 内部用 GetObjectClass(bridge) + GetMethodID(cls, "call",
# "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;") 按名字反射调用宿主回调。
# 实现类 PluginHostBridge 不在 js 包内，上面的规则覆盖不到，R8 会把 call 改名，
# JNI 按名字查不到就抛 NoSuchMethodError，入口脚本整段失败、工具注册为空。
# 这里把接口方法名和所有实现类的方法名一并钉住。
-keepclassmembers interface io.github.mangi.eta.agent.plugin.js.QuickJsNativeBridge$HostBridge {
    java.lang.String call(java.lang.String, java.lang.String);
}
-keepclassmembers class * implements io.github.mangi.eta.agent.plugin.js.QuickJsNativeBridge$HostBridge {
    java.lang.String call(java.lang.String, java.lang.String);
}

# ── ViewModel 反射构造 ───────────────────────────────────────────────────────
# ViewModelProvider.AndroidViewModelFactory 通过反射查找 (Application) 构造器；
# SavedStateViewModelFactory 还会找 (Application, SavedStateHandle)。
# R8 裁掉这些构造器后，打开首页直接抛：
#   RuntimeException: Cannot create an instance of class <混淆名>
# 实测崩溃点 AgentAppViewModel（mapping 里映射为 xb）。
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}
-keep,allowoptimization class * extends androidx.lifecycle.ViewModel {
    <init>(android.app.Application);
    <init>(android.app.Application, androidx.lifecycle.SavedStateHandle);
}
# AndroidViewModel 子类由 AndroidViewModelFactory 按 (Application) 构造
-keepclassmembers class * extends androidx.lifecycle.AndroidViewModel {
    <init>(android.app.Application);
}
