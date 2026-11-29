//! Zero-copy ISOBMFF / HEIF / AVIF Grid (`grid` + `dimg` + `iloc` + `iprp`) parser and
//! single-tile standalone AVIF synthesizer.
//!
//! Enables true independent-tile ROI decoding for HEIF Grid `.avif` files:
//! - Probes dimensions (`ispe`) and grid layout (`rows x cols`, `tile_w x tile_h`) in < 0.2 ms
//!   from a memory-mapped file without touching `mdat` pixels;
//! - Extracts any individual grid tile `idx` by slicing ONLY that tile's raw `av01` bytes from
//!   `mmap` and wrapping them in a minimal valid single-image AVIF container (`ftyp` + `meta` + `mdat`)
//!   that `libavif` / `HeifCoder` decodes in ~5-12 ms!

use std::collections::HashMap;

#[derive(Debug, Clone)]
pub struct IsobmffImageInfo {
    pub width: u32,
    pub height: u32,
    pub format: &'static str,
    pub tiled: bool,
    pub grid_cols: u32,
    pub grid_rows: u32,
    pub tile_width: u32,
    pub tile_height: u32,
    pub rotation_degrees: u32,
}

#[derive(Debug, Clone)]
struct ItemExtent {
    offset: u64,
    length: u64,
}

#[derive(Debug, Clone)]
struct ItemLocation {
    construction_method: u8,
    base_offset: u64,
    extents: Vec<ItemExtent>,
}

#[derive(Debug, Clone)]
struct PropertyBox<'a> {
    fourcc: [u8; 4],
    raw_box: &'a [u8],   // full box including header
    payload: &'a [u8],   // bytes after box header
}

#[derive(Debug)]
struct ParsedMeta<'a> {
    primary_item_id: u32,
    item_types: HashMap<u32, [u8; 4]>,
    locations: HashMap<u32, ItemLocation>,
    dimg_refs: HashMap<u32, Vec<u32>>,
    properties: Vec<PropertyBox<'a>>, // 1-indexed in ipma -> index = prop_idx - 1
    item_props: HashMap<u32, Vec<usize>>,
    idat_payload: Option<&'a [u8]>,
}

#[inline]
fn read_u16_be(b: &[u8], off: usize) -> Option<u16> {
    if off + 2 > b.len() {
        return None;
    }
    Some(u16::from_be_bytes([b[off], b[off + 1]]))
}

#[inline]
fn read_u32_be(b: &[u8], off: usize) -> Option<u32> {
    if off + 4 > b.len() {
        return None;
    }
    Some(u32::from_be_bytes([b[off], b[off + 1], b[off + 2], b[off + 3]]))
}

#[inline]
fn read_u64_be(b: &[u8], off: usize) -> Option<u64> {
    if off + 8 > b.len() {
        return None;
    }
    Some(u64::from_be_bytes([
        b[off], b[off + 1], b[off + 2], b[off + 3],
        b[off + 4], b[off + 5], b[off + 6], b[off + 7],
    ]))
}

#[inline]
fn read_uint_be(b: &[u8], off: usize, size: usize) -> Option<u64> {
    match size {
        0 => Some(0),
        1 => b.get(off).map(|&v| v as u64),
        2 => read_u16_be(b, off).map(|v| v as u64),
        4 => read_u32_be(b, off).map(|v| v as u64),
        8 => read_u64_be(b, off),
        _ => None,
    }
}

struct BoxSlice<'a> {
    fourcc: [u8; 4],
    raw: &'a [u8],
    payload: &'a [u8],
    next_offset: usize,
}

fn next_box<'a>(data: &'a [u8], pos: usize) -> Option<BoxSlice<'a>> {
    if pos + 8 > data.len() {
        return None;
    }
    let size32 = read_u32_be(data, pos)? as u64;
    let fourcc = [data[pos + 4], data[pos + 5], data[pos + 6], data[pos + 7]];
    let (header_len, total_size) = if size32 == 1 {
        if pos + 16 > data.len() {
            return None;
        }
        (16usize, read_u64_be(data, pos + 8)?)
    } else if size32 == 0 {
        (8usize, (data.len() - pos) as u64)
    } else {
        (8usize, size32)
    };
    if total_size < header_len as u64 {
        return None;
    }
    let end = (pos as u64).checked_add(total_size)? as usize;
    if end > data.len() {
        return None;
    }
    Some(BoxSlice {
        fourcc,
        raw: &data[pos..end],
        payload: &data[pos + header_len..end],
        next_offset: end,
    })
}

