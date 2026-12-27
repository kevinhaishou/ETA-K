package io.github.mangi.eta.ui.screens.subagent

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.agent.subagent.SubagentProfile
import io.github.mangi.eta.agent.subagent.SubagentProfileCatalog
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.SettingsTextField
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 子智能体 Profile 管理：内置 explore / coder / plan 只读展示，自定义 Profile 存在
 * 工作区 `agents/<name>.md`，可新建与删除。
 *
 * 执行侧通过 `subagent` 工具的 `profile` 参数选择具体 Profile：系统提示取正文，
 * 工具白名单取 `tools` 字段；只读 Profile 会强制 readonly 沙箱。
 */
@Composable
internal fun SubagentProfileBlock() {
    var revision by remember { mutableIntStateOf(0) }
    val profiles = remember(revision) { SubagentProfileCatalog.listAll() }
    var editorOpen by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<SubagentProfile?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    SmallTitle("Profile · ${profiles.size} 个")
    Card(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp),
    ) {
        profiles.forEach { profile ->
            ArrowPreference(
                title = if (profile.builtin) "${profile.name}（内置）" else profile.name,
                summary = buildString {
                    append(profile.localizedSummary())
                    if (!profile.allowWriteFilesAndTerminal) append("\n只读")
                    if (profile.filePath != null) append("\n").append(profile.filePath)
                },
                enabled = !profile.builtin,
                onClick = {
                    if (!profile.builtin) pendingDelete = profile
                },
            )
        }
        ArrowPreference(
            title = "新建自定义 Profile",
            summary = "写入工作区 agents/<name>.md，可指定工具白名单",
            onClick = { editorOpen = true },
        )
    }
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(
            text = "在对话里让模型调用 subagent 时传入 profile=<名称> 即可按该 Profile 执行；" +
                "内置 explore / plan 强制只读，coder 允许文件与终端写入。",
            style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }

    if (editorOpen) {
        ProfileEditorDialog(
            onDismiss = { editorOpen = false },
            onSaved = { result ->
                editorOpen = false
                notice = result
                revision++
            },
        )
    }

    notice?.let { message ->
        GlassDialog(
            show = true,
            backdrop = currentGlassOverlayBackdrop(),
            title = "Profile",
            summary = message,
            onDismissRequest = { notice = null },
        ) {
            DialogActions(
                confirmText = "知道了",
                onCancel = { notice = null },
                onConfirm = { notice = null },
            )
        }
    }

    pendingDelete?.let { profile ->
        GlassDialog(
            show = true,
            backdrop = currentGlassOverlayBackdrop(),
            title = "删除 Profile「${profile.name}」？",
            summary = "将删除工作区里的 ${profile.filePath ?: "agents/${profile.name}.md"}，内置 Profile 不受影响。",
            onDismissRequest = { pendingDelete = null },
        ) {
            DialogActions(
                confirmText = "删除",
                destructive = true,
                onCancel = { pendingDelete = null },
                onConfirm = {
                    val removed = SubagentProfileCatalog.deleteCustomProfile(profile.name)
                    notice = if (removed) "已删除「${profile.name}」" else "删除失败：文件不存在或不是普通文件"
                    pendingDelete = null
                    revision++
                },
            )
        }
    }
}

@Composable
private fun ProfileEditorDialog(
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var whenToUse by remember { mutableStateOf("") }
    var tools by remember { mutableStateOf("") }
    var disallowedTools by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var overrideBuiltin by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    GlassDialog(
        show = true,
        backdrop = currentGlassOverlayBackdrop(),
        title = "新建 Subagent Profile",
        summary = "名称必须是 2~48 位 kebab-case；留空 tools 表示允许全部非禁止工具。",
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SettingsTextField(label = "名称（如 bill-analyzer）", value = name, onChange = { name = it })
            SettingsTextField(label = "一句话描述", value = description, onChange = { description = it })
            SettingsTextField(label = "适用场景（可选）", value = whenToUse, onChange = { whenToUse = it })
            SettingsTextField(
                label = "允许工具（逗号分隔，可留空）",
                value = tools,
                singleLine = false,
                onChange = { tools = it },
            )
            SettingsTextField(
                label = "禁用工具（逗号分隔，可留空）",
                value = disallowedTools,
                singleLine = false,
                onChange = { disallowedTools = it },
            )
            SettingsTextField(
                label = "角色提示词正文",
                value = prompt,
                singleLine = false,
                onChange = { prompt = it },
            )
            ArrowPreference(
                title = if (overrideBuiltin) "✓ 允许覆盖同名内置 Profile" else "允许覆盖同名内置 Profile",
                summary = "默认关闭；关闭时同名于 explore / coder / plan 会被拒绝",
                onClick = { overrideBuiltin = !overrideBuiltin },
            )
            error?.let { message ->
                Text(
                    text = message,
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.error,
                )
            }
        }
        DialogActions(
            confirmText = "保存",
            confirmEnabled = name.isNotBlank() && description.isNotBlank() && prompt.isNotBlank(),
            onCancel = onDismiss,
            onConfirm = {
                runCatching {
                    SubagentProfileCatalog.saveCustomProfile(
                        name = name,
                        description = description,
                        prompt = prompt,
                        whenToUse = whenToUse,
                        tools = splitToolList(tools),
                        disallowedTools = splitToolList(disallowedTools),
                        overrideBuiltin = overrideBuiltin,
                    )
                }.onSuccess { saved ->
                    onSaved("已保存「${saved.name}」→ ${saved.filePath ?: "agents/${saved.name}.md"}")
                }.onFailure { throwable ->
                    error = throwable.message ?: "保存失败"
                }
            },
        )
    }
}

private fun splitToolList(raw: String): List<String> =
    raw.split(',', '\n', ' ')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
