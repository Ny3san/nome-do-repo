package dev.pitufos.client.modules.combat;

import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.EntityHitResult;

public final class AutoHitCrystal extends Module {

    private final BoolSetting onlyOnRightClick =
            add(new BoolSetting("Only On Right Click", true)
                    .desc("Só ataca enquanto o botão de usar estiver pressionado."));
    private final NumberSetting range =
            add(new NumberSetting("Range", 4.5, 1.0, 6.0, 0.5).suffix(" blocks")
                    .desc("Distância máxima até o cristal."));
    private final ModeSetting targetMode =
            add(new ModeSetting("Target Mode", "Crosshair", "Crosshair", "Closest")
                    .desc("Crosshair = o cristal na mira; Closest = o mais próximo."));
    private final BoolSetting requireHoldingCrystal =
            add(new BoolSetting("Require Holding Crystal", false)
                    .desc("Só funciona segurando um End Crystal."));
    private final BoolSetting requireHoldingWeapon =
            add(new BoolSetting("Require Holding Weapon", false)
                    .desc("Só funciona segurando uma arma corpo a corpo."));

    public static int lastHitTick = -1;

    public AutoHitCrystal() {
        super("AutoHitCrystal",
                "Ataca End Crystals automaticamente.",
                Category.COMBAT,
                "Weapons");
    }

    @Override
    public void onTick() {
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;
        if (mc.gui.screen() != null) return;

        if (onlyOnRightClick.on() && !mc.options.keyUse.isDown()) return;
        if (requireHoldingCrystal.on() && !isHoldingCrystal(mc.player)) return;
        if (requireHoldingWeapon.on() && !isHoldingWeapon(mc.player.getMainHandItem())) return;

        EndCrystal crystal = findCrystal();
        if (crystal == null) return;

        mc.gameMode.attack(mc.player, crystal);
        mc.player.swing(InteractionHand.MAIN_HAND);
        lastHitTick = mc.player.tickCount;
    }

    private EndCrystal findCrystal() {
        double r = range.dbl();

        if ("Crosshair".equalsIgnoreCase(targetMode.get())) {
            if (mc.hitResult instanceof EntityHitResult ehr) {
                Entity e = ehr.getEntity();
                if (e instanceof EndCrystal c && c.isAlive()
                        && mc.player.distanceTo(c) <= r) {
                    return c;
                }
            }
            return null;
        }

        double bestSq = r * r;
        EndCrystal closest = null;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof EndCrystal c && c.isAlive()
                    && mc.player.distanceToSqr(c) <= bestSq) {
                bestSq = mc.player.distanceToSqr(c);
                closest = c;
            }
        }
        return closest;
    }

    private boolean isHoldingCrystal(Player p) {
        return p.getMainHandItem().is(Items.END_CRYSTAL)
                || p.getOffhandItem().is(Items.END_CRYSTAL);
    }

    private boolean isHoldingWeapon(ItemStack stack) {
        return stack.is(Items.DIAMOND_SWORD) || stack.is(Items.NETHERITE_SWORD)
                || stack.is(Items.IRON_SWORD) || stack.is(Items.STONE_SWORD)
                || stack.is(Items.WOODEN_SWORD) || stack.is(Items.GOLDEN_SWORD)
                || stack.is(Items.DIAMOND_AXE) || stack.is(Items.NETHERITE_AXE)
                || stack.is(Items.IRON_AXE) || stack.is(Items.STONE_AXE)
                || stack.is(Items.WOODEN_AXE) || stack.is(Items.GOLDEN_AXE)
                || stack.is(Items.TRIDENT) || stack.is(Items.MACE);
    }
}