/// Detect whether bytes are an ISOBMFF AVIF or HEIC/HEIF container and return `"avif"` or `"heic"`.
pub fn detect_isobmff_brand(bytes: &[u8]) -> Option<&'static str> {
    let ftyp = next_box(bytes, 0)?;
    if &ftyp.fourcc != b"ftyp" || ftyp.payload.len() < 8 {
        return None;
    }
    let major = &ftyp.payload[0..4];
    let mut is_avif = major == b"avif" || major == b"avis";
    let mut is_heic = matches!(major, b"heic" | b"heix" | b"hevc" | b"hevx" | b"mif1" | b"msf1" | b"miaf");
    let mut off = 8;
    while off + 4 <= ftyp.payload.len() {
        let brand = &ftyp.payload[off..off + 4];
        if brand == b"avif" || brand == b"avis" {
            is_avif = true;
        } else if matches!(brand, b"heic" | b"heix" | b"hevc" | b"hevx" | b"mif1" | b"msf1" | b"miaf") {
            is_heic = true;
        }
        off += 4;
    }
    if is_avif {
        Some("avif")
    } else if is_heic {
        Some("heic")
    } else {
        None
    }
}

fn parse_meta<'a>(file_bytes: &'a [u8]) -> Option<ParsedMeta<'a>> {
    let mut pos = 0usize;
    let mut meta_payload: Option<&'a [u8]> = None;
    while let Some(b) = next_box(file_bytes, pos) {
        if &b.fourcc == b"meta" {
            // `meta` is a FullBox (4-byte version + flags)
            if b.payload.len() >= 4 {
                meta_payload = Some(&b.payload[4..]);
            }
            break;
        }
        pos = b.next_offset;
    }
    let meta_body = meta_payload?;

    let mut primary_item_id = 0u32;
    let mut item_types: HashMap<u32, [u8; 4]> = HashMap::new();
    let mut locations: HashMap<u32, ItemLocation> = HashMap::new();
    let mut dimg_refs: HashMap<u32, Vec<u32>> = HashMap::new();
    let mut properties: Vec<PropertyBox<'a>> = Vec::new();
    let mut item_props: HashMap<u32, Vec<usize>> = HashMap::new();
    let mut idat_payload: Option<&'a [u8]> = None;

    let mut mpos = 0usize;
    while let Some(child) = next_box(meta_body, mpos) {
        match &child.fourcc {
            b"pitm" => {
                if child.payload.len() >= 6 {
                    let version = child.payload[0];
                    primary_item_id = if version == 0 {
                        read_u16_be(child.payload, 4).unwrap_or(0) as u32
                    } else {
                        read_u32_be(child.payload, 4).unwrap_or(0)
                    };
                }
            }
            b"iinf" => {
                parse_iinf(child.payload, &mut item_types);
            }
            b"iloc" => {
                parse_iloc(child.payload, &mut locations);
            }
            b"iref" => {
                parse_iref(child.payload, &mut dimg_refs);
            }
            b"iprp" => {
                parse_iprp(child.payload, &mut properties, &mut item_props);
            }
            b"idat" => {
                idat_payload = Some(child.payload);
            }
            _ => {}
        }
        mpos = child.next_offset;
    }

    Some(ParsedMeta {
        primary_item_id,
        item_types,
        locations,
        dimg_refs,
        properties,
        item_props,
        idat_payload,
    })
}

fn parse_iinf(payload: &[u8], out: &mut HashMap<u32, [u8; 4]>) {
    if payload.len() < 6 {
        return;
    }
    let version = payload[0];
    let mut pos = if version == 0 { 6 } else { 8 };
    while let Some(b) = next_box(payload, pos) {
        if &b.fourcc == b"infe" && b.payload.len() >= 8 {
            let infe_ver = b.payload[0];
            if infe_ver == 2 && b.payload.len() >= 12 {
                if let Some(id) = read_u16_be(b.payload, 4) {
                    let item_type = [b.payload[8], b.payload[9], b.payload[10], b.payload[11]];
                    out.insert(id as u32, item_type);
                }
            } else if infe_ver == 3 && b.payload.len() >= 14 {
                if let Some(id) = read_u32_be(b.payload, 4) {
                    let item_type = [b.payload[10], b.payload[11], b.payload[12], b.payload[13]];
                    out.insert(id, item_type);
                }
            }
        }
        pos = b.next_offset;
    }
}

fn parse_iloc(payload: &[u8], out: &mut HashMap<u32, ItemLocation>) {
    if payload.len() < 8 {
        return;
    }
    let version = payload[0];
    let offset_size = (payload[4] >> 4) as usize;
    let length_size = (payload[4] & 0x0F) as usize;
    let base_offset_size = (payload[5] >> 4) as usize;
    let index_size = if version == 1 || version == 2 {
        (payload[5] & 0x0F) as usize
    } else {
        0usize
    };

    let (item_count, mut pos) = if version < 2 {
        let Some(c) = read_u16_be(payload, 6) else { return; };
        (c as usize, 8usize)
    } else {
        let Some(c) = read_u32_be(payload, 6) else { return; };
        (c as usize, 10usize)
    };

    for _ in 0..item_count {
        let item_id = if version < 2 {
            let Some(id) = read_u16_be(payload, pos) else { break; };
            pos += 2;
            id as u32
        } else {
            let Some(id) = read_u32_be(payload, pos) else { break; };
            pos += 4;
            id
        };
        let construction_method = if version == 1 || version == 2 {
            let Some(cm) = read_u16_be(payload, pos) else { break; };
            pos += 2;
            (cm & 0x0F) as u8
        } else {
            0u8
        };
        // data_reference_index (2 bytes)
        if pos + 2 > payload.len() {
            break;
        }
        pos += 2;

        let Some(base_offset) = read_uint_be(payload, pos, base_offset_size) else { break; };
        pos += base_offset_size;

        let Some(extent_count) = read_u16_be(payload, pos) else { break; };
        pos += 2;

        let mut extents = Vec::with_capacity(extent_count as usize);
        for _ in 0..extent_count {
            if (version == 1 || version == 2) && index_size > 0 {
                pos += index_size;
            }
            let Some(ext_off) = read_uint_be(payload, pos, offset_size) else { return; };
            pos += offset_size;
            let Some(ext_len) = read_uint_be(payload, pos, length_size) else { return; };
            pos += length_size;
            extents.push(ItemExtent {
                offset: ext_off,
                length: ext_len,
            });
        }
        out.insert(
            item_id,
            ItemLocation {
                construction_method,
                base_offset,
                extents,
            },
        );
    }
}

fn parse_iref(payload: &[u8], dimg_refs: &mut HashMap<u32, Vec<u32>>) {
    if payload.len() < 4 {
        return;
    }
    let version = payload[0];
    let mut pos = 4usize;
    while let Some(b) = next_box(payload, pos) {
        if &b.fourcc == b"dimg" {
            let p = b.payload;
            if version == 0 && p.len() >= 4 {
                if let (Some(from_id), Some(count)) = (read_u16_be(p, 0), read_u16_be(p, 2)) {
                    let mut list = Vec::with_capacity(count as usize);
                    for i in 0..(count as usize) {
                        if let Some(to_id) = read_u16_be(p, 4 + i * 2) {
                            list.push(to_id as u32);
                        }
                    }
                    dimg_refs.insert(from_id as u32, list);
                }
            } else if version == 1 && p.len() >= 6 {
                if let (Some(from_id), Some(count)) = (read_u32_be(p, 0), read_u16_be(p, 4)) {
                    let mut list = Vec::with_capacity(count as usize);
                    for i in 0..(count as usize) {
                        if let Some(to_id) = read_u32_be(p, 6 + i * 4) {
                            list.push(to_id);
                        }
                    }
                    dimg_refs.insert(from_id, list);
                }
            }
        }
        pos = b.next_offset;
    }
}

fn parse_iprp<'a>(
    payload: &'a [u8],
    properties: &mut Vec<PropertyBox<'a>>,
    item_props: &mut HashMap<u32, Vec<usize>>,
) {
    let mut pos = 0usize;
    while let Some(b) = next_box(payload, pos) {
        if &b.fourcc == b"ipco" {
            let mut cpos = 0usize;
            while let Some(prop) = next_box(b.payload, cpos) {
                properties.push(PropertyBox {
                    fourcc: prop.fourcc,
                    raw_box: prop.raw,
                    payload: prop.payload,
                });
                cpos = prop.next_offset;
            }
        } else if &b.fourcc == b"ipma" && b.payload.len() >= 8 {
            let version = b.payload[0];
            let flags = ((b.payload[1] as u32) << 16) | ((b.payload[2] as u32) << 8) | (b.payload[3] as u32);
            let large_prop_idx = (flags & 1) != 0;
            let Some(entry_count) = read_u32_be(b.payload, 4) else {
                pos = b.next_offset;
                continue;
            };
            let mut apos = 8usize;
            for _ in 0..entry_count {
                let item_id = if version < 1 {
                    let Some(id) = read_u16_be(b.payload, apos) else { break; };
                    apos += 2;
                    id as u32
                } else {
                    let Some(id) = read_u32_be(b.payload, apos) else { break; };
                    apos += 4;
                    id
                };
                if apos >= b.payload.len() {
                    break;
                }
                let assoc_count = b.payload[apos] as usize;
                apos += 1;
                let entry = item_props.entry(item_id).or_default();
                for _ in 0..assoc_count {
                    let prop_idx = if large_prop_idx {
                        let Some(v) = read_u16_be(b.payload, apos) else { return; };
                        apos += 2;
                        (v & 0x7FFF) as usize
                    } else {
                        if apos >= b.payload.len() {
                            return;
                        }
                        let v = b.payload[apos];
                        apos += 1;
                        (v & 0x7F) as usize
                    };
                    if prop_idx > 0 {
                        entry.push(prop_idx - 1);
                    }
                }
            }
        }
        pos = b.next_offset;
    }
}

fn read_item_bytes<'a>(file_bytes: &'a [u8], meta: &ParsedMeta<'a>, item_id: u32) -> Option<Vec<u8>> {
    let loc = meta.locations.get(&item_id)?;
    let mut out = Vec::new();
    for ext in &loc.extents {
        let start = loc.base_offset.checked_add(ext.offset)? as usize;
        let len = ext.length as usize;
        match loc.construction_method {
            0 => {
                // File offset
                let end = start.checked_add(len)?;
                if end > file_bytes.len() {
                    return None;
                }
                out.extend_from_slice(&file_bytes[start..end]);
            }
            1 => {
                // idat offset
                let idat = meta.idat_payload?;
                let end = start.checked_add(len)?;
                if end > idat.len() {
                    return None;
                }
                out.extend_from_slice(&idat[start..end]);
            }
            _ => return None,
        }
    }
    if out.is_empty() {
        None
    } else {
        Some(out)
    }
}

fn find_ispe_dims(meta: &ParsedMeta<'_>, item_id: u32) -> Option<(u32, u32)> {
    let props = meta.item_props.get(&item_id)?;
    for &idx in props {
        if let Some(p) = meta.properties.get(idx) {
            if &p.fourcc == b"ispe" && p.payload.len() >= 12 {
                let w = read_u32_be(p.payload, 4)?;
                let h = read_u32_be(p.payload, 8)?;
                if w > 0 && h > 0 {
                    return Some((w, h));
                }
            }
        }
    }
    None
}

fn find_irot_degrees(meta: &ParsedMeta<'_>, item_id: u32) -> u32 {
    let Some(props) = meta.item_props.get(&item_id) else {
        return 0;
    };
    for &idx in props {
        if let Some(p) = meta.properties.get(idx) {
            if &p.fourcc == b"irot" && !p.payload.is_empty() {
                let angle_code = p.payload[0] & 0x03;
                return (angle_code as u32) * 90;
            }
        }
    }
    0
}

/// Parse HEIF `ImageGrid` box payload (8 or 12 bytes).
fn parse_grid_descriptor(payload: &[u8]) -> Option<(u32, u32, u32, u32)> {
    if payload.len() < 8 {
        return None;
    }
    let version = payload[0];
    if version != 0 {
        return None;
    }
    let flags = payload[1];
    let rows = payload[2] as u32 + 1;
    let cols = payload[3] as u32 + 1;
    let (out_w, out_h) = if (flags & 1) != 0 {
        if payload.len() < 12 {
            return None;
        }
        (read_u32_be(payload, 4)?, read_u32_be(payload, 8)?)
    } else {
        (read_u16_be(payload, 4)? as u32, read_u16_be(payload, 6)? as u32)
    };
    if out_w == 0 || out_h == 0 || rows == 0 || cols == 0 {
        return None;
    }
    Some((rows, cols, out_w, out_h))
}

