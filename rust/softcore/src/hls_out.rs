//! 将 H.264/H.265 + AAC 的 MP4 无损转封装为 m3u8 + MPEG-TS 分片。
//! 使用 libavformat 的 hls muxer（不重新编码）。

use std::ffi::CString;
use std::fs;
use std::path::Path;
use std::ptr::{null, null_mut};

use super::sys::*;
use super::{av_error_string, check, cstring, fail, set_opt, SoftError};

unsafe fn open_input(input: &str) -> Result<*mut AVFormatContext, SoftError> {
    let path = cstring(input, "输入路径")?;
    let mut ifmt: *mut AVFormatContext = null_mut();
    let mut opts: *mut AVDictionary = null_mut();
    let ret = avformat_open_input(&mut ifmt, path.as_ptr(), null(), &mut opts);
    av_dict_free(&mut opts);
    if ret < 0 {
        return fail(format!("打开输入文件失败：{}", av_error_string(ret)));
    }
    if ifmt.is_null() {
        return fail("打开输入文件失败：没有返回上下文");
    }
    Ok(ifmt)
}

fn sanitize_playlist(path: &str) -> Result<(), SoftError> {
    let text = fs::read_to_string(path)
        .map_err(|e| SoftError::Failed(format!("读取生成的 m3u8 失败：{e}")))?;
    let mut output = String::with_capacity(text.len() + 16);
    for line in text.lines() {
        let trimmed = line.trim();
        if trimmed.is_empty() {
            output.push('\n');
        } else if trimmed.starts_with('#') {
            output.push_str(line);
            output.push('\n');
        } else {
            let name = Path::new(trimmed)
                .file_name()
                .and_then(|v| v.to_str())
                .unwrap_or(trimmed);
            output.push_str(name);
            output.push('\n');
        }
    }
    fs::write(path, output)
        .map_err(|e| SoftError::Failed(format!("写入 m3u8 失败：{e}")))?;
    Ok(())
}

