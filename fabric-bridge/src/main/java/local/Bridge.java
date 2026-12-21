package local;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.*;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import static org.lwjgl.glfw.GLFW.*;

public class Bridge implements ClientModInitializer {
    static final class Menu extends Screen {
        private boolean rendered;

        Menu() { super(Component.literal("Dir Client")); }

        @Override
        protected void init() {
            super.init();
            RuntimeLog.log("SCREEN_INIT", 0, "width=" + width + " height=" + height);
        }

        @Override
        public boolean charTyped(net.minecraft.client.input.CharacterEvent e) {
            if (Dispatch.active && e.codepoint() < 128) {
                Dispatch.input(Character.toLowerCase(e.codepoint()));
            }
            return true;
        }

        @Override
        public boolean keyPressed(net.minecraft.client.input.KeyEvent e) {
            int key = e.key();
            if (key == GLFW_KEY_ESCAPE) {
                RuntimeLog.log("ESC_CLOSE", 0);
                onClose();
                return true;
            }
            if (key == GLFW_KEY_RIGHT_SHIFT) {
                // Toggle is handled by Bridge.tick on the GLFW key-down edge;
                // swallow repeats here so holding Shift cannot flicker the menu.
                return true;
            }
            if (Dispatch.active && (key == GLFW_KEY_BACKSPACE || key == GLFW_KEY_ENTER
                    || key == GLFW_KEY_LEFT || key == GLFW_KEY_RIGHT || key == GLFW_KEY_DELETE)) {
                Dispatch.input(-key);
                return true;
            }
            return super.keyPressed(e);
        }

        @Override
        public void onClose() {
            RuntimeLog.log("MENU_CLOSE", 0);
            super.onClose();
        }

        @Override
        public void removed() {
            RuntimeLog.log("MENU_REMOVED", 0);
            super.removed();
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            super.render(graphics, mouseX, mouseY, partialTick);
            boolean nativeUi = Dispatch.active && Dispatch.uiReady();
            if (!nativeUi) {
                int panelWidth = Math.max(260, Math.min(380, width - 40));
                int panelHeight = 150;
                int x0 = (width - panelWidth) / 2;
                int y0 = (height - panelHeight) / 2;
                graphics.fill(x0, y0, x0 + panelWidth, y0 + panelHeight, 0xE6111827);
                graphics.fill(x0, y0, x0 + panelWidth, y0 + 2, 0xFF5EEAD4);
                graphics.drawCenteredString(font, title, width / 2, y0 + 22, 0xFFFFFFFF);
                String status = Dispatch.active
                        ? "Runtime nativo ativo (ImGui inicializando)"
                        : "Runtime nativo inativo - painel Java";
                graphics.drawCenteredString(font, status, width / 2, y0 + 56, 0xFF94A3B8);
                graphics.drawCenteredString(font, "Right Shift ou Esc para fechar", width / 2, y0 + 96, 0xFF5EEAD4);
            }
            if (!rendered) {
                rendered = true;
                RuntimeLog.log("FIRST_FRAME", 0, "renderer=" + (nativeUi ? "imgui" : "java-fallback"));
                RuntimeLog.log("UI_READY", 0, "renderer=" + (nativeUi ? "imgui" : "java-fallback"));
            }
        }

        @Override
        public boolean isPauseScreen() { return false; }
    }

    private static final Brightness brightness = new Brightness();
    private static boolean shiftHeld;
    private static boolean suppressShiftOpen;
    private static boolean autoOpenPending = true;
    private static boolean firstTickLogged;
    private static boolean reportedNativeError;
    private static boolean sprint, injected, ownedSprint, rejected;
    private static long generation;
    private static long lastDrawNanos;
    private static int previous = -1;

    static void consumeShiftUntilRelease() {
        suppressShiftOpen = true;
        shiftHeld = true;
    }

    static boolean local(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        return mc.level != null && mc.player != null && mc.isSingleplayer() && server != null && !server.isPublished();
    }

    static boolean forward(Minecraft mc) {
        return mc.isWindowActive() && mc.screen == null && !mc.isPaused() && mc.player.isAlive()
                && !mc.player.isPassenger() && !mc.player.isSpectator() && !mc.player.isUsingItem()
                && mc.options.keyUp.isDown() && !mc.options.keyDown.isDown() && !mc.options.keyShift.isDown();
    }

    public static boolean sprintInput(KeyMapping key) {
        if (!Dispatch.active || !sprint) return false;
        var mc = Minecraft.getInstance();
        if (key != mc.options.keySprint || !local(mc) || !forward(mc)) return false;
        if (!mc.player.isSprinting()) injected = true;
        return true;
    }

    static void apply(Minecraft mc, int command) {
        int gamma = (command & 255) - 1;
        boolean allowed = local(mc);
        if (!allowed) gamma = -1;
        var option = mc.options.gamma();
        boolean ok = brightness.update(gamma, option::get, option::set);
        rejected = !ok && gamma >= 0;
        if (injected && mc.player != null && mc.player.isSprinting()) ownedSprint = true;
        injected = false;
        if (mc.options.keySprint.isDown()) ownedSprint = false;
        sprint = allowed && (command & 256) != 0 && forward(mc);
        if (!sprint) {
            if (ownedSprint && allowed && mc.player.isSprinting()) mc.player.setSprinting(false);
            ownedSprint = false;
        }
        if (command != previous || rejected) {
            System.out.printf("[localclient] local=%s gamma=%s accepted=%s sprintInput=%s sprinting=%s%n",
                    allowed, option.get(), ok, sprint, mc.player != null && mc.player.isSprinting());
            previous = command;
        }
    }

