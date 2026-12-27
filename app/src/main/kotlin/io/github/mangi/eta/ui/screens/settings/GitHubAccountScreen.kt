package io.github.mangi.eta.ui.screens.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.agent.github.GitHubAccountManager
import io.github.mangi.eta.agent.github.GitHubAccountState
import io.github.mangi.eta.ui.components.ScaffoldPage
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * GitHub 账号页：设备码登录、账号状态、终端 git 凭据同步开关。
 *
 * 连接成功后自动注册官方远程 MCP（工具层直接可用），同一份 token 可同步进 Linux
 * 环境的 ~/.git-credentials 与 gh hosts.yml，让终端 git/gh 免登录。
 */
@Composable
internal fun GitHubAccountScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val state by GitHubAccountManager.state.collectAsState()
    var syncEnabled by remember { mutableStateOf(GitHubAccountManager.syncToTerminalEnabled()) }

    // 终端环境可能晚于账号创建（装完 Linux 才回来），进页补一次同步。
    LaunchedEffect(Unit) { GitHubAccountManager.syncIfConfigured() }

    ScaffoldPage(title = "GitHub 账号", onBack = onBack) {
        item(key = "github_status") {
            SmallTitle(text = "账号")
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                when (val current = state) {
                    is GitHubAccountState.Disconnected -> {
                        ArrowPreference(
                            title = "未连接",
                            summary = "连接后自动注册 GitHub 官方远程 MCP，并可选同步到终端 git",
                            onClick = GitHubAccountManager::connect,
                        )
                    }

                    is GitHubAccountState.Connecting -> {
                        ArrowPreference(
                            title = "正在申请设备码…",
                            summary = "稍候，正在与 GitHub 通信",
                            enabled = false,
                            onClick = {},
                        )
                    }

                    is GitHubAccountState.Waiting -> {
                        val remaining = ((current.expiresAt - System.currentTimeMillis()) / 1000)
                            .coerceAtLeast(0)
                        Text(
                            text = "在浏览器打开下面链接并输入设备码，完成后本页会自动刷新：",
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                        ArrowPreference(
                            title = current.verificationUri,
                            summary = "点击在浏览器打开 GitHub 授权页",
                            onClick = {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(current.verificationUri)),
                                )
                            },
                        )
                        ArrowPreference(
                            title = current.userCode,
                            summary = "点击复制设备码（剩余约 ${remaining}s）",
                            onClick = { clipboard.setText(AnnotatedString(current.userCode)) },
                        )
                        Text(
                            text = "授权期间请勿离开此页",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                        ArrowPreference(
                            title = "取消连接",
                            summary = "停止等待授权",
                            onClick = GitHubAccountManager::cancel,
                        )
                    }

                    is GitHubAccountState.Connected -> {
                        ArrowPreference(
                            title = "已连接：${current.login}",
                            summary = "授权范围：${current.scopes}",
                            enabled = false,
                            onClick = {},
                        )
                        if (current.syncedTerminals.isNotEmpty()) {
                            ArrowPreference(
                                title = "终端已同步",
                                summary = current.syncedTerminals.joinToString("、") { wireToLabel(it) },
                                enabled = false,
                                onClick = {},
                            )
                        }
                        current.pendingTerminals.takeIf { it.isNotEmpty() }?.let { pending ->
                            ArrowPreference(
                                title = "终端待就绪",
                                summary = pending.joinToString("、") { wireToLabel(it) } + "（安装 Linux 后自动补同步）",
                                enabled = false,
                                onClick = {},
                            )
                        }
                        current.syncError?.let { error ->
                            ArrowPreference(
                                title = "同步失败",
                                summary = error,
                                enabled = false,
                                onClick = {},
                            )
                        }
                        ArrowPreference(
                            title = "断开连接",
                            summary = "删除本机凭据并移除自动注册的 MCP",
                            onClick = GitHubAccountManager::disconnect,
                        )
                    }

                    is GitHubAccountState.Failed -> {
                        ArrowPreference(
                            title = "连接失败",
                            summary = current.message,
                            onClick = GitHubAccountManager::connect,
                        )
                    }
                }
            }
        }

        item(key = "github_sync") {
            SmallTitle(text = "终端同步")
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                SwitchPreference(
                    title = "同步到终端 git",
                    summary = "把凭据写入 Linux 环境的 .git-credentials 与 gh hosts.yml（需 Root）",
                    checked = syncEnabled,
                    onCheckedChange = { enabled ->
                        syncEnabled = enabled
                        GitHubAccountManager.setSyncToTerminal(enabled)
                    },
                )
            }
        }
    }
}

private fun wireToLabel(wire: String): String = when (wire) {
    "alpine" -> "Alpine"
    "debian" -> "Debian"
    else -> wire
}
