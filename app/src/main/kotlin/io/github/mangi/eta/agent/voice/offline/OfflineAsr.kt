package io.github.mangi.eta.agent.voice.offline

import android.content.Context
import android.net.Uri
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import io.github.mangi.eta.agent.voice.audio.SpeechFailure
import io.github.mangi.eta.agent.voice.audio.SpeechErrorCode
import io.github.mangi.eta.agent.voice.local.GgufSpeechNative
import io.github.mangi.eta.agent.voice.local.LocalSpeechDownload
import io.github.mangi.eta.agent.voice.local.LocalSpeechRegistry
import java.io.Closeable
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 离线模型引擎：GGUF 走 transcribe.cpp，ONNX 走 sherpa-onnx；两者加载与推理接口完全不同。 */
internal enum class OfflineAsrEngine { ONNX, GGUF }

/**
 * 离线模型条目。体积与内存参考值直接照搬官方离线页，用户据此判断能不能在 8GB 机器上跑。
 */
internal data class OfflineAsrModel(
    val id: String,
    val displayName: String,
    val sizeLabel: String,
    val ramLabel: String,
    val engine: OfflineAsrEngine,
    val engineLabel: String,
    val description: String,
)

internal object OfflineAsrCatalog {
    val models = listOf(
        OfflineAsrModel(
            id = "qwen3-asr-q4km",
            displayName = "Qwen Q4_K_M",
            sizeLabel = "428.6 MB",
            ramLabel = "868 MiB",
            engine = OfflineAsrEngine.GGUF,
            engineLabel = "GGUF Q4_K_M",
            description = "Qwen3-ASR 4 位量化，中英长句更稳，四个量化档里体积最小。",
        ),
        OfflineAsrModel(
            id = "qwen3-asr-q5km",
            displayName = "Qwen Q5_K_M",
            sizeLabel = "495.7 MB",
            ramLabel = "948 MiB",
            engine = OfflineAsrEngine.GGUF,
            engineLabel = "GGUF Q5_K_M",
            description = "Qwen3-ASR 5 位量化，比 Q4 略准，内存占用也更高。",
        ),
        OfflineAsrModel(
            id = "sense-voice-f16",
            displayName = "SenseVoice F16",
            sizeLabel = "442.1 MB",
            ramLabel = "510 MiB",
            engine = OfflineAsrEngine.GGUF,
            engineLabel = "GGUF F16",
            description = "SenseVoice 半精度未量化，准确率最高，占用也最大。",
        ),
        OfflineAsrModel(
            id = "sense-voice-q8",
            displayName = "SenseVoice Q8_0",
            sizeLabel = "253.0 MB",
            ramLabel = "447 MiB",
            engine = OfflineAsrEngine.GGUF,
            engineLabel = "GGUF Q8_0",
            description = "SenseVoice 8 位量化，多语言说完识别；兼顾体积与量化程度。",
        ),
        OfflineAsrModel(
            id = "sense-voice-q4km",
            displayName = "SV Q4_K_M",
            sizeLabel = "209.7 MB",
            ramLabel = "372 MiB",
            engine = OfflineAsrEngine.GGUF,
            engineLabel = "GGUF Q4_K_M",
            description = "SenseVoice 4 位量化，体积最小，嘈杂环境下比 Q8 略差。",
        ),
        OfflineAsrModel(
            id = "sense-voice-int8",
            displayName = "SenseVoice INT8",
            sizeLabel = "227.7 MB",
            ramLabel = "389 MiB",
            engine = OfflineAsrEngine.ONNX,
            engineLabel = "ONNX INT8",
            description = "SenseVoice 整型量化 ONNX，sherpa-onnx 运行时；需要权重与 tokens 两个文件。",
        ),
    )

    fun find(id: String?): OfflineAsrModel? = models.firstOrNull { it.id == id }

}

internal object OfflineAsrStore {
    private const val ROOT = "offline-asr"

    fun modelDir(context: Context, modelId: String): File =
        File(context.filesDir, "$ROOT/$modelId")

    fun modelFile(context: Context, modelId: String): File? =
        modelDir(context, modelId).listFiles()
            ?.firstOrNull { it.isFile && (it.name.endsWith(".onnx") || it.name.endsWith(".gguf")) }

    fun tokensFile(context: Context, modelId: String): File? =
        modelDir(context, modelId).listFiles()
            ?.firstOrNull { it.isFile && it.name.contains("tokens", ignoreCase = true) }

    fun isReady(context: Context, modelId: String): Boolean {
        val file = modelFile(context, modelId) ?: return false
        val model = OfflineAsrCatalog.find(modelId) ?: return false
        return when (model.engine) {
            OfflineAsrEngine.ONNX -> tokensFile(context, modelId) != null
            // GGUF 只需单个权重文件，且必须确实是 .gguf 后缀，避免导入错文件后静默失败。
            OfflineAsrEngine.GGUF -> file.name.endsWith(".gguf", ignoreCase = true)
        }
    }

    /**
     * 导入用户选中的文件：模型权重与 tokens 一起落盘，同名覆盖。
     *
     * 文件名不做强校验——不同发行包的 tokens 命名不一致，只按扩展名与名字里的 tokens 归类。
     */
    suspend fun import(context: Context, modelId: String, uris: List<Uri>): Int =
        withContext(Dispatchers.IO) {
            val dir = modelDir(context, modelId).apply { mkdirs() }
            var copied = 0
            for (uri in uris) {
                val resolver = context.contentResolver
                val name = queryName(context, uri) ?: continue
                val target = File(dir, name)
                val input = resolver.openInputStream(uri) ?: continue
                input.use { source -> target.outputStream().use { sink -> source.copyTo(sink) } }
                copied++
            }
            if (copied == 0) {
                throw SpeechFailure(SpeechErrorCode.STORAGE, "没有读到可用的模型文件")
            }
            copied
        }

