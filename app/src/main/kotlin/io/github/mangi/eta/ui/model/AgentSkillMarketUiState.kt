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
) {
    val visible: List<DshSkillItemUi>
        get() {
            val keyword = query.trim()
            if (keyword.isEmpty()) return entries
            return entries.filter { entry ->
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
)
