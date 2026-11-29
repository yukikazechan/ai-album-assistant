//! 流式脏区裁剪动态 JXL 编码器（直连 APK 内置 `libjxl.so` 0.10.3 + `libjxl_threads.so`）：
//! - 相比 `awxkee/jxl-coder` 默认 `JxlAnimatedEncoder`（强制每帧全画布替换、`have_crop = 0`、低 effort + FAST 解码档）：
//!   1. 自动开启 `have_crop = 1` + `JXL_BLEND_REPLACE` + `save_as_reference = 1` 帧间脏区包围盒裁剪；
//!   2. 结合感知噪点门限稳定静止背景，防止传感器微噪撑爆脏区面积；
//!   3. 默认采用 `effort 5..6` + `JXL_ENC_FRAME_SETTING_DECODING_SPEED = 0` + XYB 感知色彩空间；
//!   4. 流式逐帧回收并持续 `JxlEncoderProcessOutput` 排空，长视频转动态 JXL 全程零 OOM。

#[cfg(target_os = "android")]
use std::ffi::{c_char, c_void};
#[cfg(target_os = "android")]
use std::ptr;

#[repr(C)]
#[derive(Clone, Copy, Default)]
pub struct JxlPreviewHeader {
    pub xsize: u32,
    pub ysize: u32,
}

#[repr(C)]
#[derive(Clone, Copy, Default)]
pub struct JxlAnimationHeader {
    pub tps_numerator: u32,
    pub tps_denominator: u32,
    pub num_loops: u32,
    pub have_timecodes: i32,
}

/// 严格对齐 `libjxl 0.10.3` `JxlBasicInfo` C ABI（前 0x68 字节由 `JxlEncoderInitBasicInfo` 初始化，尾随保留 padding）。
#[repr(C)]
#[derive(Clone, Copy)]
pub struct JxlBasicInfo {
    pub have_container: i32,           // 0x00
    pub xsize: u32,                    // 0x04
    pub ysize: u32,                    // 0x08
    pub bits_per_sample: u32,          // 0x0c
    pub exponent_bits_per_sample: u32, // 0x10
    pub intensity_target: f32,         // 0x14
    pub min_nits: f32,                 // 0x18
    pub relative_to_max_display: i32,  // 0x1c
    pub linear_below: f32,             // 0x20
    pub uses_original_profile: i32,    // 0x24
    pub have_preview: i32,             // 0x28
    pub have_animation: i32,           // 0x2c
    pub orientation: u32,              // 0x30
    pub num_color_channels: u32,       // 0x34
    pub num_extra_channels: u32,       // 0x38
    pub alpha_bits: u32,               // 0x3c
    pub alpha_exponent_bits: u32,      // 0x40
    pub alpha_premultiplied: i32,      // 0x44
    pub preview: JxlPreviewHeader,     // 0x48..0x4f
    pub animation: JxlAnimationHeader, // 0x50..0x5f
    pub intrinsic_xsize: u32,          // 0x60
    pub intrinsic_ysize: u32,          // 0x64
    pub padding: [u8; 152],            // >= 100 bytes reserved tail
}

impl Default for JxlBasicInfo {
    fn default() -> Self {
        Self {
            have_container: 0,
            xsize: 0,
            ysize: 0,
            bits_per_sample: 8,
            exponent_bits_per_sample: 0,
            intensity_target: 0.0,
            min_nits: 0.0,
            relative_to_max_display: 0,
            linear_below: 0.0,
            uses_original_profile: 0,
            have_preview: 0,
            have_animation: 0,
            orientation: 1,
            num_color_channels: 3,
            num_extra_channels: 0,
            alpha_bits: 0,
            alpha_exponent_bits: 0,
            alpha_premultiplied: 0,
            preview: JxlPreviewHeader::default(),
            animation: JxlAnimationHeader::default(),
            intrinsic_xsize: 0,
            intrinsic_ysize: 0,
            padding: [0u8; 152],
        }
    }
}

#[repr(C)]
#[derive(Clone, Copy, Default)]
pub struct JxlBlendInfo {
    pub blendmode: u32, // 0 = JXL_BLEND_REPLACE
    pub source: u32,    // 0..3 reference slot
    pub alpha: u32,     // extra channel index
    pub clamp: i32,
}

