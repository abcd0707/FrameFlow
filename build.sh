#!/usr/bin/env bash
# 构建帧流：Rust 内核 -> Gradle Compose APK
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT"

export PATH="$HOME/.cargo/bin:$PATH"

# 查找 Android SDK / NDK
SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK_DIR" ] && [ -f local.properties ]; then
    SDK_DIR="$(sed -n 's/^sdk\.dir=//p' local.properties | tail -n 1)"
fi

NDK_DIR="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
if [ -z "$NDK_DIR" ] && [ -n "$SDK_DIR" ] && [ -d "$SDK_DIR/ndk" ]; then
    NDK_DIR="$(find "$SDK_DIR/ndk" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)"
fi
if [ -z "$NDK_DIR" ]; then
    echo "未找到 Android NDK，请设置 ANDROID_NDK_HOME" >&2
    exit 1
fi

LINKER=""
for candidate in \
    "$NDK_DIR/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android24-clang" \
    "$NDK_DIR/toolchains/llvm/prebuilt/linux-aarch64/bin/aarch64-linux-android24-clang" \
    "$NDK_DIR/bin/aarch64-linux-android24-clang"; do
    if [ -x "$candidate" ]; then
        LINKER="$candidate"
        break
    fi
done
if [ -z "$LINKER" ]; then
    echo "未在 NDK 中找到 aarch64-linux-android24-clang" >&2
    exit 1
fi
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$LINKER"

echo "[1/3] 编译 Rust 内核"
(cd rust && cargo build --release --target aarch64-linux-android)
mkdir -p app/src/main/jniLibs/arm64-v8a
cp rust/target/aarch64-linux-android/release/libtranscoder_core.so app/src/main/jniLibs/arm64-v8a/

echo "[2/3] 构建 Compose APK"
"${GRADLE:-gradle}" assembleRelease --no-daemon

APK="$ROOT/app/build/outputs/apk/release/app-release.apk"
echo "[3/3] 完成：$APK"
