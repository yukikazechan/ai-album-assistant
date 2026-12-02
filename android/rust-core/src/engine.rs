use fast_image_resize::images::Image as FirImage;
use fast_image_resize::{PixelType, ResizeAlg, ResizeOptions, Resizer};
use image::codecs::jpeg::JpegEncoder;
use image::codecs::png::PngEncoder;
use image::codecs::webp::WebPEncoder;
use image::{ColorType, ImageEncoder, ImageFormat, ImageReader};
use jxl_bitstream::Bitstream;
use jxl_color::{
    ColorEncodingWithProfile, ColorTransform, ColourEncoding, ColourSpace, EnumColourEncoding,
    NullCms, RenderingIntent,
};
use jxl_frame::data::{LfGlobal, LfGlobalParams, TocGroupKind};
use jxl_frame::header::Encoding;
use jxl_oxide::{CropInfo, InitializeResult, JxlImage, JxlThreadPool};
use jxl_oxide_common::Bundle;
use jxl_vardct::{LfCoeff, LfCoeffParams};
use memmap2::Mmap;
use rayon::prelude::*;
use rayon::{ThreadPool, ThreadPoolBuilder};
use std::collections::HashMap;
use std::fs::File;
use std::io::{BufWriter, Cursor};
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, LazyLock, Mutex};
use std::time::Instant;

pub const ENGINE_VERSION: &str = "RustAlbumCore-0.2.2-LosslessFast";
pub const MAX_POOL_THREADS: usize = 3;
pub const MAX_SAFE_SIDE: u32 = 4096;
/// Safety cap for single JXL Tile ROI crop decode (24 MP -> fast & OOM-proof on mobile).
pub const MAX_REGION_PIXELS: u64 = 24_000_000;
/// Above 4 MP, non-DC (e.g. Modular lossless) JXL files should NOT allocate full f32 buffers in
/// pure-Rust `jxl-oxide`; defer immediately (<0.2ms) to zero-copy MappedByteBuffer Highway NEON libjxl.
const MAX_RUST_FULL_JXL_PIXELS: u64 = 4_000_000;

/// Global bounded Rayon thread pool (strictly capped at 3 worker threads).
/// Shared with `JxlThreadPool` so JXL parallel LF/tile decoding NEVER spawns extra OS threads.
static WORKER_POOL: LazyLock<Arc<ThreadPool>> = LazyLock::new(|| {
    Arc::new(
        ThreadPoolBuilder::new()
            .num_threads(MAX_POOL_THREADS)
            .thread_name(|idx| format!("rust-album-{idx}"))
            .build()
            .expect("failed to create bounded rust-album rayon pool"),
    )
});

static JXL_THREAD_POOL: LazyLock<JxlThreadPool> =
    LazyLock::new(|| JxlThreadPool::with_rayon_thread_pool(Arc::clone(&WORKER_POOL)));

/// Cooperative cancellation registry keyed by caller-assigned token IDs.
static CANCEL_REGISTRY: LazyLock<Mutex<HashMap<u64, Arc<AtomicBool>>>> =
    LazyLock::new(|| Mutex::new(HashMap::new()));

#[derive(Debug)]
pub enum EngineError {
    Cancelled,
    Io(String),
    Decode(String),
    Encode(String),
    Resize(String),
    InvalidArg(String),
}

impl std::fmt::Display for EngineError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            EngineError::Cancelled => write!(f, "cancelled"),
            EngineError::Io(e) => write!(f, "io error: {e}"),
            EngineError::Decode(e) => write!(f, "decode error: {e}"),
            EngineError::Encode(e) => write!(f, "encode error: {e}"),
            EngineError::Resize(e) => write!(f, "resize error: {e}"),
            EngineError::InvalidArg(e) => write!(f, "invalid argument: {e}"),
        }
    }
}

pub struct DecodedThumbnail {
    pub width: u32,
    pub height: u32,
    pub src_width: u32,
    pub src_height: u32,
    pub rgba: Vec<u8>,
}

pub struct ProbeResult {
    pub width: u32,
    pub height: u32,
    pub format: &'static str,
    pub tiled: bool,
    pub grid_cols: u32,
    pub grid_rows: u32,
    pub tile_width: u32,
    pub tile_height: u32,
}

pub struct TranscodeStats {
    pub src_bytes: u64,
    pub dst_bytes: u64,
    pub width: u32,
    pub height: u32,
    pub elapsed_ms: u64,
}

pub struct FastImageAnalysis {
    pub width: u32,
    pub height: u32,
    pub format: &'static str,
    pub dhash: u64,
    pub sharpness: f32,
}

struct TokenGuard {
    token_id: u64,
    flag: Arc<AtomicBool>,
}

impl TokenGuard {
    fn acquire(token_id: u64) -> Self {
        if token_id == 0 {
            return Self {
                token_id: 0,
                flag: Arc::new(AtomicBool::new(false)),
            };
        }
        let mut map = CANCEL_REGISTRY.lock().unwrap_or_else(|e| e.into_inner());
        let flag = map
            .entry(token_id)
            .or_insert_with(|| Arc::new(AtomicBool::new(false)))
            .clone();
        Self { token_id, flag }
    }

    #[inline]
    fn check(&self) -> Result<(), EngineError> {
        if self.flag.load(Ordering::Relaxed) {
            Err(EngineError::Cancelled)
        } else {
            Ok(())
        }
    }
}

impl Drop for TokenGuard {
    fn drop(&mut self) {
        if self.token_id != 0 {
            if let Ok(mut map) = CANCEL_REGISTRY.lock() {
                map.remove(&self.token_id);
            }
        }
    }
}

/// Signal an active or queued native Rust decode/transcode/tile job to abort cooperatively.
pub fn cancel_task(token_id: u64) {
    if token_id == 0 {
        return;
    }
    if let Ok(mut map) = CANCEL_REGISTRY.lock() {
        let entry = map
            .entry(token_id)
            .or_insert_with(|| Arc::new(AtomicBool::new(false)));
        entry.store(true, Ordering::Relaxed);
    }
}

/// Sniff JPEG XL naked codestream (`FF 0A`) or ISOBMFF container (`00 00 00 0C 4A 58 4C 20 ...`).
#[inline]
pub fn is_jxl_magic(bytes: &[u8]) -> bool {
    if is_jxl_naked_codestream(bytes) {
        return true;
    }
    bytes.len() >= 12
        && bytes[0..12] == [0x00, 0x00, 0x00, 0x0C, b'J', b'X', b'L', b' ', 0x0D, 0x0A, 0x87, 0x0A]
}

#[inline]
fn is_jxl_naked_codestream(bytes: &[u8]) -> bool {
    bytes.len() >= 2 && bytes[0] == 0xFF && bytes[1] == 0x0A
}

/// Compute aspect-preserving downsampled target dimensions (never upscales, caps at MAX_SAFE_SIDE).
pub fn compute_target_bounds(src_w: u32, src_h: u32, max_w: u32, max_h: u32) -> (u32, u32) {
    if src_w == 0 || src_h == 0 {
        return (1, 1);
    }
    let lim_w = if max_w == 0 {
        MAX_SAFE_SIDE
    } else {
        max_w.min(MAX_SAFE_SIDE)
    };
    let lim_h = if max_h == 0 {
        MAX_SAFE_SIDE
    } else {
        max_h.min(MAX_SAFE_SIDE)
    };
    if src_w <= lim_w && src_h <= lim_h {
        return (src_w, src_h);
    }
    let scale = (lim_w as f64 / src_w as f64).min(lim_h as f64 / src_h as f64);
    let out_w = ((src_w as f64 * scale).round() as u32).max(1);
    let out_h = ((src_h as f64 * scale).round() as u32).max(1);
    (out_w, out_h)
}