#[repr(C)]
#[derive(Clone, Copy, Default)]
pub struct JxlLayerInfo {
    pub have_crop: i32,           // +0x00 (0x10)
    pub crop_x0: i32,             // +0x04 (0x14)
    pub crop_y0: i32,             // +0x08 (0x18)
    pub xsize: u32,               // +0x0c (0x1c)
    pub ysize: u32,               // +0x10 (0x20)
    pub blend_info: JxlBlendInfo, // +0x14..0x23 (0x24..0x33)
    pub save_as_reference: u32,   // +0x24 (0x34)
}

/// 严格对齐 `libjxl 0.10.3` `JxlFrameHeader`（精确 56 字节 = 0x38）。
#[repr(C)]
#[derive(Clone, Copy, Default)]
pub struct JxlFrameHeader {
    pub duration: u32,            // 0x00
    pub timecode: u32,            // 0x04
    pub name_length: u32,         // 0x08
    pub is_last: i32,             // 0x0c
    pub layer_info: JxlLayerInfo, // 0x10..0x37
}

#[repr(C)]
#[derive(Clone, Copy)]
pub struct JxlPixelFormat {
    pub num_channels: u32, // 3 (RGB) or 4 (RGBA)
    pub data_type: u32,    // 2 = JXL_TYPE_UINT8
    pub endianness: u32,   // 0 = JXL_NATIVE_ENDIAN
    pub align: usize,      // 0 = packed
}

const JXL_TYPE_UINT8: u32 = 2;
const JXL_ENC_SUCCESS: i32 = 0;
const JXL_ENC_NEED_MORE_OUTPUT: i32 = 2;
const JXL_ENC_FRAME_SETTING_EFFORT: i32 = 0;
const JXL_ENC_FRAME_SETTING_DECODING_SPEED: i32 = 1;
const JXL_BLEND_REPLACE: u32 = 0;

/// 纯函数：标准 libjxl quality (0..100) -> Butteraugli distance 映射。
pub fn jxl_distance_from_quality(quality: i32) -> f32 {
    if quality >= 100 {
        return 0.0;
    }
    let q = quality.clamp(1, 99) as f64;
    let d = if q >= 30.0 {
        0.1 + (100.0 - q) * 0.09
    } else {
        53.0 / 3000.0 * q * q - 23.0 / 20.0 * q + 25.0
    };
    d.clamp(0.0, 25.0) as f32
}

