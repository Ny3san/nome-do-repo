package local;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

// Development source only. After closing the panel, supply one second
// of forward input in the disposable test world and report vanilla state.
public class WalkCheck implements ClientModInitializer {
    int elapsed;
    boolean seen, down, ran;
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (elapsed>=26) return;
            boolean valid=Dispatch.active && Bridge.local(mc) &&
                mc.getSingleplayerServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                    .normalize().getFileName().toString().equals("M5Test");
            if (valid && mc.screen instanceof Bridge.Menu) seen=true;
            if (!valid || !seen || !mc.isWindowActive() || mc.screen!=null || mc.isPaused()) {
                if (down) { mc.options.keyUp.setDown(false); down=false; elapsed=26; }
                return;
            }
            if (++elapsed==1) {
                if(mc.options.keyUp.isDown() || mc.options.keySprint.isDown()) { elapsed=26; return; }
                mc.options.keyUp.setDown(true);
                down=true;
            }
            if (elapsed<21 && mc.player.isSprinting()) ran=true;
            if (elapsed==21) { mc.options.keyUp.setDown(false); down=false; }
            if (elapsed==26) {
                System.out.println("[M5Test] sprint observed="+ran+" released="+!mc.player.isSprinting());
                mc.setScreen(new Bridge.Menu());
            }
        });
    }
}
