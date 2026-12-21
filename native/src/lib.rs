//! Native hot paths for the Los Pitufos client. No dependencies: the JNI entry points only
//! receive raw addresses of direct buffers owned by Java, so nothing is copied or allocated.
//!
//! Layouts (little endian), mirrored in `dev.pitufos.client.nativelib.Native`:
//!  * target record, 56 bytes: min xyz f64, max xyz f64, type i32, dye rgb i32
//!  * palette, 16 bytes per type: outline argb, fill argb, tracer argb, flags (1 = enabled, 2 = dye outline, 4 = dye fill, 8 = dye tracer)
//!  * params, f64 x 24: see `P_*`
//!  * line record, 11 words: x1 y1 z1 x2 y2 z2 nx ny nz width (f32), argb (u32)
//!  * quad record, 13 words: 4 vertices xyz (f32), argb (u32)

use std::slice;

const P_CAM: usize = 0;
const P_FWD: usize = 3;
const P_RANGE: usize = 6;
const P_FADE: usize = 7;
const P_WIDTH: usize = 8;
const P_TRACER_ORIGIN: usize = 9;
const P_BEAM_HEIGHT: usize = 12;
const P_BEAM_COLOR: usize = 13;
const P_CULL_MARGIN: usize = 14; // < 0 disables behind-camera culling
const P_FLAGS: usize = 15; // 1 outline, 2 fill, 4 tracer, 8 beam

#[repr(C)]
#[derive(Clone, Copy)]
struct Rec {
    min: [f64; 3],
    max: [f64; 3],
    ty: i32,
    rgb: i32,
}

#[inline]
fn mul_alpha(argb: u32, f: f32) -> u32 {
    let a = ((argb >> 24) & 255) as f32;
    let na = (a * f + 0.5).floor().clamp(0.0, 255.0) as u32;
    (na << 24) | (argb & 0x00FF_FFFF)
}

struct Out {
    lines: *mut u32,
    ln: usize,
    quads: *mut u32,
    qn: usize,
}

impl Out {
    #[inline]
    unsafe fn line(&mut self, cam: &[f64; 3], a: [f64; 3], b: [f64; 3], argb: u32, width: f32) {
        let dx = (b[0] - a[0]) as f32;
        let dy = (b[1] - a[1]) as f32;
        let dz = (b[2] - a[2]) as f32;
        let len = (dx * dx + dy * dy + dz * dz).sqrt();
        if len < 1e-6 {
            return;
        }
        let inv = 1.0 / len;
        let w = [
            (a[0] - cam[0]) as f32,
            (a[1] - cam[1]) as f32,
            (a[2] - cam[2]) as f32,
            (b[0] - cam[0]) as f32,
            (b[1] - cam[1]) as f32,
            (b[2] - cam[2]) as f32,
            dx * inv,
            dy * inv,
            dz * inv,
            width,
        ];
        let p = self.lines.add(self.ln * 11);
        for (i, v) in w.iter().enumerate() {
            *p.add(i) = v.to_bits();
        }
        *p.add(10) = argb;
        self.ln += 1;
    }

    #[inline]
    unsafe fn quad(&mut self, argb: u32, v: [f32; 12]) {
        let p = self.quads.add(self.qn * 13);
        for (i, x) in v.iter().enumerate() {
            *p.add(i) = x.to_bits();
        }
        *p.add(12) = argb;
        self.qn += 1;
    }
}