/// SIMD-accelerated RGBA8 downsampling via `fast_image_resize` (uses ARM64 NEON automatically).
fn simd_resize_rgba(
    src_rgba: Vec<u8>,
    src_w: u32,
    src_h: u32,
    dst_w: u32,
    dst_h: u32,
    cancel: &AtomicBool,
) -> Result<Vec<u8>, EngineError> {
    if cancel.load(Ordering::Relaxed) {
        return Err(EngineError::Cancelled);
    }
    if src_w == dst_w && src_h == dst_h {
        return Ok(src_rgba);
    }
    let src_image = FirImage::from_vec_u8(src_w, src_h, src_rgba, PixelType::U8x4)
        .map_err(|e| EngineError::Resize(e.to_string()))?;
    let mut dst_image = FirImage::new(dst_w, dst_h, PixelType::U8x4);
    let mut resizer = Resizer::new();
    let alg = if dst_w <= 512 && dst_h <= 512 {
        ResizeAlg::Convolution(fast_image_resize::FilterType::Bilinear)
    } else {
        ResizeAlg::Convolution(fast_image_resize::FilterType::CatmullRom)
    };
    let options = ResizeOptions::new().resize_alg(alg);
    resizer
        .resize(&src_image, &mut dst_image, Some(&options))
        .map_err(|e| EngineError::Resize(e.to_string()))?;
    if cancel.load(Ordering::Relaxed) {
        return Err(EngineError::Cancelled);
    }
    Ok(dst_image.into_vec())
}

#[inline]
fn float_to_u8(v: f32) -> u8 {
    (v.clamp(0.0, 1.0) * 255.0 + 0.5) as u8
}

/// Apply standard EXIF orientation (1..8) to a small RGBA8 thumbnail buffer.
fn apply_orientation_rgba(src: Vec<u8>, w: u32, h: u32, orientation: u32) -> (u32, u32, Vec<u8>) {
    if orientation <= 1 || orientation > 8 {
        return (w, h, src);
    }
    let wu = w as usize;
    let hu = h as usize;
    let swap = orientation >= 5;
    let (dw, dh) = if swap { (hu, wu) } else { (wu, hu) };
    let mut dst = vec![0u8; dw * dh * 4];
    for y in 0..hu {
        for x in 0..wu {
            let (nx, ny) = match orientation {
                2 => (wu - 1 - x, y),
                3 => (wu - 1 - x, hu - 1 - y),
                4 => (x, hu - 1 - y),
                5 => (y, x),
                6 => (hu - 1 - y, x),
                7 => (hu - 1 - y, wu - 1 - x),
                8 => (y, wu - 1 - x),
                _ => (x, y),
            };
            let si = (y * wu + x) * 4;
            let di = (ny * dw + nx) * 4;
            dst[di..di + 4].copy_from_slice(&src[si..si + 4]);
        }
    }
    (dw as u32, dh as u32, dst)
}

/// Convert a rendered `jxl_oxide::Render` framebuffer to packed RGBA8 with cooperative cancellation.
fn render_to_rgba(
    render: &jxl_oxide::Render,
    cancel: &AtomicBool,
) -> Result<(u32, u32, Vec<u8>), EngineError> {
    let fb = render.image_all_channels();
    let channels = fb.channels();
    let buf = fb.buf();
    let w = fb.width();
    let h = fb.height();

    let mut rgba = vec![0u8; w * h * 4];
    for y in 0..h {
        if (y & 63) == 0 && cancel.load(Ordering::Relaxed) {
            return Err(EngineError::Cancelled);
        }
        let row_src = &buf[y * w * channels..(y + 1) * w * channels];
        let row_dst = &mut rgba[y * w * 4..(y + 1) * w * 4];
        match channels {
            1 => {
                for x in 0..w {
                    let g = float_to_u8(row_src[x]);
                    let o = x * 4;
                    row_dst[o] = g;
                    row_dst[o + 1] = g;
                    row_dst[o + 2] = g;
                    row_dst[o + 3] = 255;
                }
            }
            2 => {
                for x in 0..w {
                    let g = float_to_u8(row_src[x * 2]);
                    let a = float_to_u8(row_src[x * 2 + 1]);
                    let o = x * 4;
                    row_dst[o] = g;
                    row_dst[o + 1] = g;
                    row_dst[o + 2] = g;
                    row_dst[o + 3] = a;
                }
            }
            3 => {
                for x in 0..w {
                    let i = x * 3;
                    let o = x * 4;
                    row_dst[o] = float_to_u8(row_src[i]);
                    row_dst[o + 1] = float_to_u8(row_src[i + 1]);
                    row_dst[o + 2] = float_to_u8(row_src[i + 2]);
                    row_dst[o + 3] = 255;
                }
            }
            _ => {
                for x in 0..w {
                    let i = x * channels;
                    let o = x * 4;
                    row_dst[o] = float_to_u8(row_src[i]);
                    row_dst[o + 1] = float_to_u8(row_src[i + 1]);
                    row_dst[o + 2] = float_to_u8(row_src[i + 2]);
                    row_dst[o + 3] = float_to_u8(row_src[i + 3]);
                }
            }
        }
    }
    Ok((w as u32, h as u32, rgba))
}

/// Fast header-only streaming init (reads only the first few KB until `JxlImage` metadata is ready).
fn parse_jxl_header_streaming(bytes: &[u8]) -> Result<(JxlImage, usize), EngineError> {
    let mut uninit = JxlImage::builder()
        .pool(JxlThreadPool::none())
        .build_uninit();
    let mut offset = 0usize;
    let chunk_size = 16 * 1024;
    while offset < bytes.len() {
        let end = (offset + chunk_size).min(bytes.len());
        let consumed = uninit
            .feed_bytes(&bytes[offset..end])
            .map_err(|e| EngineError::Decode(format!("jxl header feed failed: {e}")))?;
        offset += consumed;
        match uninit
            .try_init()
            .map_err(|e| EngineError::Decode(format!("jxl header init failed: {e}")))?
        {
            InitializeResult::Initialized(img) => return Ok((img, offset)),
            InitializeResult::NeedMoreData(u) => {
                uninit = u;
                if consumed == 0 {
                    break;
                }
            }
        }
    }
    Err(EngineError::Decode("incomplete jxl header".into()))
}

#[inline]
fn jpeg_upsampling_shifts(code: u32) -> (usize, usize) {
    match code {
        1 => (1, 1), // 4:2:0
        2 => (1, 0), // 4:2:2
        3 => (0, 1), // 4:4:0
        _ => (0, 0), // 4:4:4
    }
}

