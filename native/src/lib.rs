//! Native hot paths for the Los Pitufos client. No dependencies: the JNI entry points only
//! receive raw addresses of direct buffers owned by Java, so nothing is copied or allocated.
//!
//! Layouts (little endian), mirrored in `dev.pitufos.client.nativelib.Native`:
//!  * target record, 56 bytes: min xyz f64, max xyz f64, type i32, dye rgb i32
//!  * palette, 16 bytes per type: outline argb, fill argb, tracer argb, flags (1 = enabled, 2 = dye outline, 4 = dye fill, 8 = dye tracer)
//!  * params, f64 x 24: see `P_*`
//!  * line, 96 bytes: 4 vertices (start twice, end twice) of xyz f32, rgba u8 x 4, normal i8 x 3 + padding, width f32
//!  * quad, 64 bytes: 4 vertices of xyz f32, rgba u8 x 4
//!  * menu command, 48 bytes: see `Cmd`; menu vertex, 24 bytes: xyz f32, uv f32, rgba u8 x 4
//!  * particle, 8 f32, and petal, 10 f32: see `stepParticles` and `stepPetals`
//!
//! Lines and quads are Minecraft's own vertex formats, so Java copies the whole block into the vertex buffer.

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
const P_FLAGS: usize = 15; // 1 outline, 2 fill, 4 tracer, 8 beam, 16 through walls
const P_CONE: usize = 16; // cos and sin of the half angle of a cone that holds the whole screen
const P_TRACER_EYE: usize = 18; // camera position moved by view bobbing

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

/// Minecraft stores colours as RGBA bytes.
#[inline]
fn abgr(argb: u32) -> u32 {
    (argb & 0xFF00_FF00) | ((argb >> 16) & 255) | ((argb & 255) << 16)
}

type Vertex = [u32; 6]; // x y z, colour, normal, width

struct Out {
    lines: *mut [Vertex; 4],
    ln: usize,
    quads: *mut [[u32; 4]; 4],
    qn: usize,
}

impl Out {
    /// `normal` holds the direction of the line as three signed bytes.
    #[inline]
    unsafe fn segment(&mut self, a: [f32; 3], b: [f32; 3], normal: u32, abgr: u32, width: u32) {
        let v = |p: [f32; 3]| [p[0].to_bits(), p[1].to_bits(), p[2].to_bits(), abgr, normal, width];
        let (a, b) = (v(a), v(b));
        self.lines.add(self.ln).write_unaligned([a, a, b, b]);
        self.ln += 1;
    }

    #[inline]
    unsafe fn line(&mut self, cam: &[f64; 3], a: [f64; 3], b: [f64; 3], argb: u32, width: f32) {
        let d = [(b[0] - a[0]) as f32, (b[1] - a[1]) as f32, (b[2] - a[2]) as f32];
        let len = (d[0] * d[0] + d[1] * d[1] + d[2] * d[2]).sqrt();
        if len < 1e-6 {
            return;
        }
        let n = d.map(|v| ((v / len).clamp(-1.0, 1.0) * 127.0) as i8 as u8 as u32);
        let rel = |p: [f64; 3]| [(p[0] - cam[0]) as f32, (p[1] - cam[1]) as f32, (p[2] - cam[2]) as f32];
        self.segment(rel(a), rel(b), n[0] | n[1] << 8 | n[2] << 16, abgr(argb), width.to_bits());
    }

    /// The 12 edges of a box; `x`, `y` and `z` are its low and high side seen from the camera.
    #[inline]
    unsafe fn outline(&mut self, x: [f32; 2], y: [f32; 2], z: [f32; 2], argb: u32, width: f32) {
        let (c, w) = (abgr(argb), width.to_bits());
        let (px, nx, pz, nz, py) = (0x7F, 0x81, 0x7F_0000, 0x81_0000, 0x7F00);
        let thick = |s: [f32; 2]| (s[1] - s[0]).abs() >= 1e-6;
        for y in y {
            if thick(x) {
                self.segment([x[0], y, z[0]], [x[1], y, z[0]], px, c, w);
                self.segment([x[1], y, z[1]], [x[0], y, z[1]], nx, c, w);
            }
            if thick(z) {
                self.segment([x[1], y, z[0]], [x[1], y, z[1]], pz, c, w);
                self.segment([x[0], y, z[1]], [x[0], y, z[0]], nz, c, w);
            }
        }
        if thick(y) {
            for (x, z) in [(x[0], z[0]), (x[1], z[0]), (x[1], z[1]), (x[0], z[1])] {
                self.segment([x, y[0], z], [x, y[1], z], py, c, w);
            }
        }
    }

    #[inline]
    unsafe fn quad(&mut self, abgr: u32, v: [f32; 12]) {
        let p = |i: usize| [v[i].to_bits(), v[i + 1].to_bits(), v[i + 2].to_bits(), abgr];
        self.quads.add(self.qn).write_unaligned([p(0), p(3), p(6), p(9)]);
        self.qn += 1;
    }
}

/// Culls, fades and expands every target into lines and quads.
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
    let eye = [p[P_TRACER_EYE], p[P_TRACER_EYE + 1], p[P_TRACER_EYE + 2]];
    let beam_h = p[P_BEAM_HEIGHT];
    let beam_color = p[P_BEAM_COLOR] as i64 as u32;
    let margin = p[P_CULL_MARGIN];
    let flags = p[P_FLAGS] as i32;
    let (cone_cos, cone_sin) = (p[P_CONE], p[P_CONE + 1]);
    let (do_outline, do_fill, do_tracer, do_beam) =
        (flags & 1 != 0, flags & 2 != 0, flags & 4 != 0, flags & 8 != 0);

    let mut out = Out {
        lines: lines_out as *mut _,
        ln: 0,
        quads: quads_out as *mut _,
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
        let along = d[0] * fwd[0] + d[1] * fwd[1] + d[2] * fwd[2];
        if margin >= 0.0 && !do_beam && !do_tracer && along <= -margin {
            continue;
        }
        let size = [r.max[0] - r.min[0], r.max[1] - r.min[1], r.max[2] - r.min[2]];
        let radius = (size[0] * size[0] + size[1] * size[1] + size[2] * size[2]).sqrt() * 0.5;
        let seen = (d2 - along * along).max(0.0).sqrt() * cone_cos - along * cone_sin <= radius;
        // tracers and beams can be on screen while their box is not
        if !seen && !do_tracer && !do_beam {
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

        if seen && (do_outline || do_fill) {
            let side = |i: usize| [(r.min[i] - cam[i]) as f32, (r.max[i] - cam[i]) as f32];
            let (x, y, z) = (side(0), side(1), side(2));
            if do_outline {
                out.outline(x, y, z, mul_alpha(outline, f), width);
            }
            if do_fill {
                let col = abgr(mul_alpha(fill, f));
                let ([a, dd], [b, e2], [cc, f2]) = (x, y, z);
                out.quad(col, [a, b, cc, dd, b, cc, dd, b, f2, a, b, f2]); // down
                out.quad(col, [a, e2, cc, a, e2, f2, dd, e2, f2, dd, e2, cc]); // up
                out.quad(col, [a, b, cc, a, e2, cc, dd, e2, cc, dd, b, cc]); // north
                out.quad(col, [a, b, f2, dd, b, f2, dd, e2, f2, a, e2, f2]); // south
                out.quad(col, [a, b, cc, a, b, f2, a, e2, f2, a, e2, cc]); // west
                out.quad(col, [dd, b, cc, dd, e2, cc, dd, e2, f2, dd, b, f2]); // east
            }
        }
        if do_tracer {
            // Same pixels, but ending next to the camera: line normals are stored as bytes, too coarse for a
            // far end that points almost straight away from the camera, and the line would shrink to nothing.
            // A target beside or behind the camera keeps its side of the screen but is pulled in front, about
            // 84 degrees off the view direction: past the screen edge, and never behind the near plane.
            // Measured from the bobbing eye, or the near end would drift off the target while walking.
            let d = [c[0] - eye[0], c[1] - eye[1], c[2] - eye[2]];
            let along = d[0] * fwd[0] + d[1] * fwd[1] + d[2] * fwd[2];
            let side = (d[0] * d[0] + d[1] * d[1] + d[2] * d[2] - along * along).max(0.0).sqrt();
            let push = (side * 0.1 - along).max(0.0);
            let t = [d[0] + fwd[0] * push, d[1] + fwd[1] * push, d[2] + fwd[2] * push];
            let t2 = t[0] * t[0] + t[1] * t[1] + t[2] * t[2];
            let k = if flags & 16 != 0 && t2 > 0.36 { 0.6 / t2.sqrt() } else { 1.0 };
            let end = [eye[0] + t[0] * k, eye[1] + t[1] * k, eye[2] + t[2] * k];
            out.line(&cam, origin, end, mul_alpha(tracer, f), tw);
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

/// What the menu draws. `kind` 0: rectangle `a` (x1 y1 x2 y2) with the texture rectangle `uv`, from the `top` to the
/// `bottom` colour. 1: the same with round corners of radius `extra`; `uv` is a white disc, which gives the corners and,
/// in its middle, the solid parts. 2: middle and half size in `a`, turned by `extra`. 3: the pose for what follows,
/// m00 m01 m10 m11 in `a` and m20 m21 in `uv`. 4: the clip for what follows, in screen space, and the solid white
/// point of the texture in `uv`. 5: a glowing shape filled with `top` and edged with `bottom`, around x y in `a` and
/// scaled by the rest of it; `uv` is the angle, the width of the edge, the reach of the glow and the corner radius,
/// `extra` the outline: 0 a flower petal, 1 a round hexagon, 2 a rectangle.
#[repr(C)]
struct Cmd {
    kind: i32,
    a: [f32; 4],
    uv: [f32; 4],
    top: u32,
    bottom: u32,
    extra: f32,
}

struct Menu {
    out: *mut [u32; 6],
    n: usize,
    m: [f32; 6],
    clip: [f32; 4],
    white: [f32; 4],
}

/// Control points of closed cubic B-splines, counterclockwise on screen. The petal grows upwards from the middle of the flower.
const PETAL: [[f32; 2]; 12] = [[23.0, -48.0], [40.0, -70.0], [69.0, -99.0], [51.0, -121.0], [28.0, -137.0], [0.0, -142.0], [-28.0, -137.0], [-51.0, -121.0], [-69.0, -99.0], [-40.0, -70.0], [-23.0, -48.0], [0.0, -55.0]];
const HEXAGON: [[f32; 2]; 12] = [[0.99, 0.57], [0.93, 0.00], [0.99, -0.57], [0.47, -0.81], [0.00, -1.14], [-0.46, -0.81], [-0.99, -0.57], [-0.93, 0.00], [-0.99, 0.57], [-0.47, 0.81], [0.00, 1.14], [0.47, 0.81]];
const STEPS: usize = 5;
const MOST_POINTS: usize = 60;

/// Writes point and outward normal of the outline; returns their number.
fn spline(control: &[[f32; 2]], out: &mut [[f32; 4]; MOST_POINTS]) -> usize {
    let n = control.len();
    for i in 0..n {
        for j in 0..STEPS {
            let t = j as f32 / STEPS as f32;
            let b = [(1.0 - t) * (1.0 - t) * (1.0 - t) / 6.0, (3.0 * t * t * t - 6.0 * t * t + 4.0) / 6.0,
                (-3.0 * t * t * t + 3.0 * t * t + 3.0 * t + 1.0) / 6.0, t * t * t / 6.0];
            let d = [-(1.0 - t) * (1.0 - t) / 2.0, (3.0 * t * t - 4.0 * t) / 2.0, (-3.0 * t * t + 2.0 * t + 1.0) / 2.0, t * t / 2.0];
            let (mut p, mut v) = ([0f32; 2], [0f32; 2]);
            for k in 0..4 {
                let c = control[(i + k) % n];
                for axis in 0..2 {
                    p[axis] += c[axis] * b[k];
                    v[axis] += c[axis] * d[k];
                }
            }
            let len = (v[0] * v[0] + v[1] * v[1]).sqrt();
            out[i * STEPS + j] = [p[0], p[1], -v[1] / len, v[0] / len];
        }
    }
    n * STEPS
}

impl Menu {
    unsafe fn shape(&mut self, c: &Cmd) {
        let ([x, y, sx, sy], [angle, edge, glow, radius], m) = (c.a, c.uv, self.m);
        let (fill, line, scale) = (c.top, c.bottom, m[0]);
        let mut p = [[0f32; 4]; MOST_POINTS];
        let mut middle = [0f32; 2];
        let n = match c.extra as i32 {
            0 => {
                middle[1] = -100.0;
                spline(&PETAL, &mut p)
            }
            1 => spline(&HEXAGON, &mut p),
            _ => {
                for i in 0..20 {
                    let turn = (i / 5) as f32 * std::f32::consts::FRAC_PI_2 + (i % 5) as f32 * std::f32::consts::FRAC_PI_8;
                    let (nx, ny) = (turn.cos(), -turn.sin());
                    let right = if i < 5 || i >= 15 { 1.0 } else { -1.0 };
                    let below = if i < 10 { -1.0 } else { 1.0 };
                    p[i] = [right * (sx - radius) + nx * radius, below * (sy - radius) + ny * radius, nx, ny];
                }
                20
            }
        };
        let k = if c.extra as i32 == 2 { [1.0, 1.0] } else { [sx, sy] };
        let (sin, cos) = angle.sin_cos();
        let place = |q: [f32; 2]| {
            let (lx, ly) = (q[0] * k[0], q[1] * k[1]);
            [m[0] * (x + lx * cos - ly * sin) + m[4], m[3] * (y + lx * sin + ly * cos) + m[5]]
        };
        for q in &mut p[..n] {
            let at = place([q[0], q[1]]);
            *q = [at[0], at[1], q[2] * cos - q[3] * sin, q[2] * sin + q[3] * cos];
        }
        let (middle, white, clear) = (place(middle), self.white, line & 0x00FF_FFFF);
        for i in (0..n).step_by(2) {
            let at = |j: usize| [p[j % n][0], p[j % n][1]];
            self.quad([middle, at(i), at(i + 1), at(i + 2)], white, fill, fill);
        }
        let (soft, edge, glow) = (0.45 * scale, edge * scale, glow * scale);
        // further in, the corners of a rectangle would fold over
        let inner = if c.extra as i32 == 2 { glow.min(radius * scale - edge).max(0.0) } else { glow };
        let halo = if glow > 0.0 { mul_alpha(line, 0.3) } else { clear };
        let strips = [
            (-edge - soft, -edge, clear, line),
            (-edge, 0.0, line, line),
            (0.0, soft, line, halo),
            (-edge - inner, -edge - inner * 0.4, clear, mul_alpha(line, 0.11)),
            (-edge - inner * 0.4, -edge, mul_alpha(line, 0.11), mul_alpha(line, 0.28)),
            (soft, soft + glow * 0.4, halo, mul_alpha(line, 0.18)),
            (soft + glow * 0.4, soft + glow * 0.7, mul_alpha(line, 0.18), mul_alpha(line, 0.06)),
            (soft + glow * 0.7, soft + glow, mul_alpha(line, 0.06), clear),
        ];
        for (from, to, a, b) in &strips[..if glow > 0.0 { 8 } else { 3 }] {
            for i in 0..n {
                let (q, r) = (p[i], p[(i + 1) % n]);
                let at = |q: [f32; 4], d: f32| [q[0] + q[2] * d, q[1] + q[3] * d];
                self.quad([at(q, *from), at(q, *to), at(r, *to), at(r, *from)], white, *a, *b);
            }
        }
    }

    #[inline]
    unsafe fn quad(&mut self, p: [[f32; 2]; 4], [u1, v1, u2, v2]: [f32; 4], top: u32, bottom: u32) {
        let (t, b) = (abgr(top), abgr(bottom));
        for ([x, y], u, v, c) in [(p[0], u1, v1, t), (p[1], u1, v2, b), (p[2], u2, v2, b), (p[3], u2, v1, t)] {
            self.out.add(self.n).write_unaligned([x.to_bits(), y.to_bits(), 0, u.to_bits(), v.to_bits(), c]);
            self.n += 1;
        }
    }

    /// A turned rectangle is only dropped when all of it is outside, never cut.
    unsafe fn corners(&mut self, p: [[f32; 2]; 4], uv: [f32; 4], top: u32, bottom: u32) {
        let m = self.m;
        let p = p.map(|[x, y]| [m[0] * x + m[2] * y + m[4], m[1] * x + m[3] * y + m[5]]);
        let c = self.clip;
        let out = |axis: usize| p.iter().all(|q| q[axis] <= c[axis]) || p.iter().all(|q| q[axis] >= c[axis + 2]);
        if !out(0) && !out(1) {
            self.quad(p, uv, top, bottom);
        }
    }

    #[inline]
    unsafe fn rect(&mut self, [mut x1, mut y1, mut x2, mut y2]: [f32; 4], mut uv: [f32; 4], top: u32, bottom: u32) {
        if x2 <= x1 || y2 <= y1 {
            return;
        }
        let (m, c) = (self.m, self.clip);
        if m[1] != 0.0 || m[2] != 0.0 {
            return self.corners([[x1, y1], [x1, y2], [x2, y2], [x2, y1]], uv, top, bottom);
        }
        (x1, x2) = (m[0] * x1 + m[4], m[0] * x2 + m[4]);
        (y1, y2) = (m[3] * y1 + m[5], m[3] * y2 + m[5]);
        if x2 <= c[0] || x1 >= c[2] || y2 <= c[1] || y1 >= c[3] {
            return;
        }
        let (w, h, du, dv) = (x2 - x1, y2 - y1, uv[2] - uv[0], uv[3] - uv[1]);
        let (mut t, mut b) = (top, bottom);
        if x1 < c[0] {
            uv[0] += du * (c[0] - x1) / w;
            x1 = c[0];
        }
        if x2 > c[2] {
            uv[2] -= du * (x2 - c[2]) / w;
            x2 = c[2];
        }
        if y1 < c[1] {
            let k = (c[1] - y1) / h;
            uv[1] += dv * k;
            t = mix(top, bottom, k);
            y1 = c[1];
        }
        if y2 > c[3] {
            let k = (y2 - c[3]) / h;
            uv[3] -= dv * k;
            b = mix(bottom, top, k);
            y2 = c[3];
        }
        self.quad([[x1, y1], [x1, y2], [x2, y2], [x2, y1]], uv, t, b);
    }
}

fn mix(a: u32, b: u32, t: f32) -> u32 {
    [0, 8, 16, 24].iter().fold(0, |color, s| {
        let (x, y) = ((a >> s & 255) as f32, (b >> s & 255) as f32);
        color | ((x + (y - x) * t + 0.5) as u32) << s
    })
}

/// Clips the menu's commands and expands them. A shape gives at most 2040 vertices and is never cut, the rest at most 28.
/// Returns the number of vertices.
#[no_mangle]
pub unsafe extern "system" fn Java_dev_pitufos_client_nativelib_Native_buildMenu(
    _env: *mut u8,
    _cls: *mut u8,
    commands: i64,
    count: i32,
    out: i64,
) -> i32 {
    let mut menu = Menu { out: out as *mut _, n: 0, m: [1.0, 0.0, 0.0, 1.0, 0.0, 0.0], clip: [-1e9, -1e9, 1e9, 1e9], white: [0.0; 4] };
    for c in slice::from_raw_parts(commands as *const Cmd, count.max(0) as usize) {
        let ([x1, y1, x2, y2], [u1, v1, u2, v2], top, bottom) = (c.a, c.uv, c.top, c.bottom);
        match c.kind {
            0 => menu.rect(c.a, c.uv, top, bottom),
            1 => {
                let (r, u, v) = (c.extra, (u1 + u2) * 0.5, (v1 + v2) * 0.5);
                let white = [u, v, u, v];
                menu.rect([x1, y1 + r, x2, y2 - r], white, top, bottom);
                menu.rect([x1 + r, y1, x2 - r, y1 + r], white, top, top);
                menu.rect([x1 + r, y2 - r, x2 - r, y2], white, bottom, bottom);
                menu.rect([x1, y1, x1 + r, y1 + r], [u1, v1, u, v], top, top);
                menu.rect([x2 - r, y1, x2, y1 + r], [u, v1, u2, v], top, top);
                menu.rect([x1, y2 - r, x1 + r, y2], [u1, v, u, v2], bottom, bottom);
                menu.rect([x2 - r, y2 - r, x2, y2], [u, v, u2, v2], bottom, bottom);
            }
            2 => {
                let (sin, cos) = c.extra.sin_cos();
                let (ax, ay, bx, by) = (x2 * cos, x2 * sin, -y2 * sin, y2 * cos);
                menu.corners(
                    [[x1 - ax - bx, y1 - ay - by], [x1 - ax + bx, y1 - ay + by], [x1 + ax + bx, y1 + ay + by], [x1 + ax - bx, y1 + ay - by]],
                    c.uv, top, bottom);
            }
            3 => menu.m = [x1, y1, x2, y2, u1, v1],
            4 => {
                menu.clip = c.a;
                menu.white = [u1, v1, u1, v1];
            }
            5 => menu.shape(c),
            _ => {}
        }
    }
    menu.n as i32
}

/// Moves the falling petals. Per petal, 10 f32: x y fall sway phase spin size, out(angle), out(width 0..1), tone.
#[no_mangle]
pub unsafe extern "system" fn Java_dev_pitufos_client_nativelib_Native_stepPetals(
    _env: *mut u8,
    _cls: *mut u8,
    data: i64,
    count: i32,
    dt: f32,
    time: f32,
) {
    for p in slice::from_raw_parts_mut(data as *mut [f32; 10], count.max(0) as usize) {
        p[0] += (0.012 + p[3] * (time * 0.9 + p[4]).sin()) * dt;
        p[1] += p[2] * dt;
        if p[1] > 1.04 {
            p[1] = -0.04;
            p[0] = (p[0] + 0.37) % 1.0;
        }
        if p[0] > 1.03 {
            p[0] = -0.03;
        } else if p[0] < -0.03 {
            p[0] = 1.03;
        }
        p[7] = p[4] + time * p[5];
        p[8] = 0.35 + 0.65 * (p[7] * 1.7).cos().abs();
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Camera at the origin looking down -z; returns the lines written for one 1x1x1 box around `c`.
    fn lines(c: [f64; 3], flags: f64, eye: [f64; 3]) -> Vec<[f32; 6]> {
        let rec = Rec { min: c.map(|v| v - 0.5), max: c.map(|v| v + 0.5), ty: 0, rgb: 0 };
        let pal = [-1i32, -1, -1, 1];
        let mut p = [0f64; 24];
        p[P_FWD + 2] = -1.0;
        p[P_RANGE] = 64.0;
        p[P_WIDTH] = 2.0;
        p[P_TRACER_ORIGIN + 2] = -0.6;
        p[P_CULL_MARGIN] = 12.0;
        p[P_FLAGS] = flags;
        p[P_TRACER_EYE..P_TRACER_EYE + 3].copy_from_slice(&eye);
        let (cos, sin) = (0.5f64, 0.75f64.sqrt());
        p[P_CONE] = cos;
        p[P_CONE + 1] = sin;
        let (mut l, mut q) = ([[[0u32; 6]; 4]; 14], [0u32; 6 * 16]);
        let n = unsafe {
            Java_dev_pitufos_client_nativelib_Native_buildTargets(
                std::ptr::null_mut(), std::ptr::null_mut(), &rec as *const Rec as i64, 1, pal.as_ptr() as i64,
                p.as_ptr() as i64, l.as_mut_ptr() as i64, q.as_mut_ptr() as i64)
        };
        l[..(n & 0xFFFF_FFFF) as usize].iter().map(|v| {
            assert!(v[0] == v[1] && v[2] == v[3], "Minecraft wants every line vertex twice");
            std::array::from_fn(|k| f32::from_bits(v[k / 3 * 2][k % 3]))
        }).collect()
    }

    #[test]
    fn outline_is_the_12_edges_with_their_direction() {
        let (mut l, mut q) = ([[[0u32; 6]; 4]; 24], [[[0u32; 4]; 4]; 1]);
        let mut out = Out { lines: l.as_mut_ptr(), ln: 0, quads: q.as_mut_ptr(), qn: 0 };
        unsafe { out.outline([1.0, 2.0], [3.0, 5.0], [-4.0, -1.0], 0x80112233, 2.0) };
        assert_eq!(out.ln, 12);
        let mut edges = std::collections::HashSet::new();
        for v in &l[..12] {
            let (a, b) = ([0, 1, 2].map(|i| f32::from_bits(v[0][i])), [0, 1, 2].map(|i| f32::from_bits(v[2][i])));
            for i in 0..3 {
                assert_eq!((v[0][4] >> (8 * i)) as u8 as i8, ((b[i] - a[i]).clamp(-1.0, 1.0) * 127.0) as i8);
            }
            assert_eq!((v[0][3], f32::from_bits(v[0][5])), (0x80332211, 2.0));
            let (a, b) = (a.map(f32::to_bits), b.map(f32::to_bits));
            assert!(edges.insert((a.min(b), a.max(b))), "edge drawn twice");
        }
        unsafe { out.outline([1.0, 2.0], [3.0, 3.0], [-4.0, -1.0], 0, 2.0) };
        assert_eq!(out.ln, 20, "a flat box has no vertical edges");
    }

    fn cmd(kind: i32, a: [f32; 4], uv: [f32; 4], top: u32, bottom: u32, extra: f32) -> Cmd {
        Cmd { kind, a, uv, top, bottom, extra }
    }

    /// Every vertex as x y u v and its colour.
    fn menu(commands: &[Cmd]) -> Vec<([f32; 4], u32)> {
        let mut out = vec![[0u32; 6]; commands.len() * 2040];
        let n = unsafe {
            Java_dev_pitufos_client_nativelib_Native_buildMenu(
                std::ptr::null_mut(), std::ptr::null_mut(), commands.as_ptr() as i64, commands.len() as i32, out.as_mut_ptr() as i64)
        };
        out[..n as usize].iter().map(|v| ([v[0], v[1], v[3], v[4]].map(f32::from_bits), v[5])).collect()
    }

    #[test]
    fn menu_clips_position_texture_and_gradient_together() {
        assert_eq!(std::mem::size_of::<Cmd>(), 48);
        let quad = || cmd(0, [0.0, 0.0, 10.0, 10.0], [0.0, 0.0, 1.0, 1.0], 0xFF000000, 0xFF0000C8, 0.0);
        let v = menu(&[
            cmd(3, [2.0, 0.0, 0.0, 2.0], [100.0, 50.0, 0.0, 0.0], 0, 0, 0.0),
            cmd(4, [105.0, 0.0, 500.0, 60.0], [0.0; 4], 0, 0, 0.0),
            quad(),
            cmd(4, [0.0, 0.0, 100.0, 500.0], [0.0; 4], 0, 0, 0.0),
            quad(),
        ]);
        assert_eq!(v, [
            ([105.0, 50.0, 0.25, 0.0], 0xFF000000), ([105.0, 60.0, 0.25, 0.5], 0xFF640000),
            ([120.0, 60.0, 1.0, 0.5], 0xFF640000), ([120.0, 50.0, 1.0, 0.0], 0xFF000000),
        ], "one quad cut on two sides, the other one outside");
    }

    #[test]
    fn menu_round_surface_covers_its_rectangle_once() {
        let v = menu(&[cmd(1, [10.0, 20.0, 50.0, 40.0], [0.0, 0.0, 1.0, 1.0], !0, !0, 6.0)]);
        assert_eq!(v.len(), 28);
        let area: f32 = v.chunks(4).map(|q| (q[2].0[0] - q[0].0[0]) * (q[2].0[1] - q[0].0[1])).sum();
        assert_eq!(area, 40.0 * 20.0);
        assert!(v.iter().all(|(p, _)| p[0] >= 10.0 && p[0] <= 50.0 && p[1] >= 20.0 && p[1] <= 40.0));
        let pill = menu(&[cmd(1, [0.0, 0.0, 40.0, 12.0], [0.0, 0.0, 1.0, 1.0], !0, !0, 6.0)]);
        assert_eq!(pill.len(), 24, "no middle band when the corners meet");
    }

    #[test]
    fn menu_turned_icon_keeps_its_middle() {
        let v = menu(&[cmd(2, [5.0, 7.0, 3.0, 2.0], [0.0, 0.0, 1.0, 1.0], !0, !0, std::f32::consts::FRAC_PI_2)]);
        let near = |a: f32, b: f32| (a - b).abs() < 1e-5;
        assert!(near(v[0].0[0], 7.0) && near(v[0].0[1], 4.0) && near(v[2].0[0], 3.0) && near(v[2].0[1], 10.0), "{v:?}");
    }

    #[test]
    fn menu_shapes_are_closed_and_wound_like_rectangles() {
        for (kind, a, reach) in [(0, [0.0, 0.0, 1.0, 1.0], 170.0), (1, [0.0, 0.0, 30.0, 30.0], 42.0), (2, [0.0, 0.0, 60.0, 20.0], 76.0)] {
            let v = menu(&[cmd(5, a, [0.0, 1.0, 8.0, 6.0], 0xFF102030, 0xFFFFFFFF, kind as f32)]);
            assert!(v.len() <= 2040 && v.len() % 4 == 0);
            for q in v.chunks(4) {
                let p: Vec<[f32; 2]> = q.iter().map(|(p, _)| [p[0], p[1]]).collect();
                let area: f32 = (0..4).map(|i| p[i][0] * p[(i + 1) % 4][1] - p[(i + 1) % 4][0] * p[i][1]).sum();
                assert!(area < 0.01, "{kind}: {p:?}");
                assert!(p.iter().all(|p| p[0].hypot(p[1]) < reach));
            }
        }
        let petal = |x: f32, y: f32| menu(&[cmd(5, [0.0, 0.0, 1.0, 1.0], [x, 1.0, 0.0, 0.0], !0, !0, 0.0)]).iter().any(|(p, _)| p[1] * y > 100.0);
        assert!(petal(0.0, -1.0) && !petal(0.0, 1.0) && petal(std::f32::consts::PI, 1.0), "grows upwards and turns");
    }

    #[test]
    fn petals_fall_and_come_back_on_top() {
        let mut p = [[0.5f32, 1.039, 0.1, 0.01, 1.0, 0.5, 4.0, 0.0, 0.0, 1.0]];
        unsafe { Java_dev_pitufos_client_nativelib_Native_stepPetals(std::ptr::null_mut(), std::ptr::null_mut(), p.as_mut_ptr() as i64, 1, 0.1, 2.0) };
        assert!(p[0][1] < 0.0 && p[0][0] > 0.8 && p[0][8] >= 0.35 && p[0][8] <= 1.0, "{p:?}");
    }

    const TRACER_WALLS: f64 = 20.0;

    #[test]
    fn tracer_to_a_target_behind_ends_in_front_on_its_side() {
        for c in [[30.0, 0.0, 30.0], [-0.5, 0.0, 40.0], [0.0, 5.0, 2.0]] {
            let l = lines(c, TRACER_WALLS, [0.0; 3]);
            assert_eq!(l.len(), 1, "{c:?}");
            let end = &l[0][3..];
            assert!(end[2] < 0.0, "behind the camera: {end:?}");
            assert!(end[0] as f64 * c[0] + end[1] as f64 * c[1] > 0.0, "wrong side: {end:?}");
        }
        assert!(lines([30.0, 0.0, 30.0], 1.0, [0.0; 3]).is_empty(), "boxes without a tracer are still culled");
    }

    #[test]
    fn tracer_ends_on_the_target_as_seen_from_the_bobbing_eye() {
        let (c, eye) = ([4.0, -2.0, -10.0], [0.05, 0.1, 0.0]);
        let end = &lines(c, TRACER_WALLS, eye)[0][3..];
        let (a, b) = ([0, 1, 2].map(|i| c[i] - eye[i]), [0, 1, 2].map(|i| end[i] as f64 - eye[i]));
        assert!((a[0] / a[2] - b[0] / b[2]).abs() < 1e-5 && (a[1] / a[2] - b[1] / b[2]).abs() < 1e-5, "{end:?}");
    }
}
