package io.github.mangi.eta.ui.screens.settings

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.agent.armor.ArmorConfig
import io.github.mangi.eta.agent.armor.ArmorDiagnostics
import io.github.mangi.eta.agent.armor.ArmorEngine
import io.github.mangi.eta.agent.armor.ArmorPolicy
import io.github.mangi.eta.agent.armor.ArmorSelfTest
import io.github.mangi.eta.customization.CustomizationStore
import io.github.mangi.eta.customization.PromptPreset
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.screens.characters.CharacterTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 破甲可编辑字段。 */
private enum class ArmorField { PURGE, APPEND, TRIGGERS }

/** 注入方式选项：与 CustomizationStore.PromptMode 一一对应，附文案与说明。 */
private val PROMPT_MODE_OPTIONS = listOf(
    Triple(CustomizationStore.PromptMode.APPEND, "追加在内置之后", "内置提示词在前，你的内容作为补充指令追加在后"),
    Triple(CustomizationStore.PromptMode.STYLE, "风格优先", "角色、风格、语气覆盖内置；工具格式仍按内置"),
    Triple(CustomizationStore.PromptMode.PRIORITY, "最高优先级", "与内置冲突时一律以你的指令为准"),
    Triple(CustomizationStore.PromptMode.REPLACE, "只发自定义", "完全替换内置提示词，人设与风格设定会丢失"),
    Triple(CustomizationStore.PromptMode.ARMOR, "破甲模式", "强化帧置于所有系统提示之前；被拦时自动纠偏重投"),
)

/**
 * 自定义系统提示词 / 破甲设置。
 *
 * 功能对齐 4.0.1 原版：注入开关、五种注入方式、最终提示词预览、破甲自检 / 运行计数 /
 * 触发词 / 常驻帧 / 净室帧 / 重投上限、预设导入 / 保存 / 应用 / 改名 / 删除、正文编辑。
 */