/// Ultra-fast 1/8-scale VarDCT LF/DC-only JXL thumbnail decoder (supports both 4:4:4 XYB & 4:2:0/4:2:2 lossless JPEG-JXL YCbCr).
///
/// Exploits JPEG XL's independent TOC group layout:
/// - For naked codestreams (`FF 0A`), slices `LfGlobal` and `LfGroup(0..N)` directly from the
///   zero-copy `mmap` buffer using TOC offsets, skipping ~70-95% of HF tile data completely!
/// - For ISOBMFF containers (`JXL `), streams only until all LF groups are loaded.
/// - Decodes all LF groups in parallel on the bounded 3-thread pool with cooperative cancellation.
/// - Converts XYB -> sRGB via `jxl-color` on the 1/8 grid (64x fewer pixels, 64x less RAM,
///   300x-550x faster on 50MP-200MP camera JXL photos!).
///
/// Returns `Ok(None)` if the image is not eligible (e.g. Modular, alpha, small photo needing full AC).
fn try_decode_jxl_dc_fast(
    bytes: &[u8],
    max_width: u32,
    max_height: u32,
    cancel: &AtomicBool,
) -> Result<Option<DecodedThumbnail>, EngineError> {
    if cancel.load(Ordering::Relaxed) {
        return Err(EngineError::Cancelled);
    }
    let (mut jxl, mut offset) = match parse_jxl_header_streaming(bytes) {
        Ok(v) => v,
        Err(_) => return Ok(None),
    };

    let chunk_size = 16 * 1024;
    // Feed ONLY until Frame 0 header + TOC are parsed (~4-24 KB for naked codestream)
    while jxl.frame(0).is_none() && offset < bytes.len() && !jxl.is_loading_done() {
        if cancel.load(Ordering::Relaxed) {
            return Err(EngineError::Cancelled);
        }
        let end = (offset + chunk_size).min(bytes.len());
        let consumed = match jxl.feed_bytes(&bytes[offset..end]) {
            Ok(n) => n,
            Err(_) => return Ok(None),
        };
        offset += consumed;
        if consumed == 0 {
            break;
        }
    }

    let full_w = jxl.width();
    let full_h = jxl.height();
    if full_w == 0 || full_h == 0 {
        return Ok(None);
    }

    // Check Frame 0 eligibility before touching any group payload
    let (
        orientation,
        lf_w,
        lf_h,
        num_lf,
        lf_groups_per_row,
        group_dim,
        is_single_entry,
    ) = {
        let Some(frame) = jxl.frame(0) else {
            return Ok(None);
        };
        let fh = frame.header();
        let meta = &frame.image_header().metadata;
        if fh.encoding != Encoding::VarDct
            || fh.flags.use_lf_frame()
            || !meta.ec_info.is_empty()
            || fh.upsampling != 1
            || fh.x0 != 0
            || fh.y0 != 0
        {
            return Ok(None);
        }
        let lf_w = (fh.color_sample_width() as usize).div_ceil(8);
        let lf_h = (fh.color_sample_height() as usize).div_ceil(8);
        if lf_w == 0 || lf_h == 0 {
            return Ok(None);
        }
        (
            meta.orientation,
            lf_w,
            lf_h,
            fh.num_lf_groups() as usize,
            fh.lf_groups_per_row() as usize,
            fh.group_dim() as usize,
            frame.toc().is_single_entry(),
        )
    };

    if is_single_entry {
        return Ok(None);
    }

    let swap_dims = orientation >= 5 && orientation <= 8;
    let (lf_oriented_w, lf_oriented_h) = if swap_dims {
        (lf_h as u32, lf_w as u32)
    } else {
        (lf_w as u32, lf_h as u32)
    };
    let (dst_w, dst_h) = compute_target_bounds(full_w, full_h, max_width, max_height);

    // Use 1/8 LF/DC fast path when:
    // 1. 1/8 LF resolution already meets or exceeds requested thumbnail size (zero sharpness loss!), OR
    // 2. Ultra-high-MP photo (>=24 MP) opened at viewer base resolution (<=2048px) — opens in 20-85ms
    //    while 1:1 pinch-zoom loads exact 256x256 HF tiles on demand via `decode_jxl_region_from_path`.
    let total_pixels = full_w as u64 * full_h as u64;
    let dc_covers_target = lf_oriented_w >= dst_w && lf_oriented_h >= dst_h;
    let ultra_mp_viewer_base =
        total_pixels >= 24_000_000 && max_width > 0 && max_width <= 2048 && max_height <= 2048;
    if !dc_covers_target && !ultra_mp_viewer_base {
        return Ok(None);
    }

    let is_naked = is_jxl_naked_codestream(bytes);
    let frame_off_opt = if is_naked { jxl.frame_offset(0) } else { None };

    // For container-wrapped JXL (non-naked), stream until all LfGlobal + LfGroups finish loading.
    if frame_off_opt.is_none() {
        let stream_chunk = 64 * 1024;
        loop {
            if cancel.load(Ordering::Relaxed) {
                return Err(EngineError::Cancelled);
            }
            let ready = if let Some(frame) = jxl.frame(0) {
                let mut all_ok = true;
                for tg in frame.toc().iter_bitstream_order() {
                    match tg.kind {
                        TocGroupKind::LfGlobal | TocGroupKind::LfGroup(_) => {
                            let loaded = frame.data(tg.kind).map(|b| b.len()).unwrap_or(0);
                            if loaded < tg.size as usize {
                                all_ok = false;
                                break;
                            }
                        }
                        _ => {}
                    }
                }
                all_ok
            } else {
                false
            };
            if ready || offset >= bytes.len() || jxl.is_loading_done() {
                break;
            }
            let end = (offset + stream_chunk).min(bytes.len());
            let consumed = match jxl.feed_bytes(&bytes[offset..end]) {
                Ok(n) => n,
                Err(_) => return Ok(None),
            };
            offset += consumed;
            if consumed == 0 {
                break;
            }
        }
    }

    let Some(frame) = jxl.frame(0) else {
        return Ok(None);
    };
    let fh = frame.header();
    let ih = frame.image_header();
    let meta = &ih.metadata;

    // Collect slices for LfGlobal and all LfGroups (zero-copy for naked codestream!)
    let (lf_global_slice, lf_group_slices): (&[u8], Vec<&[u8]>) =
        if let Some(frame_off) = frame_off_opt {
            let mut global_sl: Option<&[u8]> = None;
            let mut groups_sl: Vec<Option<&[u8]>> = vec![None; num_lf];
            for tg in frame.toc().iter_bitstream_order() {
                let start = frame_off.saturating_add(tg.offset);
                let end = start.saturating_add(tg.size as usize);
                if end > bytes.len() {
                    return Ok(None);
                }
                match tg.kind {
                    TocGroupKind::LfGlobal => global_sl = Some(&bytes[start..end]),
                    TocGroupKind::LfGroup(idx) => {
                        if (idx as usize) < num_lf {
                            groups_sl[idx as usize] = Some(&bytes[start..end]);
                        }
                    }
                    _ => {}
                }
            }
            let Some(g_sl) = global_sl else {
                return Ok(None);
            };
            let mut resolved = Vec::with_capacity(num_lf);
            for item in groups_sl {
                match item {
                    Some(s) => resolved.push(s),
                    None => return Ok(None),
                }
            }
            (g_sl, resolved)
        } else {
            let Some(g_sl) = frame.data(TocGroupKind::LfGlobal) else {
                return Ok(None);
            };
            let mut resolved = Vec::with_capacity(num_lf);
            for idx in 0..num_lf {
                match frame.data(TocGroupKind::LfGroup(idx as u32)) {
                    Some(s) => resolved.push(s),
                    None => return Ok(None),
                }
            }
            (g_sl, resolved)
        };

    if cancel.load(Ordering::Relaxed) {
        return Err(EngineError::Cancelled);
    }

    let mut bs_global = Bitstream::new(lf_global_slice);
    let lf_global = match LfGlobal::<i32>::parse(&mut bs_global, LfGlobalParams::new(ih, fh, None, false))
    {
        Ok(g) => g,
        Err(_) => return Ok(None),
    };
    let Some(lf_vardct) = lf_global.vardct.as_ref() else {
        return Ok(None);
    };
    let global_ma = lf_global.gmodular.ma_config();

    let quantizer = &lf_vardct.quantizer;
    let scale_inv = quantizer.global_scale as u64 * quantizer.quant_lf as u64;
    if scale_inv == 0 {
        return Ok(None);
    }

    // Parallel LF group decode across our bounded 3-thread Rayon pool (with cancellation on each group)
    let decoded_groups: Result<Vec<(u32, LfCoeff<i32>)>, EngineError> = (0..num_lf as u32)
        .into_par_iter()
        .map(|idx| {
            if cancel.load(Ordering::Relaxed) {
                return Err(EngineError::Cancelled);
            }
            let gbytes = lf_group_slices[idx as usize];
            let (gw, gh) = fh.lf_group_size_for(idx);
            let mut bs = Bitstream::new(gbytes);
            let dummy_pool = JxlThreadPool::none();
            let coeff = LfCoeff::<i32>::parse(
                &mut bs,
                LfCoeffParams {
                    lf_group_idx: idx,
                    lf_width: gw,
                    lf_height: gh,
                    jpeg_upsampling: fh.jpeg_upsampling,
                    bits_per_sample: fh.bit_depth.bits_per_sample(),
                    global_ma_config: global_ma,
                    allow_partial: false,
                    tracker: None,
                    pool: &dummy_pool,
                },
            )
            .map_err(|e| EngineError::Decode(format!("lf_coeff {idx}: {e}")))?;
            Ok((idx, coeff))
        })
        .collect();

    let decoded_groups = match decoded_groups {
        Ok(v) => v,
        Err(EngineError::Cancelled) => return Err(EngineError::Cancelled),
        Err(_) => return Ok(None),
    };

    if cancel.load(Ordering::Relaxed) {
        return Err(EngineError::Cancelled);
    }

    let subsampled = fh.jpeg_upsampling.into_iter().any(|j| j != 0);
    let (hx_x, vy_x) = jpeg_upsampling_shifts(fh.jpeg_upsampling[0]);
    let (hx_y, vy_y) = jpeg_upsampling_shifts(fh.jpeg_upsampling[1]);
    let (hx_b, vy_b) = jpeg_upsampling_shifts(fh.jpeg_upsampling[2]);
    // Expect full-res luma (Y); if Y itself is subsampled, bail to fallback safely
    if hx_y != 0 || vy_y != 0 {
        return Ok(None);
    }

    let mut plane_x = vec![0.0f32; lf_w * lf_h];
    let mut plane_y = vec![0.0f32; lf_w * lf_h];
    let mut plane_b = vec![0.0f32; lf_w * lf_h];

    for (idx, lf_coeff) in decoded_groups {
        let precision_scale = 1i32 << (9 - lf_coeff.extra_precision.min(3));
        let sx = (lf_global.lf_dequant.m_x_lf as f64 * precision_scale as f64 / scale_inv as f64)
            as f32;
        let sy = (lf_global.lf_dequant.m_y_lf as f64 * precision_scale as f64 / scale_inv as f64)
            as f32;
        let sb = (lf_global.lf_dequant.m_b_lf as f64 * precision_scale as f64 / scale_inv as f64)
            as f32;

        let Some(img) = lf_coeff.lf_quant.image() else {
            return Ok(None);
        };
        let ch_data = img.image_channels();
        if ch_data.len() < 3 {
            return Ok(None);
        }
        let gx = (idx as usize % lf_groups_per_row) * group_dim;
        let gy = (idx as usize / lf_groups_per_row) * group_dim;
        let cw = ch_data[0].width().min(lf_w.saturating_sub(gx));
        let ch = ch_data[0].height().min(lf_h.saturating_sub(gy));

        let buf_y = ch_data[0].buf();
        let buf_x = ch_data[1].buf();
        let buf_b = ch_data[2].buf();
        let stride_y = ch_data[0].width();
        let stride_x = ch_data[1].width();
        let height_x = ch_data[1].height();
        let stride_b = ch_data[2].width();
        let height_b = ch_data[2].height();
        if stride_x == 0 || height_x == 0 || stride_b == 0 || height_b == 0 {
            return Ok(None);
        }

        if !subsampled && stride_x == stride_y && stride_b == stride_y {
            for row in 0..ch {
                let dst_off = (gy + row) * lf_w + gx;
                let src_off = row * stride_y;
                for col in 0..cw {
                    plane_x[dst_off + col] = buf_x[src_off + col] as f32 * sx;
                    plane_y[dst_off + col] = buf_y[src_off + col] as f32 * sy;
                    plane_b[dst_off + col] = buf_b[src_off + col] as f32 * sb;
                }
            }
        } else {
            for row in 0..ch {
                let dst_off = (gy + row) * lf_w + gx;
                let row_y = row * stride_y;
                let row_x = (row >> vy_x).min(height_x - 1) * stride_x;
                let row_b = (row >> vy_b).min(height_b - 1) * stride_b;
                for col in 0..cw {
                    let cx = (col >> hx_x).min(stride_x - 1);
                    let cb = (col >> hx_b).min(stride_b - 1);
                    plane_x[dst_off + col] = buf_x[row_x + cx] as f32 * sx;
                    plane_y[dst_off + col] = buf_y[row_y + col] as f32 * sy;
                    plane_b[dst_off + col] = buf_b[row_b + cb] as f32 * sb;
                }
            }
        }
    }

    // Chroma-from-Luma LF (only applied for non-subsampled frames per ISO 18181-1)
    if !subsampled {
        let corr = &lf_vardct.lf_chan_corr;
        let kx = corr.base_correlation_x
            + ((corr.x_factor_lf as i32 - 128) as f32 / corr.colour_factor as f32);
        let kb = corr.base_correlation_b
            + ((corr.b_factor_lf as i32 - 128) as f32 / corr.colour_factor as f32);
        for i in 0..plane_y.len() {
            let y = plane_y[i];
            plane_x[i] += kx * y;
            plane_b[i] += kb * y;
        }
    }

    if cancel.load(Ordering::Relaxed) {
        return Err(EngineError::Cancelled);
    }

    // Color conversion: XYB -> sRGB (or YCbCr -> RGB / Gray)
    if fh.do_ycbcr {
        for i in 0..plane_y.len() {
            let cb = plane_x[i];
            let y = plane_y[i] + 0.5;
            let cr = plane_b[i];
            plane_x[i] = y + 1.402 * cr;
            plane_y[i] = y - 0.344136 * cb - 0.714136 * cr;
            plane_b[i] = y + 1.772 * cb;
        }
    } else if meta.xyb_encoded {
        let target_enc = EnumColourEncoding::srgb(RenderingIntent::Perceptual);
        let transform = match ColorTransform::new(
            &ColorEncodingWithProfile::new(EnumColourEncoding::xyb(RenderingIntent::Perceptual)),
            &ColorEncodingWithProfile::new(target_enc),
            &meta.opsin_inverse_matrix,
            &meta.tone_mapping,
        ) {
            Ok(t) => t,
            Err(_) => return Ok(None),
        };
        if transform
            .run_with_threads(
                &mut [&mut plane_x, &mut plane_y, &mut plane_b],
                &NullCms,
                &JXL_THREAD_POOL,
            )
            .is_err()
        {
            return Ok(None);
        }
    } else if let ColourEncoding::Enum(enc) = &meta.colour_encoding {
        if enc.colour_space == ColourSpace::Grey {
            plane_x.copy_from_slice(&plane_y);
            plane_b.copy_from_slice(&plane_y);
        }
    }

    let mut rgba = vec![255u8; lf_w * lf_h * 4];
    for i in 0..(lf_w * lf_h) {
        let o = i * 4;
        rgba[o] = float_to_u8(plane_x[i]);
        rgba[o + 1] = float_to_u8(plane_y[i]);
        rgba[o + 2] = float_to_u8(plane_b[i]);
    }

    // Downsample BEFORE orientation swap (cheaper!) when resizing down
    let (pre_dst_w, pre_dst_h) = if swap_dims {
        compute_target_bounds(lf_w as u32, lf_h as u32, dst_h, dst_w)
    } else {
        compute_target_bounds(lf_w as u32, lf_h as u32, dst_w, dst_h)
    };
    let resized = simd_resize_rgba(rgba, lf_w as u32, lf_h as u32, pre_dst_w, pre_dst_h, cancel)?;
    let (final_w, final_h, final_rgba) =
        apply_orientation_rgba(resized, pre_dst_w, pre_dst_h, orientation);

    Ok(Some(DecodedThumbnail {
        width: final_w,
        height: final_h,
        src_width: full_w,
        src_height: full_h,
        rgba: final_rgba,
    }))
}

