#![allow(non_snake_case, non_camel_case_types, dead_code, unsafe_op_in_unsafe_fn)]

mod gl;
mod sys;

use std::ffi::{c_char, c_void, CStr, CString};
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::ptr::{null_mut};
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, Ordering};
use std::sync::Mutex;

use jni::objects::{GlobalRef, JObject, JString, JValue};
use jni::sys::{jboolean, jbyteArray, jfloat, jint, jlong, jstring};
use jni::JNIEnv;

use gl::GlContext;
use sys::*;

struct SoftwareHooks;

impl softcore::Hooks for SoftwareHooks {
    fn log(&self, message: &str) {
        log_line(message);
    }

    fn progress(&self, fraction: f32, frames: u64) {
        let value = if fraction.is_finite() {
            fraction.clamp(0.0, 1.0)
        } else {
            0.0
        };
        PROGRESS.store(value.to_bits(), Ordering::Relaxed);
        FRAMES.store(frames, Ordering::Relaxed);
    }

    fn is_cancelled(&self) -> bool {
        CANCEL.load(Ordering::Relaxed)
    }
}

extern "C" {
    fn android_get_device_api_level() -> i32;
}

static CANCEL: AtomicBool = AtomicBool::new(false);
static RUNNING: AtomicBool = AtomicBool::new(false);
static PROGRESS: AtomicU32 = AtomicU32::new(0);
static FRAMES: AtomicU64 = AtomicU64::new(0);
static LAST_ERROR: Mutex<String> = Mutex::new(String::new());
static LOG: Mutex<String> = Mutex::new(String::new());

enum JobError {
    Canceled,
    Message(String),
}

impl From<String> for JobError {
    fn from(s: String) -> Self {
        JobError::Message(s)
    }
}

fn set_error(message: &str) {
    if let Ok(mut guard) = LAST_ERROR.lock() {
        *guard = message.to_string();
    }
}

fn log_line(message: impl AsRef<str>) {
    if let Ok(mut guard) = LOG.lock() {
        if guard.len() >= 80_000 {
            return;
        }
        guard.push_str(message.as_ref());
        guard.push('\n');
    }
}

fn clear_log() {
    if let Ok(mut guard) = LOG.lock() {
        guard.clear();
    }
}

fn fail<T>(message: impl Into<String>) -> Result<T, JobError> {
    Err(JobError::Message(message.into()))
}

fn ck(status: MediaStatus, what: &str) -> Result<(), JobError> {
    if status == AMEDIA_OK {
        Ok(())
    } else {
        Err(JobError::Message(format!("{what}（错误码 {status}）")))
    }
}

unsafe fn fmt_i32(fmt: *mut AMediaFormat, key: &CStr) -> Option<i32> {
    let mut v: i32 = 0;
    if AMediaFormat_getInt32(fmt, key.as_ptr(), &mut v) {
        Some(v)
    } else {
        None
    }
}

unsafe fn fmt_i64(fmt: *mut AMediaFormat, key: &CStr) -> Option<i64> {
    let mut v: i64 = 0;
    if AMediaFormat_getInt64(fmt, key.as_ptr(), &mut v) {
        Some(v)
    } else {
        None
    }
}

unsafe fn fmt_str(fmt: *mut AMediaFormat, key: &CStr) -> Option<String> {
    if fmt.is_null() {
        return None;
    }
    let mut p: *const c_char = std::ptr::null();
    if AMediaFormat_getString(fmt, key.as_ptr(), &mut p) && !p.is_null() {
        Some(CStr::from_ptr(p).to_string_lossy().into_owned())
    } else {
        None
    }
}

struct Params {
    input_fd: i32,
    output_fd: i32,
    offset: i64,
    length: i64,
    duration_us: i64,
    target_mime: String,
    width: i32,
    height: i32,
    bitrate: i32,
    fps: i32,
    keep_audio: bool,
    encoder_name: String,
}

struct AudioPump {
    ext: *mut AMediaExtractor,
    buf: Vec<u8>,
    pending: Option<(i64, usize)>,
    eof: bool,
}

impl AudioPump {
    unsafe fn new(ext: *mut AMediaExtractor) -> Self {
        AudioPump {
            ext,
            buf: vec![0u8; 1 << 20],
            pending: None,
            eof: false,
        }
    }

    unsafe fn load(&mut self) -> Result<(), JobError> {
        if self.pending.is_some() || self.eof {
            return Ok(());
        }
        loop {
            let size = AMediaExtractor_readSampleData(self.ext, self.buf.as_mut_ptr(), self.buf.len());
            let pts = AMediaExtractor_getSampleTime(self.ext);
            let advanced = if size >= 0 {
                AMediaExtractor_advance(self.ext)
            } else {
                false
            };
            if size > 0 && pts >= 0 {
                self.pending = Some((pts, size as usize));
            }
            if !advanced {
                self.eof = true;
            }
            if self.pending.is_some() || self.eof || size < 0 {
                break;
            }
        }
        Ok(())
    }

    unsafe fn pump(
        &mut self,
        limit_us: Option<i64>,
        muxer: *mut AMediaMuxer,
        mux_track: isize,
        muxer_started: bool,
    ) -> Result<(), JobError> {
        loop {
            if CANCEL.load(Ordering::Relaxed) {
                return Err(JobError::Canceled);
            }
            self.load()?;
            let (pts, size) = match self.pending {
                Some(v) => v,
                None => break,
            };
            if let Some(limit) = limit_us {
                if pts > limit {
                    break;
                }
            }
            if mux_track < 0 || !muxer_started {
                return fail("音频轨尚未就绪");
            }
            let info = AMediaCodecBufferInfo {
                offset: 0,
                size: size as i32,
                presentation_time_us: pts,
                flags: 0,
            };
            ck(
                AMediaMuxer_writeSampleData(
                    muxer,
                    mux_track as usize,
                    self.buf.as_ptr(),
                    &info,
                ),
                "写入音频数据失败",
            )?;
            self.pending = None;
        }
        Ok(())
    }
}

