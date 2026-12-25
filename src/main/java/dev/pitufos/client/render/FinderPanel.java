package dev.pitufos.client.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.config.GuiSettings;
import dev.pitufos.client.gui.ClickGuiScreen;
import dev.pitufos.client.gui.UiAtlas;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.mixin.RenderPipelinesAccessor;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** The HUD card shared by the finder modules, on an animated liquid-glass background. */
public final class FinderPanel {

    private static final RenderPipeline GLASS = glassPipeline("liquid_glass", false);
    private static final RenderPipeline GLASS_PARTICLES = glassPipeline("liquid_glass_particles", true);

    private static RenderPipeline glassPipeline(String name, boolean particles) {
        var builder = RenderPipeline.builder(RenderPipelinesAccessor.guiTexturedSnippet())
            .withLocation(Identifier.fromNamespaceAndPath(PitufosClient.MOD_ID, "pipeline/" + name))
            .withFragmentShader(Identifier.fromNamespaceAndPath(PitufosClient.MOD_ID, "core/liquid_glass"));
        if (particles) builder.withShaderDefine("PARTICLES");
        return builder.build();
    }

    private static final Identifier DUMMY = Identifier.fromNamespaceAndPath(PitufosClient.MOD_ID, "textures/gui/avatar.png");

    // built on first draw: item components are not bound yet when modules are constructed
    private static final Map<Item, ItemStack> ICONS = new IdentityHashMap<>();

    static {
        Layers.onRelease(Layers.Layer.WORLD, ICONS::clear);
    }

    private FinderPanel() {}

    public static ItemStack icon(Item item) {
        return ICONS.computeIfAbsent(item, ItemStack::new);
    }

    private static final float TITLE = 1.32f, DETAIL = 1.08f, BADGE = 1.02f;
    public static final int HEADER = 46;

    public static int width(GuiGraphicsExtractor g, String title, String detail, String badge, int min) {
        int content = Math.max(UiAtlas.width(title, TITLE) + UiAtlas.width(badge, BADGE) + 20,
                UiAtlas.width(detail, DETAIL));
        return Math.min(g.guiWidth() - 12, Math.clamp(content + 55, min, 254));
    }

    public static void header(GuiGraphicsExtractor g, int x, int y, int w, int h, ItemStack stack,
                              String title, String detail, String badge, int accent) {
        int light = Colors.lerp(accent | 0xFF000000, 0xFFFFFFFF, 0.48f);
        glass(g, x, y, w, h, accent);
        ClickGuiScreen.roundedSurface(g, x + 7, y + 7, 32, 32, 8,
                Colors.alpha(accent, 0x51), Colors.alpha(accent, 0x19), 0);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(x + 11, y + 11);
        pose.scale(1.5f, 1.5f);
        g.fakeItem(stack, 0, 0);
        pose.popMatrix();
        int bw = UiAtlas.width(badge, BADGE) + 12, bx = x + w - bw - 8;
        ClickGuiScreen.roundedSurface(g, bx, y + 7, bw, 16, 8, Colors.alpha(accent, 0x42), Colors.alpha(accent, 0x24), 0);
        UiAtlas.text(g, badge, bx + 6, y + 11, light, BADGE);
        UiAtlas.text(g, UiAtlas.fit(title, bx - x - 51, TITLE), x + 46, y + 10, 0xFFF9FAFF, TITLE);
        UiAtlas.text(g, UiAtlas.fit(detail, w - 54, DETAIL), x + 46, y + 27, 0xFFD0D7E9, DETAIL);
    }

    /** Animated liquid-glass slab (shaders/core/liquid_glass.fsh); the clock travels in the integer part of u. */
    private static void glass(GuiGraphicsExtractor g, int x, int y, int w, int h, int accent) {
        float frame = GuiSettings.reducedMotion() ? 0 : (System.currentTimeMillis() >> 4) & 2047;
        g.blit(GuiSettings.PARTICLES.on() ? GLASS_PARTICLES : GLASS, DUMMY, x, y, frame, 0f, w, h, 1, 1, 1, 1,
            Colors.alpha(accent, Math.round(GuiSettings.TRANSLUCENCY.flt() / 100f * 255)));
    }

}
