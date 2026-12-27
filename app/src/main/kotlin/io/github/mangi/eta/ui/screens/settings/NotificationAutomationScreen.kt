package io.github.mangi.eta.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.agent.device.AgentNotificationHistoryService
import io.github.mangi.eta.agent.device.NotificationTriggerLogEntry
import io.github.mangi.eta.agent.device.NotificationTriggerLogStore
import io.github.mangi.eta.agent.device.NotificationTriggerRule
import io.github.mangi.eta.agent.device.NotificationTriggerStore
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SettingsTextField
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 通知触发自动化：收到匹配规则的通知时，把「通知摘要 + 动作指令」提交给 agent 浮层。
 *
 * 规则保存在 SharedPreferences（JSON 数组），条目预期个位数，不引入数据库。
 * 匹配条件是「且」关系：包名、标题关键词、内容关键词都命中才触发。
 */
@Composable
internal fun NotificationAutomationScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var rules by remember { mutableStateOf(NotificationTriggerStore.load(context)) }
    var revision by remember { mutableIntStateOf(0) }
    var showEditor by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<NotificationTriggerRule?>(null) }
    var triggerLog by remember { mutableStateOf(NotificationTriggerLogStore.load(context)) }
    var showTriggerLog by remember { mutableStateOf(false) }
    val listenerEnabled = remember(revision) { AgentNotificationHistoryService.isEnabled(context) }

    fun update(next: List<NotificationTriggerRule>) {
        NotificationTriggerStore.save(context, next)
        rules = next
        revision++
    }

    ScaffoldPage(title = "通知触发自动化", onBack = onBack) {
        item(key = "automation_status") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(top = 12.dp, bottom = 12.dp),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = if (listenerEnabled) {
                            "通知监听已开启。命中规则的通知会自动转成动作指令，交给助手浮层执行。"
                        } else {
                            "通知监听未开启：请先在系统「通知使用权」里允许 Eta，否则规则不会触发。"
                        },
                        style = MiuixTheme.textStyles.body2,
                        color = if (listenerEnabled) {
                            MiuixTheme.colorScheme.onSurfaceVariantSummary
                        } else {
                            MiuixTheme.colorScheme.error
                        },
                    )
                }
            }
        }

        item(key = "automation_rules_title") {
            SmallTitle(text = "规则 · ${rules.count { it.enabled }} / ${rules.size} 启用")
        }
        item(key = "automation_rules") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                if (rules.isEmpty()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "还没有规则，点下方「添加规则」创建。",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
                rules.forEach { rule ->
                    SwitchPreference(
                        title = rule.name,
                        summary = ruleConditionText(rule) + "\n动作：" + rule.actionPrompt,
                        checked = rule.enabled,
                        onCheckedChange = { enabled ->
                            update(
                                rules.map {
                                    if (it.id == rule.id) it.copy(enabled = enabled) else it
                                },
                            )
                        },
                    )
                    ArrowPreference(
                        title = "删除「${rule.name}」",
                        onClick = { pendingDelete = rule },
                    )
                }
                ArrowPreference(
                    title = "添加规则",
                    summary = "包名、标题、内容三个条件全部命中才触发",
                    onClick = { showEditor = true },
                )
            }
        }

        item(key = "automation_log_title") {
            SmallTitle(text = "触发记录")
        }
        item(key = "automation_log") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                ArrowPreference(
                    title = if (triggerLog.isEmpty()) "还没有触发过" else "最近 ${triggerLog.size} 条触发记录",
                    summary = "只记录触发事实，执行结果看对应会话",
                    onClick = {
                        triggerLog = NotificationTriggerLogStore.load(context)
                        showTriggerLog = true
                    },
                )
            }
        }
    }

    if (showEditor) {
        RuleEditorDialog(
            onDismiss = { showEditor = false },
            onSaved = { rule ->
                update(rules + rule)
                showEditor = false
            },
        )
    }

    if (showTriggerLog) {
        GlassDialog(
            show = true,
            backdrop = currentGlassOverlayBackdrop(),
            title = "触发记录",
            summary = if (triggerLog.isEmpty()) {
                "还没有触发记录。规则命中并提交动作时，会在这里留下时间、来源与通知摘要。"
            } else {
                "共 ${triggerLog.size} 条；只记录触发事实，执行结果请看对应会话。"
            },
            onDismissRequest = { showTriggerLog = false },
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                triggerLog.take(20).forEach { entry ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = entry.ruleName.ifBlank { "（未命名规则）" },
                                style = MiuixTheme.textStyles.body1,
                            )
                            Text(
                                text = triggerLogSummary(entry),
                                style = MiuixTheme.textStyles.footnote2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
                if (triggerLog.isNotEmpty()) {
                    ArrowPreference(
                        title = "清空记录",
                        onClick = {
                            NotificationTriggerLogStore.clear(context)
                            triggerLog = emptyList()
                        },
                    )
                }
            }
            DialogActions(
                confirmText = "关闭",
                onCancel = { showTriggerLog = false },
                onConfirm = { showTriggerLog = false },
            )
        }
    }

    pendingDelete?.let { rule ->
        GlassDialog(
            show = true,
            backdrop = currentGlassOverlayBackdrop(),
            title = "删除规则「${rule.name}」？",
            summary = "删除后，匹配该规则的通知将不再触发自动化。",
            onDismissRequest = { pendingDelete = null },
        ) {
            DialogActions(
                confirmText = "删除",
                destructive = true,
                onCancel = { pendingDelete = null },
                onConfirm = {
                    update(rules.filterNot { it.id == rule.id })
                    pendingDelete = null
                },
            )
        }
    }
}

