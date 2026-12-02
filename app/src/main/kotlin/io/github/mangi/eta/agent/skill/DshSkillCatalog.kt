package io.github.mangi.eta.agent.skill

import io.github.mangi.eta.core.AppStrings
import io.github.mangi.eta.R
import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/** dsh（DeepSeek Harness）插件索引里的一个 skill 条目。 */
internal data class DshSkillEntry(
    val name: String,
    val repository: String,
    val description: String,
    val version: String?,
)

/**
 * 拉取 dsh 插件目录，只保留 category=skill 的条目。
 *
 * 索引是 format 1 的 JSON，单个文件约 6MB，包含 7000+ 插件。
 * 这里只取技能类（229 个左右），其余 UI/模型/工具类插件需要 Node 运行时，装不了。
 */
internal object DshSkillCatalog {
    private const val INDEX_URL = "https://cdn.jsdelivr.net/npm/dsh-plugin-catalog/index.json"
    private const val MAX_BYTES = 24L * 1024 * 1024
    private const val TIMEOUT_SECONDS = 60L

    fun load(client: OkHttpClient): List<DshSkillEntry> {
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
                val body = responseBody
                val length = body.contentLength()
                if (length > MAX_BYTES) {
                    throw IOException(
                        AppStrings.get(R.string.skills_market_too_large, "插件目录过大"),
                    )
                }
                body.string()
            }
        return parse(json)
    }

    private fun parse(json: String): List<DshSkillEntry> {
        val root = JSONObject(json)
        val plugins = root.optJSONArray("plugins") ?: return emptyList()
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
        val withoutScheme = trimmed
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
        val parts = withoutScheme.split('/')
        if (parts.size < 3) return null
        if (!parts[0].equals("github.com", ignoreCase = true)) return null
        val owner = parts[1].takeIf { it.isNotBlank() } ?: return null
        val repo = parts[2].removeSuffix(".git").takeIf { it.isNotBlank() } ?: return null
        return "$owner/$repo"
    }
}
