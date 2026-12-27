package io.github.mangi.eta.ui.screens.settings

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.agent.planning.SplitPlanConfig
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.ui.components.ScaffoldPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 分工模式设置：让另一个（通常更便宜的）模型先出执行方案，主模型照方案执行。
 *
 * 规划模型只吃用户诉求与少量上下文、不挂任何工具，产出的方案以
 * `<planner_notes>` 包裹成一条 user 消息注入，不污染系统提示缓存前缀。
 * 同一会话只规划一次，避免重复计费。
 */
@Composable
internal fun SplitPlanningScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(SplitPlanConfig.enabled()) }
    var isolateEnabled by remember { mutableStateOf(SplitPlanConfig.isolateExecutor()) }
    var revision by remember { mutableIntStateOf(0) }
    var providers by remember { mutableStateOf(ProviderRepository.cachedProviders()) }
    var picking by remember { mutableStateOf(false) }

    LaunchedEffect(revision) {
        providers = withContext(Dispatchers.IO) {
            runCatching {
                ProviderRepository.ensureBuiltInsMerged()
                ProviderRepository.allProviders()
            }.getOrDefault(providers)
        }
    }

    val plannerProviderId = remember(revision) { SplitPlanConfig.plannerProviderId() }
    val plannerModelId = remember(revision) { SplitPlanConfig.plannerModelId() }
    val plannerLabel = remember(revision, providers) {
        val provider = providers.find { it.id == plannerProviderId }
        val model = provider?.models?.find { it.id == plannerModelId }
        if (provider != null && model != null) {
            "${provider.name} / ${model.displayName.ifBlank { model.modelId }}"
        } else {
            "未选择"
        }
    }

    ScaffoldPage(title = "分工模式", onBack = onBack) {
        item(key = "split_intro") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(top = 12.dp, bottom = 12.dp),
            ) {
                Text(
                    text = "开启后，每轮首次请求前先让规划模型整理分步方案，再交给当前对话模型执行。" +
                        "规划模型不挂工具、只输出步骤，适合用便宜模型替贵模型省规划成本。" +
                        "同一会话只规划一次，不会重复计费。",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }

        item(key = "split_config") {
            SmallTitle(text = "配置")
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                SwitchPreference(
                    title = "启用分工模式",
                    summary = if (enabled) "已启用" else "已停用",
                    checked = enabled,
                    onCheckedChange = { value ->
                        enabled = value
                        SplitPlanConfig.setEnabled(value)
                        revision++
                    },
                )
                ArrowPreference(
                    title = "规划模型",
                    summary = plannerLabel,
                    onClick = { picking = true },
                )
                SwitchPreference(
                    title = "执行层隔离上下文",
                    summary = if (SplitPlanConfig.isolateExecutor()) {
                        "执行层只看到本次诉求与方案，不继承此前对话"
                    } else {
                        "执行层继承完整对话历史（适合连续追问）"
                    },
                    checked = isolateEnabled,
                    enabled = enabled,
                    onCheckedChange = { value ->
                        isolateEnabled = value
                        SplitPlanConfig.setIsolateExecutor(value)
                        revision++
                    },
                )
                ArrowPreference(
                    title = "清除已选规划模型",
                    summary = "清空已选规划模型；不选模型不会触发规划",
                    onClick = {
                        SplitPlanConfig.clearPlanner()
                        revision++
                    },
                )
            }
        }
    }

    if (picking) {
        PlannerModelPicker(
            providers = providers,
            selectedProviderId = plannerProviderId,
            selectedModelId = plannerModelId,
            onDismiss = { picking = false },
            onPick = { providerId, modelId ->
                SplitPlanConfig.setPlanner(providerId, modelId)
                picking = false
                revision++
            },
        )
    }
}

@Composable
private fun PlannerModelPicker(
    providers: List<io.github.mangi.eta.data.model.ProviderSetting>,
    selectedProviderId: String,
    selectedModelId: String,
    onDismiss: () -> Unit,
    onPick: (providerId: String, modelId: String) -> Unit,
) {
    val rows = remember(providers) {
        providers.filter { it.isEnabled }.flatMap { provider ->
            provider.models.filter { it.isEnabled }.map { model ->
                Triple(provider.id, model.id, "${provider.name} / ${model.displayName.ifBlank { model.modelId }}")
            }
        }
    }
    top.yukonga.miuix.kmp.glass.GlassDialog(
        show = true,
        backdrop = io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop(),
        title = "选择规划模型",
        summary = "建议选便宜且快的模型；与主模型相同会自动跳过规划",
        onDismissRequest = onDismiss,
    ) {
        androidx.compose.foundation.layout.Column(
            // 模型多时对话框会超出屏幕：限制高度并让列表自己滚动，操作按钮固定可见。
            modifier = androidx.compose.ui.Modifier
                .heightIn(max = 420.dp)
                .verticalScroll(androidx.compose.foundation.rememberScrollState()),
        ) {
            if (rows.isEmpty()) {
                Text(
                    text = "还没有可用模型，请先在「模型与接口」里添加",
                    style = MiuixTheme.textStyles.body2,
                    modifier = Modifier.padding(16.dp),
                )
            }
            rows.forEach { (providerId, modelId, label) ->
                val active = providerId == selectedProviderId && modelId == selectedModelId
                ArrowPreference(
                    title = if (active) "✓ $label" else label,
                    onClick = { onPick(providerId, modelId) },
                )
            }
        }
        io.github.mangi.eta.ui.components.DialogActions(
            confirmText = "关闭",
            onCancel = onDismiss,
            onConfirm = onDismiss,
        )
    }
}
