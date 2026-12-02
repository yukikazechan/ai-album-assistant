pub mod avif_grid;
pub mod engine;
pub mod jxl_anim_enc;
pub mod media_dsp;

use jni::objects::{JByteArray, JClass, JIntArray, JString};
use jni::sys::{jboolean, jbyteArray, jfloat, jint, jlong, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;

fn json_escape(s: &str) -> String {
    let mut out = String::with_capacity(s.len() + 8);
    for ch in s.chars() {
        match ch {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\t' => out.push_str("\\t"),
            c if (c as u32) < 0x20 => out.push(' '),
            c => out.push(c),
        }
    }
    out
}

fn new_jstring(env: &JNIEnv, text: &str) -> jstring {
    env.new_string(text)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_albumassistant_data_service_RustAlbumCore_nativeGetEngineInfo(
    env: JNIEnv,
    _class: JClass,
) -> jstring {
    let info = format!(
        "{{\"version\":\"{}\",\"max_threads\":{},\"jxl\":\"jxl-oxide-dc-tiled\",\"mmap\":true,\"simd\":\"fast_image_resize\",\"tiled_roi\":true,\"media_dsp\":true}}",
        engine::ENGINE_VERSION,
        engine::MAX_POOL_THREADS
    );
    new_jstring(&env, &info)
}

#[no_mangle]
pub extern "system" fn Java_com_example_albumassistant_data_service_RustAlbumCore_nativeCancelTask(
    _env: JNIEnv,
    _class: JClass,
    token_id: jlong,
) {
    if token_id > 0 {
        engine::cancel_task(token_id as u64);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_albumassistant_data_service_RustAlbumCore_nativeDecodeThumbnailFile(
    mut env: JNIEnv,
    _class: JClass,
    j_path: JString,
    max_width: jint,
    max_height: jint,
    token_id: jlong,
) -> jbyteArray {
    let path: String = match env.get_string(&j_path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let mw = max_width.max(0) as u32;
    let mh = max_height.max(0) as u32;
    let tid = token_id.max(0) as u64;
    match engine::decode_thumbnail_from_path(&path, mw, mh, tid) {
        Ok(thumb) => {
            let packed = engine::pack_thumbnail_header_and_rgba(thumb);
            env.byte_array_from_slice(&packed)
                .map(|arr| arr.into_raw())
                .unwrap_or(std::ptr::null_mut())
        }
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_albumassistant_data_service_RustAlbumCore_nativeDecodeThumbnailBytes(
    env: JNIEnv,
    _class: JClass,
    j_bytes: JByteArray,
    max_width: jint,
    max_height: jint,
    token_id: jlong,
) -> jbyteArray {
    let bytes = match env.convert_byte_array(j_bytes) {
        Ok(b) => b,
        Err(_) => return std::ptr::null_mut(),
    };
    let mw = max_width.max(0) as u32;
    let mh = max_height.max(0) as u32;
    let tid = token_id.max(0) as u64;
    match engine::decode_thumbnail_from_bytes(&bytes, mw, mh, tid) {
        Ok(thumb) => {
            let packed = engine::pack_thumbnail_header_and_rgba(thumb);
            env.byte_array_from_slice(&packed)
                .map(|arr| arr.into_raw())
                .unwrap_or(std::ptr::null_mut())
        }
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_albumassistant_data_service_RustAlbumCore_nativeDecodeJxlRegionFile(
    mut env: JNIEnv,
    _class: JClass,
    j_path: JString,
    crop_x: jint,
    crop_y: jint,
    crop_w: jint,
    crop_h: jint,
    max_out_w: jint,
    max_out_h: jint,
    token_id: jlong,
) -> jbyteArray {
    let path: String = match env.get_string(&j_path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let cx = crop_x.max(0) as u32;
    let cy = crop_y.max(0) as u32;
    let cw = crop_w.max(0) as u32;
    let ch = crop_h.max(0) as u32;
    let mw = max_out_w.max(0) as u32;
    let mh = max_out_h.max(0) as u32;
    let tid = token_id.max(0) as u64;
    match engine::decode_jxl_region_from_path(&path, cx, cy, cw, ch, mw, mh, tid) {
        Ok(thumb) => {
            let packed = engine::pack_thumbnail_header_and_rgba(thumb);
            env.byte_array_from_slice(&packed)
                .map(|arr| arr.into_raw())
                .unwrap_or(std::ptr::null_mut())
        }
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_albumassistant_data_service_RustAlbumCore_nativeDecodeJxlAnimationFile(
    mut env: JNIEnv,
    _class: JClass,
    j_path: JString,
    max_side: jint,
    max_frames: jint,
    token_id: jlong,
) -> jbyteArray {
    let path: String = match env.get_string(&j_path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    match engine::decode_jxl_animation_from_path(
        &path,
        max_side.max(0) as u32,
        max_frames.max(1) as u32,
        token_id.max(0) as u64,
    ) {
        Ok(packed) => env
            .byte_array_from_slice(&packed)
            .map(|arr| arr.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_albumassistant_data_service_RustAlbumCore_nativeExtractAvifGridTile(
    mut env: JNIEnv,
    _class: JClass,
    j_path: JString,
    tile_index: jint,
) -> jbyteArray {
    let path: String = match env.get_string(&j_path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    if tile_index < 0 {
        return std::ptr::null_mut();
    }
    match engine::extract_avif_grid_tile_from_path(&path, tile_index as u32) {
        Ok(bytes) => env
            .byte_array_from_slice(&bytes)
            .map(|arr| arr.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_albumassistant_data_service_RustAlbumCore_nativeProbeDimensions(
    mut env: JNIEnv,
    _class: JClass,
    j_path: JString,
) -> jstring {
    let path: String = match env.get_string(&j_path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    match engine::probe_dimensions(&path) {
        Ok(p) => {
            let json = format!(
                "{{\"ok\":true,\"width\":{},\"height\":{},\"format\":\"{}\",\"tiled\":{},\"grid_cols\":{},\"grid_rows\":{},\"tile_w\":{},\"tile_h\":{}}}",
                p.width, p.height, p.format, p.tiled, p.grid_cols, p.grid_rows, p.tile_width, p.tile_height
            );
            new_jstring(&env, &json)
        }
        Err(e) => {
            let json = format!("{{\"ok\":false,\"error\":\"{}\"}}", json_escape(&e.to_string()));
            new_jstring(&env, &json)
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_albumassistant_data_service_RustAlbumCore_nativeTranscodeImage(
    mut env: JNIEnv,
    _class: JClass,
    j_src: JString,
    j_dst: JString,
    j_format: JString,
    quality: jint,
    max_side: jint,
    token_id: jlong,
) -> jstring {
    let src: String = match env.get_string(&j_src) {
        Ok(s) => s.into(),
        Err(_) => return new_jstring(&env, "{\"ok\":false,\"error\":\"invalid src path\"}"),
    };
    let dst: String = match env.get_string(&j_dst) {
        Ok(s) => s.into(),
        Err(_) => return new_jstring(&env, "{\"ok\":false,\"error\":\"invalid dst path\"}"),
    };
    let fmt: String = match env.get_string(&j_format) {
        Ok(s) => s.into(),
        Err(_) => return new_jstring(&env, "{\"ok\":false,\"error\":\"invalid format\"}"),
    };
    match engine::transcode_image_mmap(
        &src,
        &dst,
        &fmt,
        quality.clamp(30, 98) as u8,
        max_side.max(0) as u32,
        token_id.max(0) as u64,
    ) {
        Ok(st) => {
            let json = format!(
                "{{\"ok\":true,\"src_bytes\":{},\"dst_bytes\":{},\"width\":{},\"height\":{},\"elapsed_ms\":{}}}",
                st.src_bytes, st.dst_bytes, st.width, st.height, st.elapsed_ms
            );
            new_jstring(&env, &json)
        }
        Err(e) => {
            let json = format!("{{\"ok\":false,\"error\":\"{}\"}}", json_escape(&e.to_string()));
            new_jstring(&env, &json)
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_albumassistant_data_service_RustAlbumCore_nativeAnalyzeImageFast(
    mut env: JNIEnv,
    _class: JClass,
    j_path: JString,
    token_id: jlong,
) -> jstring {
    let path: String = match env.get_string(&j_path) {
        Ok(s) => s.into(),
        Err(_) => return new_jstring(&env, "{\"ok\":false,\"error\":\"invalid path\"}"),
    };
    match engine::analyze_image_fast(&path, token_id.max(0) as u64) {
        Ok(a) => {
            let json = format!(
                "{{\"ok\":true,\"width\":{},\"height\":{},\"format\":\"{}\",\"dhash\":\"{:016x}\",\"sharpness\":{:.2}}}",
                a.width, a.height, a.format, a.dhash, a.sharpness
            );
            new_jstring(&env, &json)
        }
        Err(e) => {
            let json = format!("{{\"ok\":false,\"error\":\"{}\"}}", json_escape(&e.to_string()));
            new_jstring(&env, &json)
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_albumassistant_data_service_RustAlbumCore_nativeAnalyzeAnimationContent(
    env: JNIEnv,
    _class: JClass,
    j_frames_rgba: JByteArray,
    frame_count: jint,
    width: jint,
    height: jint,
) -> jstring {
    let bytes = match env.convert_byte_array(j_frames_rgba) {
        Ok(b) => b,
        Err(_) => return new_jstring(&env, "{\"ok\":false,\"error\":\"invalid frame bytes\"}"),
    };
    let res = media_dsp::analyze_animation_content(
        &bytes,
        frame_count.max(0) as usize,
        width.max(0) as usize,
        height.max(0) as usize,
    );
    let json = format!(
        "{{\"ok\":true,\"recommended_format\":\"{}\",\"static_bg_ratio\":{:.4},\"motion_dispersion\":{:.4},\"ui_sharpness_ratio\":{:.4},\"has_meaningful_alpha\":{}}}",
        res.recommended_format,
        res.static_bg_ratio,
        res.motion_dispersion,
        res.ui_sharpness_ratio,
        res.has_meaningful_alpha
    );
    new_jstring(&env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_example_albumassistant_data_service_RustAlbumCore_nativeDeditherRgbaFrame(
    env: JNIEnv,
    _class: JClass,
    j_rgba: JByteArray,
    width: jint,
    height: jint,
    strength: jfloat,
) -> jbyteArray {
    let bytes = match env.convert_byte_array(j_rgba) {
        Ok(b) => b,
        Err(_) => return std::ptr::null_mut(),
    };
    let out = media_dsp::dedither_rgba_frame(
        &bytes,
        width.max(0) as usize,
        height.max(0) as usize,
        strength,
    );
    env.byte_array_from_slice(&out)
        .map(|a| a.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_albumassistant_data_service_RustAlbumCore_nativeComputeVfrDecimation(
    env: JNIEnv,
    _class: JClass,
    j_luma: JByteArray,
    j_durations: JIntArray,
    frame_count: jint,
    thumb_w: jint,
    thumb_h: jint,
    min_fps: jint,
    max_fps: jint,
) -> jstring {
    let luma = match env.convert_byte_array(j_luma) {
        Ok(b) => b,
        Err(_) => return new_jstring(&env, "{\"ok\":false}"),
    };
    let fc = frame_count.max(0) as usize;
    let mut dur_i32 = vec![0i32; fc];
    if fc > 0 && env.get_int_array_region(j_durations, 0, &mut dur_i32).is_err() {
        return new_jstring(&env, "{\"ok\":false}");
    }
    let durations: Vec<u32> = dur_i32.into_iter().map(|d| d.max(16) as u32).collect();
    let res = media_dsp::compute_vfr_decimation(
        &luma,
        &durations,
        fc,
        thumb_w.max(0) as usize,
        thumb_h.max(0) as usize,
        min_fps.max(2) as u32,
        max_fps.max(6) as u32,
    );
    let idx_str = res.kept_indices.iter().map(|v| v.to_string()).collect::<Vec<_>>().join(",");
    let dur_str = res.durations_ms.iter().map(|v| v.to_string()).collect::<Vec<_>>().join(",");
    let json = format!(
        "{{\"ok\":true,\"kept_indices\":[{}],\"durations_ms\":[{}],\"dropped\":{}}}",
        idx_str, dur_str, res.dropped_count
    );
    new_jstring(&env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_example_albumassistant_data_service_RustAlbumCore_nativeJxlAnimCreate(
    _env: JNIEnv,
    _class: JClass,
    width: jint,
    height: jint,
    has_alpha: jboolean,
    quality: jint,
    effort: jint,
    lossless: jboolean,
) -> jlong {
    if width <= 0 || height <= 0 {
        return 0;
    }
    match jxl_anim_enc::NativeJxlAnimSession::new(
        width as u32,
        height as u32,
        has_alpha != JNI_FALSE,
        quality,
        effort,
        lossless != JNI_FALSE,
    ) {
        Some(sess) => Box::into_raw(Box::new(sess)) as jlong,
        None => 0,
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_albumassistant_data_service_RustAlbumCore_nativeJxlAnimAddFrame(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    j_rgba: JByteArray,
    duration_ms: jint,
) -> jboolean {
    if handle == 0 {
        return JNI_FALSE;
    }
    let rgba = match env.convert_byte_array(j_rgba) {
        Ok(b) => b,
        Err(_) => return JNI_FALSE,
    };
    let sess = unsafe { &mut *(handle as *mut jxl_anim_enc::NativeJxlAnimSession) };
    if sess.add_rgba_frame(&rgba, duration_ms.max(16) as u32) {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_albumassistant_data_service_RustAlbumCore_nativeJxlAnimFinish(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jbyteArray {
    if handle == 0 {
        return std::ptr::null_mut();
    }
    let sess = unsafe { Box::from_raw(handle as *mut jxl_anim_enc::NativeJxlAnimSession) };
    match sess.finish() {
        Some(bytes) => env
            .byte_array_from_slice(&bytes)
            .map(|a| a.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        None => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_albumassistant_data_service_RustAlbumCore_nativeJxlAnimDestroy(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle != 0 {
        unsafe {
            let _ = Box::from_raw(handle as *mut jxl_anim_enc::NativeJxlAnimSession);
        }
    }
}
