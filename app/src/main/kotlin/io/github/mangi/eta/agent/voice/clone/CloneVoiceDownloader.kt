package io.github.mangi.eta.agent.voice.clone

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream

/** Downloads the pinned sherpa-onnx ZipVoice distill bundle and vocoder. */
internal object CloneVoiceDownloader {
    private data class Asset(val name: String, val size: Long, val sha256: String, val url: String)

    private val MODEL = Asset(
        name = "sherpa-onnx-zipvoice-distill-int8-zh-en-emilia.tar.bz2",
        size = 109_162_785L,
        sha256 = "77219c8b40f4ee8d73a7f902305ff6c1128ef9b54461c41b4ca6ed890b6c2803",
        url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-zipvoice-distill-int8-zh-en-emilia.tar.bz2",
    )
    private val VOCODER = Asset(
        name = "vocos_24khz.onnx",
        size = 54_157_409L,
        sha256 = "bcb3b970e384161c4d634f0bb9e999ff1c471b34c9bc0b1049a5014065ed3cc0",
        url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/vocoder-models/vocos_24khz.onnx",
    )

    suspend fun download(context: Context, progress: (String) -> Unit = {}) = withContext(Dispatchers.IO) {
        val target = CloneVoiceStore.modelDir(context)
        if (CloneVoiceStore.isModelReady(context)) return@withContext
        check(!target.exists()) { "已有模型目录但校验未通过；保留现有文件，请先手动清理后重试" }
        val stage = File(target.parentFile, ".model-stage-${UUID.randomUUID()}")
        check(stage.mkdirs()) { "无法创建模型临时目录" }
        try {
            val archive = File(stage, MODEL.name)
            downloadAsset(MODEL, archive) { done, total -> progress("模型包 ${(done * 100 / total).coerceIn(0, 100)}%") }
            val unpacked = File(stage, "unpacked").apply { mkdir() }
            extractTarBz2(archive, unpacked) { done, total -> progress("解压模型 ${(done * 100 / total.coerceIn(1, Long.MAX_VALUE)).coerceIn(0, 100)}%") }
            check(archive.delete()) { "无法清理临时模型压缩包" }

            val files = unpacked.walkTopDown().filter { it.isFile }.toList()
            fun pick(keyword: String): File = files.firstOrNull { it.name.contains(keyword, ignoreCase = true) }
                ?: error("模型包缺少 $keyword 文件")
            val required = listOf(pick("tokens"), pick("encoder"), pick("decoder"))
            required.forEach { source ->
                val dest = File(stage, source.name)
                check(source.canonicalFile != dest.canonicalFile && source.copyTo(dest, overwrite = false).length() == source.length()) {
                    "模型文件复制失败：${source.name}"
                }
            }
            files.firstOrNull { it.name.equals("lexicon.txt", ignoreCase = true) }?.let { source ->
                source.copyTo(File(stage, "lexicon.txt"), overwrite = false)
            }
            val espeak = files.firstOrNull { it.parentFile?.name == "espeak-ng-data" }
            if (espeak != null) {
                val espeakRoot = generateSequence(espeak.parentFile) { it.parentFile }
                    .firstOrNull { it.name == "espeak-ng-data" }
                if (espeakRoot != null) {
                    val dest = File(stage, "espeak-ng-data")
                    check(espeakRoot.copyRecursively(dest, overwrite = false)) { "无法复制 espeak-ng-data" }
                }
            }
            downloadAsset(VOCODER, File(stage, VOCODER.name)) { done, total ->
                progress("声码器 ${(done * 100 / total).coerceIn(0, 100)}%")
            }
            unpacked.deleteRecursively()
            check(listOf("tokens", "encoder", "decoder", "vocos").all { keyword ->
                stage.listFiles()?.any { it.isFile && it.name.contains(keyword, ignoreCase = true) } == true
            }) { "下载内容缺少语音克隆必需文件" }
            check(stage.renameTo(target)) { "无法提交模型目录" }
            progress("下载完成，模型已校验就绪")
        } catch (error: Throwable) {
            stage.deleteRecursively()
            throw error
        }
    }

