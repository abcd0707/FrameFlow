#![allow(
    non_camel_case_types,
    non_upper_case_globals,
    non_snake_case,
    dead_code,
    unused_imports,
    clippy::all
)]

mod sys;
use sys::*;
mod hls_out;
mod remux_out;
mod probe;
mod x265_sys;
use x265_sys::{x265_api, x265_encoder, x265_nal, x265_param, x265_picture};
pub use probe::{extract_cover, probe_media, CoverFrame, ProbeInfo};
pub use hls_out::remux_to_hls;
pub use remux_out::remux_to_container;

use std::ffi::{CStr, CString};
use std::os::raw::{c_char, c_int, c_void};
use std::ptr::{null, null_mut};

#[link(name = "avcodec")]
extern "C" {}
#[link(name = "avformat")]
extern "C" {}
#[link(name = "avutil")]
extern "C" {}
#[link(name = "swscale")]
extern "C" {}
#[link(name = "swresample")]
extern "C" {}
#[link(name = "x265")]
extern "C" {}

extern "C" {
    #[cfg_attr(target_os = "android", link_name = "x265_api_get_224")]
    #[cfg_attr(not(target_os = "android"), link_name = "x265_api_get_216")]
    fn x265_api_get_linked(bit_depth: c_int) -> *const x265_api;
}

/// 软件转码过程中的回调，由 Android 侧（或本机测试）实现。
pub trait Hooks {
    fn log(&self, message: &str);
    fn progress(&self, fraction: f32, frames: u64);
    fn is_cancelled(&self) -> bool;
}

pub struct SoftParams<'a> {
    pub input: &'a str,
    pub output: &'a str,
    /// video/av01 -> libsvtav1 / libaom-av1，video/hevc -> libx265，video/avc -> libx264
    pub target_mime: &'a str,
    /// 显示方向的目标宽高（已经包含旋转后的方向）
    pub target_width: i32,
    pub target_height: i32,
    pub bitrate: i64,
    /// 编码器时间基提示（整数帧率，1/fps）
    pub fps: i32,
    /// 源视频需要顺时针旋转的角度：0/90/180/270
    pub rotation: i32,
    pub keep_audio: bool,
    pub duration_us: i64,
    /// FFmpeg 封装器名：mp4 / matroska / webm
    pub container: &'a str,
    /// 视频编码线程数；0 表示交给编码器/FFmpeg 自动决定
    pub threads: i32,
    /// 音频目标码率（bps）；0 表示使用默认 128 kbps
    pub audio_bitrate: i64,
}

#[derive(Debug)]
pub enum SoftError {
    Cancelled,
    Failed(String),
}

const AVERROR_EAGAIN: c_int = -11;
const AVERROR_EOF: c_int = -541478725;
const AV_NOPTS_VALUE: i64 = i64::MIN;

const PIX_YUV420P: c_int = AVPixelFormat_AV_PIX_FMT_YUV420P as c_int;
const SAMPLE_FLTP: c_int = AVSampleFormat_AV_SAMPLE_FMT_FLTP as c_int;
const OUT_SAMPLE_RATE: c_int = 48000;
const OUT_CHANNELS: c_int = 2;

unsafe fn av_error_string(code: c_int) -> String {
    let mut buf = [0u8; 256];
    av_strerror(code, buf.as_mut_ptr() as *mut c_char, buf.len());
    let ptr = buf.as_ptr() as *const c_char;
    if ptr.is_null() {
        return format!("错误码 {code}");
    }
    let s = CStr::from_ptr(ptr).to_string_lossy().into_owned();
    if s.is_empty() {
        format!("错误码 {code}")
    } else {
        format!("{s}（{code}）")
    }
}

fn check(code: c_int, what: &str) -> Result<(), SoftError> {
    if code < 0 {
        Err(SoftError::Failed(format!(
            "{what}：{}",
            unsafe { av_error_string(code) }
        )))
    } else {
        Ok(())
    }
}

fn fail<T>(message: impl Into<String>) -> Result<T, SoftError> {
    Err(SoftError::Failed(message.into()))
}

unsafe fn cstring(s: &str, what: &str) -> Result<CString, SoftError> {
    CString::new(s).map_err(|_| SoftError::Failed(format!("{what}包含非法字符")))
}

struct Ctx {
    ifmt: *mut AVFormatContext,
    ofmt: *mut AVFormatContext,
    vdec: *mut AVCodecContext,
    adec: *mut AVCodecContext,
    venc: *mut AVCodecContext,
    aenc: *mut AVCodecContext,
    sws: *mut SwsContext,
    swr: *mut SwrContext,
    audio_fifo: *mut AVAudioFifo,
    frame_in: *mut AVFrame,
    frame_ain: *mut AVFrame,
    frame_scaled: *mut AVFrame,
    frame_venc: *mut AVFrame,
    frame_aenc: *mut AVFrame,
    pkt_in: *mut AVPacket,
    pkt_enc: *mut AVPacket,
    vin_idx: c_int,
    ain_idx: c_int,
    vout_idx: c_int,
    aout_idx: c_int,
    header_written: bool,
    trailer_written: bool,
    pre_w: usize,
    pre_h: usize,
    vin_tb: AVRational,
    video_first_pts: Option<i64>,
    last_video_pts: i64,
    frame_index: i64,
    frames: u64,
    progress: f32,
    audio_frame_size: c_int,
    audio_samples_sent: i64,
    audio_frames: u64,
    x265_api: *const x265_api,
    x265_encoder: *mut x265_encoder,
    x265_param: *mut x265_param,
    x265_pic_in: *mut x265_picture,
    x265_pic_out: *mut x265_picture,
    hevc_extradata: Vec<u8>,
    hevc_time_base: AVRational,
}

impl Ctx {
    fn new() -> Self {
        Ctx {
            ifmt: null_mut(),
            ofmt: null_mut(),
            vdec: null_mut(),
            adec: null_mut(),
            venc: null_mut(),
            aenc: null_mut(),
            sws: null_mut(),
            swr: null_mut(),
            audio_fifo: null_mut(),
            frame_in: null_mut(),
            frame_ain: null_mut(),
            frame_scaled: null_mut(),
            frame_venc: null_mut(),
            frame_aenc: null_mut(),
            pkt_in: null_mut(),
            pkt_enc: null_mut(),
            vin_idx: -1,
            ain_idx: -1,
            vout_idx: -1,
            aout_idx: -1,
            header_written: false,
            trailer_written: false,
            pre_w: 0,
            pre_h: 0,
            vin_tb: AVRational { num: 1, den: 90_000 },
            video_first_pts: None,
            last_video_pts: -1,
            frame_index: 0,
            frames: 0,
            progress: 0.0,
            audio_frame_size: 1024,
            audio_samples_sent: 0,
            audio_frames: 0,
            x265_api: null(),
            x265_encoder: null_mut(),
            x265_param: null_mut(),
            x265_pic_in: null_mut(),
            x265_pic_out: null_mut(),
            hevc_extradata: Vec::new(),
            hevc_time_base: AVRational { num: 1, den: 30 },
        }
    }

