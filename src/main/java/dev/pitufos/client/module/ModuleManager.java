package dev.pitufos.client.module;

import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.config.ConfigManager;
import dev.pitufos.client.gui.ClickGuiScreen;
import dev.pitufos.client.modules.visual.NoBlindness;
import dev.pitufos.client.modules.combat.AimAssist;
import dev.pitufos.client.modules.combat.AnchorMacro;
import dev.pitufos.client.modules.combat.AntiFallDamage;
import dev.pitufos.client.modules.combat.AntiMisclick;
import dev.pitufos.client.modules.combat.AutoDrain;
import dev.pitufos.client.modules.combat.AutoPot;
import dev.pitufos.client.modules.combat.AutoPotRefill;
import dev.pitufos.client.modules.combat.InstantCrossbow;
import dev.pitufos.client.modules.combat.MacePot;
import dev.pitufos.client.modules.combat.MacePrediction;
import dev.pitufos.client.modules.combat.TotemPredict;
import dev.pitufos.client.modules.combat.DoubleHand;
import dev.pitufos.client.modules.combat.SafeAnchor;
import dev.pitufos.client.modules.visual.DurabilityNumbers;
import dev.pitufos.client.modules.visual.ItemHighlight;
import dev.pitufos.client.modules.movement.ToggleSprint;
import dev.pitufos.client.modules.misc.StreamerMode;
import dev.pitufos.client.setting.KeybindSetting;
import dev.pitufos.client.setting.Setting;
import dev.pitufos.client.modules.combat.AutoHitCrystal;
import dev.pitufos.client.modules.combat.HitSelect;
import dev.pitufos.client.modules.combat.HitSwap;
import dev.pitufos.client.modules.combat.SilentAura;
import dev.pitufos.client.modules.combat.Triggerbot;
import dev.pitufos.client.render.ThroughWalls;
import dev.pitufos.client.render.Render3D;
import dev.pitufos.client.render.TargetRenderer;
import dev.pitufos.client.rotation.Rotations;
import dev.pitufos.client.modules.combat.AutoMace;
import dev.pitufos.client.modules.combat.AutoShieldBreaker;
import dev.pitufos.client.modules.combat.OverTotem;
import dev.pitufos.client.modules.combat.InstaCart;
import dev.pitufos.client.modules.combat.AutoCobweb;
import dev.pitufos.client.modules.combat.DTap;
import dev.pitufos.client.modules.combat.LungeSwap;
import dev.pitufos.client.modules.combat.PearlCatch;
import dev.pitufos.client.modules.combat.PearlGrappling;
import dev.pitufos.client.modules.combat.QuickThrow;
import dev.pitufos.client.modules.combat.XbowCart;
import dev.pitufos.client.modules.combat.JumpReset;
import dev.pitufos.client.modules.combat.KbDisplacement;
import dev.pitufos.client.modules.combat.WTap;
import dev.pitufos.client.modules.combat.STap;
import dev.pitufos.client.modules.DrDonut.BaseFinder;
import dev.pitufos.client.modules.movement.Fly;
import dev.pitufos.client.modules.misc.AntiBot;
import dev.pitufos.client.modules.misc.CommandMacro;
import dev.pitufos.client.modules.visual.RenderOptimizer;
import dev.pitufos.client.modules.visual.Fullbright;
import dev.pitufos.client.modules.visual.Disguise;
import dev.pitufos.client.modules.visual.FreeLook;
import dev.pitufos.client.modules.visual.Freecam;
import dev.pitufos.client.modules.visual.ViewModel;
import dev.pitufos.client.modules.visual.PlayerESP;
import dev.pitufos.client.modules.visual.ItemESP;
import dev.pitufos.client.modules.visual.ModuleList;
import dev.pitufos.client.modules.DrDonut.SpawnerFinder;
import dev.pitufos.client.modules.visual.StorageESP;
import dev.pitufos.client.modules.visual.Trajectories;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public final class ModuleManager {
    private final List<Module> modules = new ArrayList<>();
    /** Every module's own key, its extra actions, and the menu key. */
    private final List<KeybindSetting> binds = new ArrayList<>();
    /** Modules that threw. They stay out of every loop until the next tick switches them off: a frame may be queued. */
    private final List<Module> broken = new ArrayList<>();
    /** How many times a module threw since the start. */
    public int crashes;

    public ModuleManager() {
        // Combat
        modules.add(new HitSelect()); // before the modules that take the player's clicks
        modules.add(new OverTotem()); // before every module that swaps or clicks: Hotbar Refill takes the slot for a tick
        modules.add(new DoubleHand()); // before the modules that click
        modules.add(new TotemPredict()); // like DoubleHand
        modules.add(new AutoHitCrystal());
        modules.add(new SafeAnchor()); // before AnchorMacro, which waits for it
        modules.add(new AnchorMacro());
        modules.add(new AntiMisclick());
        modules.add(new AutoMace());
        modules.add(new AutoShieldBreaker());
        modules.add(new InstaCart());
        modules.add(new XbowCart());
        modules.add(new AutoCobweb());
        modules.add(new AutoDrain());
        modules.add(new AutoPot());
        modules.add(new AutoPotRefill());
        modules.add(new MacePot());
        modules.add(new InstantCrossbow());
        modules.add(new DTap());
        modules.add(new LungeSwap());
        modules.add(new PearlGrappling());
        modules.add(new PearlCatch());
        modules.add(new AntiFallDamage());
        modules.add(new MacePrediction());
        modules.add(new QuickThrow());
        modules.add(new JumpReset());
        modules.add(new KbDisplacement());
        modules.add(new WTap());
        modules.add(new STap());
        modules.add(new HitSwap()); // after AutoShieldBreaker, which goes first on a shield
        modules.add(new AimAssist());
        modules.add(new Triggerbot());
        modules.add(new SilentAura());
        // Movement
        modules.add(new ToggleSprint());
        modules.add(new Fly());
        // Misc
        modules.add(new AntiBot());
        modules.add(new StreamerMode());
        modules.add(new CommandMacro());
        // Visual
        modules.add(new Disguise());
        modules.add(new ViewModel());
        modules.add(new PlayerESP());
        modules.add(new StorageESP());
        modules.add(new ItemESP());
        modules.add(new Fullbright());
        modules.add(new Freecam());
        modules.add(new FreeLook());
        modules.add(new Trajectories());
        modules.add(new ItemHighlight());
        modules.add(new DurabilityNumbers());
        modules.add(new RenderOptimizer());
        modules.add(new ModuleList());
        modules.add(new NoBlindness());
        // DrDonut
        modules.add(new BaseFinder());
        modules.add(new SpawnerFinder());
        for (Module m : modules) {
            assert m.getClass().getPackageName().equalsIgnoreCase("dev.pitufos.client.modules." + m.category.name())
                : m.name + " is in the wrong category folder";
            binds.add(m.bind);
            for (Setting<?> s : m.settings) if (s instanceof KeybindSetting k) binds.add(k);
        }
        binds.add(PitufosClient.OPEN_GUI);
    }

    public List<Module> all() { return modules; }

    public static List<Module> filter(List<Module> modules, Category current, String query) {
        if (query.isBlank()) return modules.stream().filter(m -> m.category == current).toList();
        String[] words = query.strip().toLowerCase(Locale.ROOT).split("\\s+");
        List<Module> out = matching(modules, words, ModuleManager::searchableName);
        // Without such a name: the game mode, the category or the description.
        if (out.isEmpty()) out = matching(modules, words, m -> searchableName(m) + " " + m.category.label + " " + m.group + " " + m.description);
        return out;
    }

    private static List<Module> matching(List<Module> modules, String[] words, Function<Module, String> text) {
        return modules.stream().filter(m -> matches(text.apply(m), words)).sorted(Comparator.comparing(m -> m.category)).toList();
    }

    private static String searchableName(Module m) { return m.displayName + " " + m.name.replace(" ", ""); }

    private static boolean matches(String text, String[] words) {
        String lower = text.toLowerCase(Locale.ROOT);
        for (String word : words) if (!lower.contains(word)) return false;
        return true;
    }

    public int activeCount() {
        int n = 0;
        for (Module m : modules) if (m.isEnabled()) n++;
        return n;
    }

    private boolean runs(Module m) { return m.isEnabled() && !broken.contains(m); }

    private void crashed(Module m, Throwable e) {
        crashes++;
        if (!broken.contains(m)) broken.add(m);
        PitufosClient.LOGGER.error("{} threw and is switched off", m.name, e);
    }

    private void switchOffBroken() {
        if (broken.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        for (Module m : broken) {
            try {
                m.setEnabled(false);
            } catch (RuntimeException | LinkageError e) {
                PitufosClient.LOGGER.error("{} could not clean up", m.name, e);
            }
            if (mc.player != null) mc.player.sendOverlayMessage(Component.literal(m.displayName + " had an error and was switched off (see the log)"));
        }
        broken.clear();
    }

    public void preTick() {
        switchOffBroken();
        Rotations.tick();
        for (Module m : modules) if (runs(m)) {
            try {
                if (m.released()) m.setEnabled(false); else m.onPreTick();
            } catch (RuntimeException | LinkageError e) {
                crashed(m, e);
            }
        }
    }

    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        // Keybinds fire while playing. In the ClickGUI they only switch modules on and off, unless you are typing.
        boolean playing = mc.gui.screen() == null;
        boolean menu = mc.gui.screen() instanceof ClickGuiScreen gui && !gui.typing();
        for (KeybindSetting k : binds) {
            boolean toggles = k.owner != null && k == k.owner.bind;
            if (!k.pressed(playing || menu && toggles)) continue;
            boolean was = toggles && k.owner.isEnabled();
            try {
                if (menu) k.owner.toggle(); else k.action.run();
            } catch (RuntimeException | LinkageError e) {
                if (k.owner == null) throw e;
                crashed(k.owner, e);
            }
            if (toggles && was != k.owner.isEnabled()) ConfigManager.saveSoon();
        }
        KeybindSetting.clearTaps();
        for (Module m : modules) if (runs(m)) {
            try {
                m.onTick();
            } catch (RuntimeException | LinkageError e) {
                crashed(m, e);
            }
        }
    }

    public void render3d(LevelRenderContext ctx) {
        TargetRenderer.beginFrame();
        Render3D.beginFrame();
        try {
            for (Module m : modules) if (runs(m)) {
                try {
                    m.onRender3d(ctx);
                } catch (RuntimeException | LinkageError e) {
                    crashed(m, e);
                }
            }
        } finally {
            ThroughWalls.finish();
        }
    }
}
