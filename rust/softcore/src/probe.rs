//! 本地媒体探测与封面帧提取（用于 m3u8 文件夹拼接后的中间文件，也可用于普通文件）。

use std::ffi::{CStr, CString};
use std::ptr::{null, null_mut};

use super::sys::*;
use super::{av_error_string, check, cstring, fail, AVERROR_EAGAIN, AVERROR_EOF, SoftError};

pub struct ProbeInfo {
    pub duration_us: i64,
    pub width: i32,
    pub height: i32,
    pub rotation: i32,
    pub fps: f32,
    pub bitrate: i64,
    pub video_codec: String,
    pub audio_codec: Option<String>,
}

pub struct CoverFrame {
    pub width: i32,
    pub height: i32,
    pub rgba: Vec<u8>,
}

unsafe fn codec_name(id: AVCodecID) -> String {
    let name = avcodec_get_name(id);
    if name.is_null() {
        "unknown".to_string()
    } else {
        CStr::from_ptr(name).to_string_lossy().into_owned()
    }
}

unsafe fn open_input(input: &str) -> Result<*mut AVFormatContext, SoftError> {
    let path = cstring(input, "输入路径")?;
    let mut ifmt: *mut AVFormatContext = null_mut();
    let mut opts: *mut AVDictionary = null_mut();
    let ret = avformat_open_input(&mut ifmt, path.as_ptr(), null(), &mut opts);
    av_dict_free(&mut opts);
    if ret < 0 {
        return fail(format!("打开媒体失败：{}", av_error_string(ret)));
    }
    if ifmt.is_null() {
        return fail("打开媒体失败：没有返回上下文");
    }
    Ok(ifmt)
}

unsafe fn read_rotation(stream: *mut AVStream) -> i32 {
    let key = match CString::new("rotate") {
        Ok(v) => v,
        Err(_) => return 0,
    };
    let entry = av_dict_get((*stream).metadata, key.as_ptr(), null_mut(), 0);
    if entry.is_null() || (*entry).value.is_null() {
        return 0;
    }
    let text = CStr::from_ptr((*entry).value).to_string_lossy();
    let value = text.trim().parse::<i32>().unwrap_or(0);
    (((value as f32 / 90.0).round() as i32 % 4) + 4) % 4 * 90
}

pub fn probe_media(input: &str) -> Result<ProbeInfo, SoftError> {
    unsafe {
        let mut ifmt = open_input(input)?;
        let result = (|| -> Result<ProbeInfo, SoftError> {
            check(avformat_find_stream_info(ifmt, null_mut()), "读取媒体流信息")?;

            let vindex = av_find_best_stream(
                ifmt,
                AVMediaType_AVMEDIA_TYPE_VIDEO,
                -1,
                -1,
                null_mut(),
                0,
            );
            if vindex < 0 {
                return fail("文件里没有视频画面");
            }
            let vstream = *(*ifmt).streams.add(vindex as usize);
            if vstream.is_null() || (*vstream).codecpar.is_null() {
                return fail("无法读取视频流信息");
            }
            let vpar = (*vstream).codecpar;
            let width = (*vpar).width;
            let height = (*vpar).height;
            if width <= 0 || height <= 0 {
                return fail("无法读取视频画面尺寸");
            }

            let mut duration_us = (*ifmt).duration;
            if duration_us <= 0 {
                let stream_duration = (*vstream).duration;
                if stream_duration > 0 {
                    duration_us = av_rescale_q(
                        stream_duration,
                        (*vstream).time_base,
                        AVRational {
                            num: 1,
                            den: AV_TIME_BASE as ::std::os::raw::c_int,
                        },
                    );
                }
            }
            if duration_us < 0 {
                duration_us = 0;
            }

            let mut rate = av_guess_frame_rate(ifmt, vstream, null_mut());
            if rate.num <= 0 || rate.den <= 0 {
                rate = (*vstream).avg_frame_rate;
            }
            if rate.num <= 0 || rate.den <= 0 {
                rate = (*vstream).r_frame_rate;
            }
            let fps = if rate.num > 0 && rate.den > 0 {
                rate.num as f32 / rate.den as f32
            } else {
                30.0
            };

            let mut bitrate = (*ifmt).bit_rate;
            if bitrate <= 0 {
                bitrate = (*vpar).bit_rate;
            }
            if bitrate < 0 {
                bitrate = 0;
            }

            let aindex = av_find_best_stream(
                ifmt,
                AVMediaType_AVMEDIA_TYPE_AUDIO,
                -1,
                -1,
                null_mut(),
                0,
            );
            let audio_codec = if aindex >= 0 {
                let astream = *(*ifmt).streams.add(aindex as usize);
                if astream.is_null() || (*astream).codecpar.is_null() {
                    None
                } else {
                    Some(codec_name((*(*astream).codecpar).codec_id))
                }
            } else {
                None
            };

            Ok(ProbeInfo {
                duration_us,
                width,
                height,
                rotation: read_rotation(vstream),
                fps,
                bitrate,
                video_codec: codec_name((*vpar).codec_id),
                audio_codec,
            })
        })();
        avformat_close_input(&mut ifmt);
        result
    }
}

