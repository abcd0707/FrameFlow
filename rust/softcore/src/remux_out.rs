//! 无损换封装：将视频/音频流直接复制到 MP4 / MKV / WebM，不重新编码。

use std::ffi::CString;
use std::ptr::{null, null_mut};

use super::sys::*;
use super::{av_error_string, check, cstring, fail, SoftError};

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

unsafe fn input_duration_seconds(ifmt: *mut AVFormatContext) -> f64 {
    let container_duration = (*ifmt).duration;
    if container_duration > 0 {
        return container_duration as f64 / 1_000_000.0;
    }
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

pub fn remux_to_container<F>(
    input: &str,
    output: &str,
    format_name: &str,
    mut on_progress: F,
) -> Result<(), SoftError>
where
    F: FnMut(f32) -> bool,
{
    unsafe {
        let mut ifmt = open_input(input)?;
        let result = (|| -> Result<(), SoftError> {
            check(avformat_find_stream_info(ifmt, null_mut()), "读取输入信息")?;
            let duration_seconds = input_duration_seconds(ifmt);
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
            let aindex = av_find_best_stream(
                ifmt,
                AVMediaType_AVMEDIA_TYPE_AUDIO,
                -1,
                -1,
                null_mut(),
                0,
            );

            let output_c = cstring(output, "输出路径")?;
            let format_c = cstring(format_name, "输出格式")?;
            let mut ofmt: *mut AVFormatContext = null_mut();
            let alloc_ret = avformat_alloc_output_context2(
                &mut ofmt,
                null(),
                format_c.as_ptr(),
                output_c.as_ptr(),
            );
            if alloc_ret < 0 || ofmt.is_null() {
                return fail(format!("FFmpeg 缺少 {} 封装器", format_name));
            }

            let work = (|| -> Result<(), SoftError> {
                let vout = avformat_new_stream(ofmt, null());
                if vout.is_null() {
                    return fail("无法创建输出视频流");
                }
                check(
                    avcodec_parameters_copy((*vout).codecpar, (*vstream).codecpar),
                    "复制视频参数",
                )?;
                (*(*vout).codecpar).codec_tag = 0;
                if format_name == "mp4" && vcodec == AVCodecID_AV_CODEC_ID_HEVC {
                    (*(*vout).codecpar).codec_tag = u32::from_le_bytes(*b"hvc1");
                }
                (*vout).time_base = (*vstream).time_base;
                (*vout).avg_frame_rate = (*vstream).avg_frame_rate;

                let mut aout: *mut AVStream = null_mut();
                let mut astream: *mut AVStream = null_mut();
                if aindex >= 0 {
                    astream = *(*ifmt).streams.add(aindex as usize);
                    if astream.is_null() || (*astream).codecpar.is_null() {
                        return fail("无法读取音频流");
                    }
                    aout = avformat_new_stream(ofmt, null());
                    if aout.is_null() {
                        return fail("无法创建输出音频流");
                    }
                    check(
                        avcodec_parameters_copy((*aout).codecpar, (*astream).codecpar),
                        "复制音频参数",
                    )?;
                    (*(*aout).codecpar).codec_tag = 0;
                    (*aout).time_base = (*astream).time_base;
                }

                check(
                    avio_open(&mut (*ofmt).pb, output_c.as_ptr(), AVIO_FLAG_WRITE as i32),
                    "打开输出文件",
                )?;
                let hdr_ret = avformat_write_header(ofmt, null_mut());
                if hdr_ret < 0 {
                    return Err(SoftError::Failed(format!(
                        "写入输出头失败：{}",
                        av_error_string(hdr_ret)
                    )));
                }

                let mut pkt = av_packet_alloc();
                if pkt.is_null() {
                    return fail("无法分配解复用数据包");
                }
                let mut write_result: Result<(), SoftError> = Ok(());
                let mut last_report = 0f32;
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
                            let tb = (*ost).time_base;
                            let seconds = dts as f64 * tb.num as f64 / tb.den as f64;
                            let fraction = (seconds / duration_seconds).clamp(0.0, 1.0) as f32;
                            if fraction >= last_report + 0.01 || fraction >= 1.0 {
                                last_report = fraction;
                                if !on_progress(fraction) {
                                    av_packet_unref(pkt);
                                    write_result = Err(SoftError::Cancelled);
                                    break;
                                }
                            }
                        }
                    }
                    let w = av_interleaved_write_frame(ofmt, pkt);
                    av_packet_unref(pkt);
                    if w < 0 {
                        write_result = Err(SoftError::Failed(format!(
                            "写入输出文件失败：{}",
                            av_error_string(w)
                        )));
                        break;
                    }
                }
                av_packet_free(&mut pkt);
                write_result?;
                check(av_write_trailer(ofmt), "写入输出尾部")?;
                on_progress(1.0);
                Ok(())
            })();

            if !(*ofmt).pb.is_null() {
                let _ = avio_closep(&mut (*ofmt).pb);
            }
            avformat_free_context(ofmt);
            work
        })();
        avformat_close_input(&mut ifmt);
        result
    }
}
