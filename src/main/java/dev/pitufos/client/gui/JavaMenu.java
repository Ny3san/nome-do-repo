package dev.pitufos.client.gui;

import org.lwjgl.system.MemoryUtil;

/** What {@code buildMenu} and {@code stepPetals} of native/src/lib.rs do, for systems without the library. Keep both identical. */
final class JavaMenu {
    private final float[] m = {1, 0, 0, 1, 0, 0}, clip = {-1e9f, -1e9f, 1e9f, 1e9f};
    private long out;
    private float whiteU, whiteV;

    private static final int STEPS = 5;
    private static final float[][] PETAL = {{23, -48}, {40, -70}, {69, -99}, {51, -121}, {28, -137}, {0, -142}, {-28, -137}, {-51, -121}, {-69, -99}, {-40, -70}, {-23, -48}, {0, -55}},
        HEXAGON = {{0.99f, 0.57f}, {0.93f, 0}, {0.99f, -0.57f}, {0.47f, -0.81f}, {0, -1.14f}, {-0.46f, -0.81f}, {-0.99f, -0.57f}, {-0.93f, 0}, {-0.99f, 0.57f}, {-0.47f, 0.81f}, {0, 1.14f}, {0.47f, 0.81f}};

    private static float[][] spline(float[][] control) {
        float[][] out = new float[control.length * STEPS][];
        for (int i = 0; i < out.length; i++) {
            float t = i % STEPS / (float) STEPS;
            float[] b = {(1 - t) * (1 - t) * (1 - t) / 6, (3 * t * t * t - 6 * t * t + 4) / 6, (-3 * t * t * t + 3 * t * t + 3 * t + 1) / 6, t * t * t / 6};
            float[] d = {-(1 - t) * (1 - t) / 2, (3 * t * t - 4 * t) / 2, (-3 * t * t + 2 * t + 1) / 2, t * t / 2};
            float x = 0, y = 0, dx = 0, dy = 0;
            for (int k = 0; k < 4; k++) {
                float[] c = control[(i / STEPS + k) % control.length];
                x += c[0] * b[k];
                y += c[1] * b[k];
                dx += c[0] * d[k];
                dy += c[1] * d[k];
            }
            float len = (float) Math.sqrt(dx * dx + dy * dy);
            out[i] = new float[] {x, y, -dy / len, dx / len};
        }
        return out;
    }

    private void shape(int kind, float x, float y, float sx, float sy, float angle, float edge, float glow, float radius, int fill, int line) {
        float[][] p = kind == 0 ? spline(PETAL) : kind == 1 ? spline(HEXAGON) : new float[20][];
        if (kind == 2) {
            for (int i = 0; i < 20; i++) {
                float turn = i / 5 * (float) (Math.PI / 2) + i % 5 * (float) (Math.PI / 8);
                float nx = (float) Math.cos(turn), ny = -(float) Math.sin(turn);
                p[i] = new float[] {(i < 5 || i >= 15 ? 1 : -1) * (sx - radius) + nx * radius, (i < 10 ? -1 : 1) * (sy - radius) + ny * radius, nx, ny};
            }
            sx = sy = 1;
        }
        float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
        for (float[] q : p) {
            float lx = q[0] * sx, ly = q[1] * sy, nx = q[2], ny = q[3];
            q[0] = m[0] * (x + lx * cos - ly * sin) + m[4];
            q[1] = m[3] * (y + lx * sin + ly * cos) + m[5];
            q[2] = nx * cos - ny * sin;
            q[3] = nx * sin + ny * cos;
        }
        float ly = kind == 0 ? -100 * sy : 0, mx = m[0] * (x - ly * sin) + m[4], my = m[3] * (y + ly * cos) + m[5];
        int n = p.length, clear = line & 0xFFFFFF;
        for (int i = 0; i < n; i += 2) {
            float[] a = p[i], b = p[i + 1], c = p[(i + 2) % n];
            quad(mx, my, a[0], a[1], b[0], b[1], c[0], c[1], whiteU, whiteV, whiteU, whiteV, fill, fill);
        }
        float soft = 0.45f * m[0];
        edge *= m[0];
        glow *= m[0];
        int halo = glow > 0 ? fade(line, 0.3f) : clear;
        strip(p, -edge - soft, -edge, clear, line);
        strip(p, -edge, 0, line, line);
        strip(p, 0, soft, line, halo);
        if (glow <= 0) return;
        float inner = kind == 2 ? Math.max(Math.min(glow, radius * m[0] - edge), 0) : glow;
        strip(p, -edge - inner, -edge - inner * 0.4f, clear, fade(line, 0.11f));
        strip(p, -edge - inner * 0.4f, -edge, fade(line, 0.11f), fade(line, 0.28f));
        strip(p, soft, soft + glow * 0.4f, halo, fade(line, 0.18f));
        strip(p, soft + glow * 0.4f, soft + glow * 0.7f, fade(line, 0.18f), fade(line, 0.06f));
        strip(p, soft + glow * 0.7f, soft + glow, fade(line, 0.06f), clear);
    }

    private static int fade(int color, float f) { return (int) ((color >>> 24) * f + 0.5f) << 24 | color & 0xFFFFFF; }

    private void strip(float[][] p, float from, float to, int a, int b) {
        for (int i = 0; i < p.length; i++) {
            float[] q = p[i], r = p[(i + 1) % p.length];
            quad(q[0] + q[2] * from, q[1] + q[3] * from, q[0] + q[2] * to, q[1] + q[3] * to, r[0] + r[2] * to, r[1] + r[3] * to,
                r[0] + r[2] * from, r[1] + r[3] * from, whiteU, whiteV, whiteU, whiteV, a, b);
        }
    }

    JavaMenu(long out) { this.out = out; }

    static int swap(int color) { return color & 0xFF00FF00 | color >>> 16 & 255 | (color & 255) << 16; }

    private static float f(long at, int i) { return MemoryUtil.memGetFloat(at + i * 4L); }

    /** Returns the number of vertices. */
    int build(long commands, int count) {
        long start = out;
        for (long c = commands, stop = c + count * 48L; c < stop; c += 48) {
            float x1 = f(c, 1), y1 = f(c, 2), x2 = f(c, 3), y2 = f(c, 4), u1 = f(c, 5), v1 = f(c, 6), u2 = f(c, 7), v2 = f(c, 8), extra = f(c, 11);
            int top = MemoryUtil.memGetInt(c + 36), bottom = MemoryUtil.memGetInt(c + 40);
            switch (MemoryUtil.memGetInt(c)) {
                case 0 -> rect(x1, y1, x2, y2, u1, v1, u2, v2, top, bottom);
                case 1 -> {
                    float r = extra, u = (u1 + u2) * 0.5f, v = (v1 + v2) * 0.5f;
                    rect(x1, y1 + r, x2, y2 - r, u, v, u, v, top, bottom);
                    rect(x1 + r, y1, x2 - r, y1 + r, u, v, u, v, top, top);
                    rect(x1 + r, y2 - r, x2 - r, y2, u, v, u, v, bottom, bottom);
                    rect(x1, y1, x1 + r, y1 + r, u1, v1, u, v, top, top);
                    rect(x2 - r, y1, x2, y1 + r, u, v1, u2, v, top, top);
                    rect(x1, y2 - r, x1 + r, y2, u1, v, u, v2, bottom, bottom);
                    rect(x2 - r, y2 - r, x2, y2, u, v, u2, v2, bottom, bottom);
                }
                case 2 -> {
                    float cos = (float) Math.cos(extra), sin = (float) Math.sin(extra);
                    float ax = x2 * cos, ay = x2 * sin, bx = -y2 * sin, by = y2 * cos;
                    corners(x1 - ax - bx, y1 - ay - by, x1 - ax + bx, y1 - ay + by, x1 + ax + bx, y1 + ay + by, x1 + ax - bx, y1 + ay - by,
                        u1, v1, u2, v2, top, bottom);
                }
                case 3 -> { for (int i = 0; i < 6; i++) m[i] = f(c, i + 1); }
                case 4 -> {
                    for (int i = 0; i < 4; i++) clip[i] = f(c, i + 1);
                    whiteU = u1;
                    whiteV = v1;
                }
                case 5 -> shape((int) extra, x1, y1, x2, y2, u1, v1, u2, v2, top, bottom);
                default -> {}
            }
        }
        return (int) ((out - start) / 24);
    }