/// Culls, fades and expands every target into line and quad records.
/// Returns `lines | quads << 32`.
#[no_mangle]
pub unsafe extern "system" fn Java_dev_pitufos_client_nativelib_Native_buildTargets(
    _env: *mut u8,
    _cls: *mut u8,
    targets: i64,
    count: i32,
    palette: i64,
    params: i64,
    lines_out: i64,
    quads_out: i64,
) -> i64 {
    let recs = slice::from_raw_parts(targets as *const Rec, count.max(0) as usize);
    let pal = palette as *const i32;
    let p = slice::from_raw_parts(params as *const f64, 24);
    let cam = [p[P_CAM], p[P_CAM + 1], p[P_CAM + 2]];
    let fwd = [p[P_FWD], p[P_FWD + 1], p[P_FWD + 2]];
    let range = p[P_RANGE];
    let r2 = range * range;
    let fade = p[P_FADE] != 0.0;
    let width = p[P_WIDTH] as f32;
    let tw = width * 0.75;
    let tw = if tw < 1.0 { 1.0 } else { tw };
    let origin = [p[P_TRACER_ORIGIN], p[P_TRACER_ORIGIN + 1], p[P_TRACER_ORIGIN + 2]];
    let beam_h = p[P_BEAM_HEIGHT];
    let beam_color = p[P_BEAM_COLOR] as i64 as u32;
    let margin = p[P_CULL_MARGIN];
    let flags = p[P_FLAGS] as i32;
    let (do_outline, do_fill, do_tracer, do_beam) =
        (flags & 1 != 0, flags & 2 != 0, flags & 4 != 0, flags & 8 != 0);

    let mut out = Out {
        lines: lines_out as *mut u32,
        ln: 0,
        quads: quads_out as *mut u32,
        qn: 0,
    };

    for r in recs {
        let e = pal.add(r.ty as usize * 4);
        let pflags = *e.add(3);
        if pflags & 1 == 0 {
            continue;
        }
        let c = [
            (r.min[0] + r.max[0]) * 0.5,
            (r.min[1] + r.max[1]) * 0.5,
            (r.min[2] + r.max[2]) * 0.5,
        ];
        let d = [c[0] - cam[0], c[1] - cam[1], c[2] - cam[2]];
        let d2 = d[0] * d[0] + d[1] * d[1] + d[2] * d[2];
        if d2 > r2 {
            continue;
        }
        if margin >= 0.0 && !do_beam && d[0] * fwd[0] + d[1] * fwd[1] + d[2] * fwd[2] <= -margin {
            continue;
        }
        let f = if fade { (1.0 - d2.sqrt() / range).max(0.1) as f32 } else { 1.0 };

        let mut outline = *e as u32;
        let mut fill = *e.add(1) as u32;
        let mut tracer = *e.add(2) as u32;
        let dye = (r.rgb as u32) & 0x00FF_FFFF;
        if pflags & 2 != 0 {
            outline = (outline & 0xFF00_0000) | dye;
        }
        if pflags & 4 != 0 {
            fill = (fill & 0xFF00_0000) | dye;
        }
        if pflags & 8 != 0 {
            tracer = (tracer & 0xFF00_0000) | dye;
        }

        let (x1, y1, z1, x2, y2, z2) = (r.min[0], r.min[1], r.min[2], r.max[0], r.max[1], r.max[2]);
        if do_outline {
            let col = mul_alpha(outline, f);
            let edges: [([f64; 3], [f64; 3]); 12] = [
                ([x1, y1, z1], [x2, y1, z1]),
                ([x2, y1, z1], [x2, y1, z2]),
                ([x2, y1, z2], [x1, y1, z2]),
                ([x1, y1, z2], [x1, y1, z1]),
                ([x1, y2, z1], [x2, y2, z1]),
                ([x2, y2, z1], [x2, y2, z2]),
                ([x2, y2, z2], [x1, y2, z2]),
                ([x1, y2, z2], [x1, y2, z1]),
                ([x1, y1, z1], [x1, y2, z1]),
                ([x2, y1, z1], [x2, y2, z1]),
                ([x2, y1, z2], [x2, y2, z2]),
                ([x1, y1, z2], [x1, y2, z2]),
            ];
            for (a, b) in edges {
                out.line(&cam, a, b, col, width);
            }
        }
        if do_fill {
            let col = mul_alpha(fill, f);
            let (a, b, cc, dd, e2, f2) = (
                (x1 - cam[0]) as f32,
                (y1 - cam[1]) as f32,
                (z1 - cam[2]) as f32,
                (x2 - cam[0]) as f32,
                (y2 - cam[1]) as f32,
                (z2 - cam[2]) as f32,
            );
            out.quad(col, [a, b, cc, dd, b, cc, dd, b, f2, a, b, f2]); // down
            out.quad(col, [a, e2, cc, a, e2, f2, dd, e2, f2, dd, e2, cc]); // up
            out.quad(col, [a, b, cc, a, e2, cc, dd, e2, cc, dd, b, cc]); // north
            out.quad(col, [a, b, f2, dd, b, f2, dd, e2, f2, a, e2, f2]); // south
            out.quad(col, [a, b, cc, a, b, f2, a, e2, f2, a, e2, cc]); // west
            out.quad(col, [dd, b, cc, dd, e2, cc, dd, e2, f2, dd, b, f2]); // east
        }
        if do_tracer {
            out.line(&cam, origin, c, mul_alpha(tracer, f), tw);
        }
        if do_beam {
            out.line(&cam, c, [c[0], c[1] + beam_h, c[2]], mul_alpha(beam_color, f), tw);
        }
    }
    (out.ln as i64) | ((out.qn as i64) << 32)
}

/// Advances the menu particles. Per particle, 8 f32: x y vx vy phase twinkle size out(twinkle value).
#[no_mangle]
pub unsafe extern "system" fn Java_dev_pitufos_client_nativelib_Native_stepParticles(
    _env: *mut u8,
    _cls: *mut u8,
    data: i64,
    count: i32,
    dt: f32,
    time: f32,
) {
    let ps = slice::from_raw_parts_mut(data as *mut [f32; 8], count.max(0) as usize);
    for p in ps {
        p[0] += p[2] * dt;
        p[1] += p[3] * dt;
        if p[1] < -0.02 {
            p[1] = 1.02;
            p[0] = (p[0] + 0.37) % 1.0;
        }
        if p[0] < -0.02 {
            p[0] = 1.02;
        } else if p[0] > 1.02 {
            p[0] = -0.02;
        }
        p[7] = 0.11 + 0.09 * (time * p[5] + p[4]).sin();
    }
}