    unsafe fn cleanup(&mut self) {
        if !self.pkt_in.is_null() {
            av_packet_free(&mut self.pkt_in);
        }
        if !self.pkt_enc.is_null() {
            av_packet_free(&mut self.pkt_enc);
        }
        if !self.frame_in.is_null() {
            av_frame_free(&mut self.frame_in);
        }
        if !self.frame_ain.is_null() {
            av_frame_free(&mut self.frame_ain);
        }
        if !self.frame_scaled.is_null() {
            av_frame_free(&mut self.frame_scaled);
        }
        if !self.frame_venc.is_null() {
            av_frame_free(&mut self.frame_venc);
        }
        if !self.frame_aenc.is_null() {
            av_frame_free(&mut self.frame_aenc);
        }
        if !self.vdec.is_null() {
            avcodec_free_context(&mut self.vdec);
        }
        if !self.adec.is_null() {
            avcodec_free_context(&mut self.adec);
        }
        if !self.venc.is_null() {
            avcodec_free_context(&mut self.venc);
        }
        if !self.aenc.is_null() {
            avcodec_free_context(&mut self.aenc);
        }
        if !self.x265_encoder.is_null() {
            if let Some(api) = self.x265_api.as_ref() {
                if let Some(close) = api.encoder_close {
                    close(self.x265_encoder);
                }
            }
            self.x265_encoder = null_mut();
        }
        if !self.x265_pic_in.is_null() {
            if let Some(api) = self.x265_api.as_ref() {
                if let Some(free) = api.picture_free {
                    free(self.x265_pic_in);
                }
            }
            self.x265_pic_in = null_mut();
        }
        if !self.x265_pic_out.is_null() {
            if let Some(api) = self.x265_api.as_ref() {
                if let Some(free) = api.picture_free {
                    free(self.x265_pic_out);
                }
            }
            self.x265_pic_out = null_mut();
        }
        if !self.x265_param.is_null() {
            if let Some(api) = self.x265_api.as_ref() {
                if let Some(free) = api.param_free {
                    free(self.x265_param);
                }
            }
            self.x265_param = null_mut();
        }
        if !self.swr.is_null() {
            swr_free(&mut self.swr);
        }
        if !self.audio_fifo.is_null() {
            av_audio_fifo_free(self.audio_fifo);
            self.audio_fifo = null_mut();
        }
        if !self.sws.is_null() {
            sws_freeContext(self.sws);
            self.sws = null_mut();
        }
        if !self.ofmt.is_null() {
            if !(*self.ofmt).pb.is_null() {
                let mut pb = (*self.ofmt).pb;
                avio_closep(&mut pb);
                (*self.ofmt).pb = null_mut();
            }
            avformat_free_context(self.ofmt);
            self.ofmt = null_mut();
        }
        if !self.ifmt.is_null() {
            avformat_close_input(&mut self.ifmt);
        }
    }
}

impl Drop for Ctx {
    fn drop(&mut self) {
        unsafe {
            self.cleanup();
        }
    }
}

fn encoder_candidates(mime: &str) -> &'static [&'static str] {
    match mime {
        "video/av01" => &["libsvtav1", "libaom-av1"],
        "video/x-vnd.on2.vp9" => &["libvpx-vp9"],
        "video/x-vnd.on2.vp8" => &["libvpx"],
        "video/avc" => &["libx264"],
        _ => &[],
    }
}

unsafe fn set_opt(opts: &mut *mut AVDictionary, key: &str, value: &str) {
    let k = CString::new(key).unwrap_or_default();
    let v = CString::new(value).unwrap_or_default();
    av_dict_set(opts, k.as_ptr(), v.as_ptr(), 0);
}

unsafe fn apply_encoder_options(opts: &mut *mut AVDictionary, encoder_name: &str, threads: i32) {
    if encoder_name == "libsvtav1" {
        // 手机 CPU 上 SVT-AV1 比 libaom 快很多，preset 10 在速度/质量之间较均衡
        set_opt(opts, "preset", "10");
        if threads > 0 {
            set_opt(opts, "svtav1-params", &format!("lp={threads}"));
        }
    } else if encoder_name == "libaom-av1" {
        set_opt(opts, "usage", "realtime");
        set_opt(opts, "cpu-used", "8");
        set_opt(opts, "row-mt", "1");
        set_opt(opts, "lag-in-frames", "0");
    } else if encoder_name == "libvpx-vp9" {
        set_opt(opts, "deadline", "realtime");
        set_opt(opts, "cpu-used", "8");
        set_opt(opts, "row-mt", "1");
        set_opt(opts, "lag-in-frames", "0");
        set_opt(opts, "auto-alt-ref", "0");
    } else if encoder_name == "libvpx" {
        set_opt(opts, "deadline", "realtime");
        set_opt(opts, "cpu-used", "8");
        set_opt(opts, "lag-in-frames", "0");
        set_opt(opts, "auto-alt-ref", "0");
    } else if encoder_name == "libx264" {
        set_opt(opts, "preset", "veryfast");
        set_opt(opts, "tune", "zerolatency");
    } else if encoder_name == "libx265" {
        set_opt(opts, "preset", "fast");
        set_opt(opts, "tune", "zerolatency");
        set_opt(opts, "x265-params", "log-level=error");
    }
}

/// 根据旋转角度把一帧 YUV420P 拷贝/旋转到目标缓冲。
unsafe fn rotate_plane(
    src: *const u8,
    src_stride: usize,
    w: usize,
    h: usize,
    dst: *mut u8,
    dst_stride: usize,
    rotation: i32,
) {
    if w == 0 || h == 0 {
        return;
    }
    match rotation {
        90 => {
            // 顺时针 90°：src(x, y) -> dst(h-1-y, x)
            for y in 0..h {
                let srow = src.add(y * src_stride);
                for x in 0..w {
                    *dst.add((h - 1 - y) + x * dst_stride) = *srow.add(x);
                }
            }
        }
        180 => {
            for y in 0..h {
                let srow = src.add((h - 1 - y) * src_stride);
                let drow = dst.add(y * dst_stride);
                for x in 0..w {
                    *drow.add(x) = *srow.add(w - 1 - x);
                }
            }
        }
        270 => {
            // 顺时针 270°（逆时针 90°）：src(x, y) -> dst(y, w-1-x)
            for y in 0..h {
                let srow = src.add(y * src_stride);
                for x in 0..w {
                    *dst.add(y + (w - 1 - x) * dst_stride) = *srow.add(x);
                }
            }
        }
        _ => {
            for y in 0..h {
                std::ptr::copy_nonoverlapping(
                    src.add(y * src_stride),
                    dst.add(y * dst_stride),
                    w,
                );
            }
        }
    }
}

unsafe fn normalize_rotation(rotation: i32) -> i32 {
    (((rotation as f32 / 90.0).round() as i32 % 4) + 4) % 4 * 90
}

unsafe fn x265_parse_param(
    api: &x265_api,
    param: *mut x265_param,
    name: &str,
    value: &str,
    required: bool,
) -> Result<(), SoftError> {
    let parse = match api.param_parse {
        Some(f) => f,
        None => return fail("libx265 缺少 param_parse 接口"),
    };
    let n = cstring(name, "x265 参数名")?;
    let v = cstring(value, "x265 参数值")?;
    let r = parse(param, n.as_ptr(), v.as_ptr());
    if r < 0 {
        if required {
            return fail(format!("x265 不支持参数 {name}={value}（{r}）"));
        }
    }
    Ok(())
}

