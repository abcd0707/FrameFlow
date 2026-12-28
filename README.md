# 帧流 · FrameFlow

帧流（FrameFlow）是一款在 Android 设备本地完成视频转码与 HLS 处理的工具。界面使用 Jetpack Compose 构建，转码核心使用 Rust 编写，并通过 JNI 调用 FFmpeg、x265 与 Android MediaCodec。

官网：[https://abcd0707.github.io/FrameFlow/](https://abcd0707.github.io/FrameFlow/)  
下载：[GitHub Releases](https://github.com/abcd0707/FrameFlow/releases) · [蓝奏浏览器分享](https://wwr.lanzoui.com/b0188yf15e)（提取码 `368r`）  
许可证：[MIT License](LICENSE)

资料：[隐私政策](https://abcd0707.github.io/FrameFlow/privacy.html) · [用户协议](https://abcd0707.github.io/FrameFlow/terms.html) · [开源许可](https://abcd0707.github.io/FrameFlow/licenses.html)

## 界面预览

截图使用浅色主题与默认 Mochi 组件主题。

| 首页 | 转码进度 | 转码结果 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/home.webp" width="230" alt="首页"> | <img src="docs/screenshots/transcode-progress.webp" width="230" alt="转码进度"> | <img src="docs/screenshots/transcode-result.webp" width="230" alt="转码结果"> |

| 设置弹层 | MP4 转 m3u8 | m3u8 转 MP4 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/settings-sheet.webp" width="230" alt="设置弹层"> | <img src="docs/screenshots/mp4-to-m3u8.webp" width="230" alt="MP4 转 m3u8 设置"> | <img src="docs/screenshots/m3u8-to-mp4.webp" width="230" alt="m3u8 转 MP4 设置"> |

<details>
<summary>展开查看转码设置页完整长截图</summary>
<p align="center"><img src="docs/screenshots/transcode-settings-full.webp" width="280" alt="转码设置完整长截图"></p>
</details>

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
- 默认使用 Mochi 组件主题，可在设置中切换「经典 / Mochi」；主题色保持不变，Mochi 下返回按钮使用主题主色

## 技术栈

- Android 10+（minSdk 29），compileSdk 36，仅 arm64-v8a
- Kotlin + Jetpack Compose + Material 3 / Mochi Compose 0.7.0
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

## 组件主题

应用默认启用 **Mochi**，可在 **设置 → 外观 → 组件主题** 中切换为经典：

- **经典**：原有的 Material 3 控件。
- **Mochi**：来自 [mochi-compose](https://github.com/feice11/mochi-compose) 的按钮、芯片、开关、滑块、单选、图标按钮和表面卡片，带来连续圆角、弹性按压和触感反馈。
  - Mochi 模式启用 `mochiGlassMaterials()` 液态玻璃：Android 13+ 使用 AGSL，Android 10–12 自动回退到 GLSL / 毛玻璃。
  - 玻璃效果用于主操作按钮（ProminentGlass）、图标按钮、MochiTitleBar 顶栏按钮、MochiSheet 设置弹层、MochiDialog 确认框和 MochiToastHost 提示；危险操作保持实色红，播放器白色图标保持透明按钮。
  - Mochi 模式顶栏使用 `MochiTitleBar`；首页使用 `MochiLargeTitleScaffold`，历史页使用 `MochiLazyCompactTitleScaffold`，标题随滚动收起。
  - 转码设置、m3u8 工作台、MP4 转 m3u8 的顶栏背景为全宽玻璃（从页面滚动内容采样），玻璃表面直接包裹标题栏，顶栏高度与玻璃完全一致；转码设置和 MP4 转 m3u8 的底部操作栏也使用全宽玻璃表面，保留原顶部圆角轮廓。
  - 设置弹层使用 `MochiSheet`，并固定为半屏玻璃档位、内容在面板内滚动，使设置背景始终保持玻璃效果，不会在拉高后变成不透明底。内部外观、设备与性能设置使用 `MochiListSection` / `MochiListRow`，深浅色与组件主题选择使用 `MochiSegmentedControl`。
  - 页面转场统一：Mochi 主题所有页面使用 `MochiBlurCrossfade` 模糊交叉；经典主题所有页面统一使用淡入缩放，不再依赖不同页面之间的多套转场。
  - 清空历史与取消转码确认框使用 `MochiDialog`；提示条使用 `MochiToastHost`。
  - 进度页的进度环、加载指示等进度展示按要求保持原实现，不替换为 Mochi 进度组件。
  - 经典模式仍使用 Material 顶栏、ModalBottomSheet、AlertDialog 和 SnackbarHost。
  - 液态玻璃会实时采样和渲染背景，功耗和 GPU 占用高于纯色；切回“经典”即关闭。

两套风格共用 `LightColors` / `DarkColors`，切换组件主题不会改变应用的主题色；选择会保存在 `transcoder_prefs` 的 `ui_style` 键中。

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

## 许可证

本项目自有代码采用 [MIT License](LICENSE) 开源；第三方组件继续适用各自许可证。

官网、Android 应用使用的第三方组件及其许可说明见[开源许可与第三方组件](https://abcd0707.github.io/FrameFlow/licenses.html)。

## 说明

- 发布构建默认使用调试签名配置（`app/build.gradle` 中的 `signingConfig signingConfigs.debug`），正式分发前请替换为自己的签名配置。
- 构建所使用的 FFmpeg / x265 动态库为第三方预编译产物，相关版权及许可归各自项目所有。
- 应用安装后，视频转码与处理均在本机完成，不上传用户视频。