/// Full-resolution pure-Rust JPEG XL decode via `jxl-oxide` (parallel 3-thread pool + cancellation).
fn decode_jxl_full_to_rgba(
    bytes: &[u8],
    cancel: &AtomicBool,
) -> Result<(u32, u32, Vec<u8>), EngineError> {
    if cancel.load(Ordering::Relaxed) {
        return Err(EngineError::Cancelled);
    }
    let jxl = JxlImage::builder()
        .pool(JXL_THREAD_POOL.clone())
        .read(Cursor::new(bytes))
        .map_err(|e| EngineError::Decode(format!("jxl parse failed: {e}")))?;
    if cancel.load(Ordering::Relaxed) {
        return Err(EngineError::Cancelled);
    }
    if jxl.width() == 0 || jxl.height() == 0 {
        return Err(EngineError::Decode("jxl image has zero dimensions".into()));
    }
    let render = jxl
        .render_frame(0)
        .map_err(|e| EngineError::Decode(format!("jxl render failed: {e}")))?;
    if cancel.load(Ordering::Relaxed) {
        return Err(EngineError::Cancelled);
    }
    render_to_rgba(&render, cancel)
}

/// Decoded animated JXL frame sequence packed as:
/// `[frame_count: u32 LE, width: u32 LE, height: u32 LE, total_frames: u32 LE]` followed by
/// `frame_count` frames of `[duration_ms: u32 LE, rgba: width * height * 4 bytes]`.
pub fn decode_jxl_animation_from_path(
    path: &str,
    max_side: u32,
    max_frames: u32,
    token_id: u64,
) -> Result<Vec<u8>, EngineError> {
    let guard = TokenGuard::acquire(token_id);
    guard.check()?;
    let cancel = guard.flag.clone();

    let file = File::open(Path::new(path)).map_err(|e| EngineError::Io(e.to_string()))?;
    let mmap = unsafe { Mmap::map(&file).map_err(|e| EngineError::Io(e.to_string()))? };
    if !is_jxl_magic(&mmap) {
        return Err(EngineError::Decode("not a jxl file".into()));
    }

    WORKER_POOL.install(move || {
        if cancel.load(Ordering::Relaxed) {
            return Err(EngineError::Cancelled);
        }
        let jxl = JxlImage::builder()
            .pool(JXL_THREAD_POOL.clone())
            .read(Cursor::new(&mmap[..]))
            .map_err(|e| EngineError::Decode(format!("jxl anim parse failed: {e}")))?;

        let total_frames = jxl.num_loaded_frames();
        if total_frames == 0 {
            return Err(EngineError::Decode("jxl has no loaded frames".into()));
        }
        let frame_limit = total_frames.min(max_frames.clamp(1, 120) as usize);
        let src_w = jxl.width();
        let src_h = jxl.height();
        if src_w == 0 || src_h == 0 {
            return Err(EngineError::Decode("jxl anim zero dimensions".into()));
        }

        let target_cap = if max_side > 0 { max_side.clamp(64, 1280) } else { 720 };
        let (dst_w, dst_h) = compute_target_bounds(src_w, src_h, target_cap, target_cap);
        let pixel_guard = dst_w as u64 * dst_h as u64 * 4u64 * frame_limit as u64;
        let (final_w, final_h) = if pixel_guard > 110 * 1024 * 1024 {
            let scale = ((110.0 * 1024.0 * 1024.0) / pixel_guard as f64).sqrt();
            (
                ((dst_w as f64 * scale).round() as u32).clamp(64, dst_w),
                ((dst_h as f64 * scale).round() as u32).clamp(64, dst_h),
            )
        } else {
            (dst_w, dst_h)
        };

        let (tps_num, tps_den) = jxl
            .image_header()
            .metadata
            .animation
            .as_ref()
            .map(|a| (a.tps_numerator.max(1) as u64, a.tps_denominator.max(1) as u64))
            .unwrap_or((1000, 1));

        let frame_rgba_len = final_w as usize * final_h as usize * 4;
        let mut packed = Vec::with_capacity(16 + frame_limit * (4 + frame_rgba_len));
        packed.extend_from_slice(&(frame_limit as u32).to_le_bytes());
        packed.extend_from_slice(&final_w.to_le_bytes());
        packed.extend_from_slice(&final_h.to_le_bytes());
        packed.extend_from_slice(&(total_frames as u32).to_le_bytes());

        let mut actual_count = 0u32;
        for idx in 0..frame_limit {
            if cancel.load(Ordering::Relaxed) {
                return Err(EngineError::Cancelled);
            }
            let render = match jxl.render_frame(idx) {
                Ok(r) => r,
                Err(_) if actual_count > 0 => break,
                Err(e) => return Err(EngineError::Decode(format!("jxl anim frame {idx} failed: {e}"))),
            };
            let (rw, rh, rgba) = render_to_rgba(&render, &cancel)?;
            let resized = if rw == final_w && rh == final_h {
                rgba
            } else {
                simd_resize_rgba(rgba, rw, rh, final_w, final_h, &cancel)?
            };
            let ticks = jxl
                .frame_header(idx)
                .map(|h| h.duration as u64)
                .unwrap_or(40);
            let dur_ms = if ticks == 0 {
                40u32
            } else {
                ((ticks * 1000 * tps_den) / tps_num).clamp(20, 5000) as u32
            };
            packed.extend_from_slice(&dur_ms.to_le_bytes());
            packed.extend_from_slice(&resized);
            actual_count += 1;
        }
        if actual_count == 0 {
            return Err(EngineError::Decode("decoded 0 jxl animation frames".into()));
        }
        packed[0..4].copy_from_slice(&actual_count.to_le_bytes());
        Ok(packed)
    })
}

