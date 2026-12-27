package io.github.mangi.eta.ui.markdown.rich

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.mangi.eta.ui.components.EtaMonospace
import java.io.ByteArrayInputStream
import kotlinx.coroutines.delay
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.FullScreen
import top.yukonga.miuix.kmp.icon.symbol.ListView
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 独立 Window 的 Mermaid 全屏预览弹窗。
 *
 * - 完全脱离主窗口与任何 layerBackdrop / blur 采样树，避免 Vulkan 层异常；
 * - 强制 blockNetworkLoads，只从本地 assets/mermaid/ 加载离线引擎；
 * - 支持双指缩放、明暗主题同步、图形 / 源码视图切换。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun MermaidFullscreenDialog(
    spec: MermaidBlockSpec,
    isDark: Boolean,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val pageBackground = if (isDark) AndroidColor.parseColor("#121212") else AndroidColor.WHITE
    val textPrimary = MiuixTheme.colorScheme.onSurface
    val textSecondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
    var showSource by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    var pageLoaded by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_400L)
            copied = false
        }
    }

    // 页面加载完成或代码 / 主题变化时，用 JS 重新渲染
    LaunchedEffect(pageLoaded, spec.code, isDark, webViewRef) {
        val view = webViewRef ?: return@LaunchedEffect
        if (pageLoaded) {
            val js = "window.renderMermaid(${JSONObject.quote(spec.code)}, $isDark);"
            view.evaluateJavascript(js, null)
        }
    }

    // 退出时彻底销毁 WebView，避免持有 Activity 上下文
    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                loadUrl("about:blank")
                removeAllViews()
                destroy()
            }
            webViewRef = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MiuixTheme.colorScheme.surface)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onDismiss,
                    minWidth = 38.dp,
                    minHeight = 38.dp,
                ) {
                    Icon(
                        painter = rememberSymbolPainter(MiuixIcons.Symbol.Close1),
                        contentDescription = "关闭",
                        modifier = Modifier.size(19.dp),
                        tint = textPrimary,
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = spec.title ?: "图表预览",
                        style = MiuixTheme.textStyles.body1.copy(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = spec.kind.displayLabel(),
                        style = MiuixTheme.textStyles.footnote2.copy(fontSize = 12.sp),
                        color = textSecondary,
                        maxLines = 1,
                    )
                }

                IconButton(
                    onClick = { showSource = !showSource },
                    minWidth = 36.dp,
                    minHeight = 36.dp,
                ) {
                    Icon(
                        painter = rememberSymbolPainter(
                            if (showSource) MiuixIcons.Symbol.FullScreen else MiuixIcons.Symbol.ListView,
                        ),
                        contentDescription = if (showSource) "查看图形" else "查看源码",
                        modifier = Modifier.size(18.dp),
                        tint = textPrimary,
                    )
                }

                IconButton(
                    onClick = {
                        @Suppress("DEPRECATION")
                        clipboard.setText(AnnotatedString(spec.code))
                        copied = true
                    },
                    minWidth = 36.dp,
                    minHeight = 36.dp,
                ) {
                    Icon(
                        painter = rememberSymbolPainter(
                            if (copied) MiuixIcons.Symbol.Ok else MiuixIcons.Symbol.Copy,
                        ),
                        contentDescription = if (copied) "已复制" else "复制源码",
                        modifier = Modifier.size(17.dp),
                        tint = if (copied) MiuixTheme.colorScheme.primary else textPrimary,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(MiuixTheme.colorScheme.dividerLine),
            )

            Box(modifier = Modifier.fillMaxSize()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = {
                        WebView(context).apply {
                            setBackgroundColor(pageBackground)
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = false
                                allowFileAccess = true
                                @Suppress("DEPRECATION")
                                allowFileAccessFromFileURLs = true
                                @Suppress("DEPRECATION")
                                allowUniversalAccessFromFileURLs = false
                                blockNetworkLoads = true
                                loadsImagesAutomatically = false
                                builtInZoomControls = true
                                displayZoomControls = false
                                useWideViewPort = true
                                loadWithOverviewMode = true
                                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            }
                            webViewClient = object : WebViewClient() {
                                // 只放行本地 assets/mermaid/，其余请求一律返回空，防外链
                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): WebResourceResponse? {
                                    val url = request?.url?.toString().orEmpty()
                                    if (url.startsWith("file:///android_asset/mermaid/")) {
                                        return null
                                    }
                                    return WebResourceResponse(
                                        "text/plain",
                                        "UTF-8",
                                        ByteArrayInputStream(ByteArray(0)),
                                    )
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    pageLoaded = true
                                }
                            }
                            webViewRef = this
                            loadUrl("file:///android_asset/mermaid/mermaid_preview.html")
                        }
                    },
                    update = { view -> view.setBackgroundColor(pageBackground) },
                )
                if (showSource) {
                    val codePalette = rememberCodeHighlightPalette(isDark)
                    val highlighted = remember(spec.code, codePalette) {
                        CodeSyntaxHighlighter.highlight(spec.code, "mermaid", codePalette)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MiuixTheme.colorScheme.surface)
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .padding(16.dp),
                    ) {
                        Text(
                            text = highlighted,
                            style = MiuixTheme.textStyles.body2.copy(
                                fontFamily = EtaMonospace,
                                fontSize = 13.sp,
                                lineHeight = 20.sp,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun MermaidDiagramKind.displayLabel(): String = when (this) {
    MermaidDiagramKind.Flowchart -> "流程图"
    MermaidDiagramKind.Sequence -> "时序图"
    MermaidDiagramKind.ClassDiagram -> "类图"
    MermaidDiagramKind.StateDiagram -> "状态图"
    MermaidDiagramKind.ErDiagram -> "实体关系图"
    MermaidDiagramKind.Gantt -> "甘特图"
    MermaidDiagramKind.Pie -> "饼图"
    MermaidDiagramKind.Mindmap -> "思维导图"
    MermaidDiagramKind.Unknown -> "图表"
}
