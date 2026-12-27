package io.github.mangi.eta.ui.components.chat

import kotlin.random.Random

/**
 * 空对话开屏建议的展示模式。
 *
 * - [SMART]：从内置池随机抽 4 条，每次刷新换一批，给老用户一点新鲜感；
 * - [CUSTOM]：完全使用用户自定义的 1–6 条文案；
 * - [HIDDEN]：不展示建议，只留标题与输入区，方便安静地看壁纸。
 */
internal enum class EmptySuggestionMode(val wireValue: String) {
    SMART("smart"),
    CUSTOM("custom"),
    HIDDEN("hidden"),
    ;

    companion object {
        fun fromWireValue(raw: String?): EmptySuggestionMode? {
            val normalized = raw?.trim()?.lowercase().orEmpty()
            if (normalized.isEmpty()) return null
            return entries.firstOrNull { it.wireValue == normalized }
        }
    }
}

/**
 * 开屏建议抽签器。
 *
 * 池子按语义分组随机：随机只发生在「选哪几条」，「同批内顺序稳定」。
 * 每次调用 [pick] 都重新洗牌，因此用户每次回到空对话都能看到不同组合。
 */
internal object EmptySuggestionPicker {
    /** 一批展示的条数；4 条在主流手机竖屏下正好两行两列。 */
    const val BATCH_SIZE = 4

    /**
     * 从候选池中抽取指定条数。
     *
     * [seed] 用于测试固定随机序列；正式路径不传，保持每次刷新不同。
     * 池子不足 [count] 时返回全部，避免短池出现空位。
     */
    fun pick(
        pool: List<String>,
        count: Int = BATCH_SIZE,
        seed: Int? = null,
    ): List<String> {
        if (pool.isEmpty()) return emptyList()
        val distinct = pool.distinct()
        if (distinct.size <= count) return distinct
        val random = if (seed != null) Random(seed) else Random.Default
        return distinct.shuffled(random).take(count)
    }

    /**
     * 把用户自定义文案整理成可用列表。
     *
     * 去掉空行与重复项，并裁剪到上限，避免设置页留下脏数据后开屏出现空 chip。
     */
    fun sanitizeCustom(entries: List<String>): List<String> =
        entries.map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_CUSTOM)

    const val MAX_CUSTOM = 6
}