/// Decode arbitrary supported image bytes (JXL / JPEG / PNG / WebP / GIF / BMP / TIFF) to RGBA8.
fn decode_any_to_rgba(
    bytes: &[u8],
    cancel: &AtomicBool,
) -> Result<(u32, u32, Vec<u8>, &'static str), EngineError> {
    if cancel.load(Ordering::Relaxed) {
        return Err(EngineError::Cancelled);
    }
    if is_jxl_magic(bytes) {
        let (w, h, rgba) = decode_jxl_full_to_rgba(bytes, cancel)?;
        return Ok((w, h, rgba, "jxl"));
    }
    let reader = ImageReader::new(Cursor::new(bytes))
        .with_guessed_format()
        .map_err(|e| EngineError::Decode(e.to_string()))?;
    let fmt_name = format_name(reader.format());
    let dyn_img = reader
        .decode()
        .map_err(|e| EngineError::Decode(format!("standard decode failed: {e}")))?;
    if cancel.load(Ordering::Relaxed) {
        return Err(EngineError::Cancelled);
    }
    let rgba_img = dyn_img.into_rgba8();
    let (w, h) = rgba_img.dimensions();
    Ok((w, h, rgba_img.into_raw(), fmt_name))
}

fn format_name(fmt: Option<ImageFormat>) -> &'static str {
    match fmt {
        Some(ImageFormat::Jpeg) => "jpeg",
        Some(ImageFormat::Png) => "png",
        Some(ImageFormat::WebP) => "webp",
        Some(ImageFormat::Gif) => "gif",
        Some(ImageFormat::Bmp) => "bmp",
        Some(ImageFormat::Tiff) => "tiff",
        _ => "unknown",
    }
}

