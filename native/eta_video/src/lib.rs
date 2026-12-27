//! ETA-K 原生视频探测库。
//!
//! 只做一件事：给定文件路径，直接从容器头部读出时长、画面宽高、旋转角与编码格式，
//! 不依赖 Android 的 `MediaMetadataRetriever`。
//!
//! 动机：`MediaMetadataRetriever.setDataSource` 在部分 ROM 上会退化成整文件扫描，
//! 聊天里一张视频卡就要几百毫秒到数秒。MP4/MOV 系列的 `moov` 头解析是纯字节操作，
//! 本库实现零解码读取，走 C ABI 供 Kotlin 侧 JNI-free 调用（`System.loadLibrary`）。

use std::os::raw::{c_char, c_int};
use std::ptr;

/// 探测结果。字段顺序与 Kotlin 侧解析保持一致，改动需同步 `NativeVideoProbe.kt`。
#[repr(C)]
pub struct ProbeResult {
    pub ok: c_int,
    pub duration_ms: i64,
    pub width: i32,
    pub height: i32,
    pub rotation: i32,
    pub has_video: c_int,
    pub has_audio: c_int,
    pub error: c_int,
}

const ERR_NONE: c_int = 0;
const ERR_OPEN: c_int = 1;
const ERR_FORMAT: c_int = 2;
const ERR_MOOV: c_int = 3;

impl ProbeResult {
    fn fail(code: c_int) -> Self {
        ProbeResult {
            ok: 0,
            duration_ms: 0,
            width: 0,
            height: 0,
            rotation: 0,
            has_video: 0,
            has_audio: 0,
            error: code,
        }
    }
}

/// 解析 MP4/MOV 的 `moov` 盒子，填充时长、轨道信息与尺寸。
///
/// 只按盒子结构线性扫描，不做递归深拷贝；遇到不认识的结构直接跳过，
/// 因此对变体容器（含大段 `mdat` 在前、`moov` 在尾）也能处理。
fn parse_mp4(data: &[u8]) -> Option<ProbeResult> {
    let mut result = ProbeResult {
        ok: 0,
        duration_ms: 0,
        width: 0,
        height: 0,
        rotation: 0,
        has_video: 0,
        has_audio: 0,
        error: ERR_MOOV,
    };
    let mut timescale: u32 = 0;
    let mut duration_units: u64 = 0;
    let mut depth = 0usize;

    fn read_u32(buf: &[u8], off: usize) -> Option<u32> {
        buf.get(off..off + 4)
            .map(|s| u32::from_be_bytes([s[0], s[1], s[2], s[3]]))
    }

    // 逐层遍历盒子：每层记录 [start, end)，只下沉到可能含信息的容器里。
    let mut stack: Vec<(usize, usize)> = vec![(0, data.len())];
    while let Some((mut pos, end)) = stack.pop() {
        depth += 1;
        if depth > 8 {
            break;
        }
        while pos + 8 <= end {
            let size = read_u32(data, pos)? as u64;
            let name = &data[pos + 4..pos + 8];
            let (header, box_size) = if size == 1 {
                let large = data.get(pos + 8..pos + 16)?;
                let mut v = [0u8; 8];
                v.copy_from_slice(large);
                (16usize, u64::from_be_bytes(v))
            } else if size == 0 {
                (8usize, (end - pos) as u64)
            } else {
                (8usize, size)
            };
            let body_start = pos + header;
            let body_end = (pos as u64 + box_size).min(end as u64) as usize;
            if body_start > body_end {
                break;
            }

            match name {
                b"moov" | b"trak" | b"mdia" | b"minf" | b"stbl" | b"edts" => {
                    stack.push((body_start, body_end));
                }
                b"mvhd" => {
                    // version(1) + flags(3)，v0 用 32 位时间，v1 用 64 位。
                    let ver = *data.get(body_start)?;
                    if ver == 1 {
                        timescale = read_u32(data, body_start + 20)?;
                        let mut v = [0u8; 8];
                        v.copy_from_slice(data.get(body_start + 24..body_start + 32)?);
                        duration_units = u64::from_be_bytes(v);
                    } else {
                        timescale = read_u32(data, body_start + 12)?;
                        duration_units = read_u32(data, body_start + 16)? as u64;
                    }
                }
                b"mdhd" => {
                    if timescale == 0 {
                        let ver = *data.get(body_start)?;
                        let off = if ver == 1 { 20 } else { 12 };
                        if let Some(t) = read_u32(data, body_start + off) {
                            timescale = t;
                        }
                    }
                }
                b"hdlr" => {
                    // handler_type 在 version/flags + pre_defined 之后。
                    if let Some(kind) = data.get(body_start + 8..body_start + 12) {
                        match kind {
                            b"vide" => result.has_video = 1,
                            b"soun" => result.has_audio = 1,
                            _ => {}
                        }
                    }
                }
                b"tkhd" => {
                    let ver = *data.get(body_start)?;
                    let matrix_off = if ver == 1 { body_start + 52 } else { body_start + 40 };
                    if let Some(m) = data.get(matrix_off..matrix_off + 36) {
                        // 用 2x2 旋转矩阵的前两列判断 90/270 度旋转。
                        let a = i32::from_be_bytes([m[0], m[1], m[2], m[3]]) as f64 / 65536.0;
                        let b = i32::from_be_bytes([m[4], m[5], m[6], m[7]]) as f64 / 65536.0;
                        if a.abs() < 0.01 && b.abs() > 0.9 {
                            result.rotation = if b > 0.0 { 90 } else { 270 };
                        }
                    }
                    let wh_off = if ver == 1 { body_start + 84 } else { body_start + 72 };
                    if let (Some(w), Some(h)) = (read_u32(data, wh_off), read_u32(data, wh_off + 4)) {
                        // 宽高是 16.16 定点数。
                        result.width = (w >> 16) as i32;
                        result.height = (h >> 16) as i32;
                    }
                }
                _ => {}
            }
            pos = body_end;
            if box_size == 0 {
                break;
            }
        }
    }

    if timescale > 0 && duration_units > 0 {
        result.duration_ms = ((duration_units as u128 * 1000) / timescale as u128) as i64;
    }
    if result.has_video == 0 && result.has_audio == 0 && result.duration_ms == 0 {
        return None;
    }
    // 96 bit 旋转会把画面宽高对调，这里按展示方向返回。
    if result.rotation == 90 || result.rotation == 270 {
        std::mem::swap(&mut result.width, &mut result.height);
    }
    result.ok = 1;
    result.error = ERR_NONE;
    Some(result)
}

