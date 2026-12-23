package dev.pitufos.client.modules.combat;

import dev.pitufos.client.config.Friends;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.modules.misc.AntiBot;
import dev.pitufos.client.setting.*;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import org.lwjgl.glfw.GLFW;

/** Hits a blocking player under the crosshair with a hotbar axe, then switches back. */
public final class AutoShieldBreaker extends Module {
    private final NumberSetting chance = add(new NumberSetting("Chance", 100, 0, 100, 5).suffix("%")
        .desc("Chance to react each time a shield goes up."));
    private final NumberSetting hitDelay = add(new NumberSetting("Hit Delay", 1, 0, 10, 1).suffix(" ticks")
        .desc("Wait between swapping to the axe and hitting."));
    private final NumberSetting cooldown = add(new NumberSetting("Break Cooldown", 10, 0, 100, 1).suffix(" ticks")
        .desc("Wait between two shield breaks."));
    private final BoolSetting stun = add(new BoolSetting("Stun", true).desc("Hit a second time right after breaking."));
    private final BoolSetting swapBack = add(new BoolSetting("Swap Back", true).desc("Return to the previous slot."));

    private Player target;
    private int previousSlot = -1;
    private int wait;
    private int rest;
    private boolean handled; // one roll/hit per shield raise

    public AutoShieldBreaker() {
        super("AutoShieldBreaker", "Breaks an enemy's shield with a hotbar axe.", Category.COMBAT, "Weapons");
        bind = GLFW.GLFW_KEY_K;
    }

    @Override public void onDisable() {
        restore();
        target = null;
        handled = false;
        rest = 0;
    }

    @Override public void onTick() {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null) {
            previousSlot = -1;
            target = null;
            return;
        }
        if (rest > 0) rest--;
        Player aimed = blockingTarget(p);
        if (aimed == null) handled = false;

        if (target == null) {
            restore(); // one tick after the hit, or after an aborted swap
            if (aimed == null || handled || rest > 0) return;
            handled = true;
            if (ThreadLocalRandom.current().nextInt(100) >= chance.intValue()) return;
            if (!p.getMainHandItem().is(ItemTags.AXES)) {
                int slot = findAxe(p);
                if (slot == -1) return;
                previousSlot = p.getInventory().getSelectedSlot();
                p.getInventory().setSelectedSlot(slot);
            }
            target = aimed;
            wait = hitDelay.intValue();
        }

        // shield lowered, aim moved away or the player scrolled off the axe: give up
        if (aimed != target || !p.getMainHandItem().is(ItemTags.AXES)) {
            target = null;
            return;
        }
        if (wait-- > 0) return;
        int hits = stun.on() ? 2 : 1;
        for (int i = 0; i < hits; i++) {
            mc.gameMode.attack(p, target);
            p.swing(InteractionHand.MAIN_HAND);
        }
        target = null;
        rest = cooldown.intValue();
    }

    private Player blockingTarget(LocalPlayer self) {
        if (mc.gui.screen() != null) return null;
        if (!(mc.hitResult instanceof EntityHitResult hit) || !(hit.getEntity() instanceof Player other)) return null;
        if (!other.isAlive() || !other.isBlocking() || self.isAlliedTo(other)) return null;
        if (Friends.has(other.getGameProfile().name()) || AntiBot.isBot(other)) return null;
        return other;
    }

    private void restore() {
        if (previousSlot != -1 && swapBack.on() && mc.player != null) mc.player.getInventory().setSelectedSlot(previousSlot);
        previousSlot = -1;
    }

    private int findAxe(LocalPlayer p) {
        for (int i = 0; i < 9; i++) if (p.getInventory().getItem(i).is(ItemTags.AXES)) return i;
        return -1;
    }
}
