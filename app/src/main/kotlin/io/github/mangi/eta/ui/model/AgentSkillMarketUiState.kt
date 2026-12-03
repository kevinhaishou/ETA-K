package io.github.mangi.eta.ui.model

import androidx.compose.runtime.Immutable

/** 技能市场页状态：目录条目、搜索词、加载与安装进度。 */
@Immutable
data class AgentSkillMarketUiState(
    val entries: List<DshSkillItemUi> = emptyList(),
    val query: String = "",
    val isLoading: Boolean = false,
    val loadError: String? = null,
    val installingRepository: String? = null,
    val installedRepositories: Set<String> = emptySet(),
    val notice: SkillNoticeUi? = null,
    /** 是否把不可安装条目也列出来。默认关：列表只给真正能装的。 */
    val showUnavailable: Boolean = false,
) {
    /** 预筛为可安装的条目。 */
    val installable: List<DshSkillItemUi>
        get() = entries.filter { it.blockedReason == null }

    /** 预筛为不可安装的条目，带原因。 */
    val unavailable: List<DshSkillItemUi>
        get() = entries.filter { it.blockedReason != null }

    val visible: List<DshSkillItemUi>
        get() {
            val pool = if (showUnavailable) entries else installable
            val keyword = query.trim()
            if (keyword.isEmpty()) return pool
            return pool.filter { entry ->
                entry.name.contains(keyword, ignoreCase = true) ||
                    entry.repository.contains(keyword, ignoreCase = true) ||
                    entry.description.contains(keyword, ignoreCase = true)
            }
        }
}

@Immutable
data class DshSkillItemUi(
    val name: String,
    val repository: String,
    val description: String,
    val version: String?,
    /**
     * 仓库内的 Skill 子路径。为 null 表示安装该仓库里全部 SKILL.md；
     * 非 null 用于 openai/skills 这类"一个仓库装几十个技能"的目录，
     * 让每个技能成为独立可安装条目。
     */
    val path: String? = null,
    /** 仓库内可用 SKILL.md 数量；null 表示未预筛。 */
    val skillCount: Int? = null,
    /**
     * 预筛判定的不可安装原因码；null 表示可安装。
     * 取值见 [SkillUnavailableReason]。
     */
    val blockedReason: String? = null,
)

/**
 * 技能市场预筛的不可安装原因。
 *
 * 这些码来自一次性离线探测（逐个仓库下载 codeload 归档并扫描 SKILL.md），
 * 写入内置目录的 why 字段；运行时只做映射，不再联网判断。
 */
internal object SkillUnavailableReason {
    const val NO_SKILL = "NO_SKILL"
    const val TOO_LARGE = "TOO_LARGE"
    const val NOT_FOUND = "NOT_FOUND"
    const val BAD_ZIP = "BAD_ZIP"

    /** 网络/未知失败：这类条目归入"无法确认"，仍允许手动重试。 */
    const val UNKNOWN = "UNKNOWN"

    /** 是否属于"确定装不了"，不需要再让用户点一次。 */
    fun isDefinitive(code: String?): Boolean = when (code) {
        NO_SKILL, TOO_LARGE, NOT_FOUND, BAD_ZIP -> true
        else -> false
    }
}

/**
 * 条目的唯一键：同一仓库的不同路径是不同技能。
 *
 * 必须放顶层——写成类内的成员扩展属性时，类外（Store、Screen）无法解析。
 */
internal val DshSkillItemUi.key: String
    get() = if (path.isNullOrBlank()) repository else "$repository#$path"