unsafe fn init_x265(
    ctx: &mut Ctx,
    p: &SoftParams,
    hooks: &dyn Hooks,
) -> Result<(), SoftError> {
    let api_ptr = x265_api_get_linked(8);
    if api_ptr.is_null() {
        return fail("libx265 编码库不可用（x265_api_get 返回空）");
    }
    ctx.x265_api = api_ptr;
    let api = &*api_ptr;
    let param_alloc = api
        .param_alloc
        .ok_or_else(|| SoftError::Failed("libx265 缺少 param_alloc".to_string()))?;
    let param = param_alloc();
    if param.is_null() {
        return fail("无法分配 x265 参数");
    }
    ctx.x265_param = param;

    let preset = CString::new("veryfast").unwrap();
    let tune = CString::new("zerolatency").unwrap();
    let def_preset = api
        .param_default_preset
        .ok_or_else(|| SoftError::Failed("libx265 缺少 param_default_preset".to_string()))?;
    let r = def_preset(param, preset.as_ptr(), tune.as_ptr());
    if r < 0 {
        return fail(format!("x265 设置预设失败（{r}）"));
    }

    x265_parse_param(
        api,
        param,
        "input-res",
        &format!("{}x{}", p.target_width, p.target_height),
        true,
    )?;
    x265_parse_param(api, param, "fps", &format!("{}/1", p.fps), true)?;
    x265_parse_param(
        api,
        param,
        "bitrate",
        &format!("{}", (p.bitrate / 1000).max(1)),
        true,
    )?;
    x265_parse_param(api, param, "keyint", &format!("{}", p.fps * 2), false)?;
    x265_parse_param(api, param, "bframes", "0", false)?;
    x265_parse_param(api, param, "rc-lookahead", "0", false)?;
    x265_parse_param(api, param, "log-level", "error", false)?;
    if p.threads > 0 {
        x265_parse_param(api, param, "pools", &p.threads.to_string(), false)?;
    }

    let picture_alloc = api
        .picture_alloc
        .ok_or_else(|| SoftError::Failed("libx265 缺少 picture_alloc".to_string()))?;
    let picture_init = api
        .picture_init
        .ok_or_else(|| SoftError::Failed("libx265 缺少 picture_init".to_string()))?;
    let pic_in = picture_alloc();
    if pic_in.is_null() {
        return fail("无法分配 x265 输入帧");
    }
    ctx.x265_pic_in = pic_in;
    let pic_out = picture_alloc();
    if pic_out.is_null() {
        return fail("无法分配 x265 输出帧");
    }
    ctx.x265_pic_out = pic_out;
    picture_init(param, pic_in);
    picture_init(param, pic_out);

    let encoder_open = api
        .encoder_open
        .ok_or_else(|| SoftError::Failed("libx265 缺少 encoder_open".to_string()))?;
    let enc = encoder_open(param);
    if enc.is_null() {
        return fail("x265 编码器打开失败（参数可能不被支持）");
    }
    ctx.x265_encoder = enc;

    let encoder_headers = api
        .encoder_headers
        .ok_or_else(|| SoftError::Failed("libx265 缺少 encoder_headers".to_string()))?;
    let mut nals: *mut x265_nal = null_mut();
    let mut nnal: u32 = 0;
    let hdr_ret = encoder_headers(enc, &mut nals, &mut nnal);
    if hdr_ret < 0 || nals.is_null() || nnal == 0 {
        return fail(format!(
            "x265 获取 VPS/SPS/PPS 失败（返回 {hdr_ret}，NAL 数 {nnal}）"
        ));
    }
    let mut extra: Vec<u8> = Vec::new();
    for i in 0..nnal {
        let nal = &*nals.add(i as usize);
        if nal.payload.is_null() || nal.sizeBytes == 0 {
            continue;
        }
        // x265 的 NAL payload 本身已带起始码，直接拼接即可（与 FFmpeg libx265 包装器一致）
        extra.extend_from_slice(std::slice::from_raw_parts(
            nal.payload,
            nal.sizeBytes as usize,
        ));
    }
    if extra.is_empty() {
        return fail("x265 返回的参数集为空");
    }
    ctx.hevc_extradata = extra;
    let version = if api.version_str.is_null() {
        "unknown".to_string()
    } else {
        CStr::from_ptr(api.version_str).to_string_lossy().into_owned()
    };
    hooks.log(&format!(
        "[x265] HEVC 软件编码器已启动：{version} preset=veryfast tune=zerolatency {}x{} @{}fps bitrate={}kbps headers={}B",
        p.target_width,
        p.target_height,
        p.fps,
        (p.bitrate / 1000).max(1),
        ctx.hevc_extradata.len()
    ));
    Ok(())
}

unsafe fn write_x265_packet(
    ctx: &mut Ctx,
    nals: *mut x265_nal,
    nnal: u32,
) -> Result<(), SoftError> {
    if nals.is_null() || nnal == 0 {
        return Ok(());
    }
    let pic_out = ctx.x265_pic_out;
    let pts = (*pic_out).pts;
    let slice_type = (*pic_out).sliceType;
    let mut total = 0usize;
    for i in 0..nnal {
        let nal = &*nals.add(i as usize);
        total += nal.sizeBytes as usize;
    }
    let pkt = ctx.pkt_enc;
    av_packet_unref(pkt);
    let r = av_new_packet(pkt, total as c_int);
    if r < 0 {
        return Err(SoftError::Failed(format!(
            "分配 HEVC 输出包失败：{}",
            av_error_string(r)
        )));
    }
    let mut off = 0usize;
    for i in 0..nnal {
        let nal = &*nals.add(i as usize);
        let data = (*pkt).data;
        std::ptr::copy_nonoverlapping(nal.payload, data.add(off), nal.sizeBytes as usize);
        off += nal.sizeBytes as usize;
    }
    (*pkt).pts = pts;
    (*pkt).dts = pts;
    (*pkt).flags = if slice_type == 0x0001 || slice_type == 0x0002 {
        AV_PKT_FLAG_KEY as c_int
    } else {
        0
    };
    (*pkt).stream_index = ctx.vout_idx;
    let ofmt = ctx.ofmt;
    let ost = *(*ofmt).streams.add(ctx.vout_idx as usize);
    av_packet_rescale_ts(pkt, ctx.hevc_time_base, (*ost).time_base);
    let w = av_interleaved_write_frame(ofmt, pkt);
    if w < 0 {
        return Err(SoftError::Failed(format!(
            "写入 HEVC 数据：{}",
            av_error_string(w)
        )));
    }
    Ok(())
}

unsafe fn encode_x265_frame(ctx: &mut Ctx, frame: *mut AVFrame, pts: i64) -> Result<(), SoftError> {
    let api = &*ctx.x265_api;
    let encode = api
        .encoder_encode
        .ok_or_else(|| SoftError::Failed("libx265 缺少 encoder_encode".to_string()))?;
    let pic_in = ctx.x265_pic_in;
    let pic_out = ctx.x265_pic_out;
    (*pic_in).pts = pts;
    (*pic_in).planes[0] = (*frame).data[0] as *mut c_void;
    (*pic_in).planes[1] = (*frame).data[1] as *mut c_void;
    (*pic_in).planes[2] = (*frame).data[2] as *mut c_void;
    (*pic_in).planes[3] = null_mut();
    (*pic_in).stride[0] = (*frame).linesize[0];
    (*pic_in).stride[1] = (*frame).linesize[1];
    (*pic_in).stride[2] = (*frame).linesize[2];
    (*pic_in).stride[3] = 0;
    (*pic_in).bitDepth = 8;
    (*pic_in).sliceType = 0;
    (*pic_in).colorSpace = 1;
    let mut nals: *mut x265_nal = null_mut();
    let mut nnal: u32 = 0;
    let ret = encode(
        ctx.x265_encoder,
        &mut nals,
        &mut nnal,
        pic_in,
        pic_out,
    );
    if ret < 0 {
        return fail(format!("x265 编码失败（返回 {ret}）"));
    }
    if ret > 0 && nnal > 0 && !nals.is_null() {
        write_x265_packet(ctx, nals, nnal)?;
    }
    Ok(())
}