struct Session {
    ext_video: Option<*mut AMediaExtractor>,
    ext_audio: Option<*mut AMediaExtractor>,
    audio_fd: Option<i32>,
    src_video_format: Option<*mut AMediaFormat>,
    audio_format: Option<*mut AMediaFormat>,
    muxer: Option<*mut AMediaMuxer>,
    encoder: Option<*mut AMediaCodec>,
    encoder_started: bool,
    decoder: Option<*mut AMediaCodec>,
    decoder_started: bool,
    gl: Option<GlContext>,
    decoder_window: Option<*mut ANativeWindow>,
    encoder_window: Option<*mut ANativeWindow>,
    surface_texture: Option<*mut ASurfaceTexture>,
    st_ref: Option<GlobalRef>,
}

impl Session {
    fn new() -> Self {
        Session {
            ext_video: None,
            ext_audio: None,
            audio_fd: None,
            src_video_format: None,
            audio_format: None,
            muxer: None,
            encoder: None,
            encoder_started: false,
            decoder: None,
            decoder_started: false,
            gl: None,
            decoder_window: None,
            encoder_window: None,
            surface_texture: None,
            st_ref: None,
        }
    }

    unsafe fn cleanup(&mut self) {
        if let Some(enc) = self.encoder {
            if self.encoder_started {
                let _ = AMediaCodec_stop(enc);
            }
            self.encoder_started = false;
        }
        if let Some(dec) = self.decoder {
            if self.decoder_started {
                let _ = AMediaCodec_stop(dec);
            }
            self.decoder_started = false;
        }
        // 先销毁 EGL 画布，再释放屏幕/窗口与编解码器
        self.gl = None;
        if let Some(st) = self.surface_texture.take() {
            ASurfaceTexture_release(st);
        }
        self.st_ref = None;
        if let Some(w) = self.decoder_window.take() {
            ANativeWindow_release(w);
        }
        if let Some(w) = self.encoder_window.take() {
            ANativeWindow_release(w);
        }
        if let Some(c) = self.encoder.take() {
            AMediaCodec_delete(c);
        }
        if let Some(c) = self.decoder.take() {
            AMediaCodec_delete(c);
        }
        if let Some(m) = self.muxer.take() {
            AMediaMuxer_delete(m);
        }
        if let Some(f) = self.audio_format.take() {
            AMediaFormat_delete(f);
        }
        if let Some(f) = self.src_video_format.take() {
            AMediaFormat_delete(f);
        }
        if let Some(ex) = self.ext_audio.take() {
            AMediaExtractor_delete(ex);
        }
        if let Some(ex) = self.ext_video.take() {
            AMediaExtractor_delete(ex);
        }
        if let Some(fd) = self.audio_fd.take() {
            close(fd);
        }
    }
}

impl Drop for Session {
    fn drop(&mut self) {
        unsafe {
            self.cleanup();
        }
    }
}

unsafe fn drain_encoder(
    enc: *mut AMediaCodec,
    muxer: *mut AMediaMuxer,
    muxer_started: &mut bool,
    video_track: &mut isize,
    audio: &mut Option<AudioPump>,
    audio_track: isize,
    timeout_us: i64,
    encoder_finished: &mut bool,
    api_level: i32,
) -> Result<(), JobError> {
    loop {
        let mut info = AMediaCodecBufferInfo::default();
        let idx = AMediaCodec_dequeueOutputBuffer(enc, &mut info, timeout_us);
        if idx >= 0 {
            let index = idx as usize;
            let flags = info.flags;
            let size = info.size;
            let mut data_ptr: *mut u8 = null_mut();
            if size > 0 && (flags & AMEDIACODEC_BUFFER_FLAG_CODEC_CONFIG) == 0 {
                let mut out_size: usize = 0;
                let base = AMediaCodec_getOutputBuffer(enc, index, &mut out_size);
                if base.is_null() {
                    return fail("编码器输出缓冲区无效");
                }
                data_ptr = if api_level >= 35 && info.offset > 0 {
                    base.add(info.offset as usize)
                } else {
                    base
                };
            }

            if (flags & AMEDIACODEC_BUFFER_FLAG_CODEC_CONFIG) == 0
                && size > 0
                && !data_ptr.is_null()
            {
                if !*muxer_started || *video_track < 0 {
                    return fail("视频轨尚未写入封装器");
                }
                if let Some(pump) = audio.as_mut() {
                    pump.pump(Some(info.presentation_time_us), muxer, audio_track, *muxer_started)?;
                }
                let write_info = AMediaCodecBufferInfo {
                    offset: 0,
                    size,
                    presentation_time_us: info.presentation_time_us,
                    flags,
                };
                ck(
                    AMediaMuxer_writeSampleData(
                        muxer,
                        *video_track as usize,
                        data_ptr,
                        &write_info,
                    ),
                    "写入视频数据失败",
                )?;
            }
            ck(
                AMediaCodec_releaseOutputBuffer(enc, index, false),
                "释放编码输出失败",
            )?;
            if (flags & AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM) != 0 {
                *encoder_finished = true;
                break;
            }
            continue;
        } else if idx == AMEDIACODEC_INFO_TRY_AGAIN_LATER {
            break;
        } else if idx == AMEDIACODEC_INFO_OUTPUT_FORMAT_CHANGED {
            let fmt = AMediaCodec_getOutputFormat(enc);
            if fmt.is_null() {
                return fail("无法获取编码输出格式");
            }
            if *video_track < 0 {
                let track = AMediaMuxer_addTrack(muxer, fmt);
                AMediaFormat_delete(fmt);
                if track < 0 {
                    return fail(format!("无法添加视频轨（错误码 {track}）"));
                }
                *video_track = track;
                ck(AMediaMuxer_start(muxer), "启动封装器失败")?;
                *muxer_started = true;
            } else {
                AMediaFormat_delete(fmt);
            }
            continue;
        } else if idx == AMEDIACODEC_INFO_OUTPUT_BUFFERS_CHANGED {
            continue;
        } else {
            return fail(format!("编码器异常（{idx}）"));
        }
    }
    Ok(())
}