/// 纯函数：计算相邻帧的紧致脏区包围盒 `(x0, y0, bw, bh)`（按 2px 偶数对齐），
/// 同时对微小传感器噪点进行时间稳定化（未超噪点阈值的像素直接沿用上一帧背景），
/// 返回 `None` 表示全帧静默无变化。
pub fn compute_dirty_rect_and_stabilize(
    prev_canvas: &mut [u8],
    curr_frame: &[u8],
    width: usize,
    height: usize,
    channels: usize,
    noise_tol: i32,
) -> Option<(u32, u32, u32, u32)> {
    let expected = width.checked_mul(height)?.checked_mul(channels)?;
    if prev_canvas.len() < expected || curr_frame.len() < expected || (channels != 3 && channels != 4) {
        return None;
    }

    let mut min_x = width;
    let mut min_y = height;
    let mut max_x = 0usize;
    let mut max_y = 0usize;
    let mut found = false;

    for y in 0..height {
        let row_off = y * width * channels;
        for x in 0..width {
            let idx = row_off + x * channels;
            let dr = (curr_frame[idx] as i32 - prev_canvas[idx] as i32).abs();
            let dg = (curr_frame[idx + 1] as i32 - prev_canvas[idx + 1] as i32).abs();
            let db = (curr_frame[idx + 2] as i32 - prev_canvas[idx + 2] as i32).abs();
            let da = if channels == 4 {
                (curr_frame[idx + 3] as i32 - prev_canvas[idx + 3] as i32).abs()
            } else {
                0
            };

            let changed = if noise_tol <= 0 {
                dr != 0 || dg != 0 || db != 0 || da != 0
            } else {
                (dr + dg + db) > noise_tol || da > 4
            };

            if changed {
                if !found {
                    found = true;
                    min_x = x;
                    max_x = x;
                    min_y = y;
                    max_y = y;
                } else {
                    if x < min_x {
                        min_x = x;
                    }
                    if x > max_x {
                        max_x = x;
                    }
                    if y < min_y {
                        min_y = y;
                    }
                    if y > max_y {
                        max_y = y;
                    }
                }
            }
        }
    }

    if !found {
        return None;
    }

    // 偶数边界对齐，防止 4:2:0 / XYB 区块边界锯齿
    let x0 = min_x & !1usize;
    let y0 = min_y & !1usize;
    let x1 = ((max_x + 2) & !1usize).min(width);
    let y1 = ((max_y + 2) & !1usize).min(height);
    let bw = x1.saturating_sub(x0).max(1);
    let bh = y1.saturating_sub(y0).max(1);

    // 仅更新脏区内的参考画布；脏区外保持上一帧稳定背景
    let soft_tol = (noise_tol / 2).max(0);
    for y in y0..(y0 + bh) {
        let row_off = y * width * channels;
        for x in x0..(x0 + bw) {
            let idx = row_off + x * channels;
            if soft_tol > 0 {
                let dr = (curr_frame[idx] as i32 - prev_canvas[idx] as i32).abs();
                let dg = (curr_frame[idx + 1] as i32 - prev_canvas[idx + 1] as i32).abs();
                let db = (curr_frame[idx + 2] as i32 - prev_canvas[idx + 2] as i32).abs();
                let da = if channels == 4 {
                    (curr_frame[idx + 3] as i32 - prev_canvas[idx + 3] as i32).abs()
                } else {
                    0
                };
                if (dr + dg + db) <= soft_tol && da <= 2 {
                    continue;
                }
            }
            prev_canvas[idx..idx + channels].copy_from_slice(&curr_frame[idx..idx + channels]);
        }
    }

    Some((x0 as u32, y0 as u32, bw as u32, bh as u32))
}

/// 从参考画布裁剪紧致脏区子矩形缓冲。
pub fn extract_subrect(
    canvas: &[u8],
    width: usize,
    channels: usize,
    x0: usize,
    y0: usize,
    bw: usize,
    bh: usize,
    out: &mut Vec<u8>,
) {
    let row_bytes = bw * channels;
    out.clear();
    out.reserve(row_bytes * bh);
    for row in 0..bh {
        let start = ((y0 + row) * width + x0) * channels;
        out.extend_from_slice(&canvas[start..start + row_bytes]);
    }
}

#[cfg(target_os = "android")]
mod android_libjxl {
    use super::*;
    use std::ffi::CString;
    use std::sync::OnceLock;

    const RTLD_NOW: i32 = 2;
    const RTLD_LOCAL: i32 = 0;

    extern "C" {
        fn dlopen(filename: *const c_char, flags: i32) -> *mut c_void;
        fn dlsym(handle: *mut c_void, symbol: *const c_char) -> *mut c_void;
    }

    type FnEncoderCreate = unsafe extern "C" fn(*const c_void) -> *mut c_void;
    type FnEncoderDestroy = unsafe extern "C" fn(*mut c_void);
    type FnInitBasicInfo = unsafe extern "C" fn(*mut JxlBasicInfo);
    type FnSetBasicInfo = unsafe extern "C" fn(*mut c_void, *const JxlBasicInfo) -> i32;
    type FnColorToSrgb = unsafe extern "C" fn(*mut u8, i32);
    type FnSetColorEncoding = unsafe extern "C" fn(*mut c_void, *const u8) -> i32;
    type FnSettingsCreate = unsafe extern "C" fn(*mut c_void, *const c_void) -> *mut c_void;
    type FnSetFrameLossless = unsafe extern "C" fn(*mut c_void, i32) -> i32;
    type FnSetFrameDistance = unsafe extern "C" fn(*mut c_void, f32) -> i32;
    type FnSetOption = unsafe extern "C" fn(*mut c_void, i32, i64) -> i32;
    type FnInitFrameHeader = unsafe extern "C" fn(*mut JxlFrameHeader);
    type FnSetFrameHeader = unsafe extern "C" fn(*mut c_void, *const JxlFrameHeader) -> i32;
    type FnSetExtraBlend = unsafe extern "C" fn(*mut c_void, usize, *const JxlBlendInfo) -> i32;
    type FnAddImageFrame =
        unsafe extern "C" fn(*const c_void, *const JxlPixelFormat, *const c_void, usize) -> i32;
    type FnCloseFrames = unsafe extern "C" fn(*mut c_void);
    type FnCloseInput = unsafe extern "C" fn(*mut c_void);
    type FnProcessOutput =
        unsafe extern "C" fn(*mut c_void, *mut *mut u8, *mut usize) -> i32;
    type FnSetParallelRunner =
        unsafe extern "C" fn(*mut c_void, *const c_void, *mut c_void) -> i32;

