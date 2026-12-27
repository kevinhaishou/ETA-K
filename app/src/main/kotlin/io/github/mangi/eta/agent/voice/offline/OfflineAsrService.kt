package io.github.mangi.eta.agent.voice.offline

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import io.github.mangi.eta.agent.voice.audio.SpeechErrorCode
import io.github.mangi.eta.agent.voice.audio.SpeechFailure
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 本机离线识别进程（:asr）。
 *
 * 识别放在独立进程：模型加载会吃掉几百 MiB，崩也只崩这一个进程，不牵连聊天。
 * 离线失败直接回报错误，不上传音频、不回落云端，是否改用在线服务由用户在设置里决定。
 *
 * 走 bindService 的本地绑定，不用 startService：Android 12+ 后台起服务会被要求转前台，
 * 而离线识别只是几秒的短任务，不值得挂常驻通知。
 *
 * 模型按「短时保留」处理：识别完继续驻留 [IDLE_RELEASE_MS]，期间再次识别不重新加载；
 * 空闲超时或系统内存压力下释放，不做常驻。
 */
class OfflineAsrService : Service() {

    inner class LocalBinder : Binder() {
        val service: OfflineAsrService get() = this@OfflineAsrService
    }

    private val binder = LocalBinder()
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "offline-asr")
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 只通过绑定使用；START_NOT_STICKY 避免被杀后残留空实例。
        return START_NOT_STICKY
    }

    override fun onTrimMemory(level: Int) {
        // 系统内存吃紧时立刻放开模型，下次识别再重新加载。
        releaseEngine()
        super.onTrimMemory(level)
    }

    override fun onDestroy() {
        releaseEngine()
        worker.shutdownNow()
        super.onDestroy()
    }

    /** 在后台线程整段识别；回调在主线程。 */
    fun transcribeAsync(wav: ByteArray, modelPath: String, tokensPath: String?, onDone: (String?, String?) -> Unit) {
        cancelIdleRelease()
        worker.execute {
            var text: String? = null
            var error: String? = null
            try {
                val engine = engineFor(modelPath, tokensPath)
                val pcm = if (wav.size > WAV_HEADER) wav.copyOfRange(WAV_HEADER, wav.size) else wav
                text = engine.transcribe(pcm16ToFloat(pcm))
            } catch (t: Throwable) {
                error = t.message ?: "本机识别失败"
            }
            val finalText = text
            val finalError = error
            handler.post {
                onDone(finalText, finalError)
                scheduleIdleRelease()
            }
        }
    }

    private var engine: OfflineAsrEngineHandle? = null
    private var engineKey: String? = null
    private var idleRelease: Runnable? = null

    private fun engineFor(modelPath: String, tokensPath: String?): OfflineAsrEngineHandle {
        val key = "$modelPath|${tokensPath.orEmpty()}"
        engine?.let { if (engineKey == key) return it }
        releaseEngine()
        return createOfflineAsrEngine(modelPath, tokensPath).also {
            engine = it
            engineKey = key
        }
    }

    private fun releaseEngine() {
        runCatching { engine?.close() }
        engine = null
        engineKey = null
    }

    private fun cancelIdleRelease() {
        idleRelease?.let { handler.removeCallbacks(it) }
        idleRelease = null
    }

    private fun scheduleIdleRelease() {
        cancelIdleRelease()
        val runnable = Runnable { releaseEngine() }
        idleRelease = runnable
        handler.postDelayed(runnable, IDLE_RELEASE_MS)
    }

    companion object {
        private const val WAV_HEADER = 44
        private const val IDLE_RELEASE_MS = 60_000L
        private const val BIND_TIMEOUT_MS = 8_000L

        private val handler = Handler(Looper.getMainLooper())

        /**
         * 绑定 :asr 进程并整段识别，结束后解除绑定。音频直接走内存，不进临时文件。
         *
         * [tokens] 只在 ONNX 后端需要；GGUF 权重传 null 即可，由引擎按扩展名分派。
         */
        suspend fun transcribe(context: Context, wav: ByteArray, model: File, tokens: File?): String =
            suspendCancellableCoroutine { continuation ->
                val appContext = context.applicationContext
                var connection: ServiceConnection? = null
                var bound = false

                fun unbind() {
                    if (!bound) return
                    bound = false
                    runCatching { appContext.unbindService(connection!!) }
                }

                val conn = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                        if (!continuation.isActive) {
                            unbind()
                            return
                        }
                        val local = (service as? LocalBinder)?.service
                        if (local == null) {
                            unbind()
                            if (continuation.isActive) {
                                continuation.resumeWithException(
                                    SpeechFailure(SpeechErrorCode.CONFIGURATION, "本机识别服务不可用"),
                                )
                            }
                            return
                        }
                        local.transcribeAsync(wav, model.absolutePath, tokens?.absolutePath) { text, error ->
                            unbind()
                            if (!continuation.isActive) return@transcribeAsync
                            if (error != null) {
                                continuation.resumeWithException(
                                    SpeechFailure(SpeechErrorCode.PROTOCOL, error),
                                )
                            } else {
                                continuation.resume(text.orEmpty())
                            }
                        }
                    }

                    override fun onServiceDisconnected(name: ComponentName?) {
                        bound = false
                        if (continuation.isActive) {
                            continuation.resumeWithException(
                                SpeechFailure(SpeechErrorCode.PROTOCOL, "本机识别进程已断开"),
                            )
                        }
                    }
                }
                connection = conn

                val intent = Intent(appContext, OfflineAsrService::class.java)
                val started = runCatching {
                    appContext.bindService(intent, conn, Context.BIND_AUTO_CREATE)
                }.getOrDefault(false)
                if (!started) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(
                            SpeechFailure(SpeechErrorCode.CONFIGURATION, "本机识别服务启动被系统拦截"),
                        )
                    }
                    return@suspendCancellableCoroutine
                }
                bound = true

                // 绑定超时兜底：进程被杀或系统拒绝时不能永久挂起。
                val timeout = Runnable {
                    if (continuation.isActive) {
                        unbind()
                        continuation.resumeWithException(
                            SpeechFailure(SpeechErrorCode.PROTOCOL, "本机识别进程启动超时"),
                        )
                    }
                }
                handler.postDelayed(timeout, BIND_TIMEOUT_MS)

                continuation.invokeOnCancellation {
                    handler.removeCallbacks(timeout)
                    unbind()
                }
            }
    }
}