    private fun queryName(context: Context, uri: Uri): String? {
        val projection = arrayOf(android.provider.OpenableColumns.DISPLAY_NAME)
        context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index >= 0) return cursor.getString(index)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    fun clear(context: Context, modelId: String) {
        modelDir(context, modelId).deleteRecursively()
    }

    /**
     * 从与 LOCAL 链路相同的固定 catalog 下载模型，但落盘到 OFFLINE 自己的目录。
     * 这样两条入口共享 URL、版本、大小和 SHA-256 校验，不会重复实现下载协议。
     */
    suspend fun download(context: Context, modelId: String): Int = withContext(Dispatchers.IO) {
        val sourceId = SOURCE_IDS[modelId] ?: error("该离线模型没有可用的在线目录映射")
        if (isReady(context, modelId)) return@withContext 0
        val target = modelDir(context, modelId)
        if (target.exists()) error("已有模型目录但校验未通过，请先清理后重新下载")

        val descriptor = LocalSpeechRegistry.model(context, sourceId)
        val stage = File(target.parentFile, ".stage-$modelId-${UUID.randomUUID()}")
        check(stage.mkdir()) { "无法创建模型临时目录" }
        try {
            LocalSpeechDownload.fetch(descriptor, stage) { }
            check(stage.listFiles()?.isNotEmpty() == true) { "下载结果为空" }
            check(stage.renameTo(target)) { "无法提交模型文件" }
            target.listFiles()?.size ?: 0
        } catch (error: Throwable) {
            stage.deleteRecursively()
            throw error
        }
    }

    private val SOURCE_IDS = mapOf(
        "qwen3-asr-q4km" to "qwen3_asr_06b_q4_k_m",
        "qwen3-asr-q5km" to "qwen3_asr_06b_q5_k_m",
        "sense-voice-f16" to "sensevoice_small_f16",
        "sense-voice-q8" to "sensevoice_small_q8_0",
        "sense-voice-q4km" to "sensevoice_small_q4_k_m",
        "sense-voice-int8" to "sensevoice_small_int8",
    )
}

/**
 * SenseVoice INT8（ONNX）本机识别。整段识别：喂完整波形后一次性解码，不做流式。
 */
internal class SenseVoiceOnnxEngine(
    modelPath: String,
    tokensPath: String,
) : OfflineAsrEngineHandle {
    private val recognizer = OfflineRecognizer(
        assetManager = null,
        config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
            modelConfig = OfflineModelConfig(
                senseVoice = OfflineSenseVoiceModelConfig(
                    model = modelPath,
                    language = "auto",
                    useInverseTextNormalization = true,
                ),
                tokens = tokensPath,
                numThreads = 2,
                provider = "cpu",
            ),
        ),
    )

    override fun transcribe(samples: FloatArray): String {
        val stream = recognizer.createStream()
        return try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            recognizer.decode(stream)
            recognizer.getResult(stream).text.trim()
        } finally {
            stream.release()
        }
    }

    override fun close() = recognizer.release()

    private companion object {
        const val SAMPLE_RATE = 16_000
    }
}

/** PCM16 小端单声道转 [-1,1] 浮点，sherpa 的波形输入要求。 */
internal fun pcm16ToFloat(pcm: ByteArray): FloatArray {
    val count = pcm.size / 2
    val out = FloatArray(count)
    for (i in 0 until count) {
        val lo = pcm[i * 2].toInt() and 0xFF
        val hi = pcm[i * 2 + 1].toInt()
        val value = ((hi shl 8) or lo).toShort().toInt()
        out[i] = value / 32768f
    }
    return out
}

/**
 * 离线识别引擎的统一外壳。
 *
 * :asr 进程里只保留一个实例，按模型文件后缀决定用哪个后端，
 * 上层（Service 与调用方）不需要知道具体引擎差异。
 */
internal interface OfflineAsrEngineHandle : Closeable {
    fun transcribe(samples: FloatArray): String
}

/**
 * GGUF 引擎（transcribe.cpp + ggml）。
 *
 * 与 ONNX 的差异：只需要单个 .gguf 权重，不需要 tokens；线程数固定 3，
 * 与 Local Speech 链路的取值保持一致，避免同一台机器上两套策略给出不同耗时。
 */
internal class GgufOfflineAsrEngine(
    modelPath: String,
) : OfflineAsrEngineHandle {
    private val handle: Long = GgufSpeechNative.load(modelPath, GGUF_THREADS)

    init {
        if (handle == 0L) error("GGUF 原生模型加载失败")
    }

    override fun transcribe(samples: FloatArray): String =
        GgufSpeechNative.recognize(handle, samples).trim()

    override fun close() {
        GgufSpeechNative.release(handle)
    }

    private companion object {
        const val GGUF_THREADS = 3
    }
}

/** 根据模型文件后缀选择引擎；tokens 只有 ONNX 需要。 */
internal fun createOfflineAsrEngine(
    modelPath: String,
    tokensPath: String?,
): OfflineAsrEngineHandle = if (modelPath.endsWith(".gguf", ignoreCase = true)) {
    GgufOfflineAsrEngine(modelPath)
} else {
    requireNotNull(tokensPath) { "ONNX 模型需要 tokens 文件" }
    SenseVoiceOnnxEngine(modelPath, tokensPath)
}
