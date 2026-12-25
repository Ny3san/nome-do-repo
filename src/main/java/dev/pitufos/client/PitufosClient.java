package dev.pitufos.client;

import dev.pitufos.client.command.PitufosCommands;
import dev.pitufos.client.config.ConfigManager;
import dev.pitufos.client.config.Profiles;
import dev.pitufos.client.gui.ClickGuiScreen;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.module.ModuleManager;
import dev.pitufos.client.setting.KeybindSetting;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PitufosClient implements ClientModInitializer {
    public static final String MOD_ID = "pitufosclient";
    public static final String NAME = "Los Pitufos";
    public static final Logger LOGGER = LoggerFactory.getLogger(NAME);

    /** Controls category shared by every key mapping of this client. */
    public static final KeyMapping.Category KEYS = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));

    private static ModuleManager modules;
    public static KeyMapping openGuiKey;

    /** The menu key as the keybind list sees it. Minecraft's own Controls own it, so it is the same in every profile. */
    public static final KeybindSetting OPEN_GUI = new KeybindSetting("Open ClickGUI", GLFW.GLFW_KEY_RIGHT_SHIFT, null, () -> {}) {
        @Override public Integer get() { return KeyMappingHelper.getBoundKeyOf(openGuiKey).getValue(); }

        /** Clearing it gives the default back: without a key the menu could not be opened again. */
        @Override public void set(Integer key) {
            int k = key < 0 ? getDefault() : key;
            openGuiKey.setKey((k <= GLFW.GLFW_MOUSE_BUTTON_LAST ? InputConstants.Type.MOUSE : InputConstants.Type.KEYSYM).getOrCreate(k));
            KeyMapping.resetMapping();
            Minecraft.getInstance().options.save();
        }
    };

    public static ModuleManager modules() { return modules; }

    @Override
    public void onInitializeClient() {
        modules = new ModuleManager();
        Profiles.init();
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> PitufosCommands.register(dispatcher));

        openGuiKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.pitufosclient.open_gui", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, KEYS));

        ClientTickEvents.START_CLIENT_TICK.register(client -> modules.preTick());
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openGuiKey.consumeClick()) {
                if (client.gui.screen() == null && client.player != null) client.gui.setScreen(ClickGuiScreen.open());
            }
            Layers.tick(client.level);
            Profiles.tick(client);
            modules.tick();
            ConfigManager.tick();
        });

        LevelRenderEvents.COLLECT_SUBMITS.register(modules::render3d);
        ClientLifecycleEvents.CLIENT_STOPPING.register(c -> ConfigManager.save());
        LOGGER.info("{} loaded", NAME);
    }
}
