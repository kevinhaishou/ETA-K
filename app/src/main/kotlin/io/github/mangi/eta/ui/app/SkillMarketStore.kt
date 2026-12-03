package io.github.mangi.eta.ui.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.skill.DshSkillCatalog
import io.github.mangi.eta.agent.skill.DshSkillEntry
import io.github.mangi.eta.agent.skill.GitHubSkillRepositoryParser
import io.github.mangi.eta.agent.skill.GitHubSkillSourceException
import io.github.mangi.eta.agent.skill.PublicGitHubSkillSource
import io.github.mangi.eta.agent.skill.SkillInstallResult
import io.github.mangi.eta.agent.skill.SkillPackageInstaller
import io.github.mangi.eta.agent.skill.SkillRuntime
import io.github.mangi.eta.ui.model.AgentSkillMarketUiState
import io.github.mangi.eta.ui.model.DshSkillItemUi
import io.github.mangi.eta.ui.model.SkillNoticeUi
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 技能市场：浏览 dsh 插件目录里的 skill 条目并一键安装。
 *
 * 只处理 category=skill 的插件（约 229 个）——它们本质是 SKILL.md 内容，
 * ETA 能直接加载。其余 UI/模型/工具类插件需要 dsh 的 Cordis 运行时，
 * 本机不引入，所以市场里不展示。
 */
internal class SkillMarketStore(
    context: Context,
    private val scope: CoroutineScope,
) {
    private val appContext = context.applicationContext
    private val client = okhttp3.OkHttpClient()

    var state by mutableStateOf(AgentSkillMarketUiState())
        private set

    private var loadedOnce = false

    /**
     * 只用随包内置的目录（231 条，73KB）。
     *
     * 不去拉 6MB 的完整索引：那个文件用 org.json 全量解析在手机上很慢，
     * 首屏会长时间空白，而且解析稍有不慎就整页失败。内置数据秒开、可离线，
     * 需要新条目时随版本更新即可。
     */
    fun loadIfNeeded() {
        if (loadedOnce) return
        loadedOnce = true
        if (state.entries.isNotEmpty()) return
        state = state.copy(isLoading = true, loadError = null)
        scope.launch(Dispatchers.IO) {
            val entries = DshSkillCatalog.loadBundled(appContext).toMarketUi()
            state = state.copy(
                isLoading = false,
                entries = entries,
                loadError = if (entries.isEmpty()) {
                    appContext.getString(R.string.skills_market_load_failed_generic)
                } else {
                    null
                },
            )
        }
    }

    fun load() {
        if (state.isLoading) return
        loadedOnce = true
        state = state.copy(isLoading = true, loadError = null)
        scope.launch(Dispatchers.IO) {
            val entries = DshSkillCatalog.loadBundled(appContext).toMarketUi()
            state = state.copy(
                isLoading = false,
                entries = entries,
                loadError = if (entries.isEmpty()) {
                    appContext.getString(R.string.skills_market_load_failed_generic)
                } else {
                    null
                },
            )
        }
    }

    /**
     * 转成 UI 模型。刻意不叫 toUi()：项目里已有 AgentTokenUsage.toUi()，
     * 同名扩展会在调用点按接收者类型竞争，导致解析到别的函数。
     */
    private fun List<DshSkillEntry>.toMarketUi(): List<DshSkillItemUi> = map { entry ->
        DshSkillItemUi(
            name = entry.name,
            repository = entry.repository,
            description = entry.description,
            version = entry.version,
            skillCount = entry.skillCount,
            blockedReason = entry.blockedReason,
            path = entry.path,
        )
    }

    fun updateQuery(value: String) {
        state = state.copy(query = value)
    }

    fun dismissNotice() {
        state = state.copy(notice = null)
    }

    /**
     * 把安装异常翻成能指导用户下一步的原因。
     *
     * GitHubSkillSourceException 带 code，按 code 给具体说法；其余走原始 message。
     * 之前所有失败都落到"无法安装该仓库"，用户看不出是没 SKILL.md、被限流还是网络问题。
     */
    private fun installFailureMessage(error: Throwable): String {
        val code = (error as? GitHubSkillSourceException)?.code
        val message = when (code) {
            "GITHUB_RATE_LIMITED" ->
                appContext.getString(R.string.skills_install_fail_rate_limited)
            "GITHUB_NOT_FOUND" ->
                appContext.getString(R.string.skills_install_fail_not_found)
            "GITHUB_NETWORK_ERROR" ->
                appContext.getString(R.string.skills_install_fail_network)
            "REPOSITORY_TREE_TOO_LARGE", "TOO_MANY_SKILL_CANDIDATES" ->
                appContext.getString(R.string.skills_install_fail_too_large)
            else -> null
        }
        return message
            ?: error.message
            ?: appContext.getString(R.string.skills_github_install_failed_generic)
    }

    fun setShowUnavailable(value: Boolean) {
        state = state.copy(showUnavailable = value)
    }

    fun install(entry: DshSkillItemUi) {
        if (state.installingRepository != null) return
        if (entry.key in state.installedRepositories) return
        state = state.copy(installingRepository = entry.key, notice = null)
        scope.launch(Dispatchers.IO) {
            var failure: SkillNoticeUi? = null
            var installedCount = 0
            runCatching {
                val repo = GitHubSkillRepositoryParser.parse(entry.repository)
                val source = PublicGitHubSkillSource(appContext.cacheDir, client)
                try {
                    val inspection = source.inspect(repo)
                    // 带 path 的条目只装该子目录；否则装仓库里全部 Skill。
                    val wanted = entry.path?.takeIf { it.isNotBlank() }
                    val paths = inspection.candidates
                        .map { it.path }
                        .filter { wanted == null || it == wanted }
                    if (paths.isEmpty()) {
                        throw IllegalStateException(
                            appContext.getString(R.string.skills_github_install_no_skill),
                        )
                    }
                    val installer = SkillPackageInstaller(
                        skillsRoot = File(SkillRuntime.skillsRoot(appContext).absolutePath),
                        indexService = SkillRuntime.createIndexService(appContext),
                    )
                    source.downloadArchive(repo).use { archive ->
                        when (
                            val result = installer.installRepositoryZip(
                                openStream = { archive.file.inputStream() },
                                selectedPaths = paths,
                            )
                        ) {
                            is SkillInstallResult.Success -> installedCount = result.installed.size
                            is SkillInstallResult.Failure ->
                                throw IllegalStateException(result.error.message)
                            is SkillInstallResult.Conflict -> throw IllegalStateException(
                                appContext.getString(R.string.skills_github_install_conflict),
                            )
                        }
                    }
                } finally {
                    runCatching { source.close() }
                }
            }.onFailure { error ->
                failure = SkillNoticeUi(
                    id = System.currentTimeMillis(),
                    title = appContext.getString(R.string.skills_github_install_failed),
                    message = installFailureMessage(error),
                    isError = true,
                )
            }
            val ok = failure == null
            state = state.copy(
                installingRepository = null,
                installedRepositories = if (ok) {
                    state.installedRepositories + entry.key
                } else {
                    state.installedRepositories
                },
                notice = failure ?: SkillNoticeUi(
                    id = System.currentTimeMillis(),
                    title = appContext.getString(R.string.skills_github_install_title),
                    message = appContext.getString(R.string.skills_github_install_ok, installedCount),
                    isError = false,
                ),
            )
        }
    }
}