unsafe fn flush_x265(ctx: &mut Ctx) -> Result<(), SoftError> {
    if ctx.x265_encoder.is_null() {
        return Ok(());
    }
    let api = &*ctx.x265_api;
    let encode = api
        .encoder_encode
        .ok_or_else(|| SoftError::Failed("libx265 缺少 encoder_encode".to_string()))?;
    for _ in 0..100_000 {
        let mut nals: *mut x265_nal = null_mut();
        let mut nnal: u32 = 0;
        let ret = encode(
            ctx.x265_encoder,
            &mut nals,
            &mut nnal,
            null_mut(),
            ctx.x265_pic_out,
        );
        if ret < 0 {
            return fail(format!("x265 冲刷失败（返回 {ret}）"));
        }
        if ret == 0 {
            break;
        }
        if nnal > 0 && !nals.is_null() {
            write_x265_packet(ctx, nals, nnal)?;
        }
    }
    Ok(())
}

unsafe fn init_video_converters(
    ctx: &mut Ctx,
    frame: *mut AVFrame,
    p: &SoftParams,
    hooks: &dyn Hooks,
) -> Result<(), SoftError> {
    if !ctx.sws.is_null() {
        return Ok(());
    }
    let src_w = (*frame).width;
    let src_h = (*frame).height;
    let src_fmt = (*frame).format;
    if src_w <= 0 || src_h <= 0 {
        return fail("解码得到的视频尺寸无效");
    }
    let rotation = normalize_rotation(p.rotation);
    let (pre_w, pre_h) = if rotation == 90 || rotation == 270 {
        (p.target_height, p.target_width)
    } else {
        (p.target_width, p.target_height)
    };
    if pre_w <= 0 || pre_h <= 0 || pre_w % 2 != 0 || pre_h % 2 != 0 {
        return fail(format!("目标尺寸必须为正偶数（当前 {pre_w}x{pre_h}）"));
    }
    let sws = sws_getContext(
        src_w,
        src_h,
        src_fmt as AVPixelFormat,
        pre_w,
        pre_h,
        PIX_YUV420P as AVPixelFormat,
        SWS_BILINEAR as c_int,
        null_mut(),
        null_mut(),
        null(),
    );
    if sws.is_null() {
        return fail(format!(
            "无法创建视频缩放上下文（{src_w}x{src_h} fmt={src_fmt} -> {pre_w}x{pre_h}）"
        ));
    }
    ctx.sws = sws;
    ctx.pre_w = pre_w as usize;
    ctx.pre_h = pre_h as usize;

    let fs = av_frame_alloc();
    if fs.is_null() {
        return fail("无法分配缩放帧");
    }
    ctx.frame_scaled = fs;
    (*fs).format = PIX_YUV420P;
    (*fs).width = pre_w;
    (*fs).height = pre_h;
    check(av_frame_get_buffer(fs, 32), "分配缩放帧缓冲")?;

    let fv = av_frame_alloc();
    if fv.is_null() {
        return fail("无法分配编码帧");
    }
    ctx.frame_venc = fv;
    (*fv).format = PIX_YUV420P;
    (*fv).width = p.target_width;
    (*fv).height = p.target_height;
    check(av_frame_get_buffer(fv, 32), "分配编码帧缓冲")?;

    hooks.log(&format!(
        "[ffmpeg] 视频转换：{src_w}x{src_h} fmt={src_fmt} -> 旋转前 {pre_w}x{pre_h}，顺时针旋转 {rotation}° -> 输出 {}x{}",
        p.target_width, p.target_height
    ));
    Ok(())
}

unsafe fn drain_encoder(
    ctx: &mut Ctx,
    enc: *mut AVCodecContext,
    stream_idx: c_int,
) -> Result<(), SoftError> {
    let ofmt = ctx.ofmt;
    let pkt = ctx.pkt_enc;
    loop {
        let ret = avcodec_receive_packet(enc, pkt);
        if ret == AVERROR_EAGAIN || ret == AVERROR_EOF {
            break;
        }
        if ret < 0 {
            return Err(SoftError::Failed(format!(
                "取出编码数据：{}",
                av_error_string(ret)
            )));
        }
        if stream_idx < 0 {
            return fail("输出流编号无效");
        }
        let ost = *(*ofmt).streams.add(stream_idx as usize);
        av_packet_rescale_ts(pkt, (*enc).time_base, (*ost).time_base);
        (*pkt).stream_index = stream_idx;
        let w = av_interleaved_write_frame(ofmt, pkt);
        if w < 0 {
            return Err(SoftError::Failed(format!(
                "写入 MP4 数据：{}",
                av_error_string(w)
            )));
        }
    }
    Ok(())
}

unsafe fn process_video_frame(
    ctx: &mut Ctx,
    frame: *mut AVFrame,
    p: &SoftParams,
    hooks: &dyn Hooks,
) -> Result<(), SoftError> {
    init_video_converters(ctx, frame, p, hooks)?;
    let scaled = ctx.frame_scaled;
    check(av_frame_make_writable(scaled), "复用缩放帧")?;
    let sws_ret = sws_scale(
        ctx.sws,
        (*frame).data.as_ptr() as *const *const u8,
        (*frame).linesize.as_ptr(),
        0,
        (*frame).height,
        (*scaled).data.as_mut_ptr() as *const *mut u8,
        (*scaled).linesize.as_ptr(),
    );
    if sws_ret < 0 {
        return Err(SoftError::Failed(format!(
            "视频缩放失败：{}",
            av_error_string(sws_ret)
        )));
    }
    let venc_frame = ctx.frame_venc;
    check(av_frame_make_writable(venc_frame), "复用编码帧")?;
    let rotation = normalize_rotation(p.rotation);
    let pre_w = ctx.pre_w;
    let pre_h = ctx.pre_h;
    rotate_plane(
        (*scaled).data[0],
        (*scaled).linesize[0] as usize,
        pre_w,
        pre_h,
        (*venc_frame).data[0],
        (*venc_frame).linesize[0] as usize,
        rotation,
    );
    rotate_plane(
        (*scaled).data[1],
        (*scaled).linesize[1] as usize,
        pre_w / 2,
        pre_h / 2,
        (*venc_frame).data[1],
        (*venc_frame).linesize[1] as usize,
        rotation,
    );
    rotate_plane(
        (*scaled).data[2],
        (*scaled).linesize[2] as usize,
        pre_w / 2,
        pre_h / 2,
        (*venc_frame).data[2],
        (*venc_frame).linesize[2] as usize,
        rotation,
    );

    let mut src_pts = (*frame).best_effort_timestamp;
    if src_pts == AV_NOPTS_VALUE {
        src_pts = (*frame).pts;
    }
    let venc = ctx.venc;
    let enc_tb = if ctx.x265_encoder.is_null() {
        (*venc).time_base
    } else {
        ctx.hevc_time_base
    };
    let mut out_pts = if src_pts != AV_NOPTS_VALUE {
        if ctx.video_first_pts.is_none() {
            ctx.video_first_pts = Some(src_pts);
        }
        let rel = src_pts - ctx.video_first_pts.unwrap_or(src_pts);
        av_rescale_q(rel, ctx.vin_tb, enc_tb)
    } else {
        ctx.frame_index
    };
    if out_pts < 0 {
        out_pts = 0;
    }
    if out_pts <= ctx.last_video_pts {
        out_pts = ctx.last_video_pts + 1;
    }
    ctx.last_video_pts = out_pts;
    (*venc_frame).pts = out_pts;
    ctx.frame_index += 1;
    ctx.frames += 1;

    if p.duration_us > 0 {
        let elapsed = if src_pts != AV_NOPTS_VALUE {
            let first = ctx.video_first_pts.unwrap_or(src_pts);
            (src_pts - first) as f64 * ctx.vin_tb.num as f64
                / ctx.vin_tb.den.max(1) as f64
        } else {
            ctx.frame_index as f64 / p.fps.max(1) as f64
        };
        let frac = (elapsed / (p.duration_us as f64 / 1_000_000.0)) as f32;
        ctx.progress = frac.clamp(0.0, 0.99);
    }
    hooks.progress(ctx.progress, ctx.frames);
    if ctx.frames == 1 {
        hooks.log(&format!(
            "[ffmpeg] 首帧解码并转换完成（输出 pts={out_pts}）"
        ));
    } else if ctx.frames % 120 == 0 {
        hooks.log(&format!(
            "[ffmpeg] 已处理 {} 帧（{:.1}%）",
            ctx.frames,
            ctx.progress * 100.0
        ));
    }

    if !ctx.x265_encoder.is_null() {
        encode_x265_frame(ctx, venc_frame, out_pts)?;
    } else {
        let mut ret = avcodec_send_frame(venc, venc_frame);
        while ret == AVERROR_EAGAIN {
            drain_encoder(ctx, venc, ctx.vout_idx)?;
            if hooks.is_cancelled() {
                return Err(SoftError::Cancelled);
            }
            ret = avcodec_send_frame(venc, venc_frame);
        }
        if ret < 0 {
            return Err(SoftError::Failed(format!(
                "送入视频编码器：{}",
                av_error_string(ret)
            )));
        }
        drain_encoder(ctx, venc, ctx.vout_idx)?;
    }
    Ok(())
}

