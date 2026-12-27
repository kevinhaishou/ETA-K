package io.github.mangi.eta.ui.screens.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import androidx.activity.result.contract.ActivityResultContracts
import io.github.mangi.eta.customization.CustomizationStore
import io.github.mangi.eta.customization.WallpaperScale
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference

/**
 * 聊天背景（自定义壁纸）设置分组。
 *
 * 与上游的 AppearanceSettings 完全解耦，读写集中在 [CustomizationStore]，
 * 因此上游同步时不需要改动这一块。
 */
@Composable
internal fun ChatBackgroundSettingsSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val revision by CustomizationStore.revision.collectAsState()
    val supported = remember(revision) { CustomizationStore.hasWallpaper() }
    var enabled by remember(revision) { mutableStateOf(CustomizationStore.wallpaperEnabled()) }
    var dimDraft by remember(revision) {
        mutableStateOf((CustomizationStore.wallpaperDim() * 100f).toInt())
    }
    var blurDraft by remember(revision) {
        mutableStateOf(CustomizationStore.wallpaperBlur().toInt())
    }
    var sidebarDraft by remember(revision) {
        // 语义为「透明度」：0% = 完全不透明(实心)，100% = 完全透明。
        val transparency = ((1f - CustomizationStore.sidebarAlpha()) * 100f).toInt()
        mutableStateOf((transparency / 5) * 5)
    }
    var scale by remember(revision) { mutableStateOf(CustomizationStore.wallpaperScale()) }

    val backdrop = currentGlassOverlayBackdrop()

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            CustomizationStore.importWallpaper(context, uri)
        }
    }

    val dimSteps = (0..85).toList()
    val blurSteps = (0..24).toList()
    val sidebarSteps = (0..100 step 5).toList()
    val scaleOptions = listOf(WallpaperScale.FILL, WallpaperScale.FIT)

    Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
        SwitchPreference(
            title = "使用自定义壁纸",
            summary = "关闭后恢复纯色背景",
            checked = enabled,
            onCheckedChange = { value ->
                enabled = value
                CustomizationStore.setWallpaperEnabled(value)
            },
        )
        ArrowPreference(
            title = "选择图片",
            summary = "从相册选一张图作为聊天背景，遮罩浓度用于保证文字可读",
            enabled = enabled,
            onClick = {
                picker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            },
        )
        GlassDropdownPreference(
            title = "遮罩浓度",
            items = dimSteps.map { "$it%" },
            selectedIndex = dimSteps.indexOf(dimDraft).coerceAtLeast(0),
            backdrop = backdrop,
            enabled = enabled,
            onSelectedIndexChange = { index ->
                dimSteps.getOrNull(index)?.let { percent ->
                    dimDraft = percent
                    CustomizationStore.setWallpaperDim(percent / 100f)
                }
            },
        )
        GlassDropdownPreference(
            title = "壁纸模糊",
            items = blurSteps.map { "${it}dp" },
            selectedIndex = blurSteps.indexOf(blurDraft).coerceAtLeast(0),
            backdrop = backdrop,
            enabled = enabled,
            onSelectedIndexChange = { index ->
                blurSteps.getOrNull(index)?.let { dp ->
                    blurDraft = dp
                    CustomizationStore.setWallpaperBlur(dp.toFloat())
                }
            },
        )
        GlassDropdownPreference(
            title = "侧边栏透明度",
            items = sidebarSteps.map { "$it%" },
            selectedIndex = sidebarSteps.indexOf(sidebarDraft).coerceAtLeast(0),
            backdrop = backdrop,
            enabled = enabled,
            onSelectedIndexChange = { index ->
                sidebarSteps.getOrNull(index)?.let { percent ->
                    sidebarDraft = percent
                    CustomizationStore.setSidebarAlpha(1f - percent / 100f)
                }
            },
        )
        GlassDropdownPreference(
            title = "壁纸缩放方式",
            items = listOf("铺满屏幕", "适应屏幕"),
            selectedIndex = scaleOptions.indexOf(scale).coerceAtLeast(0),
            backdrop = backdrop,
            enabled = enabled,
            onSelectedIndexChange = { index ->
                scaleOptions.getOrNull(index)?.let { value ->
                    scale = value
                    CustomizationStore.setWallpaperScale(value)
                }
            },
        )
        ArrowPreference(
            title = "恢复默认背景",
            enabled = supported,
            onClick = {
                scope.launch {
                    CustomizationStore.clearWallpaper(context)
                    enabled = CustomizationStore.wallpaperEnabled()
                }
            },
        )
    }
}