package dev.pitufos.client.modules.combat;

import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.NumberSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

/** One try per key press to put a cobweb at the feet of the player you look at, or in the block right below them. */
public final class AutoCobweb extends Combo {
    /** How far off the crosshair the opponent may be. */
    private static final double DEGREES = 30;

    private final NumberSetting range = add(new NumberSetting("Target Range", 6, 1, 8, 0.5).suffix(" blocks"));
    private final NumberSetting lead = add(new NumberSetting("Lead", 50, 0, 500, 50).suffix(" ms"));
    private final BoolSetting rotate = add(new BoolSetting("Rotate", true));

    public AutoCobweb() {
        super("AutoCobweb", "The bind puts a cobweb at the feet of the player you look at, or up to 1 block below.", "UHC", true);
        range.desc("Farthest player to try. The block itself has to be in your reach.");
        lead.desc("How far ahead of a moving player the web goes. Your ping is added by itself.");
        rotate.desc("Turns to the block for the click. Off: you aim at it.");
        add(delay);
        addSwapBack();
    }

    @Override
    void watch(LocalPlayer p) {
        Player target = CombatRules.aimed(p, range.dbl(), DEGREES);
        int web = AnchorMacro.findInHotbar(p, Items.COBWEB);
        if (web == AnchorMacro.NO_SLOT) {
            fail("no cobweb in your hotbar");
        } else if (target == null) {
            fail("no player in front of you");
        } else {
            AABB now = target.getBoundingBox();
            BlockPos pos = spot(p, web, now.move(Track.of(target).apply(CombatRules.late(p) + CombatRules.ticks(lead))));
            if (pos == null) pos = spot(p, web, now);
            if (pos == null || !CombatRules.place(p, swap, web, pos, rotate.on())) fail("no reachable spot under " + target.getName().getString());
        }
    }

    /** Nothing goes on after the click. */
    @Override void step(LocalPlayer p) { end("done"); }

    private BlockPos spot(LocalPlayer p, int web, AABB box) {
        if (!rotate.on()) {
            CombatRules.pick();
            BlockPos pos = CombatRules.spot(p, web, mc.hitResult);
            return pos != null && catches(pos, box) ? pos : null;
        }
        // The cell under the middle of the opponent first, then what else the feet touch, then the same one block lower.
        for (int down = 0; down < 2; down++) {
            BlockPos center = BlockPos.containing(box.getCenter().x, box.minY - down, box.getCenter().z);
            if (reachable(p, web, center, box)) return center;
            for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY - down, box.minZ), BlockPos.containing(box.maxX, box.minY - down, box.maxZ)))
                if (reachable(p, web, pos, box)) return pos.immutable();
        }
        return null;
    }

    private static boolean reachable(LocalPlayer p, int web, BlockPos pos, AABB box) {
        return catches(pos, box) && CombatRules.clearPoint(p, pos, 0.51, hit -> pos.equals(CombatRules.spot(p, web, hit))) != null;
    }

    /** A cobweb at {@code web} is at the feet of a player with this hitbox, or at most a block below them. */
    static boolean catches(BlockPos web, AABB box) {
        return web.getY() <= box.minY + 0.001 && new AABB(web).intersects(box.expandTowards(0, -1, 0));
    }
}
