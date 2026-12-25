package dev.pitufos.client.modules.combat;

import dev.pitufos.client.mixin.LivingEntityAccessor;
import dev.pitufos.client.setting.NumberSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Items;

/** You fall and charge the spear; once the server confirms its hit, the next hit comes from the mace. */
public final class DTap extends Combo {
    private final NumberSetting window = add(new NumberSetting("Mace Timeout", 500, 50, 2000, 50).suffix(" ms"));

    private long lastHit = Long.MIN_VALUE;

    public DTap() {
        super("DTap", "After your charged spear hits while you fall, smashes the player you aim at with a mace.", "Spear x Mace", false);
        window.desc("Time after the spear hit in which the smash may happen.");
        addSwapBack();
    }

    @Override boolean ready(LocalPlayer p) { return AnchorMacro.playing(p); } // the spear is still charged

    @Override
    void watch(LocalPlayer p) {
        long hit = ((LivingEntityAccessor) p).pitufos$lastSpearHit();
        if (hit == lastHit) return;
        lastHit = hit;
        if (mc.level.getGameTime() - hit > 2 || !p.getMainHandItem().is(ItemTags.SPEARS)) return;
        if (AnchorMacro.findInHotbar(p, Items.MACE) == AnchorMacro.NO_SLOT) {
            fail("no mace in your hotbar");
            return;
        }
        begin(CombatRules.ticks(window));
        smash(p);
    }

    @Override void step(LocalPlayer p) { smash(p); }

    private void smash(LocalPlayer p) {
        if (AutoMace.smash(p, swap, p.fallDistance)) end("mace hit sent");
        else if (p.onGround()) end("landed");
    }
}