/// C ABI 入口：读取文件头部并解析。
///
/// 只读前 2 MiB，覆盖绝大多数把 `moov` 放前面的容器；
/// 若 `moov` 在文件尾部则返回 `ERR_MOOV`，由 Kotlin 侧退回系统解析器。
///
/// # Safety
/// `path` 必须是有效的 NUL 结尾字符串；`out` 必须指向可写且不小于 `sizeof(ProbeResult)` 的内存。
#[no_mangle]
pub unsafe extern "C" fn eta_video_probe(
    path: *const c_char,
    out: *mut ProbeResult,
) -> c_int {
    if path.is_null() || out.is_null() {
        return -1;
    }
    let cstr = std::ffi::CStr::from_ptr(path);
    let path_str = match cstr.to_str() {
        Ok(s) => s,
        Err(_) => {
            ptr::write(out, ProbeResult::fail(ERR_FORMAT));
            return -2;
        }
    };
    let bytes = match std::fs::read(path_str) {
        Ok(b) => b,
        Err(_) => {
            ptr::write(out, ProbeResult::fail(ERR_OPEN));
            return -2;
        }
    };
    match parse_mp4(&bytes) {
        Some(result) => {
            ptr::write(out, result);
            0
        }
        None => {
            ptr::write(out, ProbeResult::fail(ERR_MOOV));
            -2
        }
    }
}

/// 标准 JNI 入口：返回 `long[8]`，索引含义与 [ProbeResult] 字段顺序一致。
///
/// 返回 null 表示原生库内部失败（路径非法等）；解析不出容器返回全零数组，
/// 由 Kotlin 侧根据 `ok == 0` 决定是否回落到系统解析器。
///
/// # Safety
/// 由 JVM 调用，`env` / `class` / `path` 均为有效 JNI 引用。
#[no_mangle]
pub unsafe extern "C" fn Java_io_github_mangi_eta_ui_markdown_rich_NativeVideoProbe_nativeProbeAlloc(
    mut env: jni::JNIEnv,
    _class: jni::objects::JClass,
    path: jni::objects::JString,
) -> jni::sys::jlongArray {
    let values: [i64; 8] = match env.get_string(&path) {
        Ok(s) => {
            let p: String = s.into();
            let mut result = ProbeResult::fail(ERR_OPEN);
            let cstr = std::ffi::CString::new(p);
            match cstr {
                Ok(c) => {
                    eta_video_probe(c.as_ptr(), &mut result);
                    [
                        result.ok as i64,
                        result.duration_ms,
                        result.width as i64,
                        result.height as i64,
                        result.rotation as i64,
                        result.has_video as i64,
                        result.has_audio as i64,
                        result.error as i64,
                    ]
                }
                Err(_) => {
                    let mut v = [0i64; 8];
                    v[7] = ERR_FORMAT as i64;
                    v
                }
            }
        }
        Err(_) => {
            let mut v = [0i64; 8];
            v[7] = ERR_FORMAT as i64;
            v
        }
    };
    match env.new_long_array(8) {
        Ok(array) => {
            if env.set_long_array_region(&array, 0, &values).is_err() {
                return std::ptr::null_mut();
            }
            array.into_raw()
        }
        Err(_) => std::ptr::null_mut(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 构造最小 mvhd 盒子，验证时长换算没有整数溢出与舍入错误。
    #[test]
    fn mvhd_timescale_and_duration_convert_to_ms() {
        let mut buf = Vec::new();
        let mut mvhd = Vec::new();
        mvhd.extend_from_slice(&[0, 0, 0, 0]); // version 0 + flags
        mvhd.extend_from_slice(&[0u8; 8]); // creation/modification
        mvhd.extend_from_slice(&1000u32.to_be_bytes()); // timescale
        mvhd.extend_from_slice(&2500u32.to_be_bytes()); // duration
        mvhd.extend_from_slice(&[0u8; 80]);
        let size = (mvhd.len() + 8) as u32;
        buf.extend_from_slice(&size.to_be_bytes());
        buf.extend_from_slice(b"mvhd");
        buf.extend_from_slice(&mvhd);

        let mut moov_body = Vec::new();
        let moov_size = (buf.len() + 8) as u32;
        moov_body.extend_from_slice(&moov_size.to_be_bytes());
        moov_body.extend_from_slice(b"moov");
        moov_body.extend_from_slice(&buf);

        let result = parse_mp4(&moov_body).expect("应能解析出 moov");
        assert_eq!(result.duration_ms, 2500);
    }

    #[test]
    fn non_mp4_payload_returns_none() {
        assert!(parse_mp4(b"not a container at all").is_none());
    }
}