unsafe fn convert_frame_to_rgba(frame: *mut AVFrame, max_side: i32) -> Result<CoverFrame, SoftError> {
    let src_w = (*frame).width;
    let src_h = (*frame).height;
    if src_w <= 0 || src_h <= 0 {
        return fail("封面帧尺寸无效");
    }
    let scale = (max_side as f32 / src_w.max(src_h) as f32).min(1.0f32);
    let mut cover_w = (src_w as f32 * scale).round() as i32;
    let mut cover_h = (src_h as f32 * scale).round() as i32;
    cover_w = cover_w.max(1);
    cover_h = cover_h.max(1);

    let src_fmt = (*frame).format as AVPixelFormat;
    let sws = sws_getContext(
        src_w,
        src_h,
        src_fmt,
        cover_w,
        cover_h,
        AVPixelFormat_AV_PIX_FMT_RGBA,
        SWS_BILINEAR as ::std::os::raw::c_int,
        null_mut(),
        null_mut(),
        null(),
    );
    if sws.is_null() {
        return fail("无法创建封面缩放器");
    }
    let mut rgba = vec![0u8; cover_w as usize * cover_h as usize * 4];
    let mut dst_data: [*mut u8; 4] = [rgba.as_mut_ptr(), null_mut(), null_mut(), null_mut()];
    let mut dst_linesize: [::std::os::raw::c_int; 4] =
        [cover_w * 4, 0, 0, 0];
    let scaled = sws_scale(
        sws,
        (*frame).data.as_ptr() as *const *const u8,
        (*frame).linesize.as_ptr(),
        0,
        (*frame).height,
        dst_data.as_mut_ptr(),
        dst_linesize.as_mut_ptr(),
    );
    sws_freeContext(sws);
    if scaled < 0 {
        return fail(format!("封面缩放失败：{}", av_error_string(scaled)));
    }
    Ok(CoverFrame {
        width: cover_w,
        height: cover_h,
        rgba,
    })
}

/// 从输入媒体提取一帧封面，near_us 为期望的时间点（会向前寻关键帧）。
/// 若指定时间点没有解出画面，会回退到从头解码一帧。
pub fn extract_cover(input: &str, near_us: i64) -> Result<CoverFrame, SoftError> {
    unsafe {
        // 先尝试从指定时间点取帧；失败时重新打开，从开头取帧。
        match extract_cover_once(input, near_us) {
            Ok(frame) => Ok(frame),
            Err(first_error) => extract_cover_once(input, 0).map_err(|_| first_error),
        }
    }
}