    private void rect(float x1, float y1, float x2, float y2, float u1, float v1, float u2, float v2, int top, int bottom) {
        if (x2 <= x1 || y2 <= y1) return;
        if (m[1] != 0 || m[2] != 0) {
            corners(x1, y1, x1, y2, x2, y2, x2, y1, u1, v1, u2, v2, top, bottom);
            return;
        }
        x1 = m[0] * x1 + m[4]; x2 = m[0] * x2 + m[4];
        y1 = m[3] * y1 + m[5]; y2 = m[3] * y2 + m[5];
        if (x2 <= clip[0] || x1 >= clip[2] || y2 <= clip[1] || y1 >= clip[3]) return;
        float w = x2 - x1, h = y2 - y1, du = u2 - u1, dv = v2 - v1;
        int t = top, b = bottom;
        if (x1 < clip[0]) { u1 += du * (clip[0] - x1) / w; x1 = clip[0]; }
        if (x2 > clip[2]) { u2 -= du * (x2 - clip[2]) / w; x2 = clip[2]; }
        if (y1 < clip[1]) { float k = (clip[1] - y1) / h; v1 += dv * k; t = mix(top, bottom, k); y1 = clip[1]; }
        if (y2 > clip[3]) { float k = (y2 - clip[3]) / h; v2 -= dv * k; b = mix(bottom, top, k); y2 = clip[3]; }
        quad(x1, y1, x1, y2, x2, y2, x2, y1, u1, v1, u2, v2, t, b);
    }

    /** A turned rectangle is only dropped when all of it is outside, never cut. */
    private void corners(float ax, float ay, float bx, float by, float cx, float cy, float dx, float dy, float u1, float v1, float u2, float v2, int top, int bottom) {
        float x1 = m[0] * ax + m[2] * ay + m[4], y1 = m[1] * ax + m[3] * ay + m[5], x2 = m[0] * bx + m[2] * by + m[4], y2 = m[1] * bx + m[3] * by + m[5];
        float x3 = m[0] * cx + m[2] * cy + m[4], y3 = m[1] * cx + m[3] * cy + m[5], x4 = m[0] * dx + m[2] * dy + m[4], y4 = m[1] * dx + m[3] * dy + m[5];
        if (Math.max(Math.max(x1, x2), Math.max(x3, x4)) <= clip[0] || Math.min(Math.min(x1, x2), Math.min(x3, x4)) >= clip[2]
            || Math.max(Math.max(y1, y2), Math.max(y3, y4)) <= clip[1] || Math.min(Math.min(y1, y2), Math.min(y3, y4)) >= clip[3]) return;
        quad(x1, y1, x2, y2, x3, y3, x4, y4, u1, v1, u2, v2, top, bottom);
    }

    private void quad(float x1, float y1, float x2, float y2, float x3, float y3, float x4, float y4, float u1, float v1, float u2, float v2, int top, int bottom) {
        vertex(x1, y1, u1, v1, top);
        vertex(x2, y2, u1, v2, bottom);
        vertex(x3, y3, u2, v2, bottom);
        vertex(x4, y4, u2, v1, top);
    }

    private void vertex(float x, float y, float u, float v, int color) {
        MemoryUtil.memPutFloat(out, x);
        MemoryUtil.memPutFloat(out + 4, y);
        MemoryUtil.memPutFloat(out + 8, 0);
        MemoryUtil.memPutFloat(out + 12, u);
        MemoryUtil.memPutFloat(out + 16, v);
        MemoryUtil.memPutInt(out + 20, swap(color));
        out += 24;
    }

    private static int mix(int a, int b, float t) {
        int color = 0;
        for (int s = 0; s < 32; s += 8) {
            float x = a >>> s & 255, y = b >>> s & 255;
            color |= (int) (x + (y - x) * t + 0.5f) << s;
        }
        return color;
    }

    static void stepPetals(long data, int count, float dt, float time) {
        for (long p = data, stop = p + count * 40L; p < stop; p += 40) {
            float x = f(p, 0) + (0.012f + f(p, 3) * (float) Math.sin(time * 0.9f + f(p, 4))) * dt, y = f(p, 1) + f(p, 2) * dt;
            if (y > 1.04f) { y = -0.04f; x = (x + 0.37f) % 1; }
            if (x > 1.03f) x = -0.03f;
            else if (x < -0.03f) x = 1.03f;
            float turn = f(p, 4) + time * f(p, 5);
            MemoryUtil.memPutFloat(p, x);
            MemoryUtil.memPutFloat(p + 4, y);
            MemoryUtil.memPutFloat(p + 28, turn);
            MemoryUtil.memPutFloat(p + 32, 0.35f + 0.65f * Math.abs((float) Math.cos(turn * 1.7f)));
        }
    }
}
