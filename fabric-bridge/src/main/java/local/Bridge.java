package local;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.*;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import static org.lwjgl.glfw.GLFW.*;

public class Bridge implements ClientModInitializer {
    static final class Menu extends Screen {
        Menu() { super(Component.literal("Client diagnostics")); }
        public boolean charTyped(net.minecraft.client.input.CharacterEvent e) {
            if (Dispatch.active && e.codepoint()<128) Dispatch.input(Character.toLowerCase(e.codepoint()));
            return true;
        }
        public boolean keyPressed(net.minecraft.client.input.KeyEvent e) {
            if (Dispatch.active && (e.key()==GLFW_KEY_BACKSPACE || e.key()==GLFW_KEY_ENTER ||
                    e.key()==GLFW_KEY_LEFT || e.key()==GLFW_KEY_RIGHT || e.key()==GLFW_KEY_DELETE)) {
                Dispatch.input(-e.key());
                return true;
            }
            return super.keyPressed(e);
        }
        public boolean isPauseScreen() { return false; }
    }
    private static final Brightness brightness=new Brightness();
    private static boolean held, sprint, injected, ownedSprint, rejected, wasActive;
    private static long generation;
    private static int previous=-1;

    static boolean local(Minecraft mc) {
        var server=mc.getSingleplayerServer();
        return mc.level!=null && mc.player!=null && mc.isSingleplayer() && server!=null && !server.isPublished();
    }
    static boolean forward(Minecraft mc) {
        return mc.isWindowActive() && mc.screen==null && !mc.isPaused() && mc.player.isAlive()
            && !mc.player.isPassenger() && !mc.player.isSpectator() && !mc.player.isUsingItem()
            && mc.options.keyUp.isDown() && !mc.options.keyDown.isDown() && !mc.options.keyShift.isDown();
    }
    public static boolean sprintInput(KeyMapping key) {
        if (!Dispatch.active || !sprint) return false;
        var mc=Minecraft.getInstance();
        if (key!=mc.options.keySprint || !local(mc) || !forward(mc)) return false;
        if (!mc.player.isSprinting()) injected=true;
        return true;
    }
    static void apply(Minecraft mc,int command) {
        int gamma=(command & 255)-1;
        boolean allowed=local(mc);
        if (!allowed) gamma=-1;
        var option=mc.options.gamma();
        boolean ok=brightness.update(gamma,option::get,option::set);
        rejected=!ok && gamma>=0;
        if (injected && mc.player!=null && mc.player.isSprinting()) ownedSprint=true;
        injected=false;
        if (mc.options.keySprint.isDown()) ownedSprint=false;
        sprint=allowed && (command & 256)!=0 && forward(mc);
        if (!sprint) {
            if (ownedSprint && allowed && mc.player.isSprinting()) mc.player.setSprinting(false);
            ownedSprint=false;
        }
        if (command!=previous || rejected) {
            System.out.printf("[localclient] local=%s gamma=%s accepted=%s sprintInput=%s sprinting=%s%n",
                allowed,option.get(),ok,sprint,mc.player!=null && mc.player.isSprinting());
            previous=command;
        }
    }
    static void stop(Minecraft mc) {
        try { apply(mc,0); }
        finally {
            Dispatch.stop();
            wasActive=held=rejected=false;
            System.out.println("[localclient] stopped active="+Dispatch.active+" gamma="+mc.options.gamma().get());
        }
    }
    public void onInitializeClient() {
        Dispatch.abi();
        ClientWorldEvents.AFTER_CLIENT_WORLD_CHANGE.register((mc,level) -> {
            generation++;
            sprint=ownedSprint=injected=false;
            if (Dispatch.active) apply(mc,0);
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (!Dispatch.active) return;
            boolean allowed=local(mc);
            int flags=(allowed?1:0) | (allowed && forward(mc)?2:0) | (rejected?4:0);
            int command=Dispatch.tick(mc.level!=null,mc.getFps(),generation,
                mc.isWindowActive(),mc.isPaused(),mc.screen!=null,flags);
            apply(mc,command);
            boolean key=glfwGetKey(mc.getWindow().handle(),GLFW_KEY_RIGHT_SHIFT)==GLFW_PRESS;
            boolean preview=!wasActive && allowed && Boolean.getBoolean("client.preview");
            wasActive=true;
            if ((key && !held) || preview) {
                if (mc.screen instanceof Menu) mc.setScreen(null);
                else if (mc.screen==null) mc.setScreen(new Menu());
            }
            held=key;
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> { if (Dispatch.active) stop(mc); });
        net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents.AFTER_ENTITIES.register(ctx -> Overlay.render(ctx));
    }
    public static void draw() {
        if (!Dispatch.active) return;
        var mc=Minecraft.getInstance();
        var win=mc.getWindow();
        boolean open=mc.screen instanceof Menu;
        if (win.getScreenWidth()<=0 || win.getScreenHeight()<=0) return;
        if (Dispatch.frame(win.getWidth(),win.getHeight(),
            mc.mouseHandler.xpos()*win.getWidth()/win.getScreenWidth(),
            mc.mouseHandler.ypos()*win.getHeight()/win.getScreenHeight(),
            mc.isWindowActive() && glfwGetMouseButton(win.handle(),0)==GLFW_PRESS,open)) {
            stop(mc);
            if (open) mc.setScreen(null);
        }
    }
}