unsafe fn drain_video_frames(
    ctx: &mut Ctx,
    p: &SoftParams,
    hooks: &dyn Hooks,
) -> Result<(), SoftError> {
    loop {
        if hooks.is_cancelled() {
            return Err(SoftError::Cancelled);
        }
        let ret = avcodec_receive_frame(ctx.vdec, ctx.frame_in);
        if ret == AVERROR_EAGAIN || ret == AVERROR_EOF {
            break;
        }
        if ret < 0 {
            return Err(SoftError::Failed(format!(
                "视频解码输出：{}",
                av_error_string(ret)
            )));
        }
        let r = process_video_frame(ctx, ctx.frame_in, p, hooks);
        av_frame_unref(ctx.frame_in);
        r?;
    }
    Ok(())
}

unsafe fn decode_video_packet(
    ctx: &mut Ctx,
    pkt: *mut AVPacket,
    p: &SoftParams,
    hooks: &dyn Hooks,
) -> Result<(), SoftError> {
    let vdec = ctx.vdec;
    let mut ret = avcodec_send_packet(vdec, pkt);
    if ret == AVERROR_EAGAIN {
        drain_video_frames(ctx, p, hooks)?;
        ret = avcodec_send_packet(vdec, pkt);
    }
    if ret < 0 && ret != AVERROR_EOF {
        return Err(SoftError::Failed(format!(
            "送入视频解码器：{}",
            av_error_string(ret)
        )));
    }
    drain_video_frames(ctx, p, hooks)
}

unsafe fn fifo_write(ctx: &mut Ctx, data: &[*mut u8; 2], samples: c_int) -> Result<(), SoftError> {
    if samples <= 0 {
        return Ok(());
    }
    let fifo = ctx.audio_fifo;
    let space = av_audio_fifo_space(fifo);
    if space < samples {
        let size = av_audio_fifo_size(fifo);
        check(
            av_audio_fifo_realloc(fifo, size + samples + 4096),
            "扩容音频缓冲",
        )?;
    }
    let written = av_audio_fifo_write(
        fifo,
        data.as_ptr() as *const *mut c_void,
        samples,
    );
    if written != samples {
        return fail(format!("音频缓冲写入不完整：{written}/{samples}"));
    }
    Ok(())
}

unsafe fn send_audio_frame(ctx: &mut Ctx, frame: *mut AVFrame) -> Result<(), SoftError> {
    let aenc = ctx.aenc;
    let pts = ctx.audio_samples_sent;
    let nb = (*frame).nb_samples;
    (*frame).pts = pts;
    ctx.audio_samples_sent += nb as i64;
    let mut ret = avcodec_send_frame(aenc, frame);
    while ret == AVERROR_EAGAIN {
        drain_encoder(ctx, aenc, ctx.aout_idx)?;
        ret = avcodec_send_frame(aenc, frame);
    }
    if ret < 0 {
        return Err(SoftError::Failed(format!(
            "送入音频编码器：{}",
            av_error_string(ret)
        )));
    }
    drain_encoder(ctx, aenc, ctx.aout_idx)?;
    ctx.audio_frames += 1;
    Ok(())
}

unsafe fn encode_fifo_frames(ctx: &mut Ctx) -> Result<(), SoftError> {
    if ctx.aenc.is_null() || ctx.audio_fifo.is_null() {
        return Ok(());
    }
    let frame_size = ctx.audio_frame_size;
    if frame_size <= 0 {
        return Ok(());
    }
    while av_audio_fifo_size(ctx.audio_fifo) >= frame_size {
        let f = ctx.frame_aenc;
        check(av_frame_make_writable(f), "复用音频编码帧")?;
        let read = av_audio_fifo_read(
            ctx.audio_fifo,
            (*f).extended_data as *const *mut c_void,
            frame_size,
        );
        if read != frame_size {
            return fail(format!("音频缓冲读取不完整：{read}/{frame_size}"));
        }
        send_audio_frame(ctx, f)?;
    }
    Ok(())
}

unsafe fn init_swr(ctx: &mut Ctx, frame: *mut AVFrame) -> Result<(), SoftError> {
    if !ctx.swr.is_null() {
        return Ok(());
    }
    let in_rate = (*frame).sample_rate;
    let in_fmt = (*frame).format as AVSampleFormat;
    let in_channels = (*frame).ch_layout.nb_channels;
    if in_rate <= 0 || in_channels <= 0 {
        return fail("音频流缺少采样率或声道信息");
    }
    let mut out_layout: AVChannelLayout = std::mem::zeroed();
    av_channel_layout_default(&mut out_layout, OUT_CHANNELS);
    let mut in_layout: AVChannelLayout = (*frame).ch_layout;
    if in_layout.nb_channels <= 0 {
        av_channel_layout_default(&mut in_layout, OUT_CHANNELS);
    }
    let mut swr: *mut SwrContext = null_mut();
    let out_fmt = if ctx.aenc.is_null() {
        AVSampleFormat_AV_SAMPLE_FMT_FLTP
    } else {
        (*ctx.aenc).sample_fmt
    };
    check(
        swr_alloc_set_opts2(
            &mut swr,
            &out_layout,
            out_fmt,
            OUT_SAMPLE_RATE,
            &in_layout,
            in_fmt,
            in_rate,
            0,
            null_mut(),
        ),
        "创建音频重采样器",
    )?;
    check(swr_init(swr), "初始化音频重采样器")?;
    av_channel_layout_uninit(&mut out_layout);
    ctx.swr = swr;
    Ok(())
}

unsafe fn process_audio_frame(
    ctx: &mut Ctx,
    frame: *mut AVFrame,
    hooks: &dyn Hooks,
) -> Result<(), SoftError> {
    init_swr(ctx, frame)?;
    let in_nb = (*frame).nb_samples;
    if in_nb <= 0 {
        return Ok(());
    }
    let mut out_max = swr_get_out_samples(ctx.swr, in_nb);
    if out_max < 0 {
        return Err(SoftError::Failed(format!(
            "计算重采样输出帧数：{}",
            av_error_string(out_max)
        )));
    }
    if out_max == 0 {
        out_max = in_nb + 64;
    }
    // 同一块缓冲同时兼容平面 (FLTP) 与交错 (FLT，Opus 要求)
    let mut buf = vec![0f32; out_max as usize * OUT_CHANNELS as usize];
    let base = buf.as_mut_ptr();
    let mut out_ptrs: [*mut u8; 2] = [
        base as *mut u8,
        base.add(out_max as usize) as *mut u8,
    ];
    let produced = swr_convert(
        ctx.swr,
        out_ptrs.as_ptr() as *const *mut u8,
        out_max,
        (*frame).extended_data as *const *const u8,
        in_nb,
    );
    if produced < 0 {
        return Err(SoftError::Failed(format!(
            "音频重采样：{}",
            av_error_string(produced)
        )));
    }
    if produced > 0 {
        fifo_write(ctx, &out_ptrs, produced)?;
    }
    encode_fifo_frames(ctx)?;
    if ctx.audio_frames > 0 && ctx.audio_frames % 500 == 0 {
        hooks.log(&format!("[ffmpeg] 已编码 {} 个音频帧", ctx.audio_frames));
    }
    Ok(())
}