    type FnRunnerCreate = unsafe extern "C" fn(*const c_void, usize) -> *mut c_void;
    type FnRunnerDestroy = unsafe extern "C" fn(*mut c_void);

    struct LibJxlApi {
        encoder_create: FnEncoderCreate,
        encoder_destroy: FnEncoderDestroy,
        init_basic_info: FnInitBasicInfo,
        set_basic_info: FnSetBasicInfo,
        color_to_srgb: FnColorToSrgb,
        set_color_encoding: FnSetColorEncoding,
        settings_create: FnSettingsCreate,
        set_frame_lossless: FnSetFrameLossless,
        set_frame_distance: FnSetFrameDistance,
        set_option: FnSetOption,
        init_frame_header: FnInitFrameHeader,
        set_frame_header: FnSetFrameHeader,
        set_extra_blend: FnSetExtraBlend,
        add_image_frame: FnAddImageFrame,
        close_frames: FnCloseFrames,
        close_input: FnCloseInput,
        process_output: FnProcessOutput,
        set_parallel_runner: FnSetParallelRunner,
        runner_fn: *const c_void,
        runner_create: Option<FnRunnerCreate>,
        runner_destroy: Option<FnRunnerDestroy>,
    }

    unsafe impl Send for LibJxlApi {}
    unsafe impl Sync for LibJxlApi {}

    static LIBJXL: OnceLock<Option<LibJxlApi>> = OnceLock::new();

    unsafe fn load_sym<T>(handle: *mut c_void, name: &str) -> Option<T> {
        let cname = CString::new(name).ok()?;
        let ptr = dlsym(handle, cname.as_ptr());
        if ptr.is_null() {
            return None;
        }
        Some(std::mem::transmute_copy(&ptr))
    }

