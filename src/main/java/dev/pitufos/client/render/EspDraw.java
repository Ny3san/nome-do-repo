package dev.pitufos.client.render;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Camera;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Shared helpers for the ESP style modules. */
public final class EspDraw {
    public static final String[] STYLES = {"Outline", "Fill", "Both"};

    public static Vec3 cameraPos() {
        Camera cam = Minecraft.getInstance().gameRenderer.mainCamera();
        return cam.position();
    }

    /** This frame's view bobbing, captured by GameRendererMixin. */
    public static final Matrix4f BOB = new Matrix4f();

    /** World point that lands on the crosshair, used as the origin of tracers. */
    public static Vec3 tracerOrigin() { return unbob(0.6f); }

    /** Where the bobbing really puts the camera: points in line with it share a pixel. */
    public static Vec3 tracerEye() { return unbob(0); }

    private static Vec3 unbob(float ahead) {
        Camera cam = Minecraft.getInstance().gameRenderer.mainCamera();
        // undo the bobbing the projection will apply, so walking and jumping do not move the start point
        Vector3f p = BOB.invert(new Matrix4f()).transformPosition(new Vector3f(0, 0, -ahead)).rotate(cam.rotation());
        return cam.position().add(p.x, p.y, p.z);
    }

    /**
     * @param distFade 0..1 multiplier applied to alpha (1 = fully visible)
     */
    public static void target(Render3D.Batch batch, AABB box, String style, int outline, int fill, float lineWidth,
                              boolean tracer, int tracerColor, Vec3 tracerFrom, float distFade) {
        if (!style.equals("Fill")) batch.outline(box, Colors.mulAlpha(outline, distFade), lineWidth);
        if (!style.equals("Outline")) batch.fill(box, Colors.mulAlpha(fill, distFade));
        if (tracer) batch.line(tracerFrom, box.getCenter(), Colors.mulAlpha(tracerColor, distFade), Math.max(1f, lineWidth * 0.75f));
    }

    /** Per-frame camera snapshot used to skip targets that cannot be on screen. */
    public static final class View {
        public final Vec3 cam;
        private final double fx, fy, fz;
        /** Cone around the view direction that holds the whole screen. */
        final double coneCos, coneSin;
        public double fx() { return fx; }
        public double fy() { return fy; }
        public double fz() { return fz; }

        private View() {
            Camera c = Minecraft.getInstance().gameRenderer.mainCamera();
            cam = c.position();
            Vector3f f = new Vector3f(0, 0, -1).rotate(c.rotation());
            fx = f.x; fy = f.y; fz = f.z;
            var window = Minecraft.getInstance().getWindow();
            double corner = Math.hypot(1, (double) window.getWidth() / Math.max(1, window.getHeight()));
            // 8 degrees to spare for view bobbing
            double angle = Math.min(Math.atan(Math.tan(Math.toRadians(c.getFov()) * 0.5) * corner) + Math.toRadians(8), Math.toRadians(89));
            coneCos = Math.cos(angle);
            coneSin = Math.sin(angle);
        }

        /** Squared distance from the camera to a point. */
        public double dist2(double x, double y, double z) {
            double dx = x - cam.x, dy = y - cam.y, dz = z - cam.z;
            return dx * dx + dy * dy + dz * dz;
        }

        /** False when the point lies behind the camera plane by more than {@code margin} blocks. */
        public boolean inFront(double x, double y, double z, double margin) {
            return (x - cam.x) * fx + (y - cam.y) * fy + (z - cam.z) * fz > -margin;
        }

        /** False when a sphere around the point is certainly off screen. */
        public boolean onScreen(double x, double y, double z, double radius) {
            double along = (x - cam.x) * fx + (y - cam.y) * fy + (z - cam.z) * fz;
            return Math.sqrt(Math.max(0, dist2(x, y, z) - along * along)) * coneCos - along * coneSin <= radius;
        }
    }

    public static View view() { return new View(); }

    private EspDraw() {}
}
