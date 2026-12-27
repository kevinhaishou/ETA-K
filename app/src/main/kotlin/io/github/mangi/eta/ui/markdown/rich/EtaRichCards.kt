package io.github.mangi.eta.ui.markdown.rich

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.ui.components.chat.rememberNetworkImage
import io.github.mangi.eta.ui.markdown.MarkdownStyle
import io.github.mangi.eta.ui.markdown.rich.ImageGalleryLayout.Stack
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.graphics.SolidColor
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.TextButton

/**
 * eta-chart 图表卡片：按 kind 分派到已有柱状/折线/环形组件，这里只补外层卡片与标题。
 */
@Composable
internal fun EtaChartCard(
    spec: ChartBlockSpec,
    style: MarkdownStyle,
    modifier: Modifier = Modifier,
) {
    RichCard(modifier) {
        Header(spec.title, spec.subtitle, spec.unit)
        when (spec.kind) {
            ChartKind.Bar -> EtaBarChart(spec, style)
            ChartKind.Line -> EtaLineChart(spec, style)
            ChartKind.Donut -> EtaDonutChart(spec, style)
        }
    }
}

/**
 * eta-task 任务进度卡片：整体状态 + 进度条 + 分步清单。
 *
 * 每步用小圆点表示状态：完成绿色、进行中主色、失败红色、待办灰色。
 */
@Composable
internal fun EtaTaskStatusCard(
    spec: TaskStatusSpec,
    modifier: Modifier = Modifier,
) {
    RichCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StateDot(spec.status)
            Text(
                text = spec.title,
                style = MiuixTheme.textStyles.title2,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stateLabel(spec.status),
                style = MiuixTheme.textStyles.footnote1,
                color = stateColor(spec.status),
            )
        }
        spec.summary?.takeIf { it.isNotBlank() }?.let {
            Text(
                text = it,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        val progress = spec.progress?.takeIf { it.isFinite() }
        if (progress != null) {
            val clamped = progress.coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 6.dp, max = 6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MiuixTheme.colorScheme.surface),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(clamped)
                        .heightIn(min = 6.dp, max = 6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(stateColor(spec.status)),
                )
            }
        }
        if (spec.steps.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                spec.steps.forEach { step ->
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StateDot(step.state, small = true)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = step.title,
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            step.detail?.takeIf { it.isNotBlank() }?.let {
                                Text(
                                    text = it,
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * eta-doc 文档卡片：标题、类型徽标、正文预览，以及明确标记为可编辑文档的本地副本编辑。
 *
 * 编辑结果只写入本机 `eta_document_edits`，不回写原始消息或远端来源；未标记 editable
 * 的文档保持只读，避免制造源文档已同步更新的假象。
 */
@Composable
internal fun EtaDocumentCard(
    spec: DocumentBlockSpec,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val key = remember(spec) {
        java.security.MessageDigest.getInstance("SHA-256")
            .digest("${spec.id.orEmpty()}\u0000${spec.title}\u0000${spec.content}".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
    val prefs = remember(context) { context.getSharedPreferences("eta_document_edits", 0) }
    var saved by remember(key) { mutableStateOf(spec.content) }
    var draft by rememberSaveable(key) { mutableStateOf(spec.content) }
    var editing by rememberSaveable(key) { mutableStateOf(false) }
    var loaded by remember(key) { mutableStateOf(false) }
    var saving by remember(key) { mutableStateOf(false) }
    var feedback by remember(key) { mutableStateOf<String?>(null) }
    LaunchedEffect(key) {
        val restored = withContext(Dispatchers.IO) { prefs.getString(key, null) } ?: spec.content
        saved = restored
        if (!editing) draft = restored
        loaded = true
    }
    RichCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = spec.title,
                style = MiuixTheme.textStyles.title2,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = documentKindLabel(spec.kind),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(MiuixTheme.colorScheme.surface)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        spec.summary?.takeIf { it.isNotBlank() }?.let {
            Text(
                text = it,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        if (editing) {
            RichTextInput(
                value = draft,
                placeholder = "文档正文",
                multiline = true,
                onChange = { if (!saving) draft = it },
            )
        } else Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MiuixTheme.colorScheme.surface)
                .padding(12.dp)
                .verticalScrollCompat(),
        ) {
            Text(
                text = saved,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurface,
            )
        }
        Text(
            text = "${if (editing) draft.length else saved.length} 字" +
                if (editing && draft != saved) " · 未保存" else if (saved != spec.content) " · 本地副本" else "",
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        if (spec.editable && loaded) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    text = if (saving) "保存中…" else if (editing) "保存到本地" else "编辑",
                    enabled = !saving,
                    onClick = {
                        if (!editing) {
                            draft = saved
                            editing = true
                            feedback = null
                        } else {
                            val snapshot = draft
                            saving = true
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    runCatching { prefs.edit().putString(key, snapshot).commit() }.getOrDefault(false)
                                }
                                saving = false
                                if (ok) {
                                    saved = snapshot
                                    editing = false
                                    feedback = "已保存本地副本，原消息保持不变"
                                } else feedback = "保存失败，编辑内容仍保留"
                            }
                        }
                    },
                )
                if (editing) TextButton(
                    text = "取消",
                    enabled = !saving,
                    onClick = { draft = saved; editing = false; feedback = null },
                )
            }
        }
        feedback?.let {
            Text(text = it, style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

/** eta-list：行列表卡片，可带副标题、右侧尾部与语义色。 */
@Composable
internal fun EtaListCard(
    spec: ListBlockSpec,
    modifier: Modifier = Modifier,
) {
    RichCard(modifier) {
        spec.title?.takeIf { it.isNotBlank() }?.let {
            Text(
                text = it,
                style = MiuixTheme.textStyles.title2,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
            )
        }
        spec.rows.forEachIndexed { index, row ->
            if (index > 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 2.dp)
                        .heightIn(min = 0.6.dp, max = 0.6.dp)
                        .background(MiuixTheme.colorScheme.outline.copy(alpha = 0.22f)),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = row.title,
                        style = MiuixTheme.textStyles.body1,
                        color = rowToneColor(row.tone),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    row.subtitle?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            text = it,
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 1.dp),
                        )
                    }
                }
                row.trailing?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        text = it,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        modifier = Modifier.padding(start = 10.dp),
                    )
                }
            }
        }
    }
}