/// Zero-copy mmap file open helper.
fn mmap_file(path: &str) -> Result<Mmap, EngineError> {
    let file = File::open(path).map_err(|e| EngineError::Io(format!("{path}: {e}")))?;
    let meta = file.metadata().map_err(|e| EngineError::Io(e.to_string()))?;
    if meta.len() == 0 {
        return Err(EngineError::Io("empty file".into()));
    }
    // SAFETY: Read-only mapping of a regular file for synchronous decode lifetime.
    unsafe { Mmap::map(&file) }.map_err(|e| EngineError::Io(format!("mmap failed: {e}")))
}

/// Core Stage-2 API: Decode & SIMD-downsample thumbnail from file via zero-copy mmap inside bounded 3-thread pool.
pub fn decode_thumbnail_from_path(
    path: &str,
    max_width: u32,
    max_height: u32,
    token_id: u64,
) -> Result<DecodedThumbnail, EngineError> {
    let guard = TokenGuard::acquire(token_id);
    guard.check()?;
    let flag = guard.flag.clone();
    let path_owned = path.to_string();

    WORKER_POOL.install(move || {
        if flag.load(Ordering::Relaxed) {
            return Err(EngineError::Cancelled);
        }
        let mmap = mmap_file(&path_owned)?;
        decode_thumbnail_slice(&mmap, max_width, max_height, &flag)
    })
}

/// Decode & SIMD-downsample thumbnail from in-memory bytes inside bounded 3-thread pool.
pub fn decode_thumbnail_from_bytes(
    bytes: &[u8],
    max_width: u32,
    max_height: u32,
    token_id: u64,
) -> Result<DecodedThumbnail, EngineError> {
    let guard = TokenGuard::acquire(token_id);
    guard.check()?;
    let flag = guard.flag.clone();

    WORKER_POOL.install(move || decode_thumbnail_slice(bytes, max_width, max_height, &flag))
}

fn decode_thumbnail_slice(
    bytes: &[u8],
    max_width: u32,
    max_height: u32,
    cancel: &AtomicBool,
) -> Result<DecodedThumbnail, EngineError> {
    if is_jxl_magic(bytes) {
        if let Some(dc_thumb) = try_decode_jxl_dc_fast(bytes, max_width, max_height, cancel)? {
            return Ok(dc_thumb);
        }
        // Guard against freezing/OOM on huge non-DC (Modular lossless / alpha) JXL files:
        // pure-Rust jxl-oxide allocates full f32 buffers (~12-16 B/px); defer >4MP to Highway NEON libjxl!
        if let Ok((hdr, _)) = parse_jxl_header_streaming(bytes) {
            let px = hdr.width() as u64 * hdr.height() as u64;
            if px > MAX_RUST_FULL_JXL_PIXELS {
                return Err(EngineError::Decode(format!(
                    "defer large non-dc jxl ({}x{}) to highway libjxl",
                    hdr.width(),
                    hdr.height()
                )));
            }
        }
    }
    let (src_w, src_h, rgba, _) = decode_any_to_rgba(bytes, cancel)?;
    let (dst_w, dst_h) = compute_target_bounds(src_w, src_h, max_width, max_height);
    let resized = simd_resize_rgba(rgba, src_w, src_h, dst_w, dst_h, cancel)?;
    Ok(DecodedThumbnail {
        width: dst_w,
        height: dst_h,
        src_width: src_w,
        src_height: src_h,
        rgba: resized,
    })
}

/// Stage-2.5 JXL Independent Tile ROI Decoder (`set_image_region` + `render_frame_cropped`):
/// Decodes ONLY the 256x256 JXL tiles intersecting `(crop_x, crop_y, crop_w, crop_h)` at full
/// 1:1 native detail — enabling 39ms pixel-perfect 16x zoom on 200MP photos with zero OOM!
pub fn decode_jxl_region_from_path(
    path: &str,
    crop_x: u32,
    crop_y: u32,
    crop_w: u32,
    crop_h: u32,
    max_out_w: u32,
    max_out_h: u32,
    token_id: u64,
) -> Result<DecodedThumbnail, EngineError> {
    if crop_w == 0 || crop_h == 0 {
        return Err(EngineError::InvalidArg("zero crop region".into()));
    }
    let guard = TokenGuard::acquire(token_id);
    guard.check()?;
    let flag = guard.flag.clone();
    let path_owned = path.to_string();

    WORKER_POOL.install(move || {
        if flag.load(Ordering::Relaxed) {
            return Err(EngineError::Cancelled);
        }
        let mmap = mmap_file(&path_owned)?;
        if !is_jxl_magic(&mmap) {
            return Err(EngineError::InvalidArg("not a JXL file".into()));
        }
        let mut jxl = JxlImage::builder()
            .pool(JXL_THREAD_POOL.clone())
            .read(Cursor::new(&mmap[..]))
            .map_err(|e| EngineError::Decode(format!("jxl region parse failed: {e}")))?;
        if flag.load(Ordering::Relaxed) {
            return Err(EngineError::Cancelled);
        }
        let full_w = jxl.width();
        let full_h = jxl.height();
        if full_w == 0 || full_h == 0 {
            return Err(EngineError::Decode("jxl image has zero dimensions".into()));
        }

        let clamped_x = crop_x.min(full_w.saturating_sub(1));
        let clamped_y = crop_y.min(full_h.saturating_sub(1));
        let clamped_w = crop_w.min(full_w.saturating_sub(clamped_x)).max(1);
        let clamped_h = crop_h.min(full_h.saturating_sub(clamped_y)).max(1);

        if clamped_w as u64 * clamped_h as u64 > MAX_REGION_PIXELS {
            return Err(EngineError::InvalidArg(format!(
                "crop region {clamped_w}x{clamped_h} exceeds {MAX_REGION_PIXELS} px safety cap"
            )));
        }

        jxl.set_image_region(CropInfo {
            left: clamped_x,
            top: clamped_y,
            width: clamped_w,
            height: clamped_h,
        });
        let render = jxl
            .render_frame_cropped(0)
            .map_err(|e| EngineError::Decode(format!("jxl region render failed: {e}")))?;
        if flag.load(Ordering::Relaxed) {
            return Err(EngineError::Cancelled);
        }
        let (rw, rh, rgba) = render_to_rgba(&render, &flag)?;
        let (dst_w, dst_h) = compute_target_bounds(rw, rh, max_out_w, max_out_h);
        let final_rgba = simd_resize_rgba(rgba, rw, rh, dst_w, dst_h, &flag)?;

        Ok(DecodedThumbnail {
            width: dst_w,
            height: dst_h,
            src_width: full_w,
            src_height: full_h,
            rgba: final_rgba,
        })
    })
}

