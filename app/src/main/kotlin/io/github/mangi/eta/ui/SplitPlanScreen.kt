package io.github.mangi.eta.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.planning.SplitPlanConfig
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.ui.components.coui.CouiPageBottomSpacer
import io.github.mangi.eta.ui.components.coui.CouiPreference
import io.github.mangi.eta.ui.components.coui.CouiPreferenceGroup
import io.github.mangi.eta.ui.components.coui.CouiScaffoldPage
import io.github.mangi.eta.ui.components.coui.CouiSwitchPreference
import kotlinx.coroutines.launch

/**
 * 分工模式设置。
 *
 * 与 mod 的语义一致：规划模型只出方案不调工具，执行模型的工具权限不受影响；
 * 同一会话只规划一次，后续步骤不重复付费。
 */
@Composable
internal fun SplitPlanScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var revision by remember { mutableStateOf(0) }
    var picking by remember { mutableStateOf(false) }

    val enabled = remember(revision) { SplitPlanConfig.enabled() }
    val plannerProvider = remember(revision) { SplitPlanConfig.plannerProviderId() }
    val plannerModel = remember(revision) { SplitPlanConfig.plannerModelId() }
    val hasPlanner = plannerProvider.isNotBlank() && plannerModel.isNotBlank()
    val plannerProviderName = remember(revision, plannerProvider) {
        runCatching {
            plannerProvider.takeIf { it.isNotBlank() }
                ?.let { ProviderRepository.providerById(it)?.name }
                .orEmpty()
        }.getOrDefault("")
    }

    // 当前对话模型：从 ProviderRepository 的选中项读，用于展示与冲突提示
    val executorLabel = remember(revision) {
        runCatching {
            val selection = ProviderRepository.repairSelection()
            val provider = selection.selectedProviderId?.let { ProviderRepository.providerById(it) }
            provider?.selectedOrFirstModel(selection.selectedModelId)?.modelId.orEmpty()
        }.getOrDefault("")
    }

    CouiScaffoldPage(title = "分工模式", onBack = onBack) {
        CouiPreferenceGroup(title = "分工") {
            CouiSwitchPreference(
                title = "启用分工模式",
                summary = "每轮首次请求前先让规划模型整理方案，再由执行模型动手。",
                checked = enabled,
                onCheckedChange = {
                    SplitPlanConfig.setEnabled(it)
                    revision++
                },
            )
            CouiPreference(
                title = "规划模型",
                summary = if (hasPlanner) {
                    "${plannerProviderName.ifBlank { plannerProvider }} · $plannerModel"
                } else {
                    "未选择 · 点此指定"
                },
                onClick = { picking = true },
            )
        }
        if (enabled && !hasPlanner) {
            CouiPreferenceGroup(title = "提示") {
                CouiPreference(
                    title = "尚未指定规划模型",
                    summary = "分工模式已开启但没有规划模型，会直接按普通方式执行。",
                    onClick = { picking = true },
                )
            }
        }
        if (enabled && hasPlanner && executorLabel.isNotBlank() && plannerModel == executorLabel) {
            CouiPreferenceGroup(title = "提示") {
                CouiPreference(
                    title = "规划模型与当前对话模型相同",
                    summary = "分工不会生效。请另选一个模型。",
                    onClick = { picking = true },
                )
            }
        }
        CouiPreferenceGroup(title = "当前执行模型") {
            CouiPreference(
                title = executorLabel.ifBlank { "（未选择）" },
                summary = "执行模型由对话页的模型选择器决定，这里只作展示。",
                onClick = {},
            )
        }
        CouiPreferenceGroup(title = "说明") {
            CouiPreference(
                title = "规划模型只输出执行方案",
                summary = "规划模型不调用任何工具；实际的工具调用、文件读写与验证仍由对话模型完成。" +
                    "同一会话只规划一次，后续步骤不重复付费。",
                onClick = {},
            )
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

/** 规划模型选择：只列已启用且支持文本的模型。 */
@Composable
private fun PlannerModelPicker(
    executorLabel: String,
    onDismiss: () -> Unit,
    onPick: (String, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    // 三元组：Provider id / 显示名 / 该 Provider 下可选模型 id
    var providers by remember { mutableStateOf<List<Triple<String, String, List<String>>>>(emptyList()) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        providers = runCatching {
            ProviderRepository.ensureBuiltInsMerged()
            ProviderRepository.allProviders()
                .filter { it.isEnabled }
                .map { provider ->
                    Triple(
                        provider.id,
                        provider.name,
                        provider.models.filter { it.isEnabled }.map { it.modelId },
                    )
                }
                .filter { it.second.isNotEmpty() }
        }.getOrDefault(emptyList())
    }

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { androidx.compose.material3.Text("选择规划模型") },
        text = {
            androidx.compose.foundation.layout.Column {
                androidx.compose.material3.Text(
                    "规划只做一次、只读文本，建议选便宜且稳定的模型。",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                )
                androidx.compose.foundation.layout.Spacer(
                    androidx.compose.ui.Modifier.height(8.dp),
                )
                providers.forEach { (providerId, providerName, models) ->
                    androidx.compose.material3.Text(
                        providerName,
                        style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                    )
                    models.forEach { modelId ->
                        androidx.compose.material3.TextButton(
                            onClick = { onPick(providerId, modelId) },
                        ) {
                            androidx.compose.material3.Text(
                                if (modelId == executorLabel) "$modelId（同执行模型）" else modelId,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) {
                androidx.compose.material3.Text("关闭")
            }
        },
    )
    scope.launch {}
}
