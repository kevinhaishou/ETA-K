package io.github.mangi.eta.ui.markdown

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.ExternalLinkPolicy
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog

/**
 * 给 Markdown 正文链接加安全闸门。
 *
 * 正文里的链接可能来自模型输出或网页正文，属于不可信内容；`LinkAnnotation.Url` 默认直接交给
 * 系统 UriHandler 打开，因此这里用自定义 [UriHandler] 顶替默认实现，让所有点击都先过策略：
 * 可放行则直接开，可疑弹确认框并展示真实主机，非法协议只提示拦截原因。
 *
 * 之所以包在渲染入口而不是逐处调用点改：正文链接的渲染路径有很多入口（消息气泡、子代理面板、
 * 上下文压缩摘要、MCP 详情等），集中在渲染层覆写才能保证不遗漏。
 */
@Composable
internal fun SafeLinkMarkdownHost(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val fallback = LocalUriHandler.current
    var pendingConfirm by remember { mutableStateOf<ExternalLinkPolicy.Verdict.Confirm?>(null) }

    val gated = remember(fallback) {
        object : UriHandler {
            override fun openUri(uri: String) {
                when (val verdict = ExternalLinkPolicy.evaluate(uri)) {
                    is ExternalLinkPolicy.Verdict.Allow -> fallback.openUri(verdict.url)
                    is ExternalLinkPolicy.Verdict.Confirm -> pendingConfirm = verdict
                    is ExternalLinkPolicy.Verdict.Reject -> Toast.makeText(
                        context.applicationContext,
                        ExternalLinkPolicy.describeReason(verdict.reason),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    CompositionLocalProvider(LocalUriHandler provides gated) {
        content()
    }

    val confirm = pendingConfirm
    if (confirm != null) {
        GlassDialog(
            show = true,
            backdrop = currentGlassOverlayBackdrop(),
            title = stringResource(R.string.external_link_confirm_title),
            summary = stringResource(
                R.string.external_link_confirm_message,
                confirm.host,
                ExternalLinkPolicy.describeReason(confirm.reason),
            ),
            onDismissRequest = { pendingConfirm = null },
        ) {
            DialogActions(
                confirmText = stringResource(R.string.external_link_open),
                onCancel = { pendingConfirm = null },
                onConfirm = {
                    pendingConfirm = null
                    fallback.openUri(confirm.url)
                },
            )
        }
    }
}
