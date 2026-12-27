package io.github.mangi.eta.ui.screens.skills

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.ui.app.SkillMarketStore
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.SettingsTextField
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.model.DshSkillItemUi
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 技能市场：从内置目录安装 GitHub 上的技能包。
 *
 * 目录随包内置（不用首屏拉 6MB 索引），列表默认只显示可安装条目，
 * 搜索按名称 / 仓库 / 描述过滤。
 */
@Composable
internal fun SkillMarketScreen(store: SkillMarketStore, onBack: () -> Unit) {
    val state = store.state
    var installing by remember { mutableStateOf<DshSkillItemUi?>(null) }

    LaunchedEffect(Unit) { store.loadIfNeeded() }

    state.notice?.let { notice ->
        GlassDialog(
            show = true,
            backdrop = currentGlassOverlayBackdrop(),
            title = notice.title,
            summary = notice.message,
            onDismissRequest = { store.dismissNotice() },
        ) {
            DialogActions(
                confirmText = "知道了",
                onCancel = { store.dismissNotice() },
                onConfirm = { store.dismissNotice() },
            )
        }
    }

    installing?.let { entry ->
        val isInstalling = state.installingRepository == entry.key
        GlassDialog(
            show = true,
            backdrop = currentGlassOverlayBackdrop(),
            title = "安装技能",
            summary = if (isInstalling) {
                "正在从 ${entry.repository} 下载并安装…"
            } else {
                "将从 ${entry.repository} 下载技能包并安装到本地技能目录。" +
                    "安装后可在此页或技能页启用。"
            },
            onDismissRequest = { if (!isInstalling) installing = null },
        ) {
            DialogActions(
                confirmText = if (isInstalling) "安装中…" else "安装",
                confirmEnabled = !isInstalling,
                onCancel = { if (!isInstalling) installing = null },
                onConfirm = {
                    store.install(entry)
                    installing = null
                },
            )
        }
    }

    ScaffoldPage(title = "技能市场", onBack = onBack) {
        item(key = "market_search") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                var query by remember { mutableStateOf(state.query) }
                SettingsTextField(
                    label = "搜索技能",
                    value = query,
                    onChange = {
                        query = it
                        store.updateQuery(it)
                    },
                )
            }
        }

        item(key = "market_options") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                SwitchPreference(
                    title = "显示不可安装条目",
                    summary = "含仓库过大、找不到 SKILL.md 等，仅供排查",
                    checked = state.showUnavailable,
                    onCheckedChange = { store.setShowUnavailable(it) },
                )
                ArrowPreference(
                    title = if (state.isLoading) "正在加载目录…" else "重新加载目录",
                    summary = "内置目录随版本更新，无需联网",
                    onClick = { store.load() },
                )
            }
        }

        state.loadError?.let { error ->
            item(key = "market_error") {
                SmallTitle(text = "加载失败")
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = error,
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.error,
                        )
                    }
                }
            }
        }

        val visible = state.visible
        if (visible.isEmpty() && !state.isLoading) {
            item(key = "market_empty") {
                SmallTitle(text = "没有匹配的技能")
            }
        } else {
            item(key = "market_list_title") {
                SmallTitle(text = "可用技能 · ${visible.size} 条")
            }
            item(key = "market_list") {
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp),
                ) {
                    visible.forEach { entry ->
                        val installed = entry.key in state.installedRepositories
                        val installingThis = state.installingRepository == entry.key
                        val blocked = entry.blockedReason
                        ArrowPreference(
                            title = if (installed) "✓ ${entry.name}" else entry.name,
                            summary = buildString {
                                append(entry.repository)
                                if (!entry.version.isNullOrBlank()) append(" · ").append(entry.version)
                                if (lineOfDescription(entry).isNotBlank()) {
                                    append("\n").append(lineOfDescription(entry))
                                }
                                when {
                                    installingThis -> append("\n安装中…")
                                    installed -> append("\n已安装")
                                    blocked != null -> append("\n不可安装：").append(blocked)
                                }
                            },
                            enabled = blocked == null && !installed && !installingThis,
                            onClick = { installing = entry },
                        )
                    }
                }
            }
        }
    }
}

private fun lineOfDescription(entry: DshSkillItemUi): String =
    entry.description.replace('\n', ' ').trim().take(120)