    fn get_api() -> Option<&'static LibJxlApi> {
        LIBJXL
            .get_or_init(|| unsafe {
                let lib_name = CString::new("libjxl.so").ok()?;
                let h_jxl = dlopen(lib_name.as_ptr(), RTLD_NOW | RTLD_LOCAL);
                if h_jxl.is_null() {
                    return None;
                }

                let thr_name = CString::new("libjxl_threads.so").ok()?;
                let h_thr = dlopen(thr_name.as_ptr(), RTLD_NOW | RTLD_LOCAL);
                let (runner_fn, runner_create, runner_destroy) = if !h_thr.is_null() {
                    let r_sym = CString::new("JxlThreadParallelRunner")
                        .ok()
                        .map(|c| dlsym(h_thr, c.as_ptr()))
                        .unwrap_or(ptr::null_mut());
                    let r_create: Option<FnRunnerCreate> =
                        load_sym(h_thr, "JxlThreadParallelRunnerCreate");
                    let r_destroy: Option<FnRunnerDestroy> =
                        load_sym(h_thr, "JxlThreadParallelRunnerDestroy");
                    if !r_sym.is_null() && r_create.is_some() && r_destroy.is_some() {
                        (r_sym as *const c_void, r_create, r_destroy)
                    } else {
                        (ptr::null(), None, None)
                    }
                } else {
                    (ptr::null(), None, None)
                };

                Some(LibJxlApi {
                    encoder_create: load_sym(h_jxl, "JxlEncoderCreate")?,
                    encoder_destroy: load_sym(h_jxl, "JxlEncoderDestroy")?,
                    init_basic_info: load_sym(h_jxl, "JxlEncoderInitBasicInfo")?,
                    set_basic_info: load_sym(h_jxl, "JxlEncoderSetBasicInfo")?,
                    color_to_srgb: load_sym(h_jxl, "JxlColorEncodingSetToSRGB")?,
                    set_color_encoding: load_sym(h_jxl, "JxlEncoderSetColorEncoding")?,
                    settings_create: load_sym(h_jxl, "JxlEncoderFrameSettingsCreate")?,
                    set_frame_lossless: load_sym(h_jxl, "JxlEncoderSetFrameLossless")?,
                    set_frame_distance: load_sym(h_jxl, "JxlEncoderSetFrameDistance")?,
                    set_option: load_sym(h_jxl, "JxlEncoderFrameSettingsSetOption")?,
                    init_frame_header: load_sym(h_jxl, "JxlEncoderInitFrameHeader")?,
                    set_frame_header: load_sym(h_jxl, "JxlEncoderSetFrameHeader")?,
                    set_extra_blend: load_sym(h_jxl, "JxlEncoderSetExtraChannelBlendInfo")?,
                    add_image_frame: load_sym(h_jxl, "JxlEncoderAddImageFrame")?,
                    close_frames: load_sym(h_jxl, "JxlEncoderCloseFrames")?,
                    close_input: load_sym(h_jxl, "JxlEncoderCloseInput")?,
                    process_output: load_sym(h_jxl, "JxlEncoderProcessOutput")?,
                    set_parallel_runner: load_sym(h_jxl, "JxlEncoderSetParallelRunner")?,
                    runner_fn,
                    runner_create,
                    runner_destroy,
                })
            })
            .as_ref()
    }

    pub struct NativeJxlAnimSession {
        api: &'static LibJxlApi,
        enc: *mut c_void,
        runner: *mut c_void,
        settings: *mut c_void,
        width: usize,
        height: usize,
        channels: usize,
        noise_tol: i32,
        has_first: bool,
        frame_count: u32,
        prev_canvas: Vec<u8>,
        scratch_curr: Vec<u8>,
        scratch_crop: Vec<u8>,
        output: Vec<u8>,
    }

    impl NativeJxlAnimSession {
        pub fn new(
            width: u32,
            height: u32,
            has_alpha: bool,
            quality: i32,
            effort: i32,
            lossless: bool,
        ) -> Option<Self> {
            if width == 0 || height == 0 {
                return None;
            }
            let api = get_api()?;
            unsafe {
                let enc = (api.encoder_create)(ptr::null());
                if enc.is_null() {
                    return None;
                }

                let runner = if let (Some(create), false) = (api.runner_create, api.runner_fn.is_null()) {
                    let r = create(ptr::null(), 4);
                    if !r.is_null() {
                        let st = (api.set_parallel_runner)(enc, api.runner_fn, r);
                        if st != JXL_ENC_SUCCESS {
                            if let Some(destroy) = api.runner_destroy {
                                destroy(r);
                            }
                            ptr::null_mut()
                        } else {
                            r
                        }
                    } else {
                        ptr::null_mut()
                    }
                } else {
                    ptr::null_mut()
                };

                let cleanup = |enc_p: *mut c_void, run_p: *mut c_void| {
                    (api.encoder_destroy)(enc_p);
                    if !run_p.is_null() {
                        if let Some(destroy) = api.runner_destroy {
                            destroy(run_p);
                        }
                    }
                };

                let mut info = JxlBasicInfo::default();
                (api.init_basic_info)(&mut info);
                info.xsize = width;
                info.ysize = height;
                info.bits_per_sample = 8;
                info.exponent_bits_per_sample = 0;
                info.uses_original_profile = if lossless { 1 } else { 0 };
                info.have_animation = 1;
                info.animation.tps_numerator = 1000;
                info.animation.tps_denominator = 1;
                info.animation.num_loops = 0;
                info.animation.have_timecodes = 0;
                info.num_color_channels = 3;
                if has_alpha {
                    info.num_extra_channels = 1;
                    info.alpha_bits = 8;
                    info.alpha_premultiplied = 0;
                } else {
                    info.num_extra_channels = 0;
                    info.alpha_bits = 0;
                }

                if (api.set_basic_info)(enc, &info) != JXL_ENC_SUCCESS {
                    cleanup(enc, runner);
                    return None;
                }

                let mut color_enc = [0u8; 256];
                (api.color_to_srgb)(color_enc.as_mut_ptr(), 0);
                if (api.set_color_encoding)(enc, color_enc.as_ptr()) != JXL_ENC_SUCCESS {
                    cleanup(enc, runner);
                    return None;
                }

                let settings = (api.settings_create)(enc, ptr::null());
                if settings.is_null() {
                    cleanup(enc, runner);
                    return None;
                }

                if (api.set_frame_lossless)(settings, if lossless { 1 } else { 0 }) != JXL_ENC_SUCCESS {
                    cleanup(enc, runner);
                    return None;
                }
                if !lossless {
                    let dist = jxl_distance_from_quality(quality);
                    if (api.set_frame_distance)(settings, dist) != JXL_ENC_SUCCESS {
                        cleanup(enc, runner);
                        return None;
                    }
                }
                let clamped_effort = effort.clamp(1, 9) as i64;
                let _ = (api.set_option)(settings, JXL_ENC_FRAME_SETTING_EFFORT, clamped_effort);
                let _ = (api.set_option)(settings, JXL_ENC_FRAME_SETTING_DECODING_SPEED, 0);

                let channels = if has_alpha { 4usize } else { 3usize };
                let pixel_bytes = (width as usize).checked_mul(height as usize)?.checked_mul(channels)?;
                let noise_tol = if lossless {
                    0
                } else if quality <= 54 {
                    18
                } else if quality <= 68 {
                    13
                } else {
                    8
                };

                Some(Self {
                    api,
                    enc,
                    runner,
                    settings,
                    width: width as usize,
                    height: height as usize,
                    channels,
                    noise_tol,
                    has_first: false,
                    frame_count: 0,
                    prev_canvas: vec![0u8; pixel_bytes],
                    scratch_curr: Vec::with_capacity(pixel_bytes),
                    scratch_crop: Vec::new(),
                    output: Vec::with_capacity(64 * 1024),
                })
            }
        }

        fn drain_output(&mut self) -> bool {
            let mut chunk = [0u8; 65536];
            loop {
                let mut next_out = chunk.as_mut_ptr();
                let mut avail_out = chunk.len();
                let st = unsafe { (self.api.process_output)(self.enc, &mut next_out, &mut avail_out) };
                let written = chunk.len().saturating_sub(avail_out);
                if written > 0 {
                    self.output.extend_from_slice(&chunk[..written]);
                }
                if st == JXL_ENC_SUCCESS {
                    return true;
                }
                if st != JXL_ENC_NEED_MORE_OUTPUT {
                    return false;
                }
                if written == 0 {
                    return true;
                }
            }
        }

        pub fn add_rgba_frame(&mut self, rgba: &[u8], duration_ms: u32) -> bool {
            let expected_rgba = match self.width.checked_mul(self.height).and_then(|v| v.checked_mul(4)) {
                Some(v) => v,
                None => return false,
            };
            if rgba.len() < expected_rgba {
                return false;
            }
            let dur = duration_ms.clamp(16, 5000);

            self.scratch_curr.clear();
            if self.channels == 3 {
                for px in rgba[..expected_rgba].chunks_exact(4) {
                    self.scratch_curr.push(px[0]);
                    self.scratch_curr.push(px[1]);
                    self.scratch_curr.push(px[2]);
                }
            } else {
                self.scratch_curr.extend_from_slice(&rgba[..expected_rgba]);
            }

            let pixel_fmt = JxlPixelFormat {
                num_channels: self.channels as u32,
                data_type: JXL_TYPE_UINT8,
                endianness: 0,
                align: 0,
            };

            let mut fh = JxlFrameHeader::default();
            unsafe { (self.api.init_frame_header)(&mut fh) };
            fh.duration = dur;
            fh.is_last = 0;

            if !self.has_first {
                self.prev_canvas.copy_from_slice(&self.scratch_curr);
                fh.layer_info.have_crop = 0;
                fh.layer_info.crop_x0 = 0;
                fh.layer_info.crop_y0 = 0;
                fh.layer_info.xsize = self.width as u32;
                fh.layer_info.ysize = self.height as u32;
                fh.layer_info.blend_info = JxlBlendInfo {
                    blendmode: JXL_BLEND_REPLACE,
                    source: 0,
                    alpha: 0,
                    clamp: 0,
                };
                fh.layer_info.save_as_reference = 1;

                unsafe {
                    if self.channels == 4 {
                        let _ = (self.api.set_extra_blend)(self.settings, 0, &fh.layer_info.blend_info);
                    }
                    if (self.api.set_frame_header)(self.settings, &fh) != JXL_ENC_SUCCESS {
                        return false;
                    }
                    if (self.api.add_image_frame)(
                        self.settings,
                        &pixel_fmt,
                        self.prev_canvas.as_ptr() as *const c_void,
                        self.prev_canvas.len(),
                    ) != JXL_ENC_SUCCESS
                    {
                        return false;
                    }
                }
                self.has_first = true;
                self.frame_count += 1;
                return self.drain_output();
            }

            let dirty = compute_dirty_rect_and_stabilize(
                &mut self.prev_canvas,
                &self.scratch_curr,
                self.width,
                self.height,
                self.channels,
                self.noise_tol,
            );

            let total_pixels = (self.width * self.height).max(1);
            let (use_crop, x0, y0, bw, bh) = match dirty {
                Some((rx, ry, rw, rh)) => {
                    let area = (rw as usize) * (rh as usize);
                    // 脏区面积小于画布 78% 时仅编码局部脏区 Patch，大幅削减静态背景/UI/局部动画体积
                    if area * 100 < total_pixels * 78 && ((rw as usize) < self.width || (rh as usize) < self.height) {
                        (true, rx, ry, rw, rh)
                    } else {
                        // 全画布变化时更新整幅参考画布
                        self.prev_canvas.copy_from_slice(&self.scratch_curr);
                        (false, 0, 0, self.width as u32, self.height as u32)
                    }
                }
                None => {
                    // 完全静止帧：仅编码 2×2 极小补丁（<200 字节），保持帧时序合法
                    let min_w = 2u32.min(self.width as u32).max(1);
                    let min_h = 2u32.min(self.height as u32).max(1);
                    (true, 0, 0, min_w, min_h)
                }
            };

            if use_crop {
                extract_subrect(
                    &self.prev_canvas,
                    self.width,
                    self.channels,
                    x0 as usize,
                    y0 as usize,
                    bw as usize,
                    bh as usize,
                    &mut self.scratch_crop,
                );
                fh.layer_info.have_crop = 1;
                fh.layer_info.crop_x0 = x0 as i32;
                fh.layer_info.crop_y0 = y0 as i32;
                fh.layer_info.xsize = bw;
                fh.layer_info.ysize = bh;
                fh.layer_info.blend_info = JxlBlendInfo {
                    blendmode: JXL_BLEND_REPLACE,
                    source: 1,
                    alpha: 0,
                    clamp: 0,
                };
                fh.layer_info.save_as_reference = 1;

                unsafe {
                    if self.channels == 4 {
                        let _ = (self.api.set_extra_blend)(self.settings, 0, &fh.layer_info.blend_info);
                    }
                    if (self.api.set_frame_header)(self.settings, &fh) != JXL_ENC_SUCCESS {
                        return false;
                    }
                    if (self.api.add_image_frame)(
                        self.settings,
                        &pixel_fmt,
                        self.scratch_crop.as_ptr() as *const c_void,
                        self.scratch_crop.len(),
                    ) != JXL_ENC_SUCCESS
                    {
                        return false;
                    }
                }
            } else {
                fh.layer_info.have_crop = 0;
                fh.layer_info.crop_x0 = 0;
                fh.layer_info.crop_y0 = 0;
                fh.layer_info.xsize = self.width as u32;
                fh.layer_info.ysize = self.height as u32;
                fh.layer_info.blend_info = JxlBlendInfo {
                    blendmode: JXL_BLEND_REPLACE,
                    source: 0,
                    alpha: 0,
                    clamp: 0,
                };
                fh.layer_info.save_as_reference = 1;

                unsafe {
                    if self.channels == 4 {
                        let _ = (self.api.set_extra_blend)(self.settings, 0, &fh.layer_info.blend_info);
                    }
                    if (self.api.set_frame_header)(self.settings, &fh) != JXL_ENC_SUCCESS {
                        return false;
                    }
                    if (self.api.add_image_frame)(
                        self.settings,
                        &pixel_fmt,
                        self.prev_canvas.as_ptr() as *const c_void,
                        self.prev_canvas.len(),
                    ) != JXL_ENC_SUCCESS
                    {
                        return false;
                    }
                }
            }

            self.frame_count += 1;
            self.drain_output()
        }

        pub fn finish(mut self) -> Option<Vec<u8>> {
            if self.frame_count == 0 {
                return None;
            }
            unsafe {
                (self.api.close_frames)(self.enc);
                (self.api.close_input)(self.enc);
            }
            if !self.drain_output() || self.output.len() < 16 {
                return None;
            }
            Some(std::mem::take(&mut self.output))
        }
    }

    impl Drop for NativeJxlAnimSession {
        fn drop(&mut self) {
            unsafe {
                if !self.enc.is_null() {
                    (self.api.encoder_destroy)(self.enc);
                    self.enc = ptr::null_mut();
                }
                if !self.runner.is_null() {
                    if let Some(destroy) = self.api.runner_destroy {
                        destroy(self.runner);
                    }
                    self.runner = ptr::null_mut();
                }
            }
        }
    }
}