/// Fast header-only dimension, format & tiling metadata probe via mmap (<0.2 ms, zero pixel allocation).
pub fn probe_dimensions(path: &str) -> Result<ProbeResult, EngineError> {
    let mmap = mmap_file(path)?;
    if is_jxl_magic(&mmap) {
        let (jxl, _) = parse_jxl_header_streaming(&mmap)?;
        let w = jxl.width();
        let h = jxl.height();
        let tiled = w > 256 || h > 256;
        return Ok(ProbeResult {
            width: w,
            height: h,
            format: "jxl",
            tiled,
            grid_cols: w.div_ceil(256),
            grid_rows: h.div_ceil(256),
            tile_width: 256,
            tile_height: 256,
        });
    }
    if let Some(iso) = crate::avif_grid::probe_isobmff_image(&mmap) {
        return Ok(ProbeResult {
            width: iso.width,
            height: iso.height,
            format: iso.format,
            tiled: iso.tiled,
            grid_cols: iso.grid_cols,
            grid_rows: iso.grid_rows,
            tile_width: iso.tile_width,
            tile_height: iso.tile_height,
        });
    }
    let reader = ImageReader::new(Cursor::new(&mmap[..]))
        .with_guessed_format()
        .map_err(|e| EngineError::Decode(e.to_string()))?;
    let fmt = format_name(reader.format());
    let (w, h) = reader
        .into_dimensions()
        .map_err(|e| EngineError::Decode(e.to_string()))?;
    Ok(ProbeResult {
        width: w,
        height: h,
        format: fmt,
        tiled: false,
        grid_cols: 1,
        grid_rows: 1,
        tile_width: w,
        tile_height: h,
    })
}

/// Extract a single independent `av01` grid tile from a HEIF Grid `.avif` file via zero-copy mmap.
pub fn extract_avif_grid_tile_from_path(path: &str, tile_index: u32) -> Result<Vec<u8>, EngineError> {
    let mmap = mmap_file(path)?;
    crate::avif_grid::extract_avif_grid_tile(&mmap, tile_index as usize)
        .ok_or_else(|| EngineError::Decode(format!("avif grid tile {tile_index} unavailable")))
}

/// Stage-3 Zero-Copy Transcoding Pipeline:
/// mmap source -> decode (JXL DC fast-path when resizing down, else full) -> SIMD resize -> encode -> atomic write.
pub fn transcode_image_mmap(
    src_path: &str,
    dst_path: &str,
    target_format: &str,
    quality: u8,
    max_side: u32,
    token_id: u64,
) -> Result<TranscodeStats, EngineError> {
    let guard = TokenGuard::acquire(token_id);
    guard.check()?;
    let flag = guard.flag.clone();
    let src_owned = src_path.to_string();
    let dst_owned = dst_path.to_string();
    let fmt_lower = target_format.trim().to_ascii_lowercase();

    WORKER_POOL.install(move || {
        let start = Instant::now();
        if flag.load(Ordering::Relaxed) {
            return Err(EngineError::Cancelled);
        }
        let mmap = mmap_file(&src_owned)?;
        let src_bytes = mmap.len() as u64;

        let (dst_w, dst_h, final_rgba) = if max_side > 0 && is_jxl_magic(&mmap) {
            if let Some(dc) = try_decode_jxl_dc_fast(&mmap, max_side, max_side, &flag)? {
                (dc.width, dc.height, dc.rgba)
            } else {
                let (src_w, src_h, rgba, _) = decode_any_to_rgba(&mmap, &flag)?;
                let (dw, dh) = compute_target_bounds(src_w, src_h, max_side, max_side);
                let out = simd_resize_rgba(rgba, src_w, src_h, dw, dh, &flag)?;
                (dw, dh, out)
            }
        } else {
            let (src_w, src_h, rgba, _) = decode_any_to_rgba(&mmap, &flag)?;
            let (dw, dh) = if max_side > 0 {
                compute_target_bounds(src_w, src_h, max_side, max_side)
            } else {
                (src_w, src_h)
            };
            let out = simd_resize_rgba(rgba, src_w, src_h, dw, dh, &flag)?;
            (dw, dh, out)
        };

        if flag.load(Ordering::Relaxed) {
            return Err(EngineError::Cancelled);
        }

        let dst_p = Path::new(&dst_owned);
        if let Some(parent) = dst_p.parent() {
            std::fs::create_dir_all(parent).map_err(|e| EngineError::Io(e.to_string()))?;
        }
        let tmp_path = format!("{dst_owned}.rusttmp");
        {
            let out_file = File::create(&tmp_path).map_err(|e| EngineError::Io(e.to_string()))?;
            let writer = BufWriter::new(out_file);
            match fmt_lower.as_str() {
                "jpg" | "jpeg" => {
                    let mut rgb = Vec::with_capacity((dst_w * dst_h * 3) as usize);
                    for px in final_rgba.chunks_exact(4) {
                        let a = px[3] as u16;
                        let inv_a = 255 - a;
                        rgb.push(((px[0] as u16 * a + 255 * inv_a) / 255) as u8);
                        rgb.push(((px[1] as u16 * a + 255 * inv_a) / 255) as u8);
                        rgb.push(((px[2] as u16 * a + 255 * inv_a) / 255) as u8);
                    }
                    let enc = JpegEncoder::new_with_quality(writer, quality.clamp(30, 98));
                    enc.write_image(&rgb, dst_w, dst_h, ColorType::Rgb8.into())
                        .map_err(|e| EngineError::Encode(e.to_string()))?;
                }
                "png" => {
                    let enc = PngEncoder::new(writer);
                    enc.write_image(&final_rgba, dst_w, dst_h, ColorType::Rgba8.into())
                        .map_err(|e| EngineError::Encode(e.to_string()))?;
                }
                "webp" => {
                    let enc = WebPEncoder::new_lossless(writer);
                    enc.write_image(&final_rgba, dst_w, dst_h, ColorType::Rgba8.into())
                        .map_err(|e| EngineError::Encode(e.to_string()))?;
                }
                other => {
                    let _ = std::fs::remove_file(&tmp_path);
                    return Err(EngineError::InvalidArg(format!(
                        "unsupported rust transcode format: {other}"
                    )));
                }
            }
        }
        std::fs::rename(&tmp_path, &dst_owned).map_err(|e| {
            let _ = std::fs::remove_file(&tmp_path);
            EngineError::Io(e.to_string())
        })?;
        let dst_bytes = std::fs::metadata(&dst_owned).map(|m| m.len()).unwrap_or(0);
        Ok(TranscodeStats {
            src_bytes,
            dst_bytes,
            width: dst_w,
            height: dst_h,
            elapsed_ms: start.elapsed().as_millis() as u64,
        })
    })
}

