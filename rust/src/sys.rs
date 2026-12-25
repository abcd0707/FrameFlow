#![allow(non_camel_case_types, non_snake_case, dead_code)]

use std::ffi::{c_char, c_int, c_void};

pub type MediaStatus = c_int;
pub type AMediaCodec = c_void;
pub type AMediaFormat = c_void;
pub type AMediaExtractor = c_void;
pub type AMediaMuxer = c_void;
pub type ANativeWindow = c_void;
pub type ASurfaceTexture = c_void;

pub const AMEDIA_OK: MediaStatus = 0;
pub const AMEDIACODEC_CONFIGURE_FLAG_ENCODE: u32 = 1;
pub const AMEDIACODEC_INFO_OUTPUT_BUFFERS_CHANGED: isize = -3;
pub const AMEDIACODEC_INFO_OUTPUT_FORMAT_CHANGED: isize = -2;
pub const AMEDIACODEC_INFO_TRY_AGAIN_LATER: isize = -1;
pub const AMEDIACODEC_BUFFER_FLAG_KEY_FRAME: u32 = 1;
pub const AMEDIACODEC_BUFFER_FLAG_CODEC_CONFIG: u32 = 2;
pub const AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM: u32 = 4;
/// MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface（Surface 输入必须用这个值；
/// 0x7F420888 是 COLOR_FormatYUV420Flexible，严格的编码器会直接拒绝配置）
pub const COLOR_FORMAT_SURFACE: i32 = 0x7F00_0789;
pub const OUTPUT_FORMAT_MPEG_4: i32 = 0;

#[repr(C)]
#[derive(Clone, Copy, Default)]
pub struct AMediaCodecBufferInfo {
    pub offset: i32,
    pub size: i32,
    pub presentation_time_us: i64,
    pub flags: u32,
}