unsafe fn run_job(env: &mut JNIEnv, p: Params) -> Result<(), JobError> {
    let mut s = Session::new();

    // ---------- 1. 打开输入，找视频轨 ----------
    let ex_v = AMediaExtractor_new();
    if ex_v.is_null() {
        return fail("无法创建视频解封装器");
    }
    s.ext_video = Some(ex_v);
    ck(
        AMediaExtractor_setDataSourceFd(ex_v, p.input_fd, p.offset, p.length),
        "无法读取输入视频，请换一个文件试试",
    )?;

    let track_count = AMediaExtractor_getTrackCount(ex_v);
    let mut video_track_idx: Option<usize> = None;
    let mut src_mime: Option<String> = None;
    for i in 0..track_count {
        let fmt = AMediaExtractor_getTrackFormat(ex_v, i);
        if fmt.is_null() {
            continue;
        }
        let mime = fmt_str(fmt, c"mime");
        let is_video = mime.as_deref().map(|m| m.starts_with("video/")).unwrap_or(false);
        if is_video && video_track_idx.is_none() {
            video_track_idx = Some(i);
            src_mime = mime;
            s.src_video_format = Some(fmt);
        } else {
            AMediaFormat_delete(fmt);
        }
    }
    let video_track = match video_track_idx {
        Some(i) => i,
        None => return fail("文件里没有可用的视频轨"),
    };
    let src_mime = match src_mime {
        Some(m) => m,
        None => return fail("无法识别视频编码"),
    };
    ck(
        AMediaExtractor_selectTrack(ex_v, video_track),
        "选择视频轨失败",
    )?;
    let src_fmt = s.src_video_format.unwrap();
    let src_w = fmt_i32(src_fmt, c"width").unwrap_or(0);
    let src_h = fmt_i32(src_fmt, c"height").unwrap_or(0);
    let raw_rotation = fmt_i32(src_fmt, c"rotation-degrees").unwrap_or(0);
    let rotation = (((raw_rotation as f32 / 90.0).round() as i32 % 4 + 4) % 4) * 90;
    // 不让解码器把旋转元数据带进 SurfaceTexture 的变换矩阵（不同机型行为不一致），
    // 旋转统一由下面的 GL 渲染完成，输出文件也不再写 orientation hint。
    AMediaFormat_setInt32(src_fmt, c"rotation-degrees".as_ptr(), 0);
    let source_duration = fmt_i64(src_fmt, c"durationUs").unwrap_or(0);
    let duration_us = if p.duration_us > 0 {
        p.duration_us
    } else {
        source_duration.max(0)
    };

    let mut width = if p.width > 0 { p.width } else { src_w };
    let mut height = if p.height > 0 { p.height } else { src_h };
    width &= !1;
    height &= !1;
    if width <= 0 || height <= 0 || width > 8192 || height > 8192 {
        return fail("视频分辨率无效，无法转码");
    }
    let fps = if p.fps > 0 { p.fps } else { 30 };
    if p.bitrate <= 0 {
        return fail("码率设置无效");
    }
    if p.target_mime.is_empty() {
        return fail("未指定输出编码");
    }
    log_line(format!(
        "输入视频：mime={src_mime} 编码尺寸={src_w}x{src_h} 旋转标记={raw_rotation}°（归一化 {rotation}°）时长={source_duration}us"
    ));
    log_line(format!(
        "输出设置：mime={} 尺寸={width}x{height} 码率={} bps 编码器帧率提示={fps} 保留音频={} 指定编码器={}",
        p.target_mime,
        p.bitrate,
        p.keep_audio,
        if p.encoder_name.is_empty() { "（默认）" } else { p.encoder_name.as_str() }
    ));

    // ---------- 2. 处理音频（直拷 AAC） ----------
    if p.keep_audio {
        let ex_a = AMediaExtractor_new();
        if ex_a.is_null() {
            return fail("无法创建音频解封装器");
        }
        s.ext_audio = Some(ex_a);
        let fd = dup(p.input_fd);
        if fd < 0 {
            return fail("无法复制输入文件句柄");
        }
        s.audio_fd = Some(fd);
        ck(
            AMediaExtractor_setDataSourceFd(ex_a, fd, p.offset, p.length),
            "无法读取音频轨",
        )?;
        let count = AMediaExtractor_getTrackCount(ex_a);
        for i in 0..count {
            let fmt = AMediaExtractor_getTrackFormat(ex_a, i);
            if fmt.is_null() {
                continue;
            }
            let mime = fmt_str(fmt, c"mime");
            let is_audio = mime.as_deref().map(|m| m.starts_with("audio/")).unwrap_or(false);
            if is_audio {
                let m = mime.unwrap_or_default();
                if m != "audio/mp4a-latm" {
                    AMediaFormat_delete(fmt);
                    return fail(format!(
                        "当前音频编码（{m}）暂不支持保留，请选择“移除音频”后重试"
                    ));
                }
                ck(
                    AMediaExtractor_selectTrack(ex_a, i),
                    "选择音频轨失败",
                )?;
                s.audio_format = Some(fmt);
                break;
            }
            AMediaFormat_delete(fmt);
        }
        // 没找到音频轨也没关系：输出无声视频
    }

    // ---------- 3. 输出封装器 ----------
    let muxer = AMediaMuxer_new(p.output_fd, OUTPUT_FORMAT_MPEG_4);
    if muxer.is_null() {
        return fail("无法创建输出文件，可能是保存位置不可写");
    }
    s.muxer = Some(muxer);
    // 画面已经按显示方向旋转后再编码，输出不需要额外的旋转标记

    let mut audio_track: isize = -1;
    if let Some(fmt) = s.audio_format.take() {
        log_line(format!(
            "音频轨：mime={} 采样率={} 声道={}",
            fmt_str(fmt, c"mime").unwrap_or_default(),
            fmt_i32(fmt, c"sample-rate").unwrap_or(0),
            fmt_i32(fmt, c"channel-count").unwrap_or(0)
        ));
        let track = AMediaMuxer_addTrack(muxer, fmt);
        AMediaFormat_delete(fmt);
        if track < 0 {
            return fail("当前音频轨无法写入 MP4，请选择“移除音频”后重试");
        }
        audio_track = track;
    }

    // ---------- 4. 编码器 ----------
    let target_mime_c = CString::new(p.target_mime.as_str())
        .map_err(|_| JobError::Message("输出编码名称无效".to_string()))?;
    let enc = if p.encoder_name.is_empty() {
        log_line(format!("创建编码器：按 MIME 默认选择 {}", p.target_mime));
        AMediaCodec_createEncoderByType(target_mime_c.as_ptr())
    } else {
        let name_c = CString::new(p.encoder_name.as_str())
            .map_err(|_| JobError::Message("编码器名称无效".to_string()))?;
        log_line(format!("创建编码器：按名称 {}", p.encoder_name));
        AMediaCodec_createCodecByName(name_c.as_ptr())
    };
    if enc.is_null() {
        return fail(format!(
            "无法创建 {} 视频编码器（{}）",
            p.target_mime,
            if p.encoder_name.is_empty() { "默认编码器" } else { p.encoder_name.as_str() }
        ));
    }
    s.encoder = Some(enc);
    let enc_fmt = AMediaFormat_new();
    if enc_fmt.is_null() {
        return fail("无法创建编码格式");
    }
    AMediaFormat_setString(enc_fmt, c"mime".as_ptr(), target_mime_c.as_ptr());
    AMediaFormat_setInt32(enc_fmt, c"width".as_ptr(), width);
    AMediaFormat_setInt32(enc_fmt, c"height".as_ptr(), height);
    AMediaFormat_setInt32(enc_fmt, c"bit-rate".as_ptr(), p.bitrate);
    AMediaFormat_setInt32(enc_fmt, c"frame-rate".as_ptr(), fps);
    AMediaFormat_setInt32(enc_fmt, c"i-frame-interval".as_ptr(), 2);
    AMediaFormat_setInt32(enc_fmt, c"color-format".as_ptr(), COLOR_FORMAT_SURFACE);
    log_line(format!(
        "编码器配置：width={width} height={height} bit-rate={} frame-rate={fps} i-frame-interval=2 color-format=0x{:X}",
        p.bitrate, COLOR_FORMAT_SURFACE
    ));
    let configure_status = AMediaCodec_configure(
        enc,
        enc_fmt as *const AMediaFormat,
        null_mut(),
        null_mut(),
        AMEDIACODEC_CONFIGURE_FLAG_ENCODE,
    );
    AMediaFormat_delete(enc_fmt);
    ck(configure_status, "编码器配置失败，可能不支持该分辨率或码率")?;
    log_line("编码器配置成功");

    let mut encoder_window: *mut ANativeWindow = null_mut();
    ck(
        AMediaCodec_createInputSurface(enc, &mut encoder_window),
        "无法创建编码器输入画布",
    )?;
    if encoder_window.is_null() {
        return fail("编码器输入画布为空");
    }
    s.encoder_window = Some(encoder_window);

    // ---------- 5. EGL / GLES ----------
    let gl = GlContext::new(encoder_window, width, height).map_err(JobError::Message)?;
    let gl_texture = gl.texture_id();
    s.gl = Some(gl);
    log_line(format!("EGL/GLES 初始化成功，视口={width}x{height}"));

    // ---------- 6. SurfaceTexture（Java 对象）+ 解码器 ----------
    let st_obj = env
        .new_object(
            "android/graphics/SurfaceTexture",
            "(I)V",
            &[JValue::Int(gl_texture as i32)],
        )
        .map_err(|e| JobError::Message(format!("创建 SurfaceTexture 失败：{e}")))?;
    let st_ref = env
        .new_global_ref(&st_obj)
        .map_err(|e| JobError::Message(format!("保存 SurfaceTexture 失败：{e}")))?;
    let ast = ASurfaceTexture_fromSurfaceTexture(
        env.get_raw() as *mut c_void,
        st_obj.as_raw() as *mut c_void,
    );
    if ast.is_null() {
        return fail("无法获取 SurfaceTexture 原生接口");
    }
    s.st_ref = Some(st_ref);
    s.surface_texture = Some(ast);
    let decoder_window = ASurfaceTexture_acquireANativeWindow(ast);
    if decoder_window.is_null() {
        return fail("无法获取解码输出画布");
    }
    s.decoder_window = Some(decoder_window);

    let src_mime_c = CString::new(src_mime.as_str())
        .map_err(|_| JobError::Message("视频编码名称无效".to_string()))?;
    let dec = AMediaCodec_createDecoderByType(src_mime_c.as_ptr());
    if dec.is_null() {
        return fail(format!("本机没有可用的视频解码器（{src_mime}）"));
    }
    s.decoder = Some(dec);
    ck(
        AMediaCodec_configure(
            dec,
            src_fmt as *const AMediaFormat,
            decoder_window,
            null_mut(),
            0,
        ),
        "视频解码器配置失败，可能不支持该视频格式",
    )?;
    log_line(format!(
        "解码器配置成功：mime={src_mime} 编码尺寸={src_w}x{src_h} 输出画布={width}x{height}"
    ));
    // 配置完成后格式已被复制，可以释放
    AMediaFormat_delete(src_fmt);
    s.src_video_format = None;

    // ---------- 7. 启动 ----------
    ck(AMediaCodec_start(enc), "启动编码器失败")?;
    s.encoder_started = true;
    ck(AMediaCodec_start(dec), "启动解码器失败")?;
    s.decoder_started = true;
    log_line("解码器/编码器已启动，开始取帧");

    let api_level = android_get_device_api_level();
    let ex_a = s.ext_audio;
    let mut audio_pump: Option<AudioPump> = match ex_a {
        Some(ext) => Some(AudioPump::new(ext)),
        None => None,
    };

    let mut muxer_started = false;
    let mut video_mux_track: isize = -1;
    let mut frame_count: u64 = 0;
    let mut decoder_input_done = false;
    let mut video_eof = false;
    let mut decoder_output_done = false;
    let mut encoder_eos_sent = false;
    let mut encoder_finished = false;
    let mut first_frame_logged = false;

    // ---------- 8. 主循环 ----------
    while !encoder_finished {
        if CANCEL.load(Ordering::Relaxed) {
            return Err(JobError::Canceled);
        }

        // 喂视频解码器
        if !decoder_input_done {
            let in_idx = AMediaCodec_dequeueInputBuffer(dec, 10_000);
            if in_idx >= 0 {
                let index = in_idx as usize;
                if video_eof {
                    ck(
                        AMediaCodec_queueInputBuffer(
                            dec,
                            index,
                            0,
                            0,
                            0,
                            AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM,
                        ),
                        "提交解码结束标记失败",
                    )?;
                    decoder_input_done = true;
                } else {
                    let mut capacity: usize = 0;
                    let input_ptr = AMediaCodec_getInputBuffer(dec, index, &mut capacity);
                    if input_ptr.is_null() || capacity == 0 {
                        return fail("解码器输入缓冲区无效");
                    }
                    let mut queued = false;
                    loop {
                        let pts = AMediaExtractor_getSampleTime(ex_v);
                        let flags = AMediaExtractor_getSampleFlags(ex_v);
                        let size =
                            AMediaExtractor_readSampleData(ex_v, input_ptr, capacity);
                        if size < 0 {
                            video_eof = true;
                            break;
                        }
                        if size == 0 {
                            if !AMediaExtractor_advance(ex_v) {
                                video_eof = true;
                                break;
                            }
                            continue;
                        }
                        let qflags = if flags & 1 != 0 {
                            AMEDIACODEC_BUFFER_FLAG_KEY_FRAME
                        } else {
                            0
                        };
                        ck(
                            AMediaCodec_queueInputBuffer(
                                dec,
                                index,
                                0,
                                size as usize,
                                pts.max(0) as u64,
                                qflags,
                            ),
                            "提交解码数据失败",
                        )?;
                        queued = true;
                        if !AMediaExtractor_advance(ex_v) {
                            video_eof = true;
                        }
                        break;
                    }
                    if !queued {
                        ck(
                            AMediaCodec_queueInputBuffer(
                                dec,
                                index,
                                0,
                                0,
                                0,
                                AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM,
                            ),
                            "提交解码结束标记失败",
                        )?;
                        decoder_input_done = true;
                    }
                }
            }
        }

        // 取解码输出 -> 渲染到编码器输入 Surface
        if !decoder_output_done {
            let mut timeout = if decoder_input_done { 10_000 } else { 0 };
            loop {
                let mut info = AMediaCodecBufferInfo::default();
                let out_idx = AMediaCodec_dequeueOutputBuffer(dec, &mut info, timeout);
                timeout = 0;
                if out_idx >= 0 {
                    let index = out_idx as usize;
                    let eos = info.flags & AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM != 0;
                    if eos && info.size == 0 {
                        let _ = AMediaCodec_releaseOutputBuffer(dec, index, false);
                        decoder_output_done = true;
                        break;
                    }
                    ck(
                        AMediaCodec_releaseOutputBuffer(dec, index, !eos),
                        "提交解码画面失败",
                    )?;
                    if eos {
                        decoder_output_done = true;
                    } else {
                        let gl = s.gl.as_ref().ok_or_else(|| {
                            JobError::Message("GL 上下文已丢失".to_string())
                        })?;
                        let mut rendered = false;
                        for _ in 0..50 {
                            if ASurfaceTexture_updateTexImage(ast) == 0 {
                                rendered = true;
                                break;
                            }
                            usleep(1000);
                        }
                        if !rendered {
                            return fail("读取解码画面失败");
                        }
                        let mut matrix = [0f32; 16];
                        ASurfaceTexture_getTransformMatrix(ast, matrix.as_mut_ptr());
                        gl.draw(&matrix, rotation);
                        let ts_ns = if info.presentation_time_us > 0 {
                            info.presentation_time_us.saturating_mul(1000)
                        } else {
                            0
                        };
                        gl.present(ts_ns).map_err(JobError::Message)?;
                        frame_count += 1;
                        if !first_frame_logged {
                            first_frame_logged = true;
                            log_line(format!(
                                "收到首帧并完成首帧渲染：pts={}us 源旋转={rotation}°",
                                info.presentation_time_us
                            ));
                        } else if frame_count % 240 == 0 {
                            log_line(format!(
                                "已渲染 {frame_count} 帧，当前 pts={}us",
                                info.presentation_time_us
                            ));
                        }
                        FRAMES.store(frame_count, Ordering::Relaxed);
                        if duration_us > 0 {
                            let frac = (info.presentation_time_us as f64
                                / duration_us as f64)
                                .clamp(0.0, 0.99) as f32;
                            PROGRESS.store(frac.to_bits(), Ordering::Relaxed);
                        }
                    }
                } else if out_idx == AMEDIACODEC_INFO_TRY_AGAIN_LATER {
                    break;
                } else if out_idx == AMEDIACODEC_INFO_OUTPUT_FORMAT_CHANGED
                    || out_idx == AMEDIACODEC_INFO_OUTPUT_BUFFERS_CHANGED
                {
                    continue;
                } else {
                    return fail(format!("解码器异常（{out_idx}）"));
                }

                drain_encoder(
                    enc,
                    muxer,
                    &mut muxer_started,
                    &mut video_mux_track,
                    &mut audio_pump,
                    audio_track,
                    0,
                    &mut encoder_finished,
                    api_level,
                )?;
            }
        }

        if decoder_output_done && !encoder_eos_sent {
            ck(
                AMediaCodec_signalEndOfInputStream(enc),
                "结束编码输入失败",
            )?;
            encoder_eos_sent = true;
        }

        drain_encoder(
            enc,
            muxer,
            &mut muxer_started,
            &mut video_mux_track,
            &mut audio_pump,
            audio_track,
            if decoder_output_done { 20_000 } else { 0 },
            &mut encoder_finished,
            api_level,
        )?;
    }

    if frame_count == 0 {
        return fail("没有编码出任何视频帧，可能视频已损坏");
    }
    if !muxer_started {
        return fail("编码器没有输出视频格式");
    }

    // 写入剩余音频
    if let Some(pump) = audio_pump.as_mut() {
        pump.pump(None, muxer, audio_track, muxer_started)?;
    }

    ck(AMediaMuxer_stop(muxer), "完成封装失败")?;
    log_line(format!("封装完成，共渲染 {frame_count} 帧"));
    Ok(())
}

