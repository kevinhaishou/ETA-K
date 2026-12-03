# 提交前自检

本机（Android chroot）**无法本地编译**：`dl.google.com` 在链路上被阻断（DNS 不解析，
直连 TLS 30ms 内断开），Gradle 拉不到 AGP 与 androidx 依赖。因此所有编译验证都在 CI 完成。

代价是：一个低级编译错误会浪费一整轮 CI（约 8 分钟），并可能连续错好几轮。
下面这些是**真实踩过**的坑，提交前照着查一遍。

## 必查项

### 1. 类体内的扩展成员不能给类外用

Kotlin 允许在类体内声明扩展属性/函数，但作用域仅限该类内部。

```kotlin
// 错误：key 只有 AgentSkillMarketUiState 内部可见
data class AgentSkillMarketUiState(...) {
    val DshSkillItemUi.key: String get() = repository
}

// 别处使用 → Unresolved reference 'key'
class SkillMarketStore { entry.key }
```

修法二选一：改成类体成员（去掉 `DshSkillItemUi.` 接收者），或把扩展提到文件顶层。

检查方式：

```bash
rg -n '^\s*(private |internal )?(val|var|fun) [A-Z]\w+\.' app/src/main/kotlin
```

命中后逐个确认：声明处是否在类体内（前面有未闭合的 `{`），以及有没有跨类使用。

### 2. strings.xml 不能有重复 name

AAPT 会直接失败：`Found item String/xxx more than one time`。
项目自带检查脚本：

```bash
python3 tools/check_strings.py \
  app/src/main/res/values/strings.xml \
  app/src/main/res/values-b+zh+Hans/strings.xml
```

新增字符串时**两个文件都要加**，且不能与已有 name 撞车。

### 3. 新增资源要在两种语言里都存在

项目同时维护 `values/` 与 `values-b+zh+Hans/`。只加一边时，
`LocaleResourcesTest` 会失败。

### 4. 缺失 import 的高发点

Compose 的扩展函数最容易漏，尤其是新引入时：

- `clipToBounds` → `androidx.compose.ui.draw.clipToBounds`
- `LocalLayoutDirection` → `androidx.compose.ui.platform.LocalLayoutDirection`
- `remember` / `mutableStateOf` / `getValue` / `setValue` → `androidx.compose.runtime.*`
- `stringResource` → `androidx.compose.ui.res.stringResource`

提交前对该文件跑一次：

```bash
grep -oE '\b(clipToBounds|LocalLayoutDirection|remember|mutableStateOf|stringResource)\b' 文件.kt | sort -u
grep '^import' 文件.kt | grep -E 'compose.ui.draw|platform.LocalLayout|runtime\.|ui.res'
```

两者对不上就是漏了。

### 5. 本地 SDK 的 android-37.2

`compileSdk { release(37) { minorApiLevel = 2 } }` 需要 `platforms/android-37.2`。
本机这个目录曾是空的（只有目录名没有内容），已用 `android-37.0` 的内容补齐，
并改了 `source.properties` 与 `package.xml` 里的 package id。
但这只解决"找不到平台"，依赖仍然拉不到，所以**依然不能本地编译**。

## 提交后

CI 失败先看编译错误，不要盲目重推：

```bash
T=<github_token>
RID=$(curl -s -H "Authorization: token $T" \
  "https://api.github.com/repos/kevinhaishou/ETA-K/actions/runs?per_page=1" \
  | grep -m1 '"id":' | tr -dc '0-9')
JID=$(curl -s -H "Authorization: token $T" \
  "https://api.github.com/repos/kevinhaishou/ETA-K/actions/runs/$RID/jobs" \
  | grep -m1 '"id":' | tr -dc '0-9')
curl -sL -H "Authorization: token $T" \
  "https://api.github.com/repos/kevinhaishou/ETA-K/actions/jobs/$JID/logs" -o /tmp/ci.log
grep -iE "e: file|Unresolved|error:" /tmp/ci.log | head
```

注意必须带 `-L`（接口会 302 到 blob 存储），且下载前先删旧文件，否则 grep 到的是上一次的日志。