    static void stop(Minecraft mc) {
        try {
            apply(mc, 0);
        } finally {
            if (Dispatch.active) Dispatch.stop();
            sprint = injected = ownedSprint = rejected = false;
            RuntimeLog.log("RUNTIME_STOP", 0, "active=" + Dispatch.active + " gamma=" + mc.options.gamma().get());
            System.out.println("[localclient] stopped active=" + Dispatch.active + " gamma=" + mc.options.gamma().get());
        }
    }

    private static void openMenu(Minecraft mc, String autoPhase) {
        try {
            Menu menu = new Menu();
            mc.setScreen(menu);
            if (mc.screen instanceof Menu) {
                if (autoPhase != null) {
                    autoOpenPending = false;
                    RuntimeLog.log(autoPhase, 0);
                }
                RuntimeLog.log("MENU_OPEN", 0, "auto=" + (autoPhase != null));
            } else {
                RuntimeLog.log(autoPhase != null ? autoPhase : "MENU_OPEN", 1005, "setScreen rejected");
            }
        } catch (Throwable error) {
            reportNativeError("OPEN_MENU", error);
            if (autoPhase != null) RuntimeLog.log(autoPhase, 1005, "exception=" + error);
        }
    }

    private static void reportNativeError(String where, Throwable error) {
        if (!reportedNativeError) {
            reportedNativeError = true;
            RuntimeLog.log("NATIVE_ERROR", 1, where + "=" + error);
        }
        error.printStackTrace();
    }

    private void tick(Minecraft mc) {
        try {
            if (!firstTickLogged) {
                firstTickLogged = true;
                RuntimeLog.log("FIRST_TICK", 0,
                        "world=" + (mc.level != null) + " player=" + (mc.player != null)
                                + " dispatchActive=" + Dispatch.active + " screen=" + mc.screen);
            }

            if (Dispatch.active) {
                boolean allowed = local(mc);
                int flags = (allowed ? 1 : 0) | (allowed && forward(mc) ? 2 : 0) | (rejected ? 4 : 0);
                int command = Dispatch.tick(mc.level != null, mc.getFps(), generation,
                        mc.isWindowActive(), mc.isPaused(), mc.screen != null, flags);
                apply(mc, command);
            }

            var window = mc.getWindow();
            long handle = window != null ? window.handle() : 0L;
            boolean keyDown = handle != 0L && glfwGetKey(handle, GLFW_KEY_RIGHT_SHIFT) == GLFW_PRESS;
            boolean shiftPressed = keyDown && !shiftHeld;
            shiftHeld = keyDown;
            if (!keyDown) suppressShiftOpen = false;

            // Auto-open waits for a real world/player and never consumes the attempt early.
            // It intentionally replaces any pause/loading screen (e.g. when unfocused).
            if (autoOpenPending && mc.level != null && mc.player != null) {
                openMenu(mc, "AUTO_OPEN");
            } else if (shiftPressed && !suppressShiftOpen) {
                if (mc.screen instanceof Menu) {
                    RuntimeLog.log("SHIFT_CLOSE", 0);
                    RuntimeLog.log("MENU_CLOSE", 0, "via=shift");
                    consumeShiftUntilRelease();
                    mc.setScreen(null);
                } else if (mc.screen == null) {
                    RuntimeLog.log("SHIFT_OPEN", 0);
                    consumeShiftUntilRelease();
                    openMenu(mc, null);
                }
            }
        } catch (Throwable error) {
            reportNativeError("TICK", error);
        }
    }

    @Override
    public void onInitializeClient() {
        Dispatch.abi();
        RuntimeLog.log("CLIENT_INIT", 0, "thread=" + Thread.currentThread().getName());
        ClientWorldEvents.AFTER_CLIENT_WORLD_CHANGE.register((mc, level) -> {
            generation++;
            sprint = ownedSprint = injected = false;
            if (Dispatch.active) apply(mc, 0);
        });
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        RuntimeLog.log("TICK_REGISTER", 0);
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> { if (Dispatch.active) stop(mc); });
        net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents.AFTER_ENTITIES.register(ctx -> Overlay.render(ctx));
    }

    public static void draw() {
        var mc = Minecraft.getInstance();
        if (mc == null || !(mc.screen instanceof Menu) || !Dispatch.active) return;
        long now = System.nanoTime();
        if (lastDrawNanos != 0 && now - lastDrawNanos < 1_000_000L) return;
        lastDrawNanos = now;
        var win = mc.getWindow();
        if (win == null || win.getScreenWidth() <= 0 || win.getScreenHeight() <= 0) return;
        try {
            boolean stop = Dispatch.frame(win.getWidth(), win.getHeight(),
                    mc.mouseHandler.xpos() * win.getWidth() / win.getScreenWidth(),
                    mc.mouseHandler.ypos() * win.getHeight() / win.getScreenHeight(),
                    mc.isWindowActive() && glfwGetMouseButton(win.handle(), 0) == GLFW_PRESS,
                    true);
            if (stop) {
                stop(mc);
                if (mc.screen instanceof Menu) mc.setScreen(null);
            }
        } catch (Throwable error) {
            reportNativeError("FRAME", error);
        }
    }
}
