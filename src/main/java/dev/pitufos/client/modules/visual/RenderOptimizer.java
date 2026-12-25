package dev.pitufos.client.modules.visual;

import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.mixin.ClientLevelAccessor;
import dev.pitufos.client.mixin.EntityAccessor;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.HeaderSetting;
import dev.pitufos.client.setting.NumberSetting;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.ItemStack;

/** Each option is read by the mixin of the same feature; none of them touches a packet. */
public final class RenderOptimizer extends Module {
    private static RenderOptimizer instance;

    /** A crystal removed here before the server answered. */
    private record Hit(EndCrystal crystal, int sequence, int tick) {}
    private static final List<Hit> hits = new ArrayList<>();
    // only reached when no block action follows the hit: nothing else tells a rejected hit apart
    private static final int ANSWER_TICKS = 30;
    private static int ticks;

    private final HeaderSetting hEffects = add(new HeaderSetting("Effects"));
    public final BoolSetting hurtCam = option("Hurt Cam", "Removes the hurt-cam shake on damage.");
    public final BoolSetting fire = option("Fire", "Removes the fire overlay while burning.");
    public final BoolSetting particles = option("Particles", "Removes all particles.");
    public final BoolSetting backgroundTint = option("Background Tint", "Removes the dark tint behind GUI screens.");
    public final BoolSetting removeWeather = option("Remove Weather", "Removes rain and snow.");
    private final HeaderSetting hHud = add(new HeaderSetting("HUD"));
    public final BoolSetting shortenLoadingScreen = option("Shorten Loading Screen", "Skips the downloading-terrain screen.");
    public final BoolSetting noScoreboard = option("No Scoreboard", "Hides the scoreboard.");
    public final BoolSetting noTitle = option("No Title", "Hides title text.");
    public final BoolSetting noHotbarText = option("No Hotbar Text", "Hides hotbar item names.");
    private final HeaderSetting hModels = add(new HeaderSetting("Items"));
    public final BoolSetting crystalOptimize = option("Crystal Optimize", "Marlow-style crystal optimizer (removes the crystal client-side on attack and puts it back if the server keeps it).");
    public final BoolSetting noAnimation = option("No Animation", "Freezes swings, item use, block cracks, walking, chests and moving textures.");
    public final BoolSetting noScreenAnimation = option("No Screen Animation", "Removes your totem pop, the elder guardian face and the nausea/portal warp.");
    public final BoolSetting oldTotem = option("Old Totem", "Brings back the totem texture from before 1.14.");
    private final HeaderSetting hArmor = add(new HeaderSetting("Armor"));
    public final BoolSetting clearArmor = option("Transparent Armor", "Makes your own armor see-through, only on your screen. Faded pieces lose their enchantment shine.");
    private final NumberSetting armorTransparency = add(new NumberSetting("Armor Transparency", 50, 0, 100, 5).suffix("%")
        .desc("0% is normal armor, 100% hides it."));
    private final BoolSetting helmet = piece("Helmet"), chestplate = piece("Chestplate"), leggings = piece("Leggings"), boots = piece("Boots");
    private final HeaderSetting hFps = add(new HeaderSetting("FPS"));
    public final BoolSetting noGlint = option("No Enchant Glint", "Skips the second draw that adds the enchantment shine.");
    public final BoolSetting singleDrops = option("Single Dropped Items", "Draws one model per dropped stack instead of up to five.");
    public final BoolSetting nearBlockEntities = option("Near Block Entities", "Hides chests, signs, heads and banners past 32 blocks. ESPs still work.");

    public RenderOptimizer() {
        super("Render Optimizer", "Adjust effects, HUD elements and rendering performance.", Category.VISUAL, "Screen");
        instance = this;
        Layers.onRelease(Layers.Layer.WORLD, hits::clear);
    }

    /** The name this module had when existing configs were saved. */
    @Override public String configKey() { return "CleanView"; }

    @Override public void onTick() {
        ticks++;
        restore(hit -> ticks - hit.tick >= ANSWER_TICKS);
    }

    @Override public void onDisable() { restore(hit -> true); }

    private BoolSetting option(String name, String description) {
        return add(new BoolSetting(name, false).desc(description));
    }

    private BoolSetting piece(String name) {
        return add(new BoolSetting(name, true).desc("Apply the transparency to this piece."));
    }

