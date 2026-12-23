package dev.pitufos.client.render;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.world.phys.AABB;
import org.lwjgl.system.MemoryUtil;

/** Box targets stored as 56-byte records in a direct buffer, ready for the native renderer. */
public final class TargetSet {
    public static final int REC = 56;
    private ByteBuffer buf = alloc(256);
    private int n;

    // Off-heap memory freed explicitly (not left to the GC) so a layer release really gives it back.
    private static ByteBuffer alloc(int recs) { return MemoryUtil.memAlloc(recs * REC).order(ByteOrder.nativeOrder()); }

    public void clear() { n = 0; }

    /** WORLD layer release: frees the record buffer and keeps only a tiny one for reuse. */
    public void release() {
        n = 0;
        MemoryUtil.memFree(buf);
        buf = alloc(16);
    }
    public int size() { return n; }
    ByteBuffer buffer() { return buf; }

    public void add(AABB b, int type, int dyeRgb) {
        add(b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ, type, dyeRgb);
    }

    public void add(double x1, double y1, double z1, double x2, double y2, double z2, int type, int dyeRgb) {
        if ((n + 1) * REC > buf.capacity()) {
            ByteBuffer bigger = alloc(n * 2 + 16);
            buf.limit(n * REC);
            bigger.put(buf.position(0));
            bigger.position(0); // memAddress() includes the position; the native side must read from record 0
            MemoryUtil.memFree(buf);
            buf = bigger;
        }
        int o = n * REC;
        buf.putDouble(o, x1).putDouble(o + 8, y1).putDouble(o + 16, z1);
        buf.putDouble(o + 24, x2).putDouble(o + 32, y2).putDouble(o + 40, z2);
        buf.putInt(o + 48, type).putInt(o + 52, dyeRgb);
        n++;
    }
}
