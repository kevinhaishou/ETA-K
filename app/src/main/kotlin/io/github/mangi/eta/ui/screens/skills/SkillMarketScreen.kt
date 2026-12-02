package io.github.mangi.eta.ui.screens.skills

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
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
import io.github.mangi.eta.ui.components.coui.CouiSearchBarBox
import io.github.mangi.eta.ui.model.AgentSkillMarketUiState
import io.github.mangi.eta.ui.model.DshSkillItemUi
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
    modifier: Modifier = Modifier,
) {
    if (LocalUiStyle.current == AppearanceUiStyle.COUI) {
        CouiScaffoldPage(
            title = stringResource(R.string.skills_market_title),
            onBack = onBack,
            modifier = modifier,
        ) {
            CouiSearchBarBox(
                query = state.query,
                onQueryChange = onQueryChange,
                placeholder = stringResource(R.string.skills_market_search_hint),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                enabled = !state.isLoading,
            )
            MarketBody(state, onRetry, onInstall)
        }
    } else {
        MiuixScaffoldPage(
            title = stringResource(R.string.skills_market_title),
            onBack = onBack,
            modifier = modifier,
        ) {
            item(key = "market-body") {
                MarketBody(state, onRetry, onInstall)
            }
        }
    }
}

@Composable
private fun MarketBody(
    state: AgentSkillMarketUiState,
    onRetry: () -> Unit,
    onInstall: (DshSkillItemUi) -> Unit,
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
        ListEmptyState(
            title = stringResource(R.string.skills_market_empty),
            summary = stringResource(R.string.skills_market_count, state.entries.size),
        )
        return
    }
    CouiPreferenceGroup(title = stringResource(R.string.skills_market_count, visible.size)) {
        visible.forEach { entry ->
            item(key = entry.repository) {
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
        }
    }
}
