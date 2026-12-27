package io.github.mangi.eta.ui.markdown.rich

import java.io.File

/**
 * 视频容器元数据的原生探测入口。
 *
 * 走 Rust 编译的 `libeta_video.so`（标准 JNI），只读容器头部就拿到时长 / 宽高 /
 * 旋转 / 音视频轨，避免 `MediaMetadataRetriever` 在部分 ROM 上退化成整文件扫描。
 * 原生库缺失或解析失败返回 null，调用方退回系统解析器。
 *
 * 原生侧返回 `long[8]`，索引含义：0=ok 1=durationMs 2=width 3=height
 * 4=rotation 5=hasVideo 6=hasAudio 7=error。
 */
internal object NativeVideoProbe {

    data class Meta(
        val durationMs: Long,
        val width: Int,
        val height: Int,
        val rotation: Int,
        val hasVideo: Boolean,
        val hasAudio: Boolean,
    )

    @Volatile
    private var loadState: Int = 0 // 0 未尝试 / 1 成功 / 2 失败

    private fun ensureLoaded(): Boolean {
        if (loadState == 1) return true
        if (loadState == 2) return false
        synchronized(this) {
            if (loadState != 0) return loadState == 1
            loadState = runCatching {
                System.loadLibrary("eta_video")
                1
            }.getOrDefault(2)
            return loadState == 1
        }
    }

    /**
     * 探测本地视频元数据。
     *
     * 仅支持 MP4/MOV 系列（`moov` 在文件头部 2 MiB 内）。其它格式或解析失败返回
     * null，由调用方回落到 `MediaMetadataRetriever`。
     */
    fun probe(path: String): Meta? {
        if (path.isBlank() || !ensureLoaded()) return null
        val file = File(path)
        if (!file.isFile || !file.canRead()) return null
        return runCatching {
            val values = nativeProbeAlloc(file.absolutePath) ?: return@runCatching null
            if (values.size != 8 || values[0] != 1L) return@runCatching null
            Meta(
                durationMs = values[1],
                width = values[2].toInt(),
                height = values[3].toInt(),
                rotation = values[4].toInt(),
                hasVideo = values[5] == 1L,
                hasAudio = values[6] == 1L,
            )
        }.getOrNull()
    }

    /** 原生实现位于 `native/eta_video/src/lib.rs`，符号名需与包名类名严格一致。 */
    private external fun nativeProbeAlloc(path: String): LongArray?
}
