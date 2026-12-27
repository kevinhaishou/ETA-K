#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NDK="${ANDROID_NDK_HOME:-/usr/lib/android-sdk/ndk/30.0.16248370}"
HOST="linux-x86_64"
ABI="arm64-v8a"
TARGET="aarch64-linux-android"
APK="$ROOT/app/build/outputs/apk/debug/Eta-v4.0.2-etak-debug.apk"

export PATH="/root/.cargo/bin:$PATH:$NDK/toolchains/llvm/prebuilt/$HOST/bin"
export RUSTUP_HOME="${RUSTUP_HOME:-/root/.rustup}"
export CARGO_HOME="${CARGO_HOME:-/root/.cargo}"

if ! command -v cargo >/dev/null 2>&1; then
  echo "cargo not found (expected /root/.cargo/bin/cargo)" >&2
  exit 1
fi
if [ ! -x "$NDK/toolchains/llvm/prebuilt/$HOST/bin/aarch64-linux-android34-clang" ]; then
  echo "Android NDK linker missing: $NDK" >&2
  exit 1
fi

cd "$ROOT/native/eta_video"
cargo test
cargo build --release --target "$TARGET"
mkdir -p "$ROOT/app/src/main/jniLibs/$ABI"
cp -f "target/$TARGET/release/libeta_video.so" \
  "$ROOT/app/src/main/jniLibs/$ABI/libeta_video.so"

cd "$ROOT"
rm -f "$ROOT"/app/build/outputs/apk/debug/*.apk
taskset -c 0 nice -n 19 ionice -c 3 \
  ./gradlew --no-daemon --no-configuration-cache --max-workers=1 :app:assembleDebug

if [ "${1:-}" = "--install" ]; then
  # Linux chroot 里没有 /system，pm 与 adb 都不可用；装机必须切到 Android 环境。
  if command -v pm >/dev/null 2>&1; then
    pm install -r "$APK"
  elif command -v adb >/dev/null 2>&1 && adb shell true >/dev/null 2>&1; then
    adb install -r "$APK"
  else
    echo "当前环境无法装机（Linux chroot 无 pm/adb）。" >&2
    echo "请在 Android 环境执行：" >&2
    echo "  pm install -r /data/local/tmp/eta/ETA-K/app/build/outputs/apk/debug/Eta-v4.0.2-etak-debug.apk" >&2
    exit 2
  fi
fi

printf 'APK: %s\n' "$APK"
sha256sum "$APK"
