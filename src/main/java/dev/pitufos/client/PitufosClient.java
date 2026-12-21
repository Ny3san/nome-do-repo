package dev.pitufos.client;

import dev.pitufos.client.config.ConfigManager;
import dev.pitufos.client.gui.ClickGuiScreen;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.module.ModuleManager;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.KeyMapping;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PitufosClient implements ClientModInitializer {
    public static final String MOD_ID = "pitufosclient";
    public static final String NAME = "Los Pitufos";
    public static final Logger LOGGER = LoggerFactory.getLogger(NAME);

    private static ModuleManager modules;
    public static KeyMapping openGuiKey;

    public static ModuleManager modules() { return modules; }

    @Override
    public void onInitializeClient() {
        modules = new ModuleManager();
        ConfigManager.load();

        openGuiKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.pitufosclient.open_gui", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT,
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"))));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openGuiKey.consumeClick()) {
                if (client.gui.screen() == null && client.player != null) client.gui.setScreen(new ClickGuiScreen());
            }
            Layers.tick(client.level);
            modules.tick();
        });

        LevelRenderEvents.COLLECT_SUBMITS.register(modules::render3d);
        ClientLifecycleEvents.CLIENT_STOPPING.register(c -> ConfigManager.save());
        LOGGER.info("{} loaded", NAME);
    }
}
