package io.github.mangi.eta.ui.screens.settings

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.icon.AppIconManager
import io.github.mangi.eta.ui.icon.AppIconVariant
import io.github.mangi.eta.ui.icon.CustomShortcutHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 应用图标与快捷方式设置页。
 *
 * 换主图标走 activity-alias 开关（不重启进程）；另外支持用任意相册图片
 * 以「桌面快捷方式」形式创建独立入口（由系统 [android.content.pm.ShortcutManager]
 * 的 requestPinShortcut 完成，是否需要系统授权取决于桌面实现）。
 */
@Composable
internal fun AppIconSettingsScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val variants = AppIconVariant.entries
    var current by remember { mutableStateOf(AppIconManager.currentVariant(context)) }
    var switching by remember { mutableStateOf(false) }

    var customBitmap by remember { mutableStateOf<Bitmap?>(null) }
    val shortcutNameState = remember { TextFieldState(context.getString(R.string.app_name)) }

    val handleSelectedUri: (android.net.Uri?) -> Unit = { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    CustomShortcutHelper.loadSquareShortcutBitmap(context, uri)
                }
                if (bmp != null) {
                    customBitmap = bmp
                } else {
                    Toast.makeText(
                        context,
                        context.getString(R.string.app_icon_custom_load_failed),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri -> handleSelectedUri(uri) }

    val fallbackPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> handleSelectedUri(uri) }

    ScaffoldPage(
        title = stringResource(R.string.app_icon_title),
        onBack = onBack,
    ) {
        item(key = "icon_variant_title") {
            SmallTitle(stringResource(R.string.app_icon_group_variant))
        }
        item(key = "icon_variant") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                val labels = variants.map { variant ->
                    stringResource(
                        when (variant) {
                            AppIconVariant.DEFAULT -> R.string.app_icon_variant_default
                            AppIconVariant.INK -> R.string.app_icon_variant_ink
                            AppIconVariant.AURORA -> R.string.app_icon_variant_aurora
                            AppIconVariant.MONO -> R.string.app_icon_variant_mono
                            AppIconVariant.SAND -> R.string.app_icon_variant_sand
                            AppIconVariant.MOSS -> R.string.app_icon_variant_moss
                        },
                    )
                }
                GlassDropdownPreference(
                    title = stringResource(R.string.app_icon_group_variant),
                    items = labels,
                    selectedIndex = variants.indexOf(current).coerceAtLeast(0),
                    backdrop = currentGlassOverlayBackdrop(),
                    enabled = !switching,
                    onSelectedIndexChange = { index ->
                        val target = variants.getOrNull(index) ?: return@GlassDropdownPreference
                        if (target == current) return@GlassDropdownPreference
                        switching = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                AppIconManager.applyVariant(context, target)
                            }
                            switching = false
                            if (ok) {
                                current = target
                                Toast.makeText(
                                    context.applicationContext,
                                    context.getString(R.string.app_icon_switch_done),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            } else {
                                Toast.makeText(
                                    context.applicationContext,
                                    context.getString(R.string.app_icon_switch_failed),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                    },
                )
            }
        }

        item(key = "shortcut") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                ArrowPreference(
                    title = stringResource(R.string.app_icon_shortcut_title),
                    summary = stringResource(R.string.app_icon_shortcut_summary),
                    onClick = {
                        val supported = AppIconManager.requestPinnedShortcut(
                            context = context,
                            label = context.getString(R.string.app_name),
                        )
                        Toast.makeText(
                            context.applicationContext,
                            context.getString(
                                if (supported) {
                                    R.string.app_icon_shortcut_requested
                                } else {
                                    R.string.app_icon_shortcut_unsupported
                                },
                            ),
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                )
            }
        }

        item(key = "icon_custom_shortcut") {
            SmallTitle(text = stringResource(R.string.app_icon_custom_section))
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 16.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val previewShape = RoundedCornerShape(18.dp)
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(previewShape)
                                .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                                .border(0.8.dp, MiuixTheme.colorScheme.onSurface.copy(alpha = 0.12f), previewShape)
                                .clickable {
                                    runCatching {
                                        photoPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                        )
                                    }.onFailure {
                                        fallbackPicker.launch(arrayOf("image/*"))
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            val bmp = customBitmap
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.matchParentSize(),
                                )
                            } else {
                                Icon(
                                    painter = rememberSymbolPainter(MiuixIcons.Symbol.Add),
                                    contentDescription = null,
                                    modifier = Modifier.size(26.dp),
                                    tint = MiuixTheme.colorScheme.primary,
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.app_icon_custom_pick_title),
                                style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.Medium),
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.app_icon_custom_pick_summary),
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextButton(
                            text = stringResource(R.string.app_icon_pick_from_gallery),
                            onClick = {
                                runCatching {
                                    photoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                }.onFailure {
                                    fallbackPicker.launch(arrayOf("image/*"))
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            text = stringResource(R.string.app_icon_pick_fallback),
                            onClick = { fallbackPicker.launch(arrayOf("image/*")) },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    GlassTextField(
                        state = shortcutNameState,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        label = stringResource(R.string.app_icon_custom_name_hint),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    TextButton(
                        text = stringResource(R.string.app_icon_custom_pin_action),
                        enabled = customBitmap != null,
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        onClick = {
                            val bmp = customBitmap ?: return@TextButton
                            val ok = CustomShortcutHelper.pinCustomShortcut(
                                context = context,
                                label = shortcutNameState.text.toString(),
                                iconBitmap = bmp,
                            )
                            Toast.makeText(
                                context,
                                context.getString(
                                    if (ok) R.string.app_icon_custom_pin_sent
                                    else R.string.app_icon_custom_pin_unsupported,
                                ),
                                Toast.LENGTH_LONG,
                            ).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        item(key = "icon_footer") {
            FooterHint(text = stringResource(R.string.app_icon_switch_done))
        }
    }
}