#[no_mangle]
pub extern "system" fn Java_com_dsh_transcoder_core_NativeCodec_start(
    mut env: JNIEnv,
    _this: JObject,
    input_fd: jint,
    output_fd: jint,
    offset: jlong,
    length: jlong,
    duration_us: jlong,
    target_mime: JString,
    width: jint,
    height: jint,
    bitrate: jint,
    fps: jint,
    keep_audio: jboolean,
    encoder_name: JString,
) -> jint {
    if RUNNING.swap(true, Ordering::SeqCst) {
        set_error("已有一个转码任务在运行");
        return 1;
    }
    CANCEL.store(false, Ordering::SeqCst);
    PROGRESS.store(0f32.to_bits(), Ordering::SeqCst);
    FRAMES.store(0, Ordering::SeqCst);
    set_error("");
    clear_log();

    let mime_result = env.get_string(&target_mime).map(String::from);
    let name_result = env.get_string(&encoder_name).map(String::from);
    let result: Result<(), JobError> = match (mime_result, name_result) {
        (Ok(mime), Ok(encoder_name)) => {
            let params = Params {
                input_fd,
                output_fd,
                offset,
                length,
                duration_us,
                target_mime: mime,
                width,
                height,
                bitrate,
                fps,
                keep_audio: keep_audio != 0,
                encoder_name,
            };
            match catch_unwind(AssertUnwindSafe(|| {
                unsafe { run_job(&mut env, params) }
            })) {
                Ok(r) => r,
                Err(_) => Err(JobError::Message("转码内核发生内部错误".to_string())),
            }
        }
        (Err(e), _) => Err(JobError::Message(format!("读取输出编码参数失败：{e}"))),
        (_, Err(e)) => Err(JobError::Message(format!("读取编码器名称失败：{e}"))),
    };

    let code = match result {
        Ok(()) => {
            PROGRESS.store(1.0f32.to_bits(), Ordering::SeqCst);
            0
        }
        Err(JobError::Canceled) => 2,
        Err(JobError::Message(msg)) => {
            log_line(format!("失败：{msg}"));
            set_error(&msg);
            1
        }
    };
    if code == 0 {
        log_line("任务成功完成");
    }
    RUNNING.store(false, Ordering::SeqCst);
    code
}