    /** Opacity of a worn armor piece, 0 (hidden) to 255 (vanilla). Only the local player's armor fades. */
    public static int armorAlpha(Object state, ItemStack stack) {
        if (!on(m -> m.clearArmor) || mc.player == null
            || !(state instanceof AvatarRenderState wearer) || wearer.id != mc.player.getId()) return 255;
        var worn = stack.get(DataComponents.EQUIPPABLE);
        BoolSetting piece = worn == null ? null : switch (worn.slot()) {
            case HEAD -> instance.helmet;
            case CHEST -> instance.chestplate;
            case LEGS -> instance.leggings;
            case FEET -> instance.boots;
            default -> null;
        };
        return piece == null || !piece.on() ? 255 : (int) Math.round(255 - 2.55 * instance.armorTransparency.dbl());
    }

    /** False until the modules exist: some hooks already run on the title screen. */
    public static boolean on(Function<RenderOptimizer, BoolSetting> option) {
        return instance != null && instance.isEnabled() && option.apply(instance).on();
    }

    private static final Identifier TOTEM = Identifier.withDefaultNamespace("totem_of_undying");
    private static final Identifier OLD_TOTEM = Identifier.fromNamespaceAndPath("pitufosclient", "old_totem");
    private static volatile boolean oldTotemLoaded;

    public static Identifier oldTotemModel(Identifier model) {
        return oldTotemLoaded && model != null && model.equals(TOTEM) ? OLD_TOTEM : model;
    }

    /** Reads the old texture from the game's own Programmer Art pack, so the client ships no Mojang file. */
    public static void loadOldTotem(SpriteSource.Output output) {
        oldTotemLoaded = false;
        Pack art = Minecraft.getInstance().getResourcePackRepository().getPack("programmer_art");
        if (art == null) return;
        try (PackResources pack = art.open()) {
            var file = pack.getResource(PackType.CLIENT_RESOURCES, TOTEM.withPath("textures/item/totem_of_undying.png"));
            if (file == null) return;
            byte[] png;
            try (InputStream in = file.get()) { png = in.readAllBytes(); }
            output.add(OLD_TOTEM.withPrefix("item/"), new Resource(pack, () -> new ByteArrayInputStream(png)));
            oldTotemLoaded = true;
        } catch (IOException e) {
            PitufosClient.LOGGER.warn("Old totem texture failed", e);
        }
    }

    /**
     * Runs after the vanilla attack packet was sent.
     * Idea from https://github.com/Bram1903/MarlowsCrystalOptimizer (MIT, Bram and Marlow).
     */
    public static void crystalAttacked(EndCrystal crystal) {
        // already removed: tracking it would bring back a crystal the server broke
        if (!on(m -> m.crystalOptimize) || mc.level == null || mc.player == null || crystal.isRemoved()) return;
        // the server ignores hits outside the border and hits without damage
        if (!mc.level.getWorldBorder().isWithinBounds(crystal.blockPosition()) || attackDamage(mc.player) <= 0) return;
        mc.level.removeEntity(crystal.getId(), Entity.RemovalReason.DISCARDED);
        hits.add(new Hit(crystal, ((ClientLevelAccessor) mc.level).pitufos$predictions().currentSequence(), ticks));
    }

    /** The server confirmed a hit, or stopped tracking the crystal. */
    public static void serverRemoved(int id) { hits.removeIf(hit -> hit.crystal.getId() == id); }

    /** The server sends a removal while it handles the hit, and this only after every action before it. */
    public static void blocksAcknowledged(int sequence) { restore(hit -> hit.sequence < sequence); }

    private static void restore(Predicate<Hit> due) {
        hits.removeIf(hit -> {
            if (!due.test(hit)) return false;
            EndCrystal crystal = hit.crystal;
            if (crystal.level() == mc.level && mc.level.getEntity(crystal.getId()) == null) {
                ((EntityAccessor) crystal).pitufos$unsetRemoved();
                mc.level.addEntity(crystal);
            }
            return true;
        });
    }

    /** The client never receives its own attack damage attribute, so add it up from the item and effects. */
    private static double attackDamage(LocalPlayer player) {
        double[] damage = {player.getAttributeBaseValue(Attributes.ATTACK_DAMAGE)};
        player.getMainHandItem().forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            if (attribute.equals(Attributes.ATTACK_DAMAGE)) damage[0] += modifier.amount();
        });
        var strength = player.getEffect(MobEffects.STRENGTH);
        // about to end: the server may have dropped it already
        if (strength != null && (strength.isInfiniteDuration() || strength.getDuration() > 30))
            damage[0] += 3 * (strength.getAmplifier() + 1);
        var weakness = player.getEffect(MobEffects.WEAKNESS);
        if (weakness != null) damage[0] -= 4 * (weakness.getAmplifier() + 1);
        return damage[0];
    }
}
