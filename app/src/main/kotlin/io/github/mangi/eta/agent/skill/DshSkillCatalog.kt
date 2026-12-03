package io.github.mangi.eta.agent.skill

import android.content.Context
import io.github.mangi.eta.R
import io.github.mangi.eta.core.AppStrings
import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/** dsh（DeepSeek Harness）插件索引里的一个 skill 条目。 */
internal data class DshSkillEntry(
    val name: String,
    val repository: String,
    val description: String,
    val version: String?,
    /** 预筛结果：仓库里 SKILL.md 的个数；null 表示未预筛（联网刷新路径）。 */
    val skillCount: Int? = null,
    /** 预筛判定的不可安装原因码；null 表示可安装或未预筛。 */
    val blockedReason: String? = null,
    /** 仓库内的 Skill 子路径；null 表示装整个仓库。 */
    val path: String? = null,
)

/**
 * dsh 技能目录。
 *
 * 默认读随包内置的 assets/dsh_skills.json（231 条，73KB）——秒开、离线可用。
 * 内置数据来自 cdn.jsdelivr.net/npm/dsh-plugin-catalog/index.json 的
 * category=skill 子集；完整索引 6MB、7000+ 条目，用 org.json 全量解析在手机上
 * 又慢又容易失败，不适合每次打开页面都拉。
 *
 * [loadRemote] 保留联网刷新路径：索引更新后用它可以拿到新条目，但页面的
 * 首屏永远先给内置数据。
 */
internal object DshSkillCatalog {
    private const val ASSET_NAME = "dsh_skills.json"
    private const val INDEX_URL = "https://cdn.jsdelivr.net/npm/dsh-plugin-catalog/index.json"
    private const val MAX_BYTES = 24L * 1024 * 1024
    private const val TIMEOUT_SECONDS = 60L

    /** 读内置目录。失败返回空列表，不抛异常。 */
    fun loadBundled(context: Context): List<DshSkillEntry> = runCatching {
        val json = context.assets.open(ASSET_NAME).use { it.readBytes().decodeToString() }
        parseBundled(json)
    }.getOrDefault(emptyList())

    /** 联网拉完整索引并筛出 skill 类。 */
    fun loadRemote(client: OkHttpClient): List<DshSkillEntry> {
        val request = Request.Builder().url(INDEX_URL).get().build()
        val json = client.newBuilder()
            .callTimeout(TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
            .build()
            .newCall(request)
            .execute()
            .use { response ->
                if (!response.isSuccessful) {
                    throw IOException(
                        AppStrings.get(
                            R.string.skills_market_load_failed,
                            "无法读取插件目录（HTTP %1\$d）",
                            response.code,
                        ),
                    )
                }
                val responseBody = response.body
                if (responseBody == null) {
                    throw IOException(
                        AppStrings.get(R.string.skills_market_load_failed_generic, "插件目录为空"),
                    )
                }
                if (responseBody.contentLength() > MAX_BYTES) {
                    throw IOException(
                        AppStrings.get(R.string.skills_market_too_large, "插件目录过大"),
                    )
                }
                responseBody.string()
            }
        return parseRemote(json)
    }

    private fun parseBundled(json: String): List<DshSkillEntry> {
        val array = JSONArray(json)
        val result = ArrayList<DshSkillEntry>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val repository = item.optString("repo").takeIf { it.isNotBlank() } ?: continue
            // 内置目录带预筛结果：skills 为可用 SKILL.md 数，why 为不可安装原因码。
            // 两者来自一次性离线探测（逐个仓库下 codeload 归档扫 SKILL.md），
            // 运行时不再联网判断，打开页面即可确定哪些条目能装。
            val skillCount = item.optInt("skills", 0).takeIf { item.has("skills") }
            val why = item.optString("why").takeIf { it.isNotBlank() }
            result += DshSkillEntry(
                name = item.optString("name").ifBlank { repository.substringAfterLast('/') },
                repository = repository,
                description = item.optString("desc"),
                version = item.optString("ver").takeIf { it.isNotBlank() },
                skillCount = skillCount,
                blockedReason = why,
                path = item.optString("path").takeIf { it.isNotBlank() },
            )
        }
        return result
    }

    private fun parseRemote(json: String): List<DshSkillEntry> {
        val plugins = JSONObject(json).optJSONArray("plugins") ?: return emptyList()
        val result = ArrayList<DshSkillEntry>(plugins.length() / 8)
        for (index in 0 until plugins.length()) {
            val plugin = plugins.optJSONObject(index) ?: continue
            val category = plugin.optJSONObject("metadata")?.optString("category").orEmpty()
            if (category != "skill") continue
            val repoUrl = plugin.optJSONObject("repository")?.optString("url").orEmpty()
            val slug = repoUrl.toGitHubSlug() ?: continue
            val name = plugin.optString("name").ifBlank { slug.substringAfterLast('/') }
            val description = plugin.optJSONObject("description")?.let { desc ->
                desc.optString("zh").ifBlank { desc.optString("en") }
            }.orEmpty()
            val version = plugin.optJSONArray("versions")
                ?.optJSONObject(0)
                ?.optString("version")
                ?.takeIf { it.isNotBlank() }
            result += DshSkillEntry(
                name = name,
                repository = slug,
                description = description,
                version = version,
            )
        }
        return result.sortedBy { it.name.lowercase() }
    }

    /** 把 https://github.com/owner/repo(.git)(/tree/...) 归一化成 owner/repo。 */
    private fun String.toGitHubSlug(): String? {
        val trimmed = trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        var withoutScheme = trimmed
        for (prefix in listOf("https://", "http://", "www.")) {
            if (withoutScheme.startsWith(prefix)) withoutScheme = withoutScheme.removePrefix(prefix)
        }
        val parts = withoutScheme.split('/')
        if (parts.size < 3) return null
        if (!parts[0].equals("github.com", ignoreCase = true)) return null
        val owner = parts[1].takeIf { it.isNotBlank() } ?: return null
        val repo = parts[2].removeSuffix(".git").takeIf { it.isNotBlank() } ?: return null
        return "$owner/$repo"
    }
}
