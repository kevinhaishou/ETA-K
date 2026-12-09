package io.github.mangi.eta.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import top.yukonga.miuix.kmp.basic.Text
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.agent.planning.SplitPlanConfig
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.ui.components.coui.CouiPageBottomSpacer
import io.github.mangi.eta.ui.components.coui.CouiPreference
import io.github.mangi.eta.ui.components.coui.CouiPreferenceGroup
import io.github.mangi.eta.ui.components.coui.CouiScaffoldPage
import io.github.mangi.eta.ui.components.coui.CouiSwitchPreference

/**
 * 分工模式设置。
 *
 * 与 mod 语义一致：规划模型只出方案不调工具，执行模型的工具权限不受影响；
 * 同一会话只规划一次，后续步骤不重复付费。
 *
 * 仓储层的读取全是 suspend，因此统一在 [LaunchedEffect] 里加载，
 * 避免在 Composable 组合期间直接调用挂起函数导致编译失败或主线程卡顿。
 */
@Composable
internal fun SplitPlanScreen(onBack: () -> Unit) {
    var revision by remember { mutableStateOf(0) }
    var picking by remember { mutableStateOf(false) }

    var enabled by remember { mutableStateOf(SplitPlanConfig.enabled()) }
    var plannerProviderId by remember { mutableStateOf(SplitPlanConfig.plannerProviderId()) }
    var plannerModelId by remember { mutableStateOf(SplitPlanConfig.plannerModelId()) }

    // 展示用：规划模型所属 provider 的显示名、当前执行模型名
    var plannerProviderName by remember { mutableStateOf("") }
    var executorLabel by remember { mutableStateOf("") }

    LaunchedEffect(revision) {
        enabled = SplitPlanConfig.enabled()
        plannerProviderId = SplitPlanConfig.plannerProviderId()
        plannerModelId = SplitPlanConfig.plannerModelId()

        plannerProviderName = runCatching {
            if (plannerProviderId.isBlank()) {
                ""
            } else {
                ProviderRepository.providerById(plannerProviderId)?.name.orEmpty()
            }
        }.getOrDefault("")

        executorLabel = runCatching {
            RuntimeConfigRepository.currentRuntimeConfig()?.let { config ->
                config.modelDisplayName.ifBlank { config.model }
            }.orEmpty()
        }.getOrDefault("")
    }

    val hasPlanner = plannerProviderId.isNotBlank() && plannerModelId.isNotBlank()
    val sameAsExecutor = hasPlanner && executorLabel.isNotBlank() &&
        (plannerModelId == executorLabel)

    CouiScaffoldPage(title = "分工模式", onBack = onBack) {
        CouiPreferenceGroup(title = "分工") {
            item(key = "split_enabled") {
                CouiSwitchPreference(
                    title = "启用分工模式",
                    summary = "每轮首次请求前先让规划模型整理方案，再由执行模型动手。",
                    checked = enabled,
                    onCheckedChange = { value ->
                        SplitPlanConfig.setEnabled(value)
                        enabled = value
                        revision++
                    },
                )
            }
            item(key = "split_planner") {
                CouiPreference(
                    title = "规划模型",
                    summary = if (hasPlanner) {
                        "${plannerProviderName.ifBlank { plannerProviderId }} · $plannerModelId"
                    } else {
                        "未选择 · 点此指定"
                    },
                    onClick = { picking = true },
                )
            }
        }

        // 两种异常合并成同一分组，避免同一 Column 里出现重复分组标题
        if (enabled && (!hasPlanner || sameAsExecutor)) {
            CouiPreferenceGroup(title = "提示") {
                if (!hasPlanner) {
                    item(key = "split_hint_missing") {
                        CouiPreference(
                            title = "尚未指定规划模型",
                            summary = "分工模式已开启但没有规划模型，会按普通方式执行，不会额外产生费用。",
                            onClick = { picking = true },
                        )
                    }
                }
                if (sameAsExecutor) {
                    item(key = "split_hint_same") {
                        CouiPreference(
                            title = "规划模型与当前对话模型相同",
                            summary = "分工不会生效。请另选一个模型，或在对话页换执行模型。",
                            onClick = { picking = true },
                        )
                    }
                }
            }
        }

        CouiPreferenceGroup(title = "当前执行模型") {
            item(key = "split_executor") {
                CouiPreference(
                    title = executorLabel.ifBlank { "（未选择）" },
                    summary = "执行模型由对话页的模型选择器决定，这里只作展示。",
                    onClick = {},
                )
            }
        }

        CouiPreferenceGroup(title = "说明") {
            item(key = "split_note") {
                CouiPreference(
                    title = "规划模型只输出执行方案",
                    summary = "规划模型不调用任何工具；实际的工具调用、文件读写与验证仍由对话模型完成。" +
                        "同一会话只规划一次，后续步骤不重复付费。",
                    onClick = {},
                )
            }
        }
        CouiPageBottomSpacer()
    }

    if (picking) {
        PlannerModelPicker(
            executorLabel = executorLabel,
            onDismiss = { picking = false },
            onPick = { providerId, modelId ->
                SplitPlanConfig.setPlanner(providerId, modelId)
                picking = false
                revision++
            },
        )
    }
}

/**
 * 规划模型选择。
 *
 * 只列出已启用的 provider 与其已启用模型：禁用的模型选了也发不出请求，
 * 提前过滤比让用户选了再报错体验更好。
 */
@Composable
private fun PlannerModelPicker(
    executorLabel: String,
    onDismiss: () -> Unit,
    onPick: (providerId: String, modelId: String) -> Unit,
) {
    // (providerId, providerName, [(modelId, displayName)])
    var options by remember {
        mutableStateOf<List<Triple<String, String, List<Pair<String, String>>>>>(emptyList())
    }

    LaunchedEffect(Unit) {
        options = runCatching {
            ProviderRepository.ensureBuiltInsMerged()
            ProviderRepository.allProviders()
                .asSequence()
                .filter { it.isEnabled }
                .mapNotNull { provider ->
                    val models = provider.models
                        .asSequence()
                        .filter { it.isEnabled }
                        .map { it.modelId to (it.displayName.ifBlank { it.modelId }) }
                        .toList()
                    if (models.isEmpty()) null else Triple(provider.id, provider.name, models)
                }
                .toList()
        }.getOrDefault(emptyList())
    }

    GlassDialog(
        show = true,
        backdrop = currentGlassOverlayBackdrop(),
        title = "选择规划模型",
        onDismissRequest = onDismiss,
    ) {
        Column {
            Text(
                text = "规划只做一次、只读文本，建议选便宜且稳定的模型。",
                style = MiuixTheme.textStyles.footnote2,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            if (options.isEmpty()) {
                Text(
                    text = "没有可用的模型。请先在模型设置里启用至少一个 provider 和模型。",
                    style = MiuixTheme.textStyles.footnote2,
                )
            }
            options.forEach { (providerId, providerName, models) ->
                Text(
                    text = providerName,
                    style = MiuixTheme.textStyles.footnote2,
                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                )
                models.forEach { (modelId, displayName) ->
                    Text(
                        text = if (modelId == executorLabel) "$displayName（同执行模型）" else displayName,
                        color = if (modelId == executorLabel) {
                            MiuixTheme.colorScheme.error
                        } else {
                            MiuixTheme.colorScheme.onSurfaceContainer
                        },
                        style = MiuixTheme.textStyles.body2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(providerId, modelId) }
                            .padding(vertical = 8.dp),
                    )
                }
            }
        }
    }
}
