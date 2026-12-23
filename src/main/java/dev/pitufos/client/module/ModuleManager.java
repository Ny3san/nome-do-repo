package dev.pitufos.client.module;

import dev.pitufos.client.modules.combat.AutoHitCrystal;
import dev.pitufos.client.render.Render3D;
import dev.pitufos.client.modules.combat.AutoMace;
import dev.pitufos.client.modules.combat.AutoShieldBreaker;
import dev.pitufos.client.modules.combat.OverTotem;
import dev.pitufos.client.modules.DrDonut.BaseFinder;
import dev.pitufos.client.modules.movement.Fly;
import dev.pitufos.client.modules.misc.AntiBot;
import dev.pitufos.client.modules.visual.Fullbright;
import dev.pitufos.client.modules.visual.Freecam;
import dev.pitufos.client.modules.visual.PlayerESP;
import dev.pitufos.client.modules.visual.ItemESP;
import dev.pitufos.client.modules.DrDonut.SpawnerFinder;
import dev.pitufos.client.modules.visual.StorageESP;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.InputConstants;

public final class ModuleManager {
    private final List<Module> modules = new ArrayList<>();
    private final boolean[] keyWasDown = new boolean[512];

    public ModuleManager() {
        modules.add(new AutoHitCrystal());
        modules.add(new AutoMace());
        modules.add(new AutoShieldBreaker());
        modules.add(new OverTotem());
        modules.add(new Fly());
        modules.add(new AntiBot());
        modules.add(new PlayerESP());
        modules.add(new ItemESP());
        modules.add(new StorageESP());
        modules.add(new Fullbright());
        modules.add(new Freecam());
        modules.add(new BaseFinder());
        modules.add(new SpawnerFinder());
    }

    public List<Module> all() { return modules; }

    public List<Module> inCategory(Category c) {
        List<Module> out = new ArrayList<>();
        for (Module m : modules) if (m.category == c) out.add(m);
        return out;
    }

    public int activeCount() {
        int n = 0;
        for (Module m : modules) if (m.isEnabled()) n++;
        return n;
    }

    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        // keybinds only fire while no screen (chat, GUI, ...) is open
        if (mc.gui.screen() == null && mc.getWindow() != null) {
            for (Module m : modules) {
                int k = m.bind;
                if (k < 0 || k >= keyWasDown.length) continue;
                boolean down = InputConstants.isKeyDown(mc.getWindow(), k);
                if (down && !keyWasDown[k]) m.toggle();
                keyWasDown[k] = down;
            }
        } else {
            for (Module m : modules) if (m.bind >= 0 && m.bind < keyWasDown.length) keyWasDown[m.bind] = true;
        }
        for (Module m : modules) if (m.isEnabled()) m.onTick();
    }

    public void render3d(LevelRenderContext ctx) {
        try {
            for (Module m : modules) if (m.isEnabled()) m.onRender3d(ctx);
        } finally {
            Render3D.finish();
        }
    }
}
