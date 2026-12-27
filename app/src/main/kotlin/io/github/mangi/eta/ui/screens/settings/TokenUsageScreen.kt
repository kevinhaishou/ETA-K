package io.github.mangi.eta.ui.screens.settings

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.data.repository.TokenUsageRepository
import io.github.mangi.eta.ui.components.FooterHint
import io.github.mangi.eta.ui.components.ScaffoldPage
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Token 用量面板。
 *
 * 只读聚合结果：总量、今日、近 14 天趋势、模型分布、高耗会话。
 * 数据来自账本表，因此中途停止与多次重试都能如实计入，而不是只取最后一条消息的用量。
 */
@Composable
internal fun TokenUsageScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var snapshot by remember { mutableStateOf(TokenUsageRepository.Snapshot()) }
    LaunchedEffect(Unit) {
        snapshot = TokenUsageRepository.snapshot(context)
    }
    val accent = MiuixTheme.colorScheme.primary

    ScaffoldPage(
        title = stringResource(R.string.token_usage_title),
        onBack = onBack,
    ) {
        item(key = "token_overview_title") {
            SmallTitle(stringResource(R.string.token_usage_overview))
        }
        item(key = "token_overview") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                TokenStatRow(
                    label = stringResource(R.string.token_usage_total),
                    value = formatTokens(snapshot.totalTokens),
                )
                TokenStatRow(
                    label = stringResource(R.string.token_usage_today),
                    value = formatTokens(snapshot.todayTokens),
                    hint = stringResource(R.string.token_usage_requests, snapshot.todayRequests),
                )
                TokenStatRow(
                    label = stringResource(R.string.token_usage_input_output),
                    value = "${formatTokens(snapshot.totalInput)} / ${formatTokens(snapshot.totalOutput)}",
                )
            }
        }

        item(key = "token_chart_title") {
            SmallTitle(stringResource(R.string.token_usage_trend))
        }
        item(key = "token_chart") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                val values = snapshot.daily.map { it.totalTokens.toFloat() }
                val maxValue = values.maxOrNull()?.takeIf { it > 0f } ?: 1f
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    val count = values.size.coerceAtLeast(1)
                    val gap = size.width / (count * 4f)
                    val barWidth = (size.width - gap * (count + 1)) / count
                    values.forEachIndexed { index, value ->
                        val ratio = (value / maxValue).coerceIn(0f, 1f)
                        val barHeight = size.height * ratio
                        val left = gap + index * (barWidth + gap)
                        drawRoundRect(
                            color = if (index == values.lastIndex) accent else accent.copy(alpha = 0.45f),
                            topLeft = Offset(left, size.height - barHeight),
                            size = Size(barWidth, barHeight.coerceAtLeast(0f)),
                            cornerRadius = CornerRadius(barWidth / 3f, barWidth / 3f),
                        )
                    }
                }
                Text(
                    text = stringResource(
                        R.string.token_usage_trend_hint,
                        snapshot.daily.firstOrNull()?.dayKey.orEmpty(),
                        snapshot.daily.lastOrNull()?.dayKey.orEmpty(),
                    ),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                )
            }
        }

        item(key = "token_model_title") {
            SmallTitle(stringResource(R.string.token_usage_by_model))
        }
        item(key = "token_model") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                if (snapshot.models.isEmpty()) {
                    TokenEmptyRow()
                } else {
                    snapshot.models.forEach { row ->
                        TokenStatRow(
                            label = listOf(row.providerName, row.modelName)
                                .filter { it.isNotBlank() }
                                .joinToString(" / ")
                                .ifBlank { stringResource(R.string.token_usage_unknown_model) },
                            value = formatTokens(row.totalTokens),
                            hint = stringResource(R.string.token_usage_requests, row.requests.toInt()),
                        )
                    }
                }
            }
        }

        item(key = "token_conv_title") {
            SmallTitle(stringResource(R.string.token_usage_by_conversation))
        }
        item(key = "token_conv") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                if (snapshot.conversations.isEmpty()) {
                    TokenEmptyRow()
                } else {
                    snapshot.conversations.forEach { row ->
                        TokenStatRow(
                            label = row.conversationTitle
                                ?.takeIf { it.isNotBlank() }
                                ?: row.conversationId.take(12),
                            value = formatTokens(row.totalTokens),
                            hint = stringResource(R.string.token_usage_requests, row.requests.toInt()),
                        )
                    }
                }
            }
        }

        item(key = "token_export") {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                ArrowPreference(
                    title = stringResource(R.string.token_usage_export),
                    summary = stringResource(R.string.token_usage_export_summary),
                    onClick = {
                        val csv = TokenUsageRepository.exportCsv(snapshot)
                        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(
                            android.content.ClipData.newPlainText("eta-token-usage", csv),
                        )
                        Toast.makeText(
                            context.applicationContext,
                            context.getString(R.string.token_usage_export_done),
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                )
            }
        }

        item(key = "token_footer") {
            FooterHint(text = stringResource(R.string.token_usage_footer))
        }
    }
}

@Composable
private fun TokenStatRow(
    label: String,
    value: String,
    hint: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MiuixTheme.textStyles.body1,
                color = MiuixTheme.colorScheme.onSurface,
            )
            if (hint != null) {
                Text(
                    text = hint,
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        Text(
            text = value,
            style = MiuixTheme.textStyles.body1,
            color = MiuixTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun TokenEmptyRow() {
    Text(
        text = stringResource(R.string.token_usage_empty),
        style = MiuixTheme.textStyles.footnote2,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
    )
}

/** 大数字用 k / M 缩写，避免面板上一行塞不下六七位数。 */
internal fun formatTokens(value: Long): String = when {
    value >= 1_000_000 -> String.format(java.util.Locale.US, "%.2fM", value / 1_000_000.0)
    value >= 1_000 -> String.format(java.util.Locale.US, "%.1fk", value / 1_000.0)
    else -> value.toString()
}