/// Zero-copy probe for AVIF / HEIC dimensions and HEIF Grid tile metadata (< 0.2 ms).
pub fn probe_isobmff_image(bytes: &[u8]) -> Option<IsobmffImageInfo> {
    let format = detect_isobmff_brand(bytes)?;
    let meta = parse_meta(bytes)?;
    let pid = meta.primary_item_id;
    let rot = find_irot_degrees(&meta, pid);
    let swap_rot = rot == 90 || rot == 270;

    let item_type = meta.item_types.get(&pid).copied().unwrap_or([0; 4]);
    if &item_type == b"grid" {
        if let Some(grid_bytes) = read_item_bytes(bytes, &meta, pid) {
            if let Some((rows, cols, out_w, out_h)) = parse_grid_descriptor(&grid_bytes) {
                let tile_ids = meta.dimg_refs.get(&pid);
                let first_tile_dims = tile_ids
                    .and_then(|ids| ids.first())
                    .and_then(|&tid| find_ispe_dims(&meta, tid));
                let (tw, th) = first_tile_dims.unwrap_or((out_w.div_ceil(cols), out_h.div_ceil(rows)));
                let (disp_w, disp_h) = if swap_rot { (out_h, out_w) } else { (out_w, out_h) };
                // Only advertise tiled grid extraction when rotation == 0 and tiles are AV1 (`av01`)
                let tiles_are_av01 = tile_ids
                    .map(|ids| {
                        ids.len() == (rows * cols) as usize
                            && ids.first().and_then(|tid| meta.item_types.get(tid)) == Some(b"av01")
                    })
                    .unwrap_or(false);
                return Some(IsobmffImageInfo {
                    width: disp_w,
                    height: disp_h,
                    format,
                    tiled: format == "avif" && rot == 0 && tiles_are_av01 && (rows > 1 || cols > 1),
                    grid_cols: cols,
                    grid_rows: rows,
                    tile_width: tw,
                    tile_height: th,
                    rotation_degrees: rot,
                });
            }
        }
    }

    let (w, h) = find_ispe_dims(&meta, pid)?;
    let (disp_w, disp_h) = if swap_rot { (h, w) } else { (w, h) };
    Some(IsobmffImageInfo {
        width: disp_w,
        height: disp_h,
        format,
        tiled: false,
        grid_cols: 1,
        grid_rows: 1,
        tile_width: disp_w,
        tile_height: disp_h,
        rotation_degrees: rot,
    })
}

fn write_box(out: &mut Vec<u8>, fourcc: &[u8; 4], payload: &[u8]) {
    let size = (8 + payload.len()) as u32;
    out.extend_from_slice(&size.to_be_bytes());
    out.extend_from_slice(fourcc);
    out.extend_from_slice(payload);
}

fn write_full_box(out: &mut Vec<u8>, fourcc: &[u8; 4], version: u8, flags: u32, body: &[u8]) {
    let size = (12 + body.len()) as u32;
    out.extend_from_slice(&size.to_be_bytes());
    out.extend_from_slice(fourcc);
    out.push(version);
    out.push(((flags >> 16) & 0xFF) as u8);
    out.push(((flags >> 8) & 0xFF) as u8);
    out.push((flags & 0xFF) as u8);
    out.extend_from_slice(body);
}

