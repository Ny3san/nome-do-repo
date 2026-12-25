package dev.pitufos.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.pitufos.client.mixin.LivingEntityRendererAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** Bones of a player in the pose vanilla draws: the player's own model is posed and its joints are read back. */
public final class Skeleton {
    /** {@code AvatarRenderer.scale} and {@code LivingEntityRenderer.submit}. */
    private static final float SCALE = 0.9375f, FEET = -1.501f, PIXEL = 1 / 16f;

    private final PoseStack pose = new PoseStack();
    private final Vector3f from = new Vector3f(), to = new Vector3f();
    private AvatarRenderState state;
    private double x, y, z;

    public void release() { state = null; }

    public void draw(Render3D.Batch batch, Player player, int color, float width) {
        if (!(player instanceof AbstractClientPlayer p)) return;
        Minecraft mc = Minecraft.getInstance();
        var renderer = mc.getEntityRenderDispatcher().getPlayerRenderer(p);
        if (state == null) state = renderer.createRenderState();
        renderer.extractRenderState(p, state, mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
        Vec3 offset = renderer.getRenderOffset(state);
        x = state.x + offset.x;
        y = state.y + offset.y;
        z = state.z + offset.z;

        pose.pushPose();
        var bed = state.hasPose(Pose.SLEEPING) ? state.bedOrientation : null;
        if (bed != null) pose.translate(-bed.getStepX() * (state.eyeHeight - 0.1f), 0, -bed.getStepZ() * (state.eyeHeight - 0.1f));
        pose.scale(state.scale, state.scale, state.scale);
        ((LivingEntityRendererAccessor) renderer).pitufos$setupRotations(state, pose, state.bodyRot, state.scale);
        pose.scale(-SCALE, -SCALE, SCALE);
        pose.translate(0, FEET, 0);

        var model = renderer.getModel();
        model.setupAnim(state);
        model.root().translateAndRotate(pose);
        bone(batch, model.head, 0, -8, color, width);
        bone(batch, model.body, 0, 12, color, width);
        bone(batch, model.rightArm, -1, 10, color, width);
        bone(batch, model.leftArm, 1, 10, color, width);
        bone(batch, model.rightLeg, 0, 12, color, width);
        bone(batch, model.leftLeg, 0, 12, color, width);
        joint(model.rightArm, from);
        joint(model.leftArm, to);
        line(batch, color, width);
        joint(model.rightLeg, from);
        joint(model.leftLeg, to);
        line(batch, color, width);
        pose.popPose();
    }

    private void joint(ModelPart part, Vector3f out) {
        pose.last().pose().transformPosition(part.x * PIXEL, part.y * PIXEL, part.z * PIXEL, out);
    }

    /** From the joint of {@code part} to a point in its own turned space, in pixels of the model. */
    private void bone(Render3D.Batch batch, ModelPart part, float endX, float endY, int color, float width) {
        joint(part, from);
        pose.pushPose();
        part.translateAndRotate(pose);
        pose.last().pose().transformPosition(endX * PIXEL, endY * PIXEL, 0, to);
        pose.popPose();
        line(batch, color, width);
    }

    private void line(Render3D.Batch batch, int color, float width) {
        batch.line(x + from.x, y + from.y, z + from.z, x + to.x, y + to.y, z + to.z, color, width);
    }
}
