package dev.pitufos.client.gui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.pitufos.client.render.Colors;
import dev.pitufos.client.render.Render3D;
import dev.pitufos.client.render.ThroughWalls;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;

import static dev.pitufos.client.gui.UiAtlas.*;

/** One reusable billboard per player. Local units match the menu's font and spacing. */
public final class PlayerOverlay implements SubmitNodeCollector.CustomGeometryRenderer {
    public String name, distance;
    public float health, barWidth, alpha;
    public int tint, healthColor;
    private float height, depth, half;
    private boolean through;

    public void submit(LevelRenderContext ctx, Camera camera, double x, double bottom, double z,
                       double tall, double radius, float scale, boolean walls) {
        through = walls;
        float projected = (float) (camera.upVector().y() * tall / scale);
        height = Math.max(18, projected);
        depth = (float) (-camera.forwardVector().y() * tall / scale);
        half = (float) (radius / scale);
        var pose = ctx.poseStack();
        pose.pushPose();
        pose.translate(x, bottom, z);
        pose.mulPose(camera.rotation());
        if (walls) pose.translate(0, (projected - height) * scale / 2, 0);
        pose.scale(scale, -scale, scale);
        ThroughWalls.collector(ctx, through, Render3D.LABELS).submitCustomGeometry(pose,
                through ? RenderTypes.textSeeThrough(ID) : RenderTypes.text(ID), this);
        pose.popPose();
    }

    @Override public void render(PoseStack.Pose p, VertexConsumer v) {
        if (name != null) tag(p, v, name, 0, -height - 10, depth);
        if (distance != null) {
            // Keep depth-tested text beside the legs so the floor doesn't cover it.
            float side = through ? 0 : half + 7 + width(distance, 1) * 0.5f;
            tag(p, v, distance, side, through ? 10 : -10, 0);
        }
        if (health < 0 || height < 5) return;
        float x = -half - barWidth * 0.5f - 4;
        capsule(p, v, x, 0, height, barWidth + 2, 0xDC0B1019);
        if (health > 0) capsule(p, v, x, 1, Math.max(1, (height - 2) * health), barWidth, healthColor);
    }

    private void tag(PoseStack.Pose p, VertexConsumer v, String text, float center, float y, float z) {
        float left = center - width(text, 1) * 0.5f;
        float right = center + (center - left);
        int disc = Icons.DISC.ordinal() * CELL;
        quad(p, v, left - 3, y - 6, right + 3, y + 6, z, z, disc + 10, 10, disc + 14, 14, 0xAD090B10);
        for (int i = 0; i < text.length(); i++) {
            int ch = text.charAt(i);
            int u = ch % 16 * CELL, t = ch / 16 * CELL;
            if (ch != ' ') quad(p, v, left - 1.5f, y - 5.5f, left + 10.5f, y + 6.5f,
                    z + 0.02f, z + 0.02f, u, t, u + CELL, t + CELL, tint);
            left += advances[ch] / 2;
        }
    }

    // Split the atlas disc into two caps and stretch its middle along the player's vertical axis.
    private void capsule(PoseStack.Pose p, VertexConsumer v, float x, float start, float length, float w, int color) {
        float cap = Math.min(w, length) * 0.5f;
        float l = x - w / 2, r = x + w / 2, top = -start - length, bottom = -start;
        float slope = -depth / height, dz = start > 0 ? 0.04f : 0;
        float a = top * slope + dz, b = bottom * slope + dz, d = cap * slope;
        int u = Icons.DISC.ordinal() * CELL;
        quad(p, v, l, top, r, top + cap, a, a + d, u, 0, u + 24, 12, color);
        if (length > cap * 2)
            quad(p, v, l, top + cap, r, bottom - cap, a + d, b - d, u, 12, u + 24, 12, color);
        quad(p, v, l, bottom - cap, r, bottom, b - d, b, u, 12, u + 24, 24, color);
    }

    private void quad(PoseStack.Pose p, VertexConsumer v, float l, float t, float r, float b, float z0, float z1,
                      float u0, float v0, float u1, float v1, int color) {
        int c = Colors.mulAlpha(color, alpha);
        u0 /= SIZE; u1 /= SIZE; v0 /= HEIGHT; v1 /= HEIGHT;
        v.addVertex(p, l, t, z0).setUv(u0, v0).setLight(0xF000F0).setColor(c);
        v.addVertex(p, l, b, z1).setUv(u0, v1).setLight(0xF000F0).setColor(c);
        v.addVertex(p, r, b, z1).setUv(u1, v1).setLight(0xF000F0).setColor(c);
        v.addVertex(p, r, t, z0).setUv(u1, v0).setLight(0xF000F0).setColor(c);
    }
}
