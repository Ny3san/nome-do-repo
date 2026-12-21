package local.diagnostic;

import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import static org.lwjgl.glfw.GLFW.*;

public final class PanelClient implements ClientModInitializer {
    private static final Path LOG = FabricLoader.getInstance().getGameDir().resolve("logs/runtime.log");
    private boolean first = true, pending = true, held;

    private static void log(String phase, int rc) {
        String line = "%s phase=%s rc=%d thread=%s%n".formatted(Instant.now(), phase, rc,
            Thread.currentThread().getName().replace(' ', '_'));
        System.out.print(line);
        try {
            Files.createDirectories(LOG.getParent());
            Files.writeString(LOG, line, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException error) {
            System.err.println("phase=LOG_WRITE rc=1008 " + error);
        }
    }

    @Override public void onInitializeClient() {
        log("CLIENT_INIT", 0);
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        log("TICK_REGISTER", 0);
    }

    private void tick(Minecraft mc) {
        if (first) {
            log("FIRST_TICK", 0);
            first = false;
        }
        boolean down = glfwGetKey(mc.getWindow().handle(), GLFW_KEY_RIGHT_SHIFT) == GLFW_PRESS;
        boolean pressed = down && !held;
        held = down;
        if (!mc.isWindowActive() || mc.level == null || mc.player == null ||
            mc.screen != null || mc.getOverlay() != null || (!pending && !pressed)) return;
        Panel panel = new Panel();
        log(pending ? "AUTO_OPEN" : "SHIFT_OPEN", 0);
        mc.setScreen(panel);
        if (mc.screen == panel) {
            pending = false;
            log("MENU_OPEN", 0);
        } else log("MENU_OPEN", 1005);
    }

    private final class Panel extends Screen {
        private boolean rendered;

        Panel() { super(Component.literal("Dir Client")); }

        @Override protected void init() { log("SCREEN_INIT", 0); }

        @Override public boolean keyPressed(KeyEvent event) {
            if (event.key() == GLFW_KEY_RIGHT_SHIFT || event.key() == GLFW_KEY_ESCAPE) {
                held = true;
                log(event.key() == GLFW_KEY_ESCAPE ? "ESC_CLOSE" : "SHIFT_CLOSE", 0);
                onClose();
                return true;
            }
            return super.keyPressed(event);
        }

        @Override public boolean isPauseScreen() { return false; }

        @Override public void removed() {
            log("MENU_CLOSED", 0);
            super.removed();
        }

        @Override public void render(GuiGraphics g, int x, int y, float delta) {
            super.render(g, x, y, delta);
            int cx = width / 2, cy = height / 2;
            g.fill(cx-124, cy-47, cx+124, cy+47, 0xFA111827);
            g.fill(cx-124, cy-47, cx+124, cy-45, 0xFF5EEAD4);
            g.drawCenteredString(font, title, cx, cy-29, 0xFFFFFFFF);
            g.drawCenteredString(font, "Diagnóstico Fabric ativo", cx, cy-5, 0xFF5EEAD4);
            g.drawCenteredString(font, "Right Shift ou Esc para fechar", cx, cy+22, 0xFFCBD5E1);
            if (!rendered) {
                rendered = true;
                log("FIRST_FRAME", 0);
                log("UI_READY", 0);
            }
        }
    }
}