/** eta-kv：标签左、值右，值过长换行右对齐。 */
@Composable
internal fun EtaKeyValueCard(
    spec: KeyValueBlockSpec,
    modifier: Modifier = Modifier,
) {
    RichCard(modifier) {
        spec.title?.takeIf { it.isNotBlank() }?.let {
            Text(
                text = it,
                style = MiuixTheme.textStyles.title2,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
            )
        }
        spec.entries.forEach { entry ->
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Text(
                    text = entry.label,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(end = 12.dp),
                )
                Text(
                    text = entry.value,
                    style = MiuixTheme.textStyles.body2,
                    color = rowToneColor(entry.tone),
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** eta-table：表头加粗带底，行间细分隔线，首列左对齐其余左对齐铺满。 */
@Composable
internal fun EtaTableCard(
    spec: TableBlockSpec,
    modifier: Modifier = Modifier,
) {
    RichCard(modifier) {
        spec.title?.takeIf { it.isNotBlank() }?.let {
            Text(
                text = it,
                style = MiuixTheme.textStyles.title2,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(MiuixTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 8.dp, vertical = 7.dp),
        ) {
            spec.columns.forEach { column ->
                Text(
                    text = column,
                    style = MiuixTheme.textStyles.footnote1,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        spec.rows.forEachIndexed { index, cells ->
            if (index > 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 0.5.dp, max = 0.5.dp)
                        .background(MiuixTheme.colorScheme.outline.copy(alpha = 0.18f)),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                cells.forEach { cell ->
                    Text(
                        text = cell,
                        style = MiuixTheme.textStyles.footnote2,
                        color = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/** 卡片内的语义色：沿用插件面板的 tonal 约定，未知值退回正文色。 */
@Composable
private fun rowToneColor(tone: String?): Color = when (tone?.trim()?.lowercase()) {
    "good", "success", "positive", "green" -> Color(0xFF35A96A)
    "warn", "warning", "yellow", "orange" -> Color(0xFFB27A00)
    "bad", "danger", "error", "red" -> Color(0xFFC24545)
    "info", "primary", "blue" -> MiuixTheme.colorScheme.primary
    "muted", "secondary", "gray", "grey" -> MiuixTheme.colorScheme.onSurfaceVariantSummary
    else -> MiuixTheme.colorScheme.onSurface
}

/**
 * eta-ui 声明式表单卡片。
 *
 * 有提交通道（[LocalInteractiveUiSubmitter] 非空）时是可填写的真表单：单选、多选、
 * 分段、滑块、文本输入都能取值，提交后把字段拼成一条用户消息发给模型。
 * 没有提交通道时（历史回放、助手悬浮窗）降级为只读预览并明确标注，避免用户
 * 以为点了会生效。
 */
@Composable
internal fun EtaInteractiveUiCard(
    spec: InteractiveUiSpec,
    modifier: Modifier = Modifier,
) {
    val submitter = LocalInteractiveUiSubmitter.current
    val interactive = submitter != null
    // 每个控件一份草稿：多选存 \u0000 分隔串，滑块存数值字符串，其余存原值。
    val drafts = remember(spec) {
        mutableStateMapOf<String, String>().apply {
            spec.controls.forEach { control ->
                when (control.kind) {
                    UiControlKind.Checkbox -> put(control.id, control.defaultValues.joinToString(SEP))
                    UiControlKind.Slider -> put(
                        control.id,
                        (control.defaultValue?.toFloatOrNull() ?: control.min).toString(),
                    )
                    else -> put(control.id, control.defaultValue.orEmpty())
                }
            }
        }
    }
    var submitted by remember(spec) { mutableStateOf(false) }

    RichCard(modifier) {
        Header(spec.title, spec.description, null)
        spec.controls.forEach { control ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MiuixTheme.colorScheme.surface)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = control.label,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    if (control.required) {
                        Text(
                            text = "必填",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.error,
                        )
                    }
                }
                control.description?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        text = it,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                if (!interactive) {
                    PreviewControlBody(control)
                } else when (control.kind) {
                    UiControlKind.Radio, UiControlKind.Segmented -> ChoiceRow(
                        control = control,
                        multi = false,
                        selected = drafts[control.id].orEmpty(),
                        onToggle = { value -> drafts[control.id] = value },
                    )
                    UiControlKind.Checkbox -> ChoiceRow(
                        control = control,
                        multi = true,
                        selected = drafts[control.id].orEmpty(),
                        onToggle = { value ->
                            val current = drafts[control.id].orEmpty()
                                .split(SEP)
                                .filter { it.isNotEmpty() }
                                .toMutableSet()
                            if (!current.add(value)) current.remove(value)
                            drafts[control.id] = current.joinToString(SEP)
                        },
                    )
                    UiControlKind.Slider -> {
                        val value = drafts[control.id]?.toFloatOrNull() ?: control.min
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Slider(
                                value = value.coerceIn(control.min, control.max),
                                onValueChange = { drafts[control.id] = it.toString() },
                                valueRange = control.min..control.max,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = formatControlValue(value, control),
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 10.dp),
                            )
                        }
                    }
                    UiControlKind.TextInput -> RichTextInput(
                        value = drafts[control.id].orEmpty(),
                        placeholder = control.placeholder.orEmpty(),
                        multiline = control.multiline,
                        onChange = { drafts[control.id] = it },
                    )
                    UiControlKind.Link -> Text(
                        text = control.buttonText ?: control.url.orEmpty(),
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.primary,
                    )
                }
            }
        }

        if (!interactive) {
            Text(
                text = "仅预览：该表单在当前场景不支持提交",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        } else {
        // 必填项为空时禁用提交，并把缺哪几项写出来，而不是让按钮静默点不动。
        val missing = spec.controls.filter { control ->
            control.required && drafts[control.id].orEmpty().replace(SEP, "").isBlank()
        }
        TextButton(
            text = if (submitted) "已发送" else (spec.submitLabel?.takeIf { it.isNotBlank() } ?: "提交"),
            onClick = {
                if (missing.isNotEmpty() || submitted) return@TextButton
                val fields = spec.controls.mapNotNull { control ->
                    val raw = drafts[control.id].orEmpty()
                    val text = when (control.kind) {
                        UiControlKind.Checkbox -> raw.split(SEP)
                            .filter { it.isNotEmpty() }
                            .joinToString("、") { value -> control.labelFor(value) }
                            .takeIf { it.isNotBlank() }
                        UiControlKind.Radio, UiControlKind.Segmented ->
                            control.labelFor(raw).takeIf { it.isNotBlank() }
                        UiControlKind.Slider -> formatControlValue(raw.toFloatOrNull() ?: control.min, control)
                        UiControlKind.Link -> null
                        UiControlKind.TextInput -> raw.trim().takeIf { it.isNotBlank() }
                    } ?: return@mapNotNull null
                    InteractiveUiPayload.Field(label = control.label, value = text)
                }
                submitter?.submit(
                    InteractiveUiPayload(formId = spec.id, title = spec.title, fields = fields, text = ""),
                )
                submitted = true
            },
            enabled = missing.isEmpty() && !submitted,
            modifier = Modifier.fillMaxWidth(),
        )
        if (missing.isNotEmpty()) {
            Text(
                text = "还需填写：" + missing.joinToString("、") { it.label },
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.error,
            )
        }
        }
    }
}

private const val SEP = "\u0000"

/** 只读态：把控件语义压成一行说明。 */
@Composable
private fun PreviewControlBody(control: UiControlSpec) {
    val text = when {
        control.options.isNotEmpty() -> control.options.joinToString(" / ") { it.label }
        control.kind == UiControlKind.Slider ->
            "${control.min} – ${control.max}" + (control.unit?.let { " $it" } ?: "")
        control.defaultValue != null -> control.defaultValue
        else -> control.placeholder.orEmpty()
    }
    if (text.isNotBlank()) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun ChoiceRow(
    control: UiControlSpec,
    multi: Boolean,
    selected: String,
    onToggle: (String) -> Unit,
) {
    val current = if (multi) {
        selected.split(SEP).filter { it.isNotEmpty() }.toSet()
    } else {
        setOf(selected)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        control.options.forEach { option ->
            val checked = option.value in current
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onToggle(option.value) }
                    .padding(vertical = 6.dp, horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(if (multi) RoundedCornerShape(5.dp) else CircleShape)
                        .background(
                            if (checked) {
                                MiuixTheme.colorScheme.primary
                            } else {
                                MiuixTheme.colorScheme.surfaceContainerHigh
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(MiuixTheme.colorScheme.onPrimary),
                        )
                    }
                }
                Column(modifier = Modifier.padding(start = 8.dp)) {
                    Text(
                        text = option.label,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    option.description?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            text = it,
                            style = MiuixTheme.textStyles.footnote2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RichTextInput(
    value: String,
    placeholder: String,
    multiline: Boolean,
    onChange: (String) -> Unit,
) {
    var draft by remember(value) { mutableStateOf(value) }
    BasicTextField(
        value = draft,
        onValueChange = {
            draft = it
            onChange(it)
        },
        textStyle = MiuixTheme.textStyles.body2.copy(color = MiuixTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
        minLines = if (multiline) 3 else 1,
        maxLines = if (multiline) 8 else 1,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        decorationBox = { inner ->
            Box {
                if (draft.isEmpty() && placeholder.isNotEmpty()) {
                    Text(
                        text = placeholder,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                inner()
            }
        },
    )
}

/** 选项值 → 展示文案；找不到时原样返回，保住插件自定义值。 */
private fun UiControlSpec.labelFor(value: String): String =
    options.firstOrNull { it.value == value }?.label ?: value

private fun formatControlValue(value: Float, control: UiControlSpec): String {
    val rounded = if (control.step >= 1f) {
        value.toInt().toString()
    } else {
        String.format(java.util.Locale.US, "%.1f", value)
    }
    return rounded + (control.unit?.let { " $it" } ?: "")
}

@Composable
private fun RichCard(modifier: Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MiuixTheme.colorScheme.surfaceContainerHigh)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
private fun Header(title: String?, subtitle: String?, unit: String?) {
    if (title.isNullOrBlank() && subtitle.isNullOrBlank() && unit.isNullOrBlank()) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.title2,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (!unit.isNullOrBlank()) {
            Text(
                text = unit,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
    if (!subtitle.isNullOrBlank()) {
        Text(
            text = subtitle,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun StateDot(state: TaskStepState, small: Boolean = false) {
    Box(
        modifier = Modifier
            .padding(top = if (small) 6.dp else 2.dp)
            .size(if (small) 7.dp else 10.dp)
            .clip(CircleShape)
            .background(stateColor(state)),
    )
}

@Composable
private fun stateColor(state: TaskStepState): Color = when (state) {
    TaskStepState.Pending -> MiuixTheme.colorScheme.onSurfaceVariantSummary
    TaskStepState.Running -> MiuixTheme.colorScheme.primary
    TaskStepState.Completed -> Color(0xFF2E9E4F)
    TaskStepState.Failed -> MiuixTheme.colorScheme.error
}

private fun stateLabel(state: TaskStepState): String = when (state) {
    TaskStepState.Pending -> "待开始"
    TaskStepState.Running -> "进行中"
    TaskStepState.Completed -> "已完成"
    TaskStepState.Failed -> "失败"
}

private fun documentKindLabel(kind: DocumentBlockKind): String = when (kind) {
    DocumentBlockKind.Article -> "文章"
    DocumentBlockKind.Email -> "邮件"
    DocumentBlockKind.Outline -> "大纲"
    DocumentBlockKind.Notes -> "笔记"
    DocumentBlockKind.CodeDoc -> "技术文档"
    DocumentBlockKind.Generic -> "文档"
}

private fun formatDuration(seconds: Int): String {
    val m = seconds / 60
    val s = seconds % 60
    return if (m >= 60) {
        "%d:%02d:%02d".format(m / 60, m % 60, s)
    } else {
        "%d:%02d".format(m, s)
    }
}

/** 文档正文可滚动：数量很小，直接用 rememberScrollState 包一层。 */
@Composable
private fun Modifier.verticalScrollCompat(): Modifier =
    this.then(Modifier.verticalScroll(rememberScrollState()))