pub fn remux_to_hls<F>(
    input: &str,
    out_dir: &str,
    segment_seconds: i32,
    mut on_progress: F,
) -> Result<(), SoftError>
where
    F: FnMut(f32) -> bool,
{
    unsafe {
        let mut ifmt = open_input(input)?;
        let result = (|| -> Result<(), SoftError> {
            check(avformat_find_stream_info(ifmt, null_mut()), "读取输入信息")?;

            let duration_seconds: f64 = {
                let container_duration = (*ifmt).duration;
                if container_duration > 0 {
                    container_duration as f64 / 1_000_000.0
                } else {
                    let probe_range = avformat_get_video_duration_seconds(ifmt);
                    probe_range
                }
            };
            on_progress(0.0);

            let vindex = av_find_best_stream(
                ifmt,
                AVMediaType_AVMEDIA_TYPE_VIDEO,
                -1,
                -1,
                null_mut(),
                0,
            );
            if vindex < 0 {
                return fail("输入文件没有视频画面");
            }
            let vstream = *(*ifmt).streams.add(vindex as usize);
            if vstream.is_null() || (*vstream).codecpar.is_null() {
                return fail("无法读取视频流");
            }
            let vcodec = (*(*vstream).codecpar).codec_id;
            if vcodec != AVCodecID_AV_CODEC_ID_H264 && vcodec != AVCodecID_AV_CODEC_ID_HEVC {
                return fail("无损转 m3u8 仅支持 H.264/H.265 视频");
            }
            let aindex = av_find_best_stream(
                ifmt,
                AVMediaType_AVMEDIA_TYPE_AUDIO,
                -1,
                -1,
                null_mut(),
                0,
            );
            if aindex >= 0 {
                let astream = *(*ifmt).streams.add(aindex as usize);
                if astream.is_null() || (*astream).codecpar.is_null() {
                    return fail("无法读取音频流");
                }
                if (*(*astream).codecpar).codec_id != AVCodecID_AV_CODEC_ID_AAC {
                    return fail("无损转 m3u8 仅支持 AAC 音频");
                }
            }

            let playlist_path = Path::new(out_dir)
                .join("index.m3u8")
                .to_string_lossy()
                .into_owned();
            let playlist_c = cstring(&playlist_path, "m3u8 输出路径")?;
            let hls_name = CString::new("hls").unwrap();
            let mut ofmt: *mut AVFormatContext = null_mut();
            let alloc_ret = avformat_alloc_output_context2(
                &mut ofmt,
                null(),
                hls_name.as_ptr(),
                playlist_c.as_ptr(),
            );
            if alloc_ret < 0 || ofmt.is_null() {
                return fail("FFmpeg 缺少 HLS 封装器");
            }

            let work = (|| -> Result<(), SoftError> {
                let vout = avformat_new_stream(ofmt, null());
                if vout.is_null() {
                    return fail("无法创建 HLS 视频流");
                }
                check(
                    avcodec_parameters_copy((*vout).codecpar, (*vstream).codecpar),
                    "复制视频参数",
                )?;
                (*(*vout).codecpar).codec_tag = 0;
                if vcodec == AVCodecID_AV_CODEC_ID_HEVC {
                    // HLS/TS 的 HEVC 通常用 hvc1 标记，避免部分播放器拒绝
                    (*(*vout).codecpar).codec_tag = u32::from_le_bytes(*b"hvc1");
                }
                (*vout).time_base = (*vstream).time_base;
                (*vout).avg_frame_rate = (*vstream).avg_frame_rate;

                let mut aout: *mut AVStream = null_mut();
                let mut astream: *mut AVStream = null_mut();
                if aindex >= 0 {
                    astream = *(*ifmt).streams.add(aindex as usize);
                    aout = avformat_new_stream(ofmt, null());
                    if aout.is_null() {
                        return fail("无法创建 HLS 音频流");
                    }
                    check(
                        avcodec_parameters_copy((*aout).codecpar, (*astream).codecpar),
                        "复制音频参数",
                    )?;
                    (*(*aout).codecpar).codec_tag = 0;
                    (*aout).time_base = (*astream).time_base;
                }

                let segment_pattern = Path::new(out_dir)
                    .join("segment_%03d.ts")
                    .to_string_lossy()
                    .into_owned();
                let mut hls_opts: *mut AVDictionary = null_mut();
                let seconds = segment_seconds.clamp(1, 60).to_string();
                set_opt(&mut hls_opts, "hls_time", &seconds);
                set_opt(&mut hls_opts, "hls_list_size", "0");
                set_opt(&mut hls_opts, "hls_playlist_type", "vod");
                set_opt(&mut hls_opts, "hls_segment_type", "mpegts");
                set_opt(&mut hls_opts, "hls_segment_filename", &segment_pattern);
                set_opt(&mut hls_opts, "hls_flags", "independent_segments");

                check(
                    avio_open(&mut (*ofmt).pb, playlist_c.as_ptr(), AVIO_FLAG_WRITE as i32),
                    "打开 m3u8 输出",
                )?;
                let hdr_ret = avformat_write_header(ofmt, &mut hls_opts);
                av_dict_free(&mut hls_opts);
                if hdr_ret < 0 {
                    return Err(SoftError::Failed(format!(
                        "写入 HLS 头失败：{}",
                        av_error_string(hdr_ret)
                    )));
                }

                let mut pkt = av_packet_alloc();
                if pkt.is_null() {
                    return fail("无法分配解复用数据包");
                }
                let mut write_result: Result<(), SoftError> = Ok(());
                let mut last_report = 0f32;
                let mut cancelled = false;
                loop {
                    let read_ret = av_read_frame(ifmt, pkt);
                    if read_ret < 0 {
                        break;
                    }
                    let (ist, ost) = if (*pkt).stream_index == vindex {
                        (vstream, vout)
                    } else if aindex >= 0 && (*pkt).stream_index == aindex {
                        (astream, aout)
                    } else {
                        av_packet_unref(pkt);
                        continue;
                    };
                    (*pkt).stream_index = (*ost).index;
                    av_packet_rescale_ts(pkt, (*ist).time_base, (*ost).time_base);
                    if (*pkt).stream_index == (*vout).index && duration_seconds > 0.0 {
                        let dts = (*pkt).dts;
                        if dts != i64::MIN {
                            let tb = (*vout).time_base;
                            let seconds = dts as f64 * tb.num as f64 / tb.den as f64;
                            let fraction = (seconds / duration_seconds).clamp(0.0, 1.0) as f32;
                            if fraction >= last_report + 0.01 || fraction >= 1.0 {
                                last_report = fraction;
                                if !on_progress(fraction) {
                                    cancelled = true;
                                    av_packet_unref(pkt);
                                    break;
                                }
                            }
                        }
                    }
                    let w = av_interleaved_write_frame(ofmt, pkt);
                    av_packet_unref(pkt);
                    if w < 0 {
                        write_result = Err(SoftError::Failed(format!(
                            "写入 HLS 分片失败：{}",
                            av_error_string(w)
                        )));
                        break;
                    }
                }
                av_packet_free(&mut pkt);
                if cancelled {
                    return Err(SoftError::Cancelled);
                }
                write_result?;
                check(av_write_trailer(ofmt), "写入 HLS 尾部")?;
                on_progress(1.0);
                Ok(())
            })();

            // 无论成功失败，关闭 m3u8 文件的 AVIO 并释放输出上下文
            if !(*ofmt).pb.is_null() {
                let _ = avio_closep(&mut (*ofmt).pb);
            }
            avformat_free_context(ofmt);
            work
        })();
        avformat_close_input(&mut ifmt);
        result?;
        sanitize_playlist(&Path::new(out_dir).join("index.m3u8").to_string_lossy())?;
        Ok(())
    }
}

/// 没有容器时长时的粗略估计：取视频流时长（时基换算为秒）。
unsafe fn avformat_get_video_duration_seconds(ifmt: *mut AVFormatContext) -> f64 {
    let mut best = 0.0f64;
    for i in 0..(*ifmt).nb_streams as usize {
        let stream = *(*ifmt).streams.add(i);
        if stream.is_null() {
            continue;
        }
        let duration = (*stream).duration;
        if duration > 0 {
            let tb = (*stream).time_base;
            if tb.den > 0 {
                let seconds = duration as f64 * tb.num as f64 / tb.den as f64;
                if seconds > best {
                    best = seconds;
                }
            }
        }
    }
    best
}