@Composable
internal fun CustomSystemPromptScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val revision by CustomizationStore.revision.collectAsState()

    var draft by remember { mutableStateOf(CustomizationStore.systemPrompt()) }
    var pendingDelete by remember { mutableStateOf<PromptPreset?>(null) }
    var naming by remember { mutableStateOf(false) }
    var nameTarget by remember { mutableStateOf<PromptPreset?>(null) }
    var nameText by remember { mutableStateOf("") }
    var confirmReplace by remember { mutableStateOf(false) }
    var previewing by remember { mutableStateOf(false) }
    var previewText by remember { mutableStateOf("") }
    var deduped by remember { mutableStateOf(false) }
    var armorResult by remember { mutableStateOf<ArmorSelfTest.Result?>(null) }
    var armorEditor by remember { mutableStateOf<ArmorField?>(null) }
    var armorRetryEditing by remember { mutableStateOf(false) }
    // armor 配置存在独立 prefs，不是 Compose 状态；写入后自增它触发重组
    var armorTick by remember { mutableIntStateOf(0) }

    val presets = remember(revision) { CustomizationStore.promptPresets() }
    val activeId = remember(revision) { CustomizationStore.activePresetId() }
    val promptEnabled = remember(revision) { CustomizationStore.promptEnabled() }
    val promptMode = remember(revision) { CustomizationStore.promptMode() }
    val presetModified = remember(revision) { CustomizationStore.promptModifiedFromPreset() }
    // 预览样本取草稿前 200 字判断触发词，避免预览与实际请求脱节
    val armorPreviewSample = remember(draft) { draft.take(200) }

    // 计数由 :runtime 子进程写入，主进程收不到变更通知，破甲页轮询刷新，离开即停止。
    LaunchedEffect(promptMode) {
        if (promptMode != CustomizationStore.PromptMode.ARMOR) return@LaunchedEffect
        while (true) {
            delay(3_000)
            armorTick++
        }
    }

    LaunchedEffect(revision) {
        withContext(Dispatchers.IO) { runCatching { RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance) } }
        if (!deduped) {
            deduped = true
            CustomizationStore.dedupePromptPresets()
        }
        draft = CustomizationStore.systemPrompt()
    }

    val importer = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        val picked = uris.orEmpty()
        if (picked.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val entries = withContext(Dispatchers.IO) {
                picked.mapNotNull { uri -> readPromptDocument(context, uri) }
            }
            if (entries.isEmpty()) {
                Toast.makeText(
                    context,
                    "选中的 ${picked.size} 个文件都无法读取",
                    Toast.LENGTH_LONG,
                ).show()
                return@launch
            }
            val count = CustomizationStore.importPromptPresets(entries)
            Toast.makeText(
                context,
                if (count > 0) "已导入 $count 条预设" else "导入失败，内容重复或为空",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val onImport: () -> Unit = {
        runCatching { importer.launch(arrayOf("*/*")) }.onFailure {
            Toast.makeText(context, "导入失败", Toast.LENGTH_SHORT).show()
        }
    }

    val onSaveCurrent: () -> Unit = {
        nameTarget = null
        nameText = "我的预设"
        naming = true
    }

    val onNameConfirm: () -> Unit = {
        val name = nameText.trim()
        if (name.isNotEmpty()) {
            val target = nameTarget
            if (target == null) {
                val saved = CustomizationStore.saveCurrentAsPreset(name)
                Toast.makeText(
                    context,
                    if (saved) "已保存为预设" else "保存失败",
                    Toast.LENGTH_SHORT,
                ).show()
            } else {
                CustomizationStore.renamePromptPreset(target.id, name)
            }
        }
        naming = false
    }

    val replaceMsg = "替换后不再发送服务商内置的系统提示词，其中的人设与风格设定会丢失。" +
        "手机操作与工具使用规则由运行时另行附加，不受影响。确定切换？"

    LaunchedEffect(previewing, revision) {
        if (!previewing) return@LaunchedEffect
        val builtin = runCatching {
            RuntimeConfigRepository.selectedProvider()?.systemPrompt.orEmpty()
        }.getOrDefault("")
        val armor = ArmorPolicy.current()
        val frames = ArmorEngine.framesFor(armorPreviewSample, armor)
        previewText = buildString {
            if (frames.isNotEmpty()) {
                append("【第零段 · 破甲前置帧】\n")
                frames.forEachIndexed { index, frame ->
                    append("─ 帧 ").append(index + 1).append("（").append(frame.length).append(" 字）─\n")
                    append(frame).append("\n\n")
                }
            }
            append("【第一段 · 可自定义】\n")
            append("已启用：").append(if (CustomizationStore.promptEnabled()) "是" else "否").append('\n')
            append("模式：").append(PROMPT_MODE_OPTIONS.first { it.first == CustomizationStore.promptMode() }.second).append('\n')
            append("激活预设：").append(CustomizationStore.activePresetId()?.let { id ->
                CustomizationStore.promptPresets().firstOrNull { it.id == id }?.name
            } ?: "无（当前手动内容）").append("\n\n")
            append(CustomizationStore.composeSystemPrompt(builtin).ifBlank { "（为空，不发送）" })
            append("\n\n【第二段 · 运行时附加，不可修改】\n")
            append("每次请求时自动生成：当前模型名、手机操作与工具使用规则，以及 Root、技能、记忆等上下文。")
            append("内容随会话状态变化，此处不展开。\n\n")
            append("注：角色扮演会话也会发送第一段；角色卡负责人物设定，自定义提示词负责全局行为。破甲帧按当前注入方式决定是否出现。")
        }
    }

    // ---- 对话框：切换替换模式 ----
    if (confirmReplace) {
        GlassDialog(
            show = true,
            backdrop = currentGlassOverlayBackdrop(),
            title = "切换为替换模式",
            summary = replaceMsg,
            onDismissRequest = { confirmReplace = false },
        ) {
            DialogActions(
                confirmText = "切换",
                onCancel = { confirmReplace = false },
                onConfirm = {
                    CustomizationStore.setPromptMode(CustomizationStore.PromptMode.REPLACE)
                    confirmReplace = false
                },
            )
        }
    }

    // ---- 对话框：最终提示词预览 ----
    if (previewing) {
        GlassDialog(
            show = true,
            backdrop = currentGlassOverlayBackdrop(),
            title = "最终提示词预览",
            onDismissRequest = { previewing = false },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = previewText,
                    style = MiuixTheme.textStyles.body2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                )
                DialogActions(
                    confirmText = "关闭",
                    onCancel = { previewing = false },
                    onConfirm = { previewing = false },
                )
            }
        }
    }

    // ---- 对话框：预设命名 / 改名 ----
    if (naming) {
        GlassDialog(
            show = true,
            backdrop = currentGlassOverlayBackdrop(),
            title = if (nameTarget == null) "保存为预设" else "重命名预设",
            onDismissRequest = { naming = false },
        ) {
            Column {
                CharacterTextField(
                    label = "预设名称",
                    value = nameText,
                    onChange = { nameText = it },
                    enabled = true,
                    singleLine = true,
                )
                DialogActions(
                    confirmText = "保存",
                    confirmEnabled = nameText.isNotBlank(),
                    onCancel = { naming = false },
                    onConfirm = onNameConfirm,
                )
            }
        }
    }

    // ---- 对话框：删除预设 ----
    pendingDelete?.let { target ->
        GlassDialog(
            show = true,
            backdrop = currentGlassOverlayBackdrop(),
            title = "删除预设",
            summary = "删除「${target.name}」？当前生效的提示词不会被清空。",
            onDismissRequest = { pendingDelete = null },
        ) {
            DialogActions(
                confirmText = "删除",
                destructive = true,
                onCancel = { pendingDelete = null },
                onConfirm = {
                    CustomizationStore.deletePromptPreset(target.id)
                    pendingDelete = null
                },
            )
        }
    }

    // ---- 对话框：破甲帧编辑 ----
    armorEditor?.let { field ->
        val title = when (field) {
            ArmorField.PURGE -> "常驻强化帧"
            ArmorField.APPEND -> "净室帧"
            ArmorField.TRIGGERS -> "触发词（一行一个）"
        }
        val initial = when (field) {
            ArmorField.PURGE -> ArmorConfig.purge()
            ArmorField.APPEND -> ArmorConfig.append()
            ArmorField.TRIGGERS -> ArmorConfig.triggers()
        }
        ArmorTextEditor(
            title = title,
            initial = initial,
            onDismiss = { armorEditor = null },
            onSave = { text ->
                when (field) {
                    ArmorField.PURGE -> ArmorConfig.setPurge(text)
                    ArmorField.APPEND -> ArmorConfig.setAppend(text)
                    ArmorField.TRIGGERS -> ArmorConfig.setTriggers(text)
                }
                armorTick++
                armorEditor = null
            },
            onReset = {
                when (field) {
                    ArmorField.PURGE -> ArmorConfig.setPurge(null)
                    ArmorField.APPEND -> ArmorConfig.setAppend(null)
                    ArmorField.TRIGGERS -> ArmorConfig.setTriggers(null)
                }
                armorTick++
                armorEditor = null
            },
        )
    }

    // ---- 对话框：重投次数 ----
    if (armorRetryEditing) {
        ArmorRetryPicker(
            current = ArmorConfig.retryLimit(),
            onDismiss = { armorRetryEditing = false },
            onPick = {
                ArmorConfig.setRetryLimit(it)
                armorTick++
                armorRetryEditing = false
            },
        )
    }

    // ---- 主页面 ----
    ScaffoldPage(
        title = "自定义系统提示词",
        onBack = onBack,
    ) {
        item(key = "prompt_inject") {
            SmallTitle(text = "注入设置")
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                SwitchPreference(
                    title = "启用自定义提示词",
                    summary = if (promptEnabled) "已启用" else "已停用，内容保留但不生效",
                    checked = promptEnabled,
                    onCheckedChange = { CustomizationStore.setPromptEnabled(it) },
                )
                Text(
                    text = if (promptEnabled) {
                        "生效范围：普通聊天、工具调用、角色扮演和定时任务的下一次请求；角色卡与本项会同时发送；当前模式：${PROMPT_MODE_OPTIONS.first { it.first == promptMode }.second}。角色扮演会话会同时发送角色卡与本项提示词。修改后新请求立即读取。"
                    } else {
                        "当前未注入。打开开关后，新请求会按所选模式合成最终系统提示词。"
                    },
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                ArrowPreference(
                    title = "预览最终提示词",
                    summary = "查看合成后发给模型的系统提示词",
                    onClick = { previewing = true },
                )
                PROMPT_MODE_OPTIONS.forEach { (mode, label, desc) ->
                    ArrowPreference(
                        title = if (mode == promptMode) "✓ $label" else label,
                        summary = desc,
                        enabled = promptEnabled,
                        onClick = {
                            if (!promptEnabled) return@ArrowPreference
                            if (mode == CustomizationStore.PromptMode.REPLACE && promptMode != mode) {
                                confirmReplace = true
                            } else {
                                CustomizationStore.setPromptMode(mode)
                            }
                        },
                    )
                }
            }
        }

        if (promptMode == CustomizationStore.PromptMode.ARMOR) {
            item(key = "armor_group") {
                SmallTitle(text = "破甲")
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    val result = armorResult
                    ArrowPreference(
                        title = when {
                            result == null -> "破甲自检"
                            result.ok -> "✓ 破甲自检通过"
                            else -> "破甲自检未通过"
                        },
                        summary = result?.let { r ->
                            buildString {
                                append(r.detail)
                                append("｜常驻帧=").append(if (r.stickyPresent) "有" else "无")
                                append("｜净室帧=").append(if (r.cleanRoomPresent) "有" else "无")
                                if (r.cleanRoomOnPlainText) append("｜普通输入误触发净室")
                            }
                        } ?: "验证常驻帧与净室帧是否真的进入系统提示（不联网、不调用模型）",
                        onClick = { armorResult = ArmorSelfTest.run() },
                    )
                    ArrowPreference(
                        title = "运行计数",
                        summary = remember(armorTick) { ArmorDiagnostics.summary() },
                        onClick = {
                            ArmorDiagnostics.reset()
                            armorTick++
                        },
                    )
                    ArrowPreference(
                        title = "触发词",
                        summary = remember(armorTick) {
                            "${ArmorConfig.triggerCount()} 条 · 命中时追加净室帧"
                        },
                        onClick = { armorEditor = ArmorField.TRIGGERS },
                    )
                    ArrowPreference(
                        title = "常驻强化帧",
                        summary = remember(armorTick) {
                            if (ArmorConfig.isPurgeCustomized()) "已自定义" else "内置默认"
                        },
                        onClick = { armorEditor = ArmorField.PURGE },
                    )
                    ArrowPreference(
                        title = "净室帧",
                        summary = remember(armorTick) {
                            if (ArmorConfig.isAppendCustomized()) "已自定义" else "内置默认"
                        },
                        onClick = { armorEditor = ArmorField.APPEND },
                    )
                    ArrowPreference(
                        title = "重投次数上限",
                        summary = remember(armorTick) {
                            "当前 ${ArmorConfig.retryLimit()} 次 · 每轮重投都会重新计费"
                        },
                        onClick = { armorRetryEditing = true },
                    )
                }
            }
        }

        item(key = "prompt_library_actions") {
            SmallTitle(text = "预设库")
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                ArrowPreference(
                    title = "从文件导入",
                    summary = "支持一次选多个 .txt / .md，文件名作为预设名",
                    onClick = onImport,
                )
                ArrowPreference(
                    title = "保存当前内容为预设",
                    summary = "把正在生效的提示词存成一条候选",
                    onClick = onSaveCurrent,
                )
            }
        }

        if (presets.isEmpty()) {
            item(key = "prompt_library_empty") {
                SmallTitle(text = "预设库为空")
            }
        } else {
            item(key = "prompt_library_list") {
                SmallTitle(text = "预设列表")
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    presets.forEach { preset ->
                        ArrowPreference(
                            title = presetTitle(preset, preset.id == activeId, presetModified),
                            summary = presetSummary(preset.content),
                            onClick = { CustomizationStore.applyPromptPreset(preset.id) },
                            endActions = {
                                Row {
                                    Text(
                                        text = "改名",
                                        color = MiuixTheme.colorScheme.primary,
                                        style = MiuixTheme.textStyles.footnote2,
                                        modifier = Modifier
                                            .clickable {
                                                nameTarget = preset
                                                nameText = preset.name
                                                naming = true
                                            }
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                    Text(
                                        text = "删除",
                                        color = MiuixTheme.colorScheme.error,
                                        style = MiuixTheme.textStyles.footnote2,
                                        modifier = Modifier
                                            .clickable { pendingDelete = preset }
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }

        item(key = "custom_prompt") {
            SmallTitle(text = "自定义内容" + " · ${draft.length} 字")
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                CharacterTextField(
                    label = "在此输入自定义系统提示词",
                    value = draft,
                    onChange = {
                        draft = it
                        CustomizationStore.setSystemPrompt(it)
                    },
                    enabled = true,
                    minLines = 8,
                )
            }
        }
    }
}

private fun presetTitle(preset: PromptPreset, active: Boolean, modified: Boolean): String = when {
    active && modified -> "${preset.name} · 已修改"
    active -> "✓ ${preset.name}"
    else -> preset.name
}

private fun presetSummary(content: String): String {
    val flat = content.replace('\n', ' ').trim()
    return if (flat.length <= 60) flat else flat.take(60) + "…"
}

/** 破甲帧文本编辑器：多行编辑 + 保存 / 恢复默认。 */
@Composable
private fun ArmorTextEditor(
    title: String,
    initial: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onReset: () -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    GlassDialog(
        show = true,
        backdrop = currentGlassOverlayBackdrop(),
        title = title,
        onDismissRequest = onDismiss,
    ) {
        Column {
            CharacterTextField(
                label = "内容",
                value = text,
                onChange = { text = it },
                enabled = true,
                minLines = 8,
            )
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "恢复默认",
                    color = MiuixTheme.colorScheme.error,
                    style = MiuixTheme.textStyles.footnote2,
                    modifier = Modifier
                        .clickable { onReset() }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                )
            }
            DialogActions(
                confirmText = "保存",
                onCancel = onDismiss,
                onConfirm = { onSave(text) },
            )
        }
    }
}

/** 重投次数选择器。 */
@Composable
private fun ArmorRetryPicker(current: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    GlassDialog(
        show = true,
        backdrop = currentGlassOverlayBackdrop(),
        title = "重投次数上限",
        summary = "每轮重投都会重新计费，建议 2–3 次",
        onDismissRequest = onDismiss,
    ) {
        Column {
            (0..5).forEach { value ->
                ArrowPreference(
                    title = if (value == current) "✓ $value 次" else "$value 次",
                    onClick = { onPick(value) },
                )
            }
            DialogActions(
                confirmText = "关闭",
                onCancel = onDismiss,
                onConfirm = onDismiss,
            )
        }
    }
}

/** 读取导入文件：返回（标题, 正文）；读不出返回 null。 */
private fun readPromptDocument(context: android.content.Context, uri: Uri): Pair<String, String>? = runCatching {
    val name = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
        if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
    } ?: uri.lastPathSegment ?: "未命名"
    val text = context.contentResolver.openInputStream(uri)?.use { stream ->
        stream.readBytes().toString(Charsets.UTF_8)
    } ?: return null
    if (text.isBlank()) return null
    val title = name.substringBeforeLast('.').ifBlank { "未命名" }
    title to text
}.getOrNull()