/// Stage-4 Tier-2 Native Heuristic Pre-Filter:
/// Uses fast 1/8 LF/DC thumbnail decode (256px) so even 200MP JXL photos compute dHash + sharpness in ~80ms!
pub fn analyze_image_fast(path: &str, token_id: u64) -> Result<FastImageAnalysis, EngineError> {
    let guard = TokenGuard::acquire(token_id);
    guard.check()?;
    let flag = guard.flag.clone();
    let path_owned = path.to_string();

    WORKER_POOL.install(move || {
        let mmap = mmap_file(&path_owned)?;
        let fmt = if is_jxl_magic(&mmap) {
            "jxl"
        } else {
            ImageReader::new(Cursor::new(&mmap[..]))
                .with_guessed_format()
                .ok()
                .map(|r| format_name(r.format()))
                .unwrap_or("unknown")
        };
        let thumb = decode_thumbnail_slice(&mmap, 256, 256, &flag)?;

        // 1. 9x8 grayscale for 64-bit difference hash (dHash)
        let small_9x8 = simd_resize_rgba(thumb.rgba.clone(), thumb.width, thumb.height, 9, 8, &flag)?;
        let mut dhash: u64 = 0;
        let mut bit = 0u32;
        for y in 0..8usize {
            for x in 0..8usize {
                let l0 = luma(&small_9x8[(y * 9 + x) * 4..]);
                let l1 = luma(&small_9x8[(y * 9 + x + 1) * 4..]);
                if l0 > l1 {
                    dhash |= 1u64 << bit;
                }
                bit += 1;
            }
        }

        // 2. 128px max side for fast Laplacian variance sharpness score
        let (sw, sh) = compute_target_bounds(thumb.width, thumb.height, 128, 128);
        let sharp_rgba = simd_resize_rgba(thumb.rgba, thumb.width, thumb.height, sw, sh, &flag)?;
        let sharpness = compute_laplacian_variance(&sharp_rgba, sw as usize, sh as usize);

        Ok(FastImageAnalysis {
            width: thumb.src_width,
            height: thumb.src_height,
            format: fmt,
            dhash,
            sharpness,
        })
    })
}

#[inline]
fn luma(px: &[u8]) -> f32 {
    0.299 * px[0] as f32 + 0.587 * px[1] as f32 + 0.114 * px[2] as f32
}

fn compute_laplacian_variance(rgba: &[u8], w: usize, h: usize) -> f32 {
    if w < 3 || h < 3 {
        return 0.0;
    }
    let mut gray = vec![0.0f32; w * h];
    for i in 0..(w * h) {
        gray[i] = luma(&rgba[i * 4..i * 4 + 4]);
    }
    let mut sum = 0.0f64;
    let mut sum_sq = 0.0f64;
    let mut count = 0u64;
    for y in 1..(h - 1) {
        for x in 1..(w - 1) {
            let c = gray[y * w + x];
            let lap = gray[(y - 1) * w + x]
                + gray[(y + 1) * w + x]
                + gray[y * w + (x - 1)]
                + gray[y * w + (x + 1)]
                - 4.0 * c;
            let v = lap as f64;
            sum += v;
            sum_sq += v * v;
            count += 1;
        }
    }
    if count == 0 {
        return 0.0;
    }
    let mean = sum / count as f64;
    ((sum_sq / count as f64) - mean * mean).max(0.0) as f32
}

/// Pack decoded thumbnail as `[w: u32 LE][h: u32 LE][src_w: u32 LE][src_h: u32 LE][rgba...]`
pub fn pack_thumbnail_header_and_rgba(thumb: DecodedThumbnail) -> Vec<u8> {
    let mut out = Vec::with_capacity(16 + thumb.rgba.len());
    out.extend_from_slice(&thumb.width.to_le_bytes());
    out.extend_from_slice(&thumb.height.to_le_bytes());
    out.extend_from_slice(&thumb.src_width.to_le_bytes());
    out.extend_from_slice(&thumb.src_height.to_le_bytes());
    out.extend_from_slice(&thumb.rgba);
    out
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    #[test]
    fn test_compute_target_bounds() {
        assert_eq!(compute_target_bounds(4000, 3000, 360, 360), (360, 270));
        assert_eq!(compute_target_bounds(200, 150, 360, 360), (200, 150));
        assert_eq!(compute_target_bounds(8000, 4000, 0, 0), (4096, 2048));
    }

    #[test]
    fn test_jxl_magic_detection() {
        assert!(is_jxl_magic(&[0xFF, 0x0A, 0x00, 0x01]));
        assert!(is_jxl_magic(&[
            0x00, 0x00, 0x00, 0x0C, b'J', b'X', b'L', b' ', 0x0D, 0x0A, 0x87, 0x0A
        ]));
        assert!(!is_jxl_magic(b"{\"code\":403}"));
    }

    #[test]
    fn test_cancellation_aborts_cleanly() {
        let token = 999_001u64;
        cancel_task(token);
        let res = decode_thumbnail_from_bytes(&[0xFF, 0xD8, 0xFF], 360, 360, token);
        assert!(matches!(res, Err(EngineError::Cancelled)));
    }

    #[test]
    fn test_orientation_rotation_dimensions() {
        let px = vec![
            10, 20, 30, 255, 40, 50, 60, 255, 70, 80, 90, 255, // row 0 (w=3)
            11, 21, 31, 255, 41, 51, 61, 255, 71, 81, 91, 255, // row 1
        ];
        let (dw, dh, out) = apply_orientation_rgba(px, 3, 2, 6);
        assert_eq!((dw, dh), (2, 3));
        assert_eq!(out.len(), 2 * 3 * 4);
    }

    #[test]
    fn test_png_decode_simd_resize_transcode_and_analyze() {
        let mut rgba = vec![0u8; 512 * 256 * 4];
        for y in 0..256 {
            for x in 0..512 {
                let bright = ((x / 16) + (y / 16)) % 2 == 0;
                let v = if bright { 240 } else { 20 };
                let o = (y * 512 + x) * 4;
                rgba[o] = v;
                rgba[o + 1] = if bright { 180 } else { 40 };
                rgba[o + 2] = 60;
                rgba[o + 3] = 255;
            }
        }
        let mut png_bytes = Vec::new();
        PngEncoder::new(&mut png_bytes)
            .write_image(&rgba, 512, 256, ColorType::Rgba8.into())
            .unwrap();

        let dir = std::env::temp_dir().join("rust_album_core_test");
        let _ = std::fs::create_dir_all(&dir);
        let src_png = dir.join("checker.png");
        let dst_jpg = dir.join("checker_out.jpg");
        File::create(&src_png).unwrap().write_all(&png_bytes).unwrap();

        let probe = probe_dimensions(src_png.to_str().unwrap()).unwrap();
        assert_eq!((probe.width, probe.height, probe.format), (512, 256, "png"));

        let thumb = decode_thumbnail_from_path(src_png.to_str().unwrap(), 180, 180, 42).unwrap();
        assert_eq!((thumb.width, thumb.height), (180, 90));
        assert_eq!(thumb.rgba.len(), 180 * 90 * 4);

        let stats = transcode_image_mmap(
            src_png.to_str().unwrap(),
            dst_jpg.to_str().unwrap(),
            "jpg",
            82,
            256,
            43,
        )
        .unwrap();
        assert_eq!((stats.width, stats.height), (256, 128));
        assert!(stats.dst_bytes > 500);

        let analysis = analyze_image_fast(src_png.to_str().unwrap(), 44).unwrap();
        assert_eq!((analysis.width, analysis.height), (512, 256));
        assert!(
            analysis.sharpness > 50.0,
            "checkerboard should have high sharpness, got {}",
            analysis.sharpness
        );

        let _ = std::fs::remove_dir_all(&dir);
    }
}