#[link(name = "mediandk")]
extern "C" {
    // ---- extractor ----
    pub fn AMediaExtractor_new() -> *mut AMediaExtractor;
    pub fn AMediaExtractor_delete(extractor: *mut AMediaExtractor) -> MediaStatus;
    pub fn AMediaExtractor_setDataSourceFd(
        extractor: *mut AMediaExtractor,
        fd: c_int,
        offset: i64,
        length: i64,
    ) -> MediaStatus;
    pub fn AMediaExtractor_getTrackCount(extractor: *mut AMediaExtractor) -> usize;
    pub fn AMediaExtractor_getTrackFormat(
        extractor: *mut AMediaExtractor,
        idx: usize,
    ) -> *mut AMediaFormat;
    pub fn AMediaExtractor_selectTrack(extractor: *mut AMediaExtractor, idx: usize) -> MediaStatus;
    pub fn AMediaExtractor_unselectTrack(
        extractor: *mut AMediaExtractor,
        idx: usize,
    ) -> MediaStatus;
    pub fn AMediaExtractor_readSampleData(
        extractor: *mut AMediaExtractor,
        buffer: *mut u8,
        capacity: usize,
    ) -> isize;
    pub fn AMediaExtractor_getSampleFlags(extractor: *mut AMediaExtractor) -> u32;
    pub fn AMediaExtractor_getSampleTime(extractor: *mut AMediaExtractor) -> i64;
    pub fn AMediaExtractor_advance(extractor: *mut AMediaExtractor) -> bool;

    // ---- format ----
    pub fn AMediaFormat_new() -> *mut AMediaFormat;
    pub fn AMediaFormat_delete(format: *mut AMediaFormat) -> MediaStatus;
    pub fn AMediaFormat_getInt32(
        format: *mut AMediaFormat,
        name: *const c_char,
        out: *mut i32,
    ) -> bool;
    pub fn AMediaFormat_getInt64(
        format: *mut AMediaFormat,
        name: *const c_char,
        out: *mut i64,
    ) -> bool;
    pub fn AMediaFormat_getFloat(
        format: *mut AMediaFormat,
        name: *const c_char,
        out: *mut f32,
    ) -> bool;
    pub fn AMediaFormat_getString(
        format: *mut AMediaFormat,
        name: *const c_char,
        out: *mut *const c_char,
    ) -> bool;
    pub fn AMediaFormat_setInt32(
        format: *mut AMediaFormat,
        name: *const c_char,
        value: i32,
    );
    pub fn AMediaFormat_setInt64(
        format: *mut AMediaFormat,
        name: *const c_char,
        value: i64,
    );
    pub fn AMediaFormat_setFloat(format: *mut AMediaFormat, name: *const c_char, value: f32);
    pub fn AMediaFormat_setString(
        format: *mut AMediaFormat,
        name: *const c_char,
        value: *const c_char,
    );

    // ---- codec ----
    pub fn AMediaCodec_createDecoderByType(mime: *const c_char) -> *mut AMediaCodec;
    pub fn AMediaCodec_createEncoderByType(mime: *const c_char) -> *mut AMediaCodec;
    pub fn AMediaCodec_createCodecByName(name: *const c_char) -> *mut AMediaCodec;
    pub fn AMediaCodec_delete(codec: *mut AMediaCodec) -> MediaStatus;
    pub fn AMediaCodec_configure(
        codec: *mut AMediaCodec,
        format: *const AMediaFormat,
        surface: *mut ANativeWindow,
        crypto: *mut c_void,
        flags: u32,
    ) -> MediaStatus;
    pub fn AMediaCodec_start(codec: *mut AMediaCodec) -> MediaStatus;
    pub fn AMediaCodec_stop(codec: *mut AMediaCodec) -> MediaStatus;
    pub fn AMediaCodec_getInputBuffer(
        codec: *mut AMediaCodec,
        idx: usize,
        out_size: *mut usize,
    ) -> *mut u8;
    pub fn AMediaCodec_getOutputBuffer(
        codec: *mut AMediaCodec,
        idx: usize,
        out_size: *mut usize,
    ) -> *mut u8;
    pub fn AMediaCodec_dequeueInputBuffer(codec: *mut AMediaCodec, timeout_us: i64) -> isize;
    pub fn AMediaCodec_queueInputBuffer(
        codec: *mut AMediaCodec,
        idx: usize,
        offset: i64,
        size: usize,
        time: u64,
        flags: u32,
    ) -> MediaStatus;
    pub fn AMediaCodec_dequeueOutputBuffer(
        codec: *mut AMediaCodec,
        info: *mut AMediaCodecBufferInfo,
        timeout_us: i64,
    ) -> isize;
    pub fn AMediaCodec_getOutputFormat(codec: *mut AMediaCodec) -> *mut AMediaFormat;
    pub fn AMediaCodec_releaseOutputBuffer(
        codec: *mut AMediaCodec,
        idx: usize,
        render: bool,
    ) -> MediaStatus;
    pub fn AMediaCodec_createInputSurface(
        codec: *mut AMediaCodec,
        surface: *mut *mut ANativeWindow,
    ) -> MediaStatus;
    pub fn AMediaCodec_signalEndOfInputStream(codec: *mut AMediaCodec) -> MediaStatus;

    // ---- muxer ----
    pub fn AMediaMuxer_new(fd: c_int, format: i32) -> *mut AMediaMuxer;
    pub fn AMediaMuxer_delete(muxer: *mut AMediaMuxer) -> MediaStatus;
    pub fn AMediaMuxer_setOrientationHint(muxer: *mut AMediaMuxer, degrees: c_int) -> MediaStatus;
    pub fn AMediaMuxer_addTrack(muxer: *mut AMediaMuxer, format: *const AMediaFormat) -> isize;
    pub fn AMediaMuxer_start(muxer: *mut AMediaMuxer) -> MediaStatus;
    pub fn AMediaMuxer_stop(muxer: *mut AMediaMuxer) -> MediaStatus;
    pub fn AMediaMuxer_writeSampleData(
        muxer: *mut AMediaMuxer,
        track_idx: usize,
        data: *const u8,
        info: *const AMediaCodecBufferInfo,
    ) -> MediaStatus;
}

#[link(name = "android")]
extern "C" {
    pub fn ASurfaceTexture_fromSurfaceTexture(
        env: *mut c_void,
        surface_texture: *mut c_void,
    ) -> *mut ASurfaceTexture;
    pub fn ASurfaceTexture_release(st: *mut ASurfaceTexture);
    pub fn ASurfaceTexture_acquireANativeWindow(
        st: *mut ASurfaceTexture,
    ) -> *mut ANativeWindow;
    pub fn ASurfaceTexture_updateTexImage(st: *mut ASurfaceTexture) -> c_int;
    pub fn ASurfaceTexture_getTransformMatrix(st: *mut ASurfaceTexture, mtx: *mut f32);
    pub fn ASurfaceTexture_detachFromGLContext(st: *mut ASurfaceTexture) -> c_int;
    pub fn ANativeWindow_release(window: *mut ANativeWindow);
}

extern "C" {
    pub fn dup(fd: c_int) -> c_int;
    pub fn close(fd: c_int) -> c_int;
    pub fn usleep(usec: u32) -> c_int;
}
