package io.github.mangi.eta.data.repository

import android.content.Context
import io.github.mangi.eta.ui.model.TokenUsageUi
import io.github.mangi.eta.data.db.EtaDatabase
import io.github.mangi.eta.data.db.TokenUsageConversationRow
import io.github.mangi.eta.data.db.TokenUsageDailyRow
import io.github.mangi.eta.data.db.TokenUsageLedgerEntity
import io.github.mangi.eta.data.db.TokenUsageModelRow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Token 用量账本。
 *
 * 每次模型请求结算时追加一行，面板只读聚合结果；
 * 写账失败一律吞掉，统计功能不能反过来影响正常对话。
 */
internal object TokenUsageRepository {

    private const val DAY_KEY_PATTERN = "yyyy-MM-dd"

    fun dayKeyOf(timestampMs: Long): String =
        SimpleDateFormat(DAY_KEY_PATTERN, Locale.US).format(Date(timestampMs))

    /** 记录一次请求结算；用量全为 0 时不写，避免空行污染。 */
    suspend fun record(
        context: Context,
        conversationId: String?,
        runId: String?,
        providerName: String,
        modelName: String,
        requestKind: String,
        usage: TokenUsageUi?,
        conversationTitle: String? = null,
    ) = withContext(Dispatchers.IO) {
        if (usage == null) return@withContext
        val input = usage.inputTokens ?: 0
        val output = usage.outputTokens ?: 0
        if (input <= 0 && output <= 0) return@withContext
        val now = System.currentTimeMillis()
        runCatching {
            EtaDatabase.get(context).tokenUsageDao().insert(
                TokenUsageLedgerEntity(
                    dayKey = dayKeyOf(now),
                    createdAt = now,
                    conversationId = conversationId,
                    runId = runId,
                    providerName = providerName,
                    modelName = modelName,
                    conversationTitle = conversationTitle,
                    requestKind = requestKind,
                    inputTokens = input,
                    outputTokens = output,
                    reasoningTokens = usage.reasoningTokens ?: 0,
                    cachedTokens = usage.cachedTokens ?: 0,
                ),
            )
        }
    }

    /** 面板快照。 */
    data class Snapshot(
        val totalTokens: Long = 0L,
        val totalInput: Long = 0L,
        val totalOutput: Long = 0L,
        val todayTokens: Long = 0L,
        val todayRequests: Int = 0,
        /** 最近 14 天，按日期升序，缺的日期补 0。 */
        val daily: List<DailyPoint> = emptyList(),
        val models: List<TokenUsageModelRow> = emptyList(),
        val conversations: List<TokenUsageConversationRow> = emptyList(),
    )

    data class DailyPoint(val dayKey: String, val totalTokens: Long, val requests: Long)

    suspend fun snapshot(context: Context, recentDays: Int = 14): Snapshot = withContext(Dispatchers.IO) {
        runCatching {
            val dao = EtaDatabase.get(context).tokenUsageDao()
            val fromDayKey = dayKeyOf(System.currentTimeMillis() - (recentDays - 1).toLong() * 86_400_000L)
            val rows = dao.dailyTotals(fromDayKey)
            val todayKey = dayKeyOf(System.currentTimeMillis())
            // 补齐空白日期：图表需要连续横轴，否则「没用的那天」会凭空消失。
            val byDay = rows.associateBy { it.dayKey }
            val filled = (0 until recentDays).map { offset ->
                val stamp = System.currentTimeMillis() - (recentDays - 1 - offset).toLong() * 86_400_000L
                val key = dayKeyOf(stamp)
                val row: TokenUsageDailyRow? = byDay[key]
                DailyPoint(
                    dayKey = key,
                    totalTokens = row?.totalTokens ?: 0L,
                    requests = row?.requests ?: 0L,
                )
            }
            val today = byDay[todayKey]
            Snapshot(
                totalTokens = dao.totalTokens() ?: 0L,
                totalInput = dao.totalInput() ?: 0L,
                totalOutput = dao.totalOutput() ?: 0L,
                todayTokens = today?.totalTokens ?: 0L,
                todayRequests = today?.requests?.toInt() ?: 0,
                daily = filled,
                models = dao.modelTotals(0L, 8),
                conversations = dao.conversationTotals(0L, 8),
            )
        }.getOrDefault(Snapshot())
    }

    /** 导出周期报表文本，便于用户自己留存或贴到别处。 */
    fun exportCsv(snapshot: Snapshot): String = buildString {
        appendLine("day,total_tokens,requests")
        snapshot.daily.forEach { point ->
            appendLine("${point.dayKey},${point.totalTokens},${point.requests}")
        }
    }
}
