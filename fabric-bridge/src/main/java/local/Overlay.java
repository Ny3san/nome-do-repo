package local;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;

// Outlines for StorageESP and SpawnerFinder. Only loaded chunks of a private world are scanned.
final class Overlay {
    private Overlay() {}

    static void render(WorldRenderContext ctx) {
        if (!Dispatch.active) return;
        var mc = Minecraft.getInstance();
        if (!Bridge.local(mc)) return;
        int[] data = Dispatch.overlay();
        if (data == null || data.length < 6 || data[0] == 0) return;
        int mask = data[0];
        int range = data[1];
        var level = mc.level;
        var player = mc.player;
        var cam = mc.gameRenderer.getMainCamera().position();
        PoseStack.Pose pose = ctx.matrices().last();
        VertexConsumer lines = ctx.consumers().getBuffer(RenderTypes.lines());
        int pcx = player.blockPosition().getX() >> 4;
        int pcz = player.blockPosition().getZ() >> 4;
        int radius = range / 16 + 1;
        double limit = (double) range * range;
        for (int cx = pcx - radius; cx <= pcx + radius; ++cx) {
            for (int cz = pcz - radius; cz <= pcz + radius; ++cz) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    int kind = kindOf(be);
                    if (kind < 0 || (mask & (1 << kind)) == 0) continue;
                    BlockPos pos = be.getBlockPos();
                    double dx = pos.getX() + 0.5 - player.getX();
                    double dy = pos.getY() + 0.5 - player.getY();
                    double dz = pos.getZ() + 0.5 - player.getZ();
                    if (dx * dx + dy * dy + dz * dz > limit) continue;
                    int argb = data[2 + kind];
                    float a = ((argb >>> 24) & 255) / 255f;
                    float r = ((argb >> 16) & 255) / 255f;
                    float g = ((argb >> 8) & 255) / 255f;
                    float b = (argb & 255) / 255f;
                    double x0 = pos.getX() - cam.x, y0 = pos.getY() - cam.y, z0 = pos.getZ() - cam.z;
                    box(lines, pose, x0, y0, z0, x0 + 1, y0 + 1, z0 + 1, r, g, b, a);
                }
            }
        }
    }

    // Twelve edges of an axis-aligned box, drawn as line segments.
    private static void box(VertexConsumer out, PoseStack.Pose pose, double x0, double y0, double z0,
                            double x1, double y1, double z1, float r, float g, float b, float a) {
        double[][] p = {
            {x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1},
            {x0, y1, z0}, {x1, y1, z0}, {x1, y1, z1}, {x0, y1, z1}};
        int[][] edges = {{0,1},{1,2},{2,3},{3,0},{4,5},{5,6},{6,7},{7,4},{0,4},{1,5},{2,6},{3,7}};
        for (int[] e : edges) {
            double[] s = p[e[0]], t = p[e[1]];
            float dx = (float) (t[0] - s[0]), dy = (float) (t[1] - s[1]), dz = (float) (t[2] - s[2]);
            float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (len == 0f) continue;
            vertex(out, pose, s, dx / len, dy / len, dz / len, r, g, b, a);
            vertex(out, pose, t, dx / len, dy / len, dz / len, r, g, b, a);
        }
    }

    private static void vertex(VertexConsumer out, PoseStack.Pose pose, double[] v,
                               float nx, float ny, float nz, float r, float g, float b, float a) {
        out.addVertex(pose, (float) v[0], (float) v[1], (float) v[2])
            .setColor(r, g, b, a)
            .setNormal(pose, nx, ny, nz)
            .setLineWidth(2f);
    }

    // 0 chest, 1 hopper, 2 shulker box, 3 spawner, -1 not tracked.
    private static int kindOf(BlockEntity be) {
        if (be instanceof ChestBlockEntity) return 0;
        if (be instanceof HopperBlockEntity) return 1;
        if (be instanceof ShulkerBoxBlockEntity) return 2;
        if (be instanceof SpawnerBlockEntity) return 3;
        return -1;
    }
}