unsafe fn drain_audio_frames(ctx: &mut Ctx, hooks: &dyn Hooks) -> Result<(), SoftError> {
    loop {
        if hooks.is_cancelled() {
            return Err(SoftError::Cancelled);
        }
        let ret = avcodec_receive_frame(ctx.adec, ctx.frame_ain);
        if ret == AVERROR_EAGAIN || ret == AVERROR_EOF {
            break;
        }
        if ret < 0 {
            return Err(SoftError::Failed(format!(
                "音频解码输出：{}",
                av_error_string(ret)
            )));
        }
        let r = process_audio_frame(ctx, ctx.frame_ain, hooks);
        av_frame_unref(ctx.frame_ain);
        r?;
    }
    Ok(())
}

unsafe fn decode_audio_packet(
    ctx: &mut Ctx,
    pkt: *mut AVPacket,
    hooks: &dyn Hooks,
) -> Result<(), SoftError> {
    let adec = ctx.adec;
    let mut ret = avcodec_send_packet(adec, pkt);
    if ret == AVERROR_EAGAIN {
        drain_audio_frames(ctx, hooks)?;
        ret = avcodec_send_packet(adec, pkt);
    }
    if ret < 0 && ret != AVERROR_EOF {
        return Err(SoftError::Failed(format!(
            "送入音频解码器：{}",
            av_error_string(ret)
        )));
    }
    drain_audio_frames(ctx, hooks)
}

unsafe fn drain_swr(ctx: &mut Ctx) -> Result<(), SoftError> {
    if ctx.swr.is_null() {
        return Ok(());
    }
    for _ in 0..16 {
        let out_max = swr_get_out_samples(ctx.swr, 0);
        if out_max <= 0 {
            break;
        }
        // 同一块缓冲同时兼容平面 (FLTP) 与交错 (FLT，Opus 要求)
        let mut buf = vec![0f32; out_max as usize * OUT_CHANNELS as usize];
        let base = buf.as_mut_ptr();
        let mut out_ptrs: [*mut u8; 2] = [
            base as *mut u8,
            base.add(out_max as usize) as *mut u8,
        ];
        let produced = swr_convert(
            ctx.swr,
            out_ptrs.as_ptr() as *const *mut u8,
            out_max,
            null(),
            0,
        );
        if produced <= 0 {
            break;
        }
        fifo_write(ctx, &out_ptrs, produced)?;
    }
    Ok(())
}

unsafe fn flush_audio_encoder(ctx: &mut Ctx) -> Result<(), SoftError> {
    if ctx.aenc.is_null() {
        return Ok(());
    }
    drain_swr(ctx)?;
    encode_fifo_frames(ctx)?;
    let remaining = av_audio_fifo_size(ctx.audio_fifo);
    if remaining > 0 {
        let f = ctx.frame_aenc;
        check(av_frame_make_writable(f), "复用音频编码帧")?;
        let _ = av_samples_set_silence(
            (*f).extended_data as *const *mut u8,
            0,
            ctx.audio_frame_size,
            OUT_CHANNELS,
            (*ctx.aenc).sample_fmt,
        );
        let read = av_audio_fifo_read(
            ctx.audio_fifo,
            (*f).extended_data as *const *mut c_void,
            remaining,
        );
        if read != remaining {
            return fail(format!("音频缓冲尾部读取不完整：{read}/{remaining}"));
        }
        send_audio_frame(ctx, f)?;
    }
    let aenc = ctx.aenc;
    let mut ret = avcodec_send_frame(aenc, null());
    while ret == AVERROR_EAGAIN {
        drain_encoder(ctx, aenc, ctx.aout_idx)?;
        ret = avcodec_send_frame(aenc, null());
    }
    if ret < 0 && ret != AVERROR_EOF {
        return Err(SoftError::Failed(format!(
            "结束音频编码：{}",
            av_error_string(ret)
        )));
    }
    drain_encoder(ctx, aenc, ctx.aout_idx)?;
    ctx.swr_cleanup();
    Ok(())
}

impl Ctx {
    unsafe fn swr_cleanup(&mut self) {
        if !self.swr.is_null() {
            swr_free(&mut self.swr);
        }
    }
}

unsafe fn flush_video_encoder(ctx: &mut Ctx) -> Result<(), SoftError> {
    let venc = ctx.venc;
    let mut ret = avcodec_send_frame(venc, null());
    while ret == AVERROR_EAGAIN {
        drain_encoder(ctx, venc, ctx.vout_idx)?;
        ret = avcodec_send_frame(venc, null());
    }
    if ret < 0 && ret != AVERROR_EOF {
        return Err(SoftError::Failed(format!(
            "结束视频编码：{}",
            av_error_string(ret)
        )));
    }
    drain_encoder(ctx, venc, ctx.vout_idx)
}

