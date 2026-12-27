# eta_video

ETA-K 的视频容器元数据探测库，用 Rust 实现，编译为 `libeta_video.so` 打进 APK。

## 为什么要有它

`MediaMetadataRetriever.setDataSource()` 在部分荣耀/华为 ROM 上会退化成整文件扫描，
聊天里每张视频卡都要几百毫秒到数秒才能拿到时长与画面比例。MP4/MOV 的 `moov` 头是
纯字节结构，不需要解码，本库直接线性扫描盒子拿到时长、宽高、旋转角与轨道类型。

不支持或解析失败时返回 `ok=0`，Kotlin 侧自动回落到 `MediaMetadataRetriever`，
不会因为原生库缺失导致功能退化。

## 构建

```bash
export PATH=$HOME/.cargo/bin:$PATH
export NDK=/usr/lib/android-sdk/ndk/30.0.16248370
export PATH="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"

cd native/eta_video
cargo test                                    # 宿主单元测试
cargo build --release --target aarch64-linux-android
cp target/aarch64-linux-android/release/libeta_video.so \
   ../../app/src/main/jniLibs/arm64-v8a/
```

## 链接说明

NDK r30 移除了独立的 `libunwind`（已并入 libc++），但 Rust 预编译的 std 仍把
`-lunwind` 写死在链接参数里。`shim/` 目录放了指向 `libc++` 的同名软链，并在
`.cargo/config.toml` 里把它加进库搜索路径，避免为此重编 std。

## 跨语言约定

`NativeVideoProbe.nativeProbeAlloc(path)` 返回 `long[8]`：

| 索引 | 含义 |
|---|---|
| 0 | ok（1 表示解析成功） |
| 1 | durationMs |
| 2 | width（已按旋转方向修正） |
| 3 | height（同上） |
| 4 | rotation（0/90/180/270） |
| 5 | hasVideo |
| 6 | hasAudio |
| 7 | error（0 无 / 1 打不开 / 2 格式不支持 / 3 找不到 moov） |

改动字段顺序必须同步 `NativeVideoProbe.kt` 与 `src/lib.rs`。
