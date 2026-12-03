package io.github.mangi.eta.ui.screens.skills

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import io.github.mangi.eta.ui.components.ListEmptyState
import io.github.mangi.eta.ui.components.MiuixScaffoldPage
import io.github.mangi.eta.ui.components.coui.CouiButton
import io.github.mangi.eta.ui.components.coui.CouiButtonRole
import io.github.mangi.eta.ui.components.coui.CouiPreference
import io.github.mangi.eta.ui.components.coui.CouiPreferenceGroup
import io.github.mangi.eta.ui.components.coui.CouiScaffoldPage
import io.github.mangi.eta.ui.components.coui.CouiNoticeDialog
import io.github.mangi.eta.ui.components.coui.CouiSearchBarBox
import io.github.mangi.eta.ui.model.AgentSkillMarketUiState
import io.github.mangi.eta.ui.model.DshSkillItemUi
import io.github.mangi.eta.ui.model.SkillUnavailableReason
import io.github.mangi.eta.data.model.AppearanceUiStyle
import io.github.mangi.eta.ui.app.LocalUiStyle

/**
 * 技能市场：浏览并一键安装 dsh 生态里的 skill 插件。
 *
 * 只展示 SKILL.md 形态的技能；需要 Cordis 运行时的插件不在范围内。
 */
@Composable
internal fun SkillMarketScreen(
    state: AgentSkillMarketUiState,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onRetry: () -> Unit,
    onInstall: (DshSkillItemUi) -> Unit,
    onShowUnavailableChange: (Boolean) -> Unit,
    onDismissNotice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 安装成功/失败都通过 notice 弹窗反馈；这里做一份保留副本，
    // 让弹窗在动画退场期间仍能读到内容，不会闪成空白。
    var retainedNotice by remember { mutableStateOf(state.notice) }
    if (state.notice != null) retainedNotice = state.notice
    val noticeDialog: @Composable () -> Unit = {
        val active = state.notice ?: retainedNotice
        CouiNoticeDialog(
            visible = state.notice != null,
            title = active?.title,
            message = active?.message,
            confirmText = stringResource(R.string.ui_knew_cb63c6),
            onDismissRequest = onDismissNotice,
            onDismissFinished = { if (state.notice == null) retainedNotice = null },
        )
    }
    if (LocalUiStyle.current == AppearanceUiStyle.COUI) {
        CouiScaffoldPage(
            title = stringResource(R.string.skills_market_title),
            onBack = onBack,
            modifier = modifier,
            overlay = noticeDialog,
        ) {
            CouiSearchBarBox(
                query = state.query,
                onQueryChange = onQueryChange,
                placeholder = stringResource(R.string.skills_market_search_hint),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                enabled = !state.isLoading,
            )
            MarketBody(state, onRetry, onInstall, onShowUnavailableChange)
        }
    } else {
        MiuixScaffoldPage(
            title = stringResource(R.string.skills_market_title),
            onBack = onBack,
            modifier = modifier,
        ) {
            item(key = "market-body") {
                MarketBody(state, onRetry, onInstall, onShowUnavailableChange)
            }
            item(key = "market-notice") { noticeDialog() }
        }
    }
}

@Composable
private fun MarketBody(
    state: AgentSkillMarketUiState,
    onRetry: () -> Unit,
    onInstall: (DshSkillItemUi) -> Unit,
    onShowUnavailableChange: (Boolean) -> Unit,
) {
    if (state.isLoading) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
            contentAlignment = Alignment.Center,
        ) {
            InfiniteProgressIndicator(size = 24.dp)
        }
        return
    }
    val error = state.loadError
    if (error != null) {
        ListEmptyState(
            title = stringResource(R.string.skills_market_load_failed_generic),
            summary = error,
            action = {
                CouiButton(
                    text = stringResource(R.string.skills_market_retry),
                    role = CouiButtonRole.Primary,
                    onClick = onRetry,
                )
            },
        )
        return
    }
    val visible = state.visible
    if (visible.isEmpty()) {
        // 注意不能 return：下面还要渲染"不可安装"分组，否则搜索无结果时
        // 用户完全看不到为什么列表是空的。
        ListEmptyState(
            title = stringResource(R.string.skills_market_empty),
            summary = stringResource(R.string.skills_market_count, state.installable.size),
        )
    } else {
        CouiPreferenceGroup(title = stringResource(R.string.skills_market_count, visible.size)) {
            visible.forEach { entry ->
                item(key = entry.repository) {
                    MarketRow(state, entry, onInstall)
                }
            }
        }
    }
    // 不可安装的条目默认隐藏；给一个入口展开，展开后逐条标注原因。
    val blocked = state.unavailable
    if (blocked.isNotEmpty()) {
        CouiPreferenceGroup(
            title = stringResource(R.string.skills_market_unavailable_title, blocked.size),
        ) {
            item(key = "market-unavailable-toggle") {
                CouiPreference(
                    title = stringResource(R.string.skills_market_show_unavailable),
                    summary = stringResource(R.string.skills_market_show_unavailable_summary),
                    onClick = { onShowUnavailableChange(!state.showUnavailable) },
                )
            }
            if (state.showUnavailable) {
                blocked.forEach { entry ->
                    item(key = "blocked-${entry.repository}") {
                        CouiPreference(
                            title = entry.name,
                            summary = reasonText(entry.blockedReason),
                            enabled = false,
                            showChevron = false,
                        )
                    }
                }
            }
        }
    }
}

/** 单条可安装技能行。 */
@Composable
private fun MarketRow(
    state: AgentSkillMarketUiState,
    entry: DshSkillItemUi,
    onInstall: (DshSkillItemUi) -> Unit,
) {
    val installing = state.installingRepository == entry.repository
    val installed = entry.repository in state.installedRepositories
    CouiPreference(
        title = entry.name,
        summary = entry.description.ifBlank { entry.repository },
        value = when {
            installed -> stringResource(R.string.skills_market_installed)
            installing -> null
            else -> stringResource(R.string.skills_market_install)
        },
        enabled = !installed && !installing && state.installingRepository == null,
        trailing = if (installing) {
            { InfiniteProgressIndicator(size = 18.dp) }
        } else {
            null
        },
        onClick = if (installed) null else ({ onInstall(entry) }),
    )
}

/** 把预筛原因码翻成人话。 */
@Composable
private fun reasonText(code: String?): String = when (code) {
    SkillUnavailableReason.NO_SKILL -> stringResource(R.string.skills_market_why_no_skill)
    SkillUnavailableReason.TOO_LARGE -> stringResource(R.string.skills_market_why_too_large)
    SkillUnavailableReason.NOT_FOUND -> stringResource(R.string.skills_market_why_not_found)
    SkillUnavailableReason.BAD_ZIP -> stringResource(R.string.skills_market_why_bad_zip)
    else -> stringResource(R.string.skills_market_why_unknown)
}