/** 触发记录的单行摘要：时间 · 来源 · 标题/正文摘要。 */
private fun triggerLogSummary(entry: NotificationTriggerLogEntry): String {
    val stamp = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(entry.at))
    val brief = listOf(entry.title, entry.text).filter { it.isNotBlank() }.joinToString(" ")
    return listOf(stamp, entry.packageName, brief.take(40))
        .filter { it.isNotBlank() }
        .joinToString(" · ")
}

/** 把规则的三个匹配条件拼成一行可读描述。 */
private fun ruleConditionText(rule: NotificationTriggerRule): String = buildString {
    append("包名：")
    append(rule.packageName.ifBlank { "任意" })
    if (rule.titleKeyword.isNotBlank()) {
        append(" · 标题含「")
        append(rule.titleKeyword)
        append("」")
    }
    if (rule.textKeyword.isNotBlank()) {
        append(" · 内容含「")
        append(rule.textKeyword)
        append("」")
    }
}

@Composable
private fun RuleEditorDialog(onDismiss: () -> Unit, onSaved: (NotificationTriggerRule) -> Unit) {
    var name by remember { mutableStateOf("") }
    var packageName by remember { mutableStateOf("") }
    var titleKeyword by remember { mutableStateOf("") }
    var textKeyword by remember { mutableStateOf("") }
    var actionPrompt by remember { mutableStateOf("") }

    GlassDialog(
        show = true,
        backdrop = currentGlassOverlayBackdrop(),
        title = "添加通知触发规则",
        summary = "三个匹配条件是「且」关系：全部命中才触发。触发时通知的包名、标题、内容会附在指令前交给 agent。",
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SettingsTextField(
                label = "规则名称",
                value = name,
                onChange = { name = it },
            )
            SettingsTextField(
                label = "来源包名（留空 = 任意）",
                value = packageName,
                onChange = { packageName = it },
            )
            SettingsTextField(
                label = "标题关键词（留空 = 不限）",
                value = titleKeyword,
                onChange = { titleKeyword = it },
            )
            SettingsTextField(
                label = "内容关键词（留空 = 不限）",
                value = textKeyword,
                onChange = { textKeyword = it },
            )
            SettingsTextField(
                label = "动作指令（交给 agent 的 prompt）",
                value = actionPrompt,
                singleLine = false,
                onChange = { actionPrompt = it },
            )
        }
        DialogActions(
            confirmText = "保存",
            confirmEnabled = name.isNotBlank() && actionPrompt.isNotBlank(),
            onCancel = onDismiss,
            onConfirm = {
                onSaved(
                    NotificationTriggerRule(
                        id = UUID.randomUUID().toString(),
                        name = name.trim(),
                        packageName = packageName.trim(),
                        titleKeyword = titleKeyword.trim(),
                        textKeyword = textKeyword.trim(),
                        actionPrompt = actionPrompt.trim(),
                    ),
                )
            },
        )
    }
}
