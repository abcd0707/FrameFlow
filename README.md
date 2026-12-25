# 帧流 · FrameFlow

帧流（FrameFlow）是一款在 Android 设备本地完成视频转码与 HLS 处理的工具。界面使用 Jetpack Compose 构建，转码核心使用 Rust 编写，并通过 JNI 调用 FFmpeg、x265 与 Android MediaCodec。

## 功能

- 视频转码：支持 H.264 / H.265 / AV1 / VP9 / VP8 编码，输出 MP4 / MKV / WebM
- 双引擎：硬件 MediaCodec 与软件 FFmpeg 按需切换
- 自定义码率、分辨率、帧率、音频、编码预设与线程数
- 无损转封装：在 MP4 / MKV / WebM 之间直接切换容器，不重新编码
- m3u8 工作台：浏览文件夹、解析主播放列表、拼接分片、AES-128 解密与直接播放
- m3u8 → MP4：默认为无损快转，也可选择重新编码
- MP4 → m3u8：支持自定义分片时长、流复制与重新编码
- 本机转码进度、取消、失败重试，以及取消后清理临时文件
- 输出历史（最近 60 条）与打开历史记录
- 设备性能检测与自动参数推荐（编码器、分辨率上限、码率、线程数）
- 深浅主题、M3U8 播放器与界面背景流动色块效果

## 技术栈

- Android 10+（minSdk 29），compileSdk 36，仅 arm64-v8a
- Kotlin + Jetpack Compose + Material 3
- Rust（JNI）+ FFmpeg + x265
- Android MediaCodec 硬件编码
- 前台服务与通知

## 目录结构

```
app/                  Android 应用（Kotlin / Compose）
  src/main/kotlin/    应用代码
  src/main/jniLibs/   预编译的原生库（FFmpeg、x265、libtranscoder_core 等）
  src/main/res/       资源与图标
rust/                 Rust 转码内核
  src/                JNI 接口
  softcore/           转码、HLS 与封装逻辑
  ffmpeg-libs/        Rust 链接使用的 FFmpeg / x265 动态库
build.sh              一键构建脚本
```

## 原生依赖

仓库已包含 Android `arm64-v8a` 版本的预编译原生库：

- `app/src/main/jniLibs/arm64-v8a/`：`libavcodec.so`、`libavformat.so`、`libavutil.so`、`libswscale.so`、`libswresample.so`、`libx265.so`、`libc++_shared.so`、`libandroid-posix-semaphore.so` 与 `libtranscoder_core.so`
- `rust/ffmpeg-libs/`：与 `jniLibs` 中内容相同的 FFmpeg / x265 动态库，供 Rust 链接使用

`libtranscoder_core.so` 也会由 `build.sh` 在构建时重新编译生成。

## 环境要求

- JDK 17
- Android SDK（Platform 36）
- Android NDK（r28 或兼容版本）
- Rust stable，并安装 `aarch64-linux-android` 目标
- Gradle 9（构建使用 AGP 9.5.3 与 Kotlin 2.4.21）

## 构建

1. 配置 Android SDK / NDK。也可以在项目根目录创建 `local.properties` 并写入 `sdk.dir=...`。

   ```bash
   export ANDROID_HOME=/path/to/android-sdk
   export ANDROID_NDK_HOME=/path/to/android-ndk
   ```

2. 安装 Rust 目标：

   ```bash
   rustup target add aarch64-linux-android
   ```

3. 执行构建：

   ```bash
   GRADLE=gradle ./build.sh
   ```

   脚本会编译 Rust 内核、把 `libtranscoder_core.so` 复制到 `app/src/main/jniLibs/arm64-v8a/`，然后运行 Gradle 生成 APK。

4. APK 输出在 `app/build/outputs/apk/release/app-release.apk`。

也可以手动构建：

```bash
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android24-clang"
cd rust
cargo build --release --target aarch64-linux-android
cp target/aarch64-linux-android/release/libtranscoder_core.so ../app/src/main/jniLibs/arm64-v8a/
cd ..
gradle assembleRelease
```

## 说明

- 发布构建默认使用调试签名配置（`app/build.gradle` 中的 `signingConfig signingConfigs.debug`），正式分发前请替换为自己的签名配置。
- 构建所使用的 FFmpeg / x265 动态库为第三方预编译产物，相关版权及许可归各自项目所有。
- 应用安装后，视频转码与处理均在本机完成，不上传用户视频。
