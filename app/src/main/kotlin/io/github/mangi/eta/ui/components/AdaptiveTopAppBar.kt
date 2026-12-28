package io.github.mangi.eta.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.ui.app.LocalHorizontalCutoutSides
import io.github.mangi.eta.ui.layout.horizontalCutoutPadding
import io.github.mangi.eta.ui.layout.rememberIsWideScreen
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 自适应 OS4 玻璃顶栏：宽屏固定小标题，手机使用可折叠大标题；
 * 支持 `RuntimeShader` 时直接使用 OS4 渐进模糊，否则回落纯色底；传入 [isContentScrolled] 时与列表位置严格同步。
 */
@Composable
fun AdaptiveTopAppBar(
    title: String,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = null,
    progressiveBlur: Boolean = false,
    expandable: Boolean = !rememberIsWideScreen(),
    subtitle: String = "",
    scrollBehavior: ScrollBehavior? = null,
    isContentScrolled: Boolean? = null,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
) {
    val surfaceColor = MiuixTheme.colorScheme.surface
    // 静态顶栏不再折叠，必须把滚动状态归零；否则旧版保存的非零高度上限会让
    // ExitUntilCollapsedScrollBehavior 吃掉列表手势，表现为设置页滑不动。
    SideEffect {
        scrollBehavior?.state?.let { state ->
            state.heightOffsetLimit = 0f
            state.heightOffset = 0f
        }
    }
    val horizontalCutoutSides = LocalHorizontalCutoutSides.current
    val barContentModifier = Modifier
        .fillMaxWidth()
        .then(if (horizontalCutoutSides != WindowInsetsSides.Horizontal) Modifier.horizontalCutoutPadding() else Modifier)
    // ETAK 风格顶栏：固定纯色表面，保留标题、返回键、操作区和底部扩展内容，但完全移除玻璃采样与模糊。
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(surfaceColor)
            .statusBarsPadding()
            .then(barContentModifier),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                navigationIcon()
            }
            Text(
                text = title,
                color = MiuixTheme.colorScheme.onSurface,
                style = MiuixTheme.textStyles.title2,
                modifier = Modifier.weight(2f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                actions()
            }
        }
        bottomContent()
    }
}