    private suspend fun downloadAsset(asset: Asset, output: File, progress: (Long, Long) -> Unit) {
        var url = URI(asset.url)
        var connection: HttpURLConnection? = null
        try {
            for (redirect in 0..8) {
                currentCoroutineContext().ensureActive()
                require(url.scheme == "https" && url.host in ALLOWED_HOSTS && url.userInfo == null && url.port in listOf(-1, 443)) {
                    "模型下载重定向目标不受信任"
                }
                val conn = (url.toURL().openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 20_000
                    readTimeout = 20_000
                    setRequestProperty("Accept-Encoding", "identity")
                }
                connection = conn
                val code = conn.responseCode
                if (code in REDIRECTS) {
                    check(redirect < 8) { "模型下载重定向过多" }
                    url = url.resolve(conn.getHeaderField("Location") ?: error("重定向缺少目标地址"))
                    conn.disconnect()
                    connection = null
                    continue
                }
                check(code == HttpURLConnection.HTTP_OK) { "下载 ${asset.name} 失败（HTTP $code）" }
                val length = conn.contentLengthLong
                check(length == -1L || length == asset.size) { "下载文件大小与固定模型版本不符" }
                val digest = MessageDigest.getInstance("SHA-256")
                var written = 0L
                conn.inputStream.use { input -> output.outputStream().use { sink ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        check(n > 0 && written + n <= asset.size) { "下载文件超过固定大小" }
                        sink.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                        written += n
                        progress(written, asset.size)
                    }
                    sink.fd.sync()
                } }
                check(written == asset.size) { "下载文件不完整（$written/${asset.size}）" }
                val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                check(actual == asset.sha256) { "${asset.name} SHA-256 校验失败" }
                return
            }
            error("无法完成安全重定向")
        } finally {
            connection?.disconnect()
        }
    }

    private suspend fun extractTarBz2(archive: File, destination: File, progress: (Long, Long) -> Unit) {
        val maxExpanded = 1_500_000_000L
        var expanded = 0L
        val total = archive.length()
        BZip2CompressorInputStream(archive.inputStream().buffered(), true).use { bz2 ->
            TarArchiveInputStream(bz2).use { tar ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val entry = tar.nextTarEntry ?: break
                    val name = entry.name.replace('\\', '/')
                    check(!entry.isSymbolicLink && !entry.isLink && !name.startsWith('/') &&
                        name.split('/').none { it == ".." || it.isEmpty() }) { "模型压缩包包含非法路径" }
                    val out = File(destination, name).canonicalFile
                    check(out.toPath().startsWith(destination.canonicalFile.toPath())) { "模型压缩包路径越界" }
                    if (entry.isDirectory) {
                        check(out.mkdirs() || out.isDirectory) { "无法创建模型目录" }
                        continue
                    }
                    check(entry.isFile && entry.size >= 0 && expanded + entry.size <= maxExpanded) {
                        "模型压缩包包含不支持或过大的条目"
                    }
                    check(out.parentFile?.let { it.mkdirs() || it.isDirectory } == true) { "无法创建模型子目录" }
                    out.outputStream().use { sink ->
                        val buffer = ByteArray(64 * 1024)
                        var entryBytes = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = tar.read(buffer)
                            if (n < 0) break
                            sink.write(buffer, 0, n)
                            entryBytes += n
                            expanded += n
                        }
                        check(entryBytes == entry.size) { "模型压缩包条目不完整" }
                    }
                    progress(minOf(archive.length(), expanded), total)
                }
            }
        }
    }

    private val ALLOWED_HOSTS = setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")
    private val REDIRECTS = setOf(301, 302, 303, 307, 308)
}
