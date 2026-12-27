package io.github.mangi.eta.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query

/**
 * Token 用量账本。
 *
 * 独立成表而不是从消息表反算：消息表只保留每条回答的最后一次用量，
 * 中途停止、插话重启、上下文压缩都可能有多次真实计费，只有账本才能如实记账。
 *
 * 一行 = 一次完成的模型请求结算。
 */
@Entity(
    tableName = "token_usage_ledger",
    indices = [
        Index("created_at"),
        Index("conversation_id"),
        Index("day_key"),
    ],
)
internal data class TokenUsageLedgerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** 本地日期键 yyyy-MM-dd，用它做日聚合，避免每次查询都做时区换算。 */
    @ColumnInfo(name = "day_key") val dayKey: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "conversation_id") val conversationId: String?,
    /** 会话标题快照，记录时取当前标题，展示时不必再 join conversations。 */
    @ColumnInfo(name = "conversation_title") val conversationTitle: String? = null,
    @ColumnInfo(name = "run_id") val runId: String?,
    @ColumnInfo(name = "provider_name") val providerName: String,
    @ColumnInfo(name = "model_name") val modelName: String,
    /** 请求类型：chat / compact / rewrite / subagent / scheduled。 */
    @ColumnInfo(name = "request_kind") val requestKind: String,
    @ColumnInfo(name = "input_tokens") val inputTokens: Int,
    @ColumnInfo(name = "output_tokens") val outputTokens: Int,
    @ColumnInfo(name = "reasoning_tokens") val reasoningTokens: Int,
    @ColumnInfo(name = "cached_tokens") val cachedTokens: Int,
)

/** 按日聚合的结果行。 */
internal data class TokenUsageDailyRow(
    @ColumnInfo(name = "day_key") val dayKey: String,
    @ColumnInfo(name = "input_tokens") val inputTokens: Long,
    @ColumnInfo(name = "output_tokens") val outputTokens: Long,
    @ColumnInfo(name = "total_tokens") val totalTokens: Long,
    @ColumnInfo(name = "requests") val requests: Long,
)

/** 按模型聚合的结果行。 */
internal data class TokenUsageModelRow(
    @ColumnInfo(name = "provider_name") val providerName: String,
    @ColumnInfo(name = "model_name") val modelName: String,
    @ColumnInfo(name = "input_tokens") val inputTokens: Long,
    @ColumnInfo(name = "output_tokens") val outputTokens: Long,
    @ColumnInfo(name = "total_tokens") val totalTokens: Long,
    @ColumnInfo(name = "requests") val requests: Long,
)

/** 按会话聚合的结果行。 */
internal data class TokenUsageConversationRow(
    @ColumnInfo(name = "conversation_id") val conversationId: String,
    @ColumnInfo(name = "conversation_title") val conversationTitle: String?,
    @ColumnInfo(name = "total_tokens") val totalTokens: Long,
    @ColumnInfo(name = "requests") val requests: Long,
)

@Dao
internal interface TokenUsageDao {

    @Insert
    fun insert(entry: TokenUsageLedgerEntity): Long

    @Query("SELECT COUNT(*) FROM token_usage_ledger")
    fun count(): Int

    @Query("SELECT SUM(input_tokens) FROM token_usage_ledger")
    fun totalInput(): Long?

    @Query("SELECT SUM(output_tokens) FROM token_usage_ledger")
    fun totalOutput(): Long?

    @Query("SELECT SUM(input_tokens + output_tokens) FROM token_usage_ledger")
    fun totalTokens(): Long?

    @Query("SELECT COUNT(*) FROM token_usage_ledger WHERE day_key = :dayKey")
    fun requestCountForDay(dayKey: String): Int

    @Query(
        """
        SELECT day_key,
               SUM(input_tokens) AS input_tokens,
               SUM(output_tokens) AS output_tokens,
               SUM(input_tokens + output_tokens) AS total_tokens,
               COUNT(*) AS requests
        FROM token_usage_ledger
        WHERE day_key >= :fromDayKey
        GROUP BY day_key
        ORDER BY day_key ASC
        """
    )
    fun dailyTotals(fromDayKey: String): List<TokenUsageDailyRow>

    @Query(
        """
        SELECT provider_name,
               model_name,
               SUM(input_tokens) AS input_tokens,
               SUM(output_tokens) AS output_tokens,
               SUM(input_tokens + output_tokens) AS total_tokens,
               COUNT(*) AS requests
        FROM token_usage_ledger
        WHERE created_at >= :sinceEpochMs
        GROUP BY provider_name, model_name
        ORDER BY total_tokens DESC
        LIMIT :limit
        """
    )
    fun modelTotals(sinceEpochMs: Long, limit: Int): List<TokenUsageModelRow>

    @Query(
        """
        SELECT conversation_id,
               MAX(conversation_title) AS conversation_title,
               SUM(input_tokens + output_tokens) AS total_tokens,
               COUNT(*) AS requests
        FROM token_usage_ledger
        WHERE conversation_id IS NOT NULL AND created_at >= :sinceEpochMs
        GROUP BY conversation_id
        ORDER BY total_tokens DESC
        LIMIT :limit
        """
    )
    fun conversationTotals(sinceEpochMs: Long, limit: Int): List<TokenUsageConversationRow>

    @Query("DELETE FROM token_usage_ledger")
    fun clear()
}
