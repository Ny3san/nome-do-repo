package dev.pitufos.client.modules.combat;

import dev.pitufos.client.setting.BoolSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;

/** {@link DoubleHand} that also brings its totem from the inventory to hotbar slot 9 and sees deadly falls. */
public final class TotemPredict extends DoubleHand {
    /** Slot 9, counted from 0. */
    private static final int SLOT = 8;
    /** Wait for the server's answer before the next click: a refused one puts the old item back. */
    private static final int REST_TICKS = 10;
    /** Ticks before the landing in which a fall counts. */
    private static final int LAND_TICKS = 5;

    private final BoolSetting falls = add(new BoolSetting("Falls", true).desc("A fall that would kill you, just before you land."));
    private final BoolSetting early = add(new BoolSetting("Stock Early", true)
        .desc("Puts the totem in slot 9 before any danger, as soon as you stand still. Off: only once you would die."));
    private final BoolSetting moving = add(Borrow.whileMoving());

    private int rest;

    public TotemPredict() {
        super("TotemPredict", "Sees what is about to kill you, puts a totem in hotbar slot 9 and holds it.");
    }

    @Override
    int totem(LocalPlayer p, boolean danger) {
        if (rest > 0) rest--;
        int slot = super.totem(p, danger);
        if (slot != AnchorMacro.NO_SLOT || rest > 0 || !danger && !early.on() || !Borrow.allowed(p, moving.on())) return slot;
        int stored = CombatRules.find(p, 9, 36, stack -> stack.is(Items.TOTEM_OF_UNDYING));
        if (stored == AnchorMacro.NO_SLOT) return stored;
        Borrow.click(p, stored, SLOT);
        rest = REST_TICKS;
        return SLOT;
    }

    @Override
    boolean danger(LocalPlayer p) { return falls.on() && fall(p) || super.danger(p); }

    private boolean fall(LocalPlayer p) {
        double safe = p.getAttributeValue(Attributes.SAFE_FALL_DISTANCE), speed = -p.getDeltaMovement().y;
        if (p.onGround() || p.fallDistance <= safe || p.isFallFlying() || p.getAbilities().invulnerable || p.hasEffect(MobEffects.SLOW_FALLING)) return false;
        double drop = CombatRules.drop(p);
        if (drop > speed * LAND_TICKS) return false;
        double damage = Math.floor((p.fallDistance + drop - safe) * p.getAttributeValue(Attributes.FALL_DAMAGE_MULTIPLIER));
        return CombatRules.resisted(p, (float) damage, Enchantments.FEATHER_FALLING, 3) >= p.getHealth() + p.getAbsorptionAmount() - margin.dbl();
    }
}