#[no_mangle]
pub extern "system" fn Java_com_dsh_transcoder_core_NativeCodec_cancel(
    _env: JNIEnv,
    _this: JObject,
) {
    CANCEL.store(true, Ordering::SeqCst);
}

#[no_mangle]
pub extern "system" fn Java_com_dsh_transcoder_core_NativeCodec_progress(
    _env: JNIEnv,
    _this: JObject,
) -> jfloat {
    f32::from_bits(PROGRESS.load(Ordering::Relaxed))
}

#[no_mangle]
pub extern "system" fn Java_com_dsh_transcoder_core_NativeCodec_frames(
    _env: JNIEnv,
    _this: JObject,
) -> jlong {
    FRAMES.load(Ordering::Relaxed) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_dsh_transcoder_core_NativeCodec_lastError(
    env: JNIEnv,
    _this: JObject,
) -> jstring {
    let message = match LAST_ERROR.lock() {
        Ok(g) => g.clone(),
        Err(_) => "转码内核发生内部错误".to_string(),
    };
    if message.is_empty() {
        return null_mut();
    }
    match env.new_string(message) {
        Ok(s) => s.into_raw(),
        Err(_) => null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_dsh_transcoder_core_NativeCodec_log(
    env: JNIEnv,
    _this: JObject,
) -> jstring {
    let text = match LOG.lock() {
        Ok(g) => g.clone(),
        Err(_) => "读取日志失败".to_string(),
    };
    match env.new_string(text) {
        Ok(s) => s.into_raw(),
        Err(_) => null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_dsh_transcoder_core_NativeCodec_probeLocalMedia(
    mut env: JNIEnv,
    _this: JObject,
    path: JString,
) -> jstring {
    let input = match env.get_string(&path) {
        Ok(s) => String::from(s),
        Err(_) => {
            return match env.new_string("ERROR:无法读取媒体路径") {
                Ok(s) => s.into_raw(),
                Err(_) => null_mut(),
            };
        }
    };
    let result = match catch_unwind(AssertUnwindSafe(|| softcore::probe_media(&input))) {
        Ok(r) => r,
        Err(_) => Err(softcore::SoftError::Failed(
            "媒体探测内核发生内部错误".to_string(),
        )),
    };
    let text = match result {
        Ok(p) => format!(
            "durationUs={}\nwidth={}\nheight={}\nrotation={}\nfps={}\nbitrate={}\nvideoCodec={}\naudioCodec={}",
            p.duration_us,
            p.width,
            p.height,
            p.rotation,
            p.fps,
            p.bitrate,
            p.video_codec,
            p.audio_codec.unwrap_or_default(),
        ),
        Err(softcore::SoftError::Failed(message)) => format!("ERROR:{message}"),
        Err(softcore::SoftError::Cancelled) => "ERROR:已取消".to_string(),
    };
    match env.new_string(text) {
        Ok(s) => s.into_raw(),
        Err(_) => null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_dsh_transcoder_core_NativeCodec_extractCover(
    mut env: JNIEnv,
    _this: JObject,
    path: JString,
    near_us: jlong,
) -> jbyteArray {
    let input = match env.get_string(&path) {
        Ok(s) => String::from(s),
        Err(_) => return null_mut(),
    };
    let result = match catch_unwind(AssertUnwindSafe(|| {
        softcore::extract_cover(&input, near_us)
    })) {
        Ok(r) => r,
        Err(_) => return null_mut(),
    };
    let cover = match result {
        Ok(c) => c,
        Err(_) => return null_mut(),
    };
    let mut buffer = Vec::with_capacity(8 + cover.rgba.len());
    buffer.extend_from_slice(&cover.width.to_le_bytes());
    buffer.extend_from_slice(&cover.height.to_le_bytes());
    buffer.extend_from_slice(&cover.rgba);
    match env.byte_array_from_slice(&buffer) {
        Ok(array) => array.into_raw(),
        Err(_) => null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_dsh_transcoder_core_NativeCodec_remuxToHls(
    mut env: JNIEnv,
    _this: JObject,
    input_path: JString,
    output_dir: JString,
    segment_seconds: jint,
) -> jstring {
    let input = match env.get_string(&input_path) {
        Ok(s) => String::from(s),
        Err(_) => {
            return match env.new_string("ERROR:无法读取输入路径") {
                Ok(s) => s.into_raw(),
                Err(_) => null_mut(),
            };
        }
    };
    let out_dir = match env.get_string(&output_dir) {
        Ok(s) => String::from(s),
        Err(_) => {
            return match env.new_string("ERROR:无法读取输出目录") {
                Ok(s) => s.into_raw(),
                Err(_) => null_mut(),
            };
        }
    };
    if RUNNING.swap(true, Ordering::SeqCst) {
        let text = "ERROR:已有转换任务正在运行";
        return match env.new_string(text) {
            Ok(s) => s.into_raw(),
            Err(_) => null_mut(),
        };
    }
    CANCEL.store(false, Ordering::SeqCst);
    PROGRESS.store(0f32.to_bits(), Ordering::SeqCst);
    FRAMES.store(0, Ordering::SeqCst);
    let result = match catch_unwind(AssertUnwindSafe(|| {
        softcore::remux_to_hls(&input, &out_dir, segment_seconds, |fraction| {
            let value = if fraction.is_finite() {
                fraction.clamp(0.0, 1.0)
            } else {
                0.0
            };
            PROGRESS.store(value.to_bits(), Ordering::Relaxed);
            !CANCEL.load(Ordering::Relaxed)
        })
    })) {
        Ok(r) => r,
        Err(_) => Err(softcore::SoftError::Failed(
            "HLS 转换内核发生内部错误".to_string(),
        )),
    };
    RUNNING.store(false, Ordering::SeqCst);
    let text = match result {
        Ok(()) => "OK".to_string(),
        Err(softcore::SoftError::Failed(message)) => format!("ERROR:{message}"),
        Err(softcore::SoftError::Cancelled) => "ERROR:已取消".to_string(),
    };
    match env.new_string(text) {
        Ok(s) => s.into_raw(),
        Err(_) => null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_dsh_transcoder_core_NativeCodec_remuxToContainer(
    mut env: JNIEnv,
    _this: JObject,
    input_path: JString,
    output_path: JString,
    container: JString,
) -> jstring {
    let input = match env.get_string(&input_path) {
        Ok(s) => String::from(s),
        Err(_) => {
            return match env.new_string("ERROR:无法读取输入路径") {
                Ok(s) => s.into_raw(),
                Err(_) => null_mut(),
            };
        }
    };
    let output = match env.get_string(&output_path) {
        Ok(s) => String::from(s),
        Err(_) => {
            return match env.new_string("ERROR:无法读取输出路径") {
                Ok(s) => s.into_raw(),
                Err(_) => null_mut(),
            };
        }
    };
    let format_name = match env.get_string(&container) {
        Ok(s) => String::from(s),
        Err(_) => {
            return match env.new_string("ERROR:无法读取输出格式") {
                Ok(s) => s.into_raw(),
                Err(_) => null_mut(),
            };
        }
    };
    if format_name != "mp4" && format_name != "matroska" && format_name != "webm" {
        return match env.new_string("ERROR:不支持的输出格式") {
            Ok(s) => s.into_raw(),
            Err(_) => null_mut(),
        };
    }
    if RUNNING.swap(true, Ordering::SeqCst) {
        return match env.new_string("ERROR:已有转换任务正在运行") {
            Ok(s) => s.into_raw(),
            Err(_) => null_mut(),
        };
    }
    CANCEL.store(false, Ordering::SeqCst);
    PROGRESS.store(0f32.to_bits(), Ordering::SeqCst);
    FRAMES.store(0, Ordering::SeqCst);
    let result = match catch_unwind(AssertUnwindSafe(|| {
        softcore::remux_to_container(&input, &output, &format_name, |fraction| {
            let value = if fraction.is_finite() {
                fraction.clamp(0.0, 1.0)
            } else {
                0.0
            };
            PROGRESS.store(value.to_bits(), Ordering::Relaxed);
            !CANCEL.load(Ordering::Relaxed)
        })
    })) {
        Ok(r) => r,
        Err(_) => Err(softcore::SoftError::Failed(
            "无损转换内核发生内部错误".to_string(),
        )),
    };
    RUNNING.store(false, Ordering::SeqCst);
    let text = match result {
        Ok(()) => "OK".to_string(),
        Err(softcore::SoftError::Failed(message)) => format!("ERROR:{message}"),
        Err(softcore::SoftError::Cancelled) => "ERROR:已取消".to_string(),
    };
    match env.new_string(text) {
        Ok(s) => s.into_raw(),
        Err(_) => null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_dsh_transcoder_core_NativeCodec_startSoftware(
    mut env: JNIEnv,
    _this: JObject,
    input_path: JString,
    output_path: JString,
    target_mime: JString,
    width: jint,
    height: jint,
    bitrate: jint,
    fps: jint,
    rotation: jint,
    duration_us: jlong,
    keep_audio: jboolean,
    container: JString,
    threads: jint,
    audio_bitrate: jint,
) -> jint {
    if RUNNING.swap(true, Ordering::SeqCst) {
        set_error("已有一个转码任务在运行");
        return 1;
    }
    CANCEL.store(false, Ordering::SeqCst);
    PROGRESS.store(0f32.to_bits(), Ordering::SeqCst);
    FRAMES.store(0, Ordering::SeqCst);
    set_error("");
    clear_log();

    let input = env.get_string(&input_path).map(String::from);
    let output = env.get_string(&output_path).map(String::from);
    let mime = env.get_string(&target_mime).map(String::from);
    let container = env.get_string(&container).map(String::from);

    let result: Result<(), softcore::SoftError> = match (input, output, mime, container) {
        (Ok(input), Ok(output), Ok(target_mime), Ok(container)) => {
            let params = softcore::SoftParams {
                input: &input,
                output: &output,
                target_mime: &target_mime,
                target_width: width,
                target_height: height,
                bitrate: bitrate as i64,
                fps,
                rotation,
                keep_audio: keep_audio != 0,
                duration_us,
                container: &container,
                threads,
                audio_bitrate: audio_bitrate as i64,
            };
            match catch_unwind(AssertUnwindSafe(|| {
                softcore::transcode(&params, &SoftwareHooks)
            })) {
                Ok(r) => r,
                Err(_) => Err(softcore::SoftError::Failed(
                    "软件转码内核发生内部错误".to_string(),
                )),
            }
        }
        _ => Err(softcore::SoftError::Failed(
            "读取软件转码参数失败".to_string(),
        )),
    };

    let code = match result {
        Ok(()) => {
            log_line("软件转码任务成功完成");
            PROGRESS.store(1.0f32.to_bits(), Ordering::SeqCst);
            0
        }
        Err(softcore::SoftError::Cancelled) => {
            log_line("任务已取消");
            2
        }
        Err(softcore::SoftError::Failed(message)) => {
            log_line(&format!("失败：{message}"));
            set_error(&message);
            1
        }
    };
    RUNNING.store(false, Ordering::SeqCst);
    code
}