pub fn transcode(p: &SoftParams, hooks: &dyn Hooks) -> Result<(), SoftError> {
    unsafe {
        av_log_set_level(AV_LOG_ERROR as c_int);
        let rotation = normalize_rotation(p.rotation);
        if p.target_width <= 0 || p.target_height <= 0 || p.target_width % 2 != 0 || p.target_height % 2 != 0 {
            return fail(format!(
                "目标尺寸必须为正偶数（当前 {}x{}）",
                p.target_width, p.target_height
            ));
        }
        if p.fps <= 0 || p.fps > 240 {
            return fail(format!("帧率无效：{}", p.fps));
        }
        if p.bitrate <= 0 {
            return fail("码率无效");
        }
        hooks.log(&format!(
            "[ffmpeg] 软件转码开始：目标编码={} 容器={} {}x{} 码率={} 帧率提示={} 旋转={}° 音频={}",
            p.target_mime,
            p.container,
            p.target_width,
            p.target_height,
            p.bitrate,
            p.fps,
            rotation,
            if p.keep_audio {
                format!(
                    "保留（重新编码为 AAC/Opus {}）",
                    if p.audio_bitrate > 0 { format!("{} kbps", p.audio_bitrate / 1000) } else { "源音频码率".to_string() }
                )
            } else { "移除".to_string() }
        ));

        let input_c = cstring(p.input, "输入路径")?;
        let output_c = cstring(p.output, "输出路径")?;
        let mut ctx = Ctx::new();

        // ---------- 输入 ----------
        let mut ifmt: *mut AVFormatContext = null_mut();
        let ret = avformat_open_input(&mut ifmt, input_c.as_ptr(), null(), null_mut());
        ctx.ifmt = ifmt;
        check(ret, "打开输入文件")?;
        check(avformat_find_stream_info(ifmt, null_mut()), "读取输入流信息")?;
        let vin_idx = av_find_best_stream(ifmt, AVMediaType_AVMEDIA_TYPE_VIDEO, -1, -1, null_mut(), 0);
        if vin_idx < 0 {
            return fail(format!(
                "输入文件里没有可用视频轨：{}",
                av_error_string(vin_idx)
            ));
        }
        ctx.vin_idx = vin_idx;
        let vstream = *(*ifmt).streams.add(vin_idx as usize);
        let vpar = (*vstream).codecpar;
        let src_w = (*vpar).width;
        let src_h = (*vpar).height;
        let vin_tb = (*vstream).time_base;
        let codec_name = CStr::from_ptr(avcodec_get_name((*vpar).codec_id))
            .to_string_lossy()
            .into_owned();
        hooks.log(&format!(
            "[ffmpeg] 输入流：{} {}x{} time_base={}/{} start_time={}",
            codec_name, src_w, src_h, vin_tb.num, vin_tb.den, (*vstream).start_time
        ));
        let vcodec = avcodec_find_decoder((*vpar).codec_id);
        if vcodec.is_null() {
            return fail(format!("FFmpeg 没有 {} 解码器", codec_name));
        }
        let vdec = avcodec_alloc_context3(vcodec);
        if vdec.is_null() {
            return fail("无法分配视频解码器");
        }
        ctx.vdec = vdec;
        check(avcodec_parameters_to_context(vdec, vpar), "复制视频解码参数")?;
        (*vdec).pkt_timebase = vin_tb;
        check(avcodec_open2(vdec, vcodec, null_mut()), "打开视频解码器")?;

        // ---------- 音频解码器 ----------
        let mut source_audio_bitrate: i64 = 0;
        if p.keep_audio {
            let aidx = av_find_best_stream(ifmt, AVMediaType_AVMEDIA_TYPE_AUDIO, -1, -1, null_mut(), 0);
            if aidx < 0 {
                hooks.log("[ffmpeg] 输入没有音频轨，将输出无声视频");
            } else {
                let astream = *(*ifmt).streams.add(aidx as usize);
                let apar = (*astream).codecpar;
                source_audio_bitrate = (*apar).bit_rate;
                let a_name = CStr::from_ptr(avcodec_get_name((*apar).codec_id))
                    .to_string_lossy()
                    .into_owned();
                let acodec = avcodec_find_decoder((*apar).codec_id);
                let mut ok = false;
                if !acodec.is_null() {
                    let adec = avcodec_alloc_context3(acodec);
                    if !adec.is_null() {
                        let r1 = avcodec_parameters_to_context(adec, apar);
                        let r2 = if r1 >= 0 { avcodec_open2(adec, acodec, null_mut()) } else { r1 };
                        if r2 >= 0 {
                            ctx.adec = adec;
                            ctx.ain_idx = aidx;
                            ok = true;
                            hooks.log(&format!(
                                "[ffmpeg] 输入音频：{} {}Hz 声道={}",
                                a_name, (*apar).sample_rate, (*apar).ch_layout.nb_channels
                            ));
                        } else {
                            let mut tmp = adec;
                            avcodec_free_context(&mut tmp);
                            hooks.log(&format!(
                                "[ffmpeg] 打开音频解码器失败：{}，将输出无声视频",
                                av_error_string(r2)
                            ));
                        }
                    }
                } else {
                    hooks.log(&format!(
                        "[ffmpeg] FFmpeg 没有 {} 音频解码器，将输出无声视频",
                        a_name
                    ));
                }
                let _ = ok;
            }
        }

        // ---------- 输出容器 ----------
        let mut ofmt: *mut AVFormatContext = null_mut();
        let container_c = CString::new(p.container)
            .map_err(|_| SoftError::Failed("封装格式名称无效".to_string()))?;
        let ret = avformat_alloc_output_context2(
            &mut ofmt,
            null(),
            container_c.as_ptr(),
            output_c.as_ptr(),
        );
        ctx.ofmt = ofmt;
        check(ret, "创建输出封装上下文")?;

        // ---------- 视频编码器 ----------
        if p.target_mime == "video/hevc" {
            // Bytedeco 的 Android FFmpeg 构建没有 libx265，HEVC 直接用 libx265 的稳定 C API。
            init_x265(&mut ctx, p, hooks)?;
            let vout = avformat_new_stream(ofmt, null());
            if vout.is_null() {
                return fail("无法创建输出视频流");
            }
            let par = (*vout).codecpar;
            (*par).codec_type = AVMediaType_AVMEDIA_TYPE_VIDEO;
            (*par).codec_id = AVCodecID_AV_CODEC_ID_HEVC;
            (*par).codec_tag = 0;
            (*par).width = p.target_width;
            (*par).height = p.target_height;
            (*par).format = PIX_YUV420P;
            (*par).bit_rate = p.bitrate;
            (*par).framerate = AVRational { num: p.fps, den: 1 };
            // codecpar 需要自己拥有的内存（avformat_free_context 会释放它），
            // 不能直接指向 Rust Vec 的缓冲区，否则会 double free。
            let extra_len = ctx.hevc_extradata.len();
            let extra_buf = av_malloc(extra_len) as *mut u8;
            if extra_buf.is_null() {
                return fail("无法分配 HEVC 参数集内存");
            }
            std::ptr::copy_nonoverlapping(
                ctx.hevc_extradata.as_ptr(),
                extra_buf,
                extra_len,
            );
            (*par).extradata = extra_buf;
            (*par).extradata_size = extra_len as c_int;
            (*vout).time_base = AVRational { num: 1, den: p.fps };
            (*vout).avg_frame_rate = AVRational { num: p.fps, den: 1 };
            ctx.vout_idx = (*vout).index;
            ctx.hevc_time_base = AVRational { num: 1, den: p.fps };
        } else {
            let candidates = encoder_candidates(p.target_mime);
            if candidates.is_empty() {
                return fail(format!("不支持的软件编码目标：{}", p.target_mime));
            }
            let mut chosen_codec: *const AVCodec = null();
            let mut chosen_name = "";
            for cand in candidates {
                let cname = CString::new(*cand).unwrap();
                let codec = avcodec_find_encoder_by_name(cname.as_ptr());
                if !codec.is_null() {
                    chosen_codec = codec;
                    chosen_name = cand;
                    break;
                }
            }
            if chosen_codec.is_null() {
                return fail(format!(
                    "FFmpeg 缺少软件编码器（尝试过 {}）",
                    candidates.join(" / ")
                ));
            }
            let venc = avcodec_alloc_context3(chosen_codec);
            if venc.is_null() {
                return fail("无法分配视频编码器");
            }
            ctx.venc = venc;
            (*venc).codec_type = AVMediaType_AVMEDIA_TYPE_VIDEO;
            (*venc).width = p.target_width;
            (*venc).height = p.target_height;
            (*venc).time_base = AVRational { num: 1, den: p.fps };
            (*venc).framerate = AVRational { num: p.fps, den: 1 };
            (*venc).pix_fmt = AVPixelFormat_AV_PIX_FMT_YUV420P;
            (*venc).bit_rate = p.bitrate;
            (*venc).gop_size = p.fps.saturating_mul(2);
            (*venc).max_b_frames = 0;
            (*venc).flags |= AV_CODEC_FLAG_GLOBAL_HEADER as c_int;
            if p.threads > 0 {
                (*venc).thread_count = p.threads;
            }
            let mut opts: *mut AVDictionary = null_mut();
            apply_encoder_options(&mut opts, chosen_name, p.threads);
            hooks.log(&format!(
                "[ffmpeg] 视频编码器={} bit_rate={} gop={} time_base=1/{} threads={}",
                chosen_name, p.bitrate, p.fps * 2, p.fps, p.threads
            ));
            let open_ret = avcodec_open2(venc, chosen_codec, &mut opts);
            av_dict_free(&mut opts);
            check(open_ret, "打开视频编码器")?;
            let vout = avformat_new_stream(ofmt, null());
            if vout.is_null() {
                return fail("无法创建输出视频流");
            }
            (*vout).time_base = (*venc).time_base;
            (*vout).avg_frame_rate = (*venc).framerate;
            check(
                avcodec_parameters_from_context((*vout).codecpar, venc),
                "设置输出视频参数",
            )?;
            ctx.vout_idx = (*vout).index;
        }

        // ---------- 音频编码器 ----------
        if !ctx.adec.is_null() {
            let is_webm = p.container == "webm";
            let (acodec, audio_label) = if is_webm {
                let name = CString::new("libopus").unwrap();
                (avcodec_find_encoder_by_name(name.as_ptr()), "Opus(libopus)")
            } else {
                (avcodec_find_encoder(AVCodecID_AV_CODEC_ID_AAC), "AAC")
            };
            if acodec.is_null() {
                return fail(format!(
                    "FFmpeg 缺少所需音频编码器（{audio_label}）"
                ));
            }
            let aenc = avcodec_alloc_context3(acodec);
            if aenc.is_null() {
                return fail("无法分配音频编码器");
            }
            ctx.aenc = aenc;
            (*aenc).codec_type = AVMediaType_AVMEDIA_TYPE_AUDIO;
            // libopus 只支持交错 FLT/S16；AAC 用平面 FLTP
            (*aenc).sample_fmt = if is_webm {
                AVSampleFormat_AV_SAMPLE_FMT_FLT
            } else {
                AVSampleFormat_AV_SAMPLE_FMT_FLTP
            };
            (*aenc).sample_rate = OUT_SAMPLE_RATE;
            let audio_bitrate = if p.audio_bitrate > 0 {
                p.audio_bitrate
            } else if source_audio_bitrate > 0 {
                source_audio_bitrate.clamp(32_000, 512_000)
            } else {
                128_000
            };
            (*aenc).bit_rate = audio_bitrate;
            hooks.log(&format!("[ffmpeg] 音频编码器={} bit_rate={}", audio_label, audio_bitrate));
            (*aenc).time_base = AVRational { num: 1, den: OUT_SAMPLE_RATE };
            (*aenc).flags |= AV_CODEC_FLAG_GLOBAL_HEADER as c_int;
            av_channel_layout_default(&mut (*aenc).ch_layout, OUT_CHANNELS);
            check(avcodec_open2(aenc, acodec, null_mut()), "打开音频编码器")?;
            let aout = avformat_new_stream(ofmt, null());
            if aout.is_null() {
                return fail("无法创建输出音频流");
            }
            (*aout).time_base = (*aenc).time_base;
            check(
                avcodec_parameters_from_context((*aout).codecpar, aenc),
                "设置输出音频参数",
            )?;
            ctx.aout_idx = (*aout).index;
            ctx.audio_frame_size = if (*aenc).frame_size > 0 {
                (*aenc).frame_size
            } else {
                1024
            };
            let fifo = av_audio_fifo_alloc(
                (*aenc).sample_fmt,
                OUT_CHANNELS,
                4096,
            );
            if fifo.is_null() {
                return fail("无法创建音频缓冲");
            }
            ctx.audio_fifo = fifo;
            let faenc = av_frame_alloc();
            if faenc.is_null() {
                return fail("无法分配音频编码帧");
            }
            ctx.frame_aenc = faenc;
            (*faenc).format = (*aenc).sample_fmt;
            (*faenc).nb_samples = ctx.audio_frame_size;
            (*faenc).sample_rate = OUT_SAMPLE_RATE;
            av_channel_layout_default(&mut (*faenc).ch_layout, OUT_CHANNELS);
            check(av_frame_get_buffer(faenc, 0), "分配音频编码帧缓冲")?;
            hooks.log(&format!(
                "[ffmpeg] 音频编码器={} 48000Hz 立体声 128k，frame_size={}",
                audio_label, ctx.audio_frame_size
            ));
        }

        // ---------- 输入输出的帧/包对象 ----------
        let frame_in = av_frame_alloc();
        let frame_ain = av_frame_alloc();
        let pkt_in = av_packet_alloc();
        let pkt_enc = av_packet_alloc();
        if frame_in.is_null() || frame_ain.is_null() || pkt_in.is_null() || pkt_enc.is_null() {
            return fail("无法分配 FFmpeg 帧/包对象");
        }
        ctx.frame_in = frame_in;
        ctx.frame_ain = frame_ain;
        ctx.pkt_in = pkt_in;
        ctx.pkt_enc = pkt_enc;
        ctx.vin_tb = vin_tb;

        // ---------- 打开输出并写头 ----------
        check(
            avio_open(&mut (*ofmt).pb, output_c.as_ptr(), AVIO_FLAG_WRITE as c_int),
            "打开输出文件",
        )?;
        let hdr = avformat_write_header(ofmt, null_mut());
        if hdr < 0 {
            return Err(SoftError::Failed(format!(
                "写入封装头：{}",
                av_error_string(hdr)
            )));
        }
        ctx.header_written = true;
        hooks.log(&format!("[ffmpeg] {} 封装头写入完成，开始解码/编码", p.container));

        // ---------- 主循环 ----------
        loop {
            if hooks.is_cancelled() {
                return Err(SoftError::Cancelled);
            }
            let ret = av_read_frame(ifmt, pkt_in);
            if ret < 0 {
                if ret == AVERROR_EOF {
                    break;
                }
                return Err(SoftError::Failed(format!(
                    "读取输入数据：{}",
                    av_error_string(ret)
                )));
            }
            let idx = (*pkt_in).stream_index;
            let r = if idx == ctx.vin_idx {
                decode_video_packet(&mut ctx, pkt_in, p, hooks)
            } else if idx == ctx.ain_idx && !ctx.adec.is_null() {
                decode_audio_packet(&mut ctx, pkt_in, hooks)
            } else {
                Ok(())
            };
            av_packet_unref(pkt_in);
            r?;
        }
        av_packet_unref(pkt_in);
        hooks.log("[ffmpeg] 输入读取结束，冲刷解码器/编码器");

        // 冲刷视频解码器
        if avcodec_send_packet(vdec, null()) == AVERROR_EAGAIN {
            drain_video_frames(&mut ctx, p, hooks)?;
            let _ = avcodec_send_packet(vdec, null());
        }
        drain_video_frames(&mut ctx, p, hooks)?;
        // 冲刷音频解码器
        if !ctx.adec.is_null() {
            let adec = ctx.adec;
            if avcodec_send_packet(adec, null()) == AVERROR_EAGAIN {
                drain_audio_frames(&mut ctx, hooks)?;
                let _ = avcodec_send_packet(adec, null());
            }
            drain_audio_frames(&mut ctx, hooks)?;
        }
        if ctx.frames == 0 {
            return fail("没有解码出任何视频帧");
        }
        if !ctx.x265_encoder.is_null() {
            flush_x265(&mut ctx)?;
        } else {
            flush_video_encoder(&mut ctx)?;
        }
        if !ctx.aenc.is_null() {
            flush_audio_encoder(&mut ctx)?;
        }
        if ctx.header_written && !ctx.trailer_written {
            let tr = av_write_trailer(ctx.ofmt);
            if tr < 0 {
                return Err(SoftError::Failed(format!(
                    "写入封装尾：{}",
                    av_error_string(tr)
                )));
            }
            ctx.trailer_written = true;
        }
        if !(*ctx.ofmt).pb.is_null() {
            let ret = avio_closep(&mut (*ctx.ofmt).pb);
            if ret < 0 {
                return Err(SoftError::Failed(format!(
                    "关闭输出文件：{}",
                    av_error_string(ret)
                )));
            }
            (*ctx.ofmt).pb = null_mut();
        }
        hooks.progress(1.0, ctx.frames);
        hooks.log(&format!(
            "[ffmpeg] 软件转码完成：视频帧={} 音频帧={}",
            ctx.frames, ctx.audio_frames
        ));
        Ok(())
    }
}