unsafe fn extract_cover_once(input: &str, near_us: i64) -> Result<CoverFrame, SoftError> {
    let mut ifmt = open_input(input)?;
    let result = (|| -> Result<CoverFrame, SoftError> {
        check(avformat_find_stream_info(ifmt, null_mut()), "读取媒体流信息")?;
        let vindex = av_find_best_stream(
            ifmt,
            AVMediaType_AVMEDIA_TYPE_VIDEO,
            -1,
            -1,
            null_mut(),
            0,
        );
        if vindex < 0 {
            return fail("文件里没有视频画面");
        }
        let vstream = *(*ifmt).streams.add(vindex as usize);
        if vstream.is_null() || (*vstream).codecpar.is_null() {
            return fail("无法读取视频流信息");
        }
        let vpar = (*vstream).codecpar;
        let decoder = avcodec_find_decoder((*vpar).codec_id);
        if decoder.is_null() {
            return fail("找不到视频解码器");
        }
        let mut dec = avcodec_alloc_context3(decoder);
        if dec.is_null() {
            return fail("无法分配视频解码器");
        }
        let opened = (|| -> Result<CoverFrame, SoftError> {
            check(
                avcodec_parameters_to_context(dec, vpar),
                "设置视频解码参数",
            )?;
            check(avcodec_open2(dec, decoder, null_mut()), "打开视频解码器")?;

            if near_us > 0 {
                let target_ts = av_rescale_q(
                    near_us,
                    AVRational {
                        num: 1,
                        den: AV_TIME_BASE as ::std::os::raw::c_int,
                    },
                    (*vstream).time_base,
                );
                let _ = av_seek_frame(
                    ifmt,
                    vindex,
                    target_ts,
                    AVSEEK_FLAG_BACKWARD as ::std::os::raw::c_int,
                );
            }

            let mut pkt = av_packet_alloc();
            let mut frame = av_frame_alloc();
            if pkt.is_null() || frame.is_null() {
                if !pkt.is_null() {
                    av_packet_free(&mut pkt);
                }
                if !frame.is_null() {
                    av_frame_free(&mut frame);
                }
                return fail("无法分配解码缓冲");
            }

            let mut found: Option<CoverFrame> = None;
            let mut eof = false;
            while found.is_none() {
                if eof {
                    // 解码器 flush 后，把剩余帧取完
                    let _ = avcodec_send_packet(dec, null());
                    loop {
                        let rr = avcodec_receive_frame(dec, frame);
                        if rr == AVERROR_EAGAIN || rr == AVERROR_EOF {
                            break;
                        }
                        if rr < 0 {
                            break;
                        }
                        if found.is_none() {
                            found = Some(convert_frame_to_rgba(frame, 640)?);
                        }
                        av_frame_unref(frame);
                    }
                    break;
                }
                let read = av_read_frame(ifmt, pkt);
                if read < 0 {
                    eof = true;
                    continue;
                }
                if (*pkt).stream_index == vindex {
                    let mut send = avcodec_send_packet(dec, pkt);
                    if send == AVERROR_EAGAIN {
                        // 先取出已经解码的帧，再重发
                        loop {
                            let rr = avcodec_receive_frame(dec, frame);
                            if rr == AVERROR_EAGAIN || rr == AVERROR_EOF {
                                break;
                            }
                            if rr < 0 {
                                break;
                            }
                            if found.is_none() {
                                found = Some(convert_frame_to_rgba(frame, 640)?);
                            }
                            av_frame_unref(frame);
                        }
                        send = avcodec_send_packet(dec, pkt);
                    }
                    if send < 0 && send != AVERROR_EAGAIN && send != AVERROR_EOF {
                        av_packet_unref(pkt);
                        av_frame_free(&mut frame);
                        av_packet_free(&mut pkt);
                        return fail(format!("送入视频解码器：{}", av_error_string(send)));
                    }
                }
                av_packet_unref(pkt);

                loop {
                    let rr = avcodec_receive_frame(dec, frame);
                    if rr == AVERROR_EAGAIN || rr == AVERROR_EOF {
                        break;
                    }
                    if rr < 0 {
                        break;
                    }
                    if found.is_none() {
                        found = Some(convert_frame_to_rgba(frame, 640)?);
                    } else {
                        av_frame_unref(frame);
                    }
                    if found.is_some() {
                        break;
                    }
                }
            }

            av_frame_free(&mut frame);
            av_packet_free(&mut pkt);
            found.ok_or_else(|| SoftError::Failed("没有从视频里取出封面帧".to_string()))
        })();
        avcodec_free_context(&mut dec);
        opened
    })();
    avformat_close_input(&mut ifmt);
    result
}