#[cfg(target_os = "android")]
pub use android_libjxl::NativeJxlAnimSession;

#[cfg(not(target_os = "android"))]
pub struct NativeJxlAnimSession;

#[cfg(not(target_os = "android"))]
impl NativeJxlAnimSession {
    pub fn new(_w: u32, _h: u32, _a: bool, _q: i32, _e: i32, _l: bool) -> Option<Self> {
        None
    }
    pub fn add_rgba_frame(&mut self, _rgba: &[u8], _dur: u32) -> bool {
        false
    }
    pub fn finish(self) -> Option<Vec<u8>> {
        None
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::mem::size_of;

    #[test]
    fn test_libjxl_struct_abi_sizes() {
        assert_eq!(size_of::<JxlBlendInfo>(), 16);
        assert_eq!(size_of::<JxlLayerInfo>(), 40);
        assert_eq!(size_of::<JxlFrameHeader>(), 0x38);
        assert!(size_of::<JxlBasicInfo>() >= 0x68 + 100);
    }

    #[test]
    fn test_distance_mapping_monotonic() {
        assert_eq!(jxl_distance_from_quality(100), 0.0);
        assert!((jxl_distance_from_quality(90) - 1.0).abs() < 0.01);
        assert!((jxl_distance_from_quality(58) - 3.88).abs() < 0.02);
        assert!(jxl_distance_from_quality(45) > jxl_distance_from_quality(70));
    }

    #[test]
    fn test_dirty_rect_ignores_noise_and_crops_moving_box() {
        let w = 64usize;
        let h = 64usize;
        let ch = 3usize;
        let mut prev = vec![100u8; w * h * ch];
        let mut curr = prev.clone();
        // Add tiny sensor grain (+2) across frame -> must be ignored by noise_tol=12
        for i in (0..curr.len()).step_by(3) {
            curr[i] = 102;
        }
        assert_eq!(
            compute_dirty_rect_and_stabilize(&mut prev, &curr, w, h, ch, 12),
            None
        );

        // Paint a moving 10x8 sprite at (20, 30)
        for y in 30..38 {
            for x in 20..30 {
                let idx = (y * w + x) * ch;
                curr[idx] = 240;
                curr[idx + 1] = 20;
                curr[idx + 2] = 20;
            }
        }
        let rect = compute_dirty_rect_and_stabilize(&mut prev, &curr, w, h, ch, 12)
            .expect("dirty rect expected");
        assert_eq!(rect, (20, 30, 10, 8));

        let mut crop = Vec::new();
        extract_subrect(&prev, w, ch, 20, 30, 10, 8, &mut crop);
        assert_eq!(crop.len(), 10 * 8 * 3);
        assert_eq!(&crop[0..3], &[240, 20, 20]);
    }
}