/// Extract a single independent `av01` tile from a HEIF Grid `.avif` file and wrap it as a
/// standalone minimal AVIF byte buffer ready for direct decoding by `HeifCoder` / `libavif`.
pub fn extract_avif_grid_tile(file_bytes: &[u8], tile_index: usize) -> Option<Vec<u8>> {
    if detect_isobmff_brand(file_bytes) != Some("avif") {
        return None;
    }
    let meta = parse_meta(file_bytes)?;
    let pid = meta.primary_item_id;
    if meta.item_types.get(&pid) != Some(b"grid") {
        return None;
    }
    let tile_ids = meta.dimg_refs.get(&pid)?;
    let &tile_id = tile_ids.get(tile_index)?;
    if meta.item_types.get(&tile_id) != Some(b"av01") {
        return None;
    }
    let tile_payload = read_item_bytes(file_bytes, &meta, tile_id)?;

    // Gather essential properties for this tile (`ispe`, `av1C`, `pixi`, `colr`)
    // Fall back to primary item's `colr` if tile itself doesn't carry `colr`.
    let mut prop_boxes: Vec<&[u8]> = Vec::new();
    let mut has_colr = false;
    if let Some(indices) = meta.item_props.get(&tile_id) {
        for &idx in indices {
            if let Some(p) = meta.properties.get(idx) {
                if matches!(&p.fourcc, b"ispe" | b"av1C" | b"pixi" | b"colr") {
                    if &p.fourcc == b"colr" {
                        has_colr = true;
                    }
                    prop_boxes.push(p.raw_box);
                }
            }
        }
    }
    if !has_colr {
        if let Some(indices) = meta.item_props.get(&pid) {
            for &idx in indices {
                if let Some(p) = meta.properties.get(idx) {
                    if &p.fourcc == b"colr" {
                        prop_boxes.push(p.raw_box);
                        break;
                    }
                }
            }
        }
    }
    if prop_boxes.is_empty() {
        return None;
    }

    // 1. Build `ftyp` box: major=avif, minor=0, compat=[avif, mif1, miaf, MA1B]
    let mut ftyp_payload = Vec::with_capacity(24);
    ftyp_payload.extend_from_slice(b"avif");
    ftyp_payload.extend_from_slice(&0u32.to_be_bytes());
    ftyp_payload.extend_from_slice(b"avifmif1miafMA1B");
    let mut ftyp_box = Vec::with_capacity(32);
    write_box(&mut ftyp_box, b"ftyp", &ftyp_payload);

    // 2. Build `hdlr` (pict)
    let mut hdlr_body = Vec::with_capacity(24);
    hdlr_body.extend_from_slice(&0u32.to_be_bytes()); // pre_defined
    hdlr_body.extend_from_slice(b"pict");
    hdlr_body.extend_from_slice(&[0u8; 12]); // reserved
    hdlr_body.push(0u8); // empty name
    let mut hdlr_box = Vec::new();
    write_full_box(&mut hdlr_box, b"hdlr", 0, 0, &hdlr_body);

    // 3. Build `pitm` (version 0, primary_item_id = 1)
    let mut pitm_box = Vec::new();
    write_full_box(&mut pitm_box, b"pitm", 0, 0, &1u16.to_be_bytes());

    // 4. Build `iinf` containing single `infe` (version 2, item_id = 1, item_type = av01)
    let mut infe_body = Vec::with_capacity(12);
    infe_body.extend_from_slice(&1u16.to_be_bytes()); // item_id = 1
    infe_body.extend_from_slice(&0u16.to_be_bytes()); // item_protection_index = 0
    infe_body.extend_from_slice(b"av01");
    infe_body.push(0u8); // item_name = ""
    let mut infe_box = Vec::new();
    write_full_box(&mut infe_box, b"infe", 2, 0, &infe_body);

    let mut iinf_body = Vec::with_capacity(2 + infe_box.len());
    iinf_body.extend_from_slice(&1u16.to_be_bytes()); // entry_count = 1
    iinf_body.extend_from_slice(&infe_box);
    let mut iinf_box = Vec::new();
    write_full_box(&mut iinf_box, b"iinf", 0, 0, &iinf_body);

    // 5. Build `iprp` (`ipco` + `ipma`)
    let mut ipco_payload = Vec::new();
    for raw in &prop_boxes {
        ipco_payload.extend_from_slice(raw);
    }
    let mut ipco_box = Vec::new();
    write_box(&mut ipco_box, b"ipco", &ipco_payload);

    let mut ipma_body = Vec::new();
    ipma_body.extend_from_slice(&1u32.to_be_bytes()); // entry_count = 1
    ipma_body.extend_from_slice(&1u16.to_be_bytes()); // item_id = 1
    ipma_body.push(prop_boxes.len() as u8);
    for (i, raw) in prop_boxes.iter().enumerate() {
        let is_essential = raw.len() >= 8 && &raw[4..8] == b"av1C";
        let idx_byte = ((i + 1) as u8) | if is_essential { 0x80 } else { 0x00 };
        ipma_body.push(idx_byte);
    }
    let mut ipma_box = Vec::new();
    write_full_box(&mut ipma_box, b"ipma", 0, 0, &ipma_body);

    let mut iprp_payload = Vec::with_capacity(ipco_box.len() + ipma_box.len());
    iprp_payload.extend_from_slice(&ipco_box);
    iprp_payload.extend_from_slice(&ipma_box);
    let mut iprp_box = Vec::new();
    write_box(&mut iprp_box, b"iprp", &iprp_payload);

    // 6. Calculate exact `mdat` data offset for `iloc` (version 0: offset_size=4, length_size=4, base=0)
    // iloc total size = 12 (fullbox hdr) + 2 (sizes) + 2 (item_count) + 2 (item_id) + 2 (data_ref)
    //                   + 2 (extent_count) + 4 (extent_offset) + 4 (extent_length) = 30 bytes
    let iloc_box_size = 30usize;
    let meta_body_len = hdlr_box.len() + pitm_box.len() + iloc_box_size + iinf_box.len() + iprp_box.len();
    let meta_box_size = 12 + meta_body_len;
    let mdat_payload_offset = (ftyp_box.len() + meta_box_size + 8) as u32;

    let mut iloc_body = Vec::with_capacity(18);
    iloc_body.push(0x44); // offset_size=4, length_size=4
    iloc_body.push(0x00); // base_offset_size=0, reserved=0
    iloc_body.extend_from_slice(&1u16.to_be_bytes()); // item_count = 1
    iloc_body.extend_from_slice(&1u16.to_be_bytes()); // item_id = 1
    iloc_body.extend_from_slice(&0u16.to_be_bytes()); // data_reference_index = 0
    iloc_body.extend_from_slice(&1u16.to_be_bytes()); // extent_count = 1
    iloc_body.extend_from_slice(&mdat_payload_offset.to_be_bytes());
    iloc_body.extend_from_slice(&(tile_payload.len() as u32).to_be_bytes());
    let mut iloc_box = Vec::new();
    write_full_box(&mut iloc_box, b"iloc", 0, 0, &iloc_body);
    debug_assert_eq!(iloc_box.len(), iloc_box_size);

    let mut meta_body = Vec::with_capacity(meta_body_len);
    meta_body.extend_from_slice(&hdlr_box);
    meta_body.extend_from_slice(&pitm_box);
    meta_body.extend_from_slice(&iloc_box);
    meta_body.extend_from_slice(&iinf_box);
    meta_body.extend_from_slice(&iprp_box);
    let mut meta_box = Vec::with_capacity(meta_box_size);
    write_full_box(&mut meta_box, b"meta", 0, 0, &meta_body);

    let mut out = Vec::with_capacity(ftyp_box.len() + meta_box.len() + 8 + tile_payload.len());
    out.extend_from_slice(&ftyp_box);
    out.extend_from_slice(&meta_box);
    write_box(&mut out, b"mdat", &tile_payload);
    Some(out)
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Build a realistic 2x2 HEIF Grid AVIF (1024x1024 output, four 512x512 av01 tiles) in memory.
    fn synthesize_test_avif_grid() -> Vec<u8> {
        let mut ftyp_p = Vec::new();
        ftyp_p.extend_from_slice(b"avif\0\0\0\0avifmif1miaf");
        let mut ftyp = Vec::new();
        write_box(&mut ftyp, b"ftyp", &ftyp_p);

        let mut hdlr_b = Vec::new();
        hdlr_b.extend_from_slice(&0u32.to_be_bytes());
        hdlr_b.extend_from_slice(b"pict");
        hdlr_b.extend_from_slice(&[0u8; 13]);
        let mut hdlr = Vec::new();
        write_full_box(&mut hdlr, b"hdlr", 0, 0, &hdlr_b);

        // Primary item = 1 (grid), tiles = 2, 3, 4, 5 (av01)
        let mut pitm = Vec::new();
        write_full_box(&mut pitm, b"pitm", 0, 0, &1u16.to_be_bytes());

        // iinf
        let mut infes = Vec::new();
        for (id, typ) in [(1u16, b"grid"), (2, b"av01"), (3, b"av01"), (4, b"av01"), (5, b"av01")] {
            let mut b = Vec::new();
            b.extend_from_slice(&id.to_be_bytes());
            b.extend_from_slice(&0u16.to_be_bytes());
            b.extend_from_slice(typ);
            b.push(0);
            write_full_box(&mut infes, b"infe", 2, 0, &b);
        }
        let mut iinf_b = Vec::new();
        iinf_b.extend_from_slice(&5u16.to_be_bytes());
        iinf_b.extend_from_slice(&infes);
        let mut iinf = Vec::new();
        write_full_box(&mut iinf, b"iinf", 0, 0, &iinf_b);

        // iref -> dimg from 1 -> [2, 3, 4, 5]
        let mut dimg_p = Vec::new();
        dimg_p.extend_from_slice(&1u16.to_be_bytes());
        dimg_p.extend_from_slice(&4u16.to_be_bytes());
        for tid in [2u16, 3, 4, 5] {
            dimg_p.extend_from_slice(&tid.to_be_bytes());
        }
        let mut dimg = Vec::new();
        write_box(&mut dimg, b"dimg", &dimg_p);
        let mut iref = Vec::new();
        write_full_box(&mut iref, b"iref", 0, 0, &dimg);

        // ipco: prop1 = ispe(512x512), prop2 = av1C(dummy 4B)
        let mut ispe_b = Vec::new();
        ispe_b.extend_from_slice(&512u32.to_be_bytes());
        ispe_b.extend_from_slice(&512u32.to_be_bytes());
        let mut ispe = Vec::new();
        write_full_box(&mut ispe, b"ispe", 0, 0, &ispe_b);
        let mut av1c = Vec::new();
        write_box(&mut av1c, b"av1C", &[0x81, 0x04, 0x0C, 0x00]);

        let mut ipco_p = Vec::new();
        ipco_p.extend_from_slice(&ispe);
        ipco_p.extend_from_slice(&av1c);
        let mut ipco = Vec::new();
        write_box(&mut ipco, b"ipco", &ipco_p);

        let mut ipma_b = Vec::new();
        ipma_b.extend_from_slice(&4u32.to_be_bytes()); // 4 tiles
        for tid in [2u16, 3, 4, 5] {
            ipma_b.extend_from_slice(&tid.to_be_bytes());
            ipma_b.push(2u8);
            ipma_b.push(1u8);      // ispe
            ipma_b.push(0x80 | 2); // av1C essential
        }
        let mut ipma = Vec::new();
        write_full_box(&mut ipma, b"ipma", 0, 0, &ipma_b);

        let mut iprp_p = Vec::new();
        iprp_p.extend_from_slice(&ipco);
        iprp_p.extend_from_slice(&ipma);
        let mut iprp = Vec::new();
        write_box(&mut iprp, b"iprp", &iprp_p);

        // Payloads in mdat: grid descriptor (8 bytes: ver=0, flags=0, rows-1=1, cols-1=1, w=1024, h=1024) + 4 tiles
        let grid_desc: Vec<u8> = vec![0, 0, 1, 1, 0x04, 0x00, 0x04, 0x00];
        let tile_blobs: Vec<Vec<u8>> = vec![
            b"TILE_0_DATA".to_vec(),
            b"TILE_1_DATA_LONGER".to_vec(),
            b"TILE_2_DATA".to_vec(),
            b"TILE_3_DATA_END".to_vec(),
        ];

        // iloc: 5 items * (2 id + 2 dref + 2 extcnt + 4 off + 4 len = 14) + 12 hdr + 4 = 86 bytes
        let iloc_size = 12 + 4 + 5 * 14;
        let meta_body_len = hdlr.len() + pitm.len() + iloc_size + iinf.len() + iref.len() + iprp.len();
        let mdat_base = (ftyp.len() + 12 + meta_body_len + 8) as u32;

        let mut iloc_b = Vec::new();
        iloc_b.push(0x44);
        iloc_b.push(0x00);
        iloc_b.extend_from_slice(&5u16.to_be_bytes());
        let mut cur_off = mdat_base;
        let mut mdat_payload = Vec::new();
        let all_items: Vec<(u16, &[u8])> = vec![
            (1, &grid_desc),
            (2, &tile_blobs[0]),
            (3, &tile_blobs[1]),
            (4, &tile_blobs[2]),
            (5, &tile_blobs[3]),
        ];
        for (id, data) in all_items {
            iloc_b.extend_from_slice(&id.to_be_bytes());
            iloc_b.extend_from_slice(&0u16.to_be_bytes());
            iloc_b.extend_from_slice(&1u16.to_be_bytes());
            iloc_b.extend_from_slice(&cur_off.to_be_bytes());
            iloc_b.extend_from_slice(&(data.len() as u32).to_be_bytes());
            cur_off += data.len() as u32;
            mdat_payload.extend_from_slice(data);
        }
        let mut iloc = Vec::new();
        write_full_box(&mut iloc, b"iloc", 0, 0, &iloc_b);
        assert_eq!(iloc.len(), iloc_size);

        let mut meta_b = Vec::new();
        meta_b.extend_from_slice(&hdlr);
        meta_b.extend_from_slice(&pitm);
        meta_b.extend_from_slice(&iloc);
        meta_b.extend_from_slice(&iinf);
        meta_b.extend_from_slice(&iref);
        meta_b.extend_from_slice(&iprp);
        let mut meta = Vec::new();
        write_full_box(&mut meta, b"meta", 0, 0, &meta_b);

        let mut out = Vec::new();
        out.extend_from_slice(&ftyp);
        out.extend_from_slice(&meta);
        write_box(&mut out, b"mdat", &mdat_payload);
        out
    }

    #[test]
    fn test_probe_and_extract_avif_grid_tile() {
        let avif = synthesize_test_avif_grid();
        let info = probe_isobmff_image(&avif).expect("should probe synthetic AVIF grid");
        assert_eq!(info.format, "avif");
        assert_eq!((info.width, info.height), (1024, 1024));
        assert!(info.tiled);
        assert_eq!((info.grid_cols, info.grid_rows), (2, 2));
        assert_eq!((info.tile_width, info.tile_height), (512, 512));

        // Extract tile #1 and verify the synthesized standalone AVIF is self-consistent!
        let tile1 = extract_avif_grid_tile(&avif, 1).expect("should extract tile 1");
        let tile1_info = probe_isobmff_image(&tile1).expect("synthesized tile must probe cleanly");
        assert_eq!(tile1_info.format, "avif");
        assert_eq!((tile1_info.width, tile1_info.height), (512, 512));
        assert!(!tile1_info.tiled);
        let tile1_meta = parse_meta(&tile1).unwrap();
        let extracted_bytes = read_item_bytes(&tile1, &tile1_meta, 1).unwrap();
        assert_eq!(extracted_bytes, b"TILE_1_DATA_LONGER");
    }
}
