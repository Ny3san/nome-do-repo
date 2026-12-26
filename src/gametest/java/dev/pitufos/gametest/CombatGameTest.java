package dev.pitufos.gametest;

import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.config.ConfigManager;
import dev.pitufos.client.config.Friends;
import dev.pitufos.client.config.Profiles;
import dev.pitufos.client.gui.ClickGuiScreen;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.ItemListSetting;
import dev.pitufos.client.setting.ModeSetting;
import dev.pitufos.client.setting.NumberSetting;
import dev.pitufos.client.setting.RangeSetting;
import dev.pitufos.client.setting.Setting;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.vehicle.minecart.MinecartTNT;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/** Plays every combat technique against {@link Opponent} and checks what the server saw. Lines with RESULT are measurements. */
public final class CombatGameTest implements FabricClientGameTest {
    private static final int FLOOR = -60;
    private static final Vec3 START = new Vec3(0.5, FLOOR, 0.5);

    private final List<String> failures = new ArrayList<>();
    private final List<Integer> cartsLoaded = new ArrayList<>(), cartsGone = new ArrayList<>();
    private ClientGameTestContext context;
    private TestServerContext server;
    private Opponent opponent;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (System.getenv("DRAY_DIR") != null) return; // that run plays DrayicGameTest
        this.context = context;
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> { if (entity instanceof MinecartTNT) cartsLoaded.add(level.getServer().getTickCount()); });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> { if (entity instanceof MinecartTNT) cartsGone.add(level.getServer().getTickCount()); });
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            server = world.getServer();
            context.waitTicks(40);
            opponent = server.computeOnServer(s -> Opponent.join(s, "Opponent"));
            context.waitTicks(70); // players take no damage before their client has loaded
            String only = System.getenv().getOrDefault("PITUFOS_ONLY", "");
            run(only, "Core", this::core);
            run(only, "WTap", this::wTap);
            run(only, "STap", this::sTap);
            run(only, "JumpReset", this::jumpReset);
            run(only, "KbDisplacement", this::kbDisplacement);
            run(only, "AutoCobweb", this::autoCobweb);
            run(only, "InstaCart", this::instaCart);
            run(only, "XbowCart", this::xbowCart);
            run(only, "PearlAir", this::pearlAir);
            run(only, "SafeAnchor", this::safeAnchor);
            run(only, "DTap", this::dTap);
            run(only, "LungeSwap", this::lungeSwap);
            run(only, "PearlGrappling", this::pearlGrappling);
            run(only, "PearlCatch", this::pearlCatch);
            run(only, "QuickThrow", this::quickThrow);
            run(only, "AutoDrain", this::autoDrain);
            run(only, "AutoPot", this::autoPot);
            run(only, "AimAssist", this::aimAssist);
            run(only, "Triggerbot", this::triggerbot);
            run(only, "SilentAura", this::silentAura);
            run(only, "HitSelect", this::hitSelect);
            run(only, "HitSwap", this::hitSwap);
            run(only, "AutoMace", this::autoMace);
            run(only, "DoubleHand", this::doubleHand);
            run(only, "TotemPredict", this::totemPredict);
            run(only, "InstantCrossbow", this::instantCrossbow);
            run(only, "Potions", this::potions);
            run(only, "AntiFallDamage", this::antiFallDamage);
            run(only, "InventoryAxe", this::inventoryAxe);
            run(only, "Predictions", this::predictions);
            run(only, "AntiMisclick", this::antiMisclick);
            run(only, "OverTotem", this::overTotem);
            run(only, "AntiSuicide", this::antiSuicide);
            run(only, "Friends", this::friends);
            run(only, "Profiles", this::profiles);
            run(only, "Visuals", this::visuals);
            run(only, "Views", this::views);
            run(only, "Interruptions", this::interruptions);
            run(only, "Menu", this::menu);
            run(only, "MenuV2", this::menuV2);
        }
        if (!failures.isEmpty()) throw new AssertionError(failures.size() + " failed:\n" + String.join("\n", failures));
        System.out.println("RESULT all passed");
    }

    private void run(String only, String name, Runnable test) {
        if (!only.isEmpty() && !List.of(only.split(",")).contains(name)) return;
        try {
            test.run();
            expect(PitufosClient.modules().crashes == 0, name + ": a module threw, see the log");
            PitufosClient.modules().crashes = 0;
        } catch (Throwable t) {
            t.printStackTrace();
            expect(false, name + " threw " + t);
        }
    }

    // ---- scenarios

    /** What every module relies on: an error in one stays there, and a key counts even if it is up again before the next tick. */
    private void core() {
        reset(START, 0, 0);
        var modules = PitufosClient.modules();
        for (int phase = 0; phase < 3; phase++) {
            int at = phase;
            Module broken = client(mc -> new Module("Broken", "", dev.pitufos.client.module.Category.MISC, "") {
                @Override public void onPreTick() { if (at == 0) throw new IllegalStateException("test: tick start"); }
                @Override public void onTick() { if (at == 1) throw new IllegalStateException("test: tick end"); }
                @Override public void onRender3d(net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext ctx) {
                    if (at == 2) throw new IllegalStateException("test: frame");
                }
            });
            client(mc -> { modules.all().add(0, broken); broken.setEnabled(true); module("WTap").setEnabled(true); return null; });
            context.waitTicks(5);
            expect(!broken.isEnabled() && modules.crashes > 0, "Core: a module that throws stays on, phase " + phase);
            expect(module("WTap").isEnabled(), "Core: the other modules went off, phase " + phase);
            client(mc -> modules.all().remove(broken));
            modules.crashes = 0;
        }

        Module sprint = module("Toggle Sprint");
        client(mc -> { sprint.bind.set(GLFW.GLFW_KEY_G); return null; });
        context.waitTicks(2);
        for (int i = 1; i <= 2; i++) {
            context.getInput().holdKey(GLFW.GLFW_KEY_G);
            context.getInput().releaseKey(GLFW.GLFW_KEY_G);
            context.waitTicks(3);
            expect(sprint.isEnabled() == (i == 1), "Core: tap " + i + " of a bind, between two ticks, was lost");
        }
        context.getInput().holdKey(GLFW.GLFW_KEY_G);
        context.waitTicks(5);
        expect(sprint.isEnabled(), "Core: a held bind toggled more than once");
        context.getInput().releaseKey(GLFW.GLFW_KEY_G);
        client(mc -> { sprint.bind.set(-1); sprint.setEnabled(false); return null; });

        // Freecam flies with the player's keys; what the modules do to them is for the player only.
        client(mc -> { sprint.setEnabled(true); module("Freecam").setEnabled(true); return null; });
        context.getInput().holdKey(o -> o.keyUp);
        context.waitTicks(3);
        boolean boosted = client(mc -> ((net.minecraft.client.player.KeyboardInput) read(module("Freecam"), "controls")).keyPresses.sprint());
        expect(!boosted, "Core: ToggleSprint also boosts Freecam");
        context.getInput().releaseKey(o -> o.keyUp);
        client(mc -> { module("Freecam").setEnabled(false); sprint.setEnabled(false); return null; });
        for (boolean stop : new boolean[] {true, false}) {
            set("Freecam", "Stop When Hit", stop);
            client(mc -> { module("Freecam").setEnabled(true); return null; });
            context.waitTicks(3);
            server.runCommand("damage @a[name=!Opponent,limit=1] 1");
            context.waitTicks(4);
            expect(module("Freecam").isEnabled() != stop, "Core: Freecam after a hit, Stop When Hit " + stop);
            client(mc -> { module("Freecam").setEnabled(false); return null; });
            context.waitTicks(15);
        }
        set("Freecam", "Stop When Hit", true);

        Module held = module("Triggerbot");
        set("Triggerbot", "Bind Mode", "Hold");
        client(mc -> { held.bind.set(GLFW.GLFW_KEY_G); return null; });
        context.waitTicks(2);
        context.getInput().holdKey(GLFW.GLFW_KEY_G);
        context.waitTicks(3);
        var saved = client(mc -> { var json = new com.google.gson.JsonObject(); held.save(json); return json; });
        expect(held.isEnabled() && !saved.get("enabled").getAsBoolean(), "Core: Bind Mode Hold, on " + held.isEnabled() + ", saved as " + saved.get("enabled"));
        context.getInput().releaseKey(GLFW.GLFW_KEY_G);
        context.waitTicks(3);
        expect(!held.isEnabled(), "Core: Bind Mode Hold stays on after the key");
        client(mc -> { held.bind.set(-1); return null; });
    }

    /** Runs at the opponent, hits, and hits again 12 ticks later. Returns how many hits had the sprint knockback. */
    private long sprintHits(String module, StringBuilder keys) {
        reset(START.add(0, 0, -5), 0, 0);
        opponentAt(0.5, FLOOR, 2.5);
        if (module != null) module(module).setEnabled(true);
        context.getInput().holdKey(o -> o.keyUp);
        context.getInput().holdKey(o -> o.keySprint);
        approach();
        for (int hit = 0; hit < 2; hit++) {
            aim(new Vec3(0.5, FLOOR + 1.2, 2.5));
            context.getInput().holdKey(o -> o.keyAttack); // pressKey takes a tick of its own
            for (int i = 0; i < 12; i++) {
                context.waitTick();
                if (i == 0) context.getInput().releaseKey(o -> o.keyAttack);
                keys.append(this.<String>client(mc -> (mc.player.input.keyPresses.forward() ? "W" : "-") + (mc.player.input.keyPresses.backward() ? "S" : "-")
                    + (mc.player.isSprinting() ? "s " : "- ")));
            }
            keys.append("| ");
        }
        return server.computeOnServer(s -> opponent.pushes.stream().filter(p -> Math.abs(p.length() - 0.5) < 0.01).count());
    }

    private void wTap() {
        StringBuilder off = new StringBuilder(), on = new StringBuilder();
        long without = sprintHits(null, off), with = sprintHits("WTap", on);
        result("WTap off: sprint hits " + without + " of 2, keys " + off);
        result("WTap on:  sprint hits " + with + " of 2, keys " + on);
        expect(with == 2, "WTap: the second hit was no sprint hit");
        expect(on.toString().startsWith("--- --- W-"), "WTap: forward not released for exactly two ticks: " + on);
    }

    private void sTap() {
        StringBuilder off = new StringBuilder(), on = new StringBuilder();
        sprintHits(null, off);
        double without = client(mc -> mc.player.getZ());
        sprintHits("STap", on);
        result("STap on: keys " + on + " final z on " + client(mc -> mc.player.getZ()) + " off " + without);
        expect(on.toString().startsWith("-S") && on.toString().startsWith("-S", 4) && on.toString().startsWith("W-", 8), "STap: back not pressed for exactly two ticks: " + on);
    }

    private void jumpReset() {
        double[][] moved = new double[2][5];
        for (int running = 0; running < 2; running++) for (int delay = -1; delay < 4; delay++) {
            reset(START.add(0, 0, -6), 0, 0);
            opponentAt(0.5, FLOOR, 8.5);
            if (delay >= 0) {
                set("JumpReset", "Delay", delay * 50);
                module("JumpReset").setEnabled(true);
            }
            if (running == 1) {
                context.getInput().holdKey(o -> o.keyUp);
                context.getInput().holdKey(o -> o.keySprint);
            }
            context.waitTicks(10);
            double from = client(mc -> mc.player.getZ()), back = from, top = FLOOR;
            onServer(me -> opponent.attack(me));
            for (int i = 0; i < 14; i++) {
                context.waitTick();
                back = Math.min(back, client(mc -> mc.player.getZ()));
                top = Math.max(top, client(mc -> mc.player.getY()));
            }
            double end = client(mc -> mc.player.getZ());
            moved[running][delay + 1] = end - from;
            result(String.format("JumpReset %s, %s: pushed back %.2f, after 14 ticks at %+.2f, height %.2f", running == 1 ? "sprinting" : "standing",
                delay < 0 ? "off" : "delay " + delay * 50 + " ms", from - back, end - from, top - FLOOR));
        }
        expect(moved[1][1] > moved[1][0] + 0.2, "JumpReset: delay 0 did not reduce the knockback while sprinting");
    }

    private void kbDisplacement() {
        for (String side : new String[] {null, "Right", "Left", "Pull"}) {
            reset(START.add(0, 0, -5), 0, 0);
            opponentAt(0.5, FLOOR, 2.5);
            if (side != null) {
                set("KbDisplacement", "Side", side.equals("Pull") ? "Right" : side);
                if (side.equals("Pull")) set("KbDisplacement", "Angle", 150);
                module("KbDisplacement").setEnabled(true);
            }
            context.getInput().holdKey(o -> o.keyUp);
            context.getInput().holdKey(o -> o.keySprint);
            approach();
            context.getInput().pressKey(o -> o.keyAttack);
            context.waitTicks(4);
            List<Vec3> pushes = server.computeOnServer(s -> List.copyOf(opponent.pushes));
            double yaw = pushes.stream().filter(p -> Math.abs(p.length() - 0.5) < 0.01).mapToDouble(p -> Math.toDegrees(Math.atan2(-p.x, p.z))).findFirst().orElse(Double.NaN);
            result("KbDisplacement " + side + ": sprint knockback yaw " + yaw + ", all " + pushes);
            double wanted = side == null ? 0 : side.equals("Pull") ? 150 : side.equals("Right") ? 45 : -45;
            expect(Math.abs(yaw - wanted) < 3, "KbDisplacement " + side + ": sprint knockback went to yaw " + yaw);
        }
    }

    private void autoCobweb() {
        for (double height : new double[] {0, 0.6, 1, 1.25}) {
            reset(START, 0, 0);
            give(0, Items.DIAMOND_SWORD);
            give(3, Items.COBWEB);
            opponentAt(0.5, FLOOR + height, 3.5);
            aim(new Vec3(0.5, FLOOR + height + 1, 3.5));
            bind("AutoCobweb");
            context.waitTicks(4);
            result("AutoCobweb, opponent " + height + " above the ground: web " + isWeb(0, FLOOR, 3) + ", slot " + slot());
            expect(isWeb(0, FLOOR, 3), "AutoCobweb: no web, height " + height);
            expect(slot() == 0, "AutoCobweb: slot not restored");
        }
        // Runs past: the web has to be where the opponent is by then.
        for (int ticks = 6; ticks <= 9; ticks++) { // the server sends a position every second tick
            reset(START, 0, 0);
            give(3, Items.COBWEB);
            opponentAt(-2, FLOOR, 3.5);
            server.runOnServer(s -> opponent.walk = new Vec3(0.28, 0, 0));
            context.waitTicks(ticks);
            aim(shown());
            bind("AutoCobweb");
            boolean caught = false;
            for (int i = 0; i < 6; i++) {
                context.waitTick();
                caught |= server.computeOnServer(s -> s.overworld().getBlockStates(opponent.getBoundingBox()).anyMatch(b -> b.is(Blocks.COBWEB)));
            }
            String webs = server.computeOnServer(s -> net.minecraft.core.BlockPos.betweenClosedStream(-6, -61, -1, 8, -58, 7)
                .filter(at -> s.overworld().getBlockState(at).is(Blocks.COBWEB)).map(at -> at.toShortString()).toList() + ", opponent at " + opponent.position());
            result("AutoCobweb, running opponent for " + ticks + " ticks, caught " + caught + ", webs " + webs + ", latency "
                + client(mc -> mc.player.connection.getPlayerInfo(mc.player.getUUID()).getLatency()) + ", shown at " + shown());
            expect(caught, "AutoCobweb: missed a running opponent");
        }

        reset(START, 0, 0);
        give(3, Items.COBWEB);
        opponentAt(0.5, FLOOR, 12.5);
        bind("AutoCobweb");
        context.waitTicks(4);
        expect(server.computeOnServer(s -> me(s).getInventory().getItem(3).getCount()) == 1 && slot() == 0, "AutoCobweb: acted out of range");
    }

    private void instaCart() {
        // draw, pitch
        int[][] flat = {{5, 25}, {8, 20}, {12, 15}, {20, 10}}, down = {{5, 60}, {8, 60}, {10, 65}}, up = {{6, 5}, {8, 5}, {10, 5}};
        cart("flat", flat, START, () -> opponentAt(0.5, FLOOR, 4.5));
        cart("downhill", down, START.add(0, 2, 0), () -> {
            server.runCommand("fill -2 -60 -2 2 -59 0 stone");
            opponentAt(0.5, FLOOR, 4.5);
        });
        cart("uphill", up, START, () -> {
            server.runCommand("fill -2 -60 2 2 -60 8 stone"); // one step up, then another
            server.runCommand("fill -2 -59 5 2 -59 8 stone");
            opponentAt(0.5, FLOOR + 2, 5.5);
        });
        // Aimed at the player, not at a spot for the cart: the module has to turn the shot.
        int[][] below = {{5, 32}, {10, 27}}, above = {{5, -5}, {10, -15}};
        cart("two blocks above", below, START.add(0, 2, 0), () -> {
            server.runCommand("fill -2 -60 -2 2 -59 0 stone");
            opponentAt(0.5, FLOOR, 5.5);
        });
        cart("two blocks below", above, START, () -> {
            server.runCommand("fill -2 -60 4 2 -59 9 stone");
            opponentAt(0.5, FLOOR + 2, 5.5);
        });
    }

    private void cart(String terrain, int[][] shots, Vec3 at, Runnable build) {
        int exploded = 0;
        for (int[] shot : shots) {
            reset(START, 0, 0);
            build.run();
            teleport(at, 0, shot[1]);
            give(0, enchanted(Items.BOW, Enchantments.FLAME, 1));
            give(1, Items.RAIL);
            give(2, Items.TNT_MINECART);
            give(9, Items.ARROW);
            module("InstaCart").setEnabled(true);
            context.waitTicks(5);
            server.runOnServer(s -> { cartsLoaded.clear(); cartsGone.clear(); });
            context.getInput().holdKeyFor(o -> o.keyUse, shot[0]);
            context.waitTicks(15);
            boolean blast = server.computeOnServer(s -> opponent.hits.stream().anyMatch(h -> h.source().contains("explosion")));
            String carts = server.computeOnServer(s -> cartsLoaded + " -> " + cartsGone);
            result("InstaCart " + terrain + ", draw " + shot[0] + ", pitch " + shot[1] + ": cart ticks " + carts + ", opponent hit by explosion " + blast
                + ", slot " + slot());
            if (blast) exploded++;
            expect(slot() == 0, "InstaCart: slot not restored");
        }
        expect(exploded > 0, "InstaCart " + terrain + ": no cart exploded");
    }

    private ItemStack loadedCrossbow() {
        ItemStack bow = new ItemStack(Items.CROSSBOW);
        bow.set(net.minecraft.core.component.DataComponents.CHARGED_PROJECTILES,
            net.minecraft.world.item.component.ChargedProjectiles.ofNonEmpty(List.of(new ItemStack(Items.ARROW))));
        return bow;
    }

    private void xbowCart() {
        for (String run : new String[] {"flat, far", "flat, near", "beside a wall", "from above", "from below", "walking opponent", "no flint and steel"}) {
            reset(START, 0, 0);
            boolean above = run.equals("from above"), below = run.equals("from below"), lighter = !run.startsWith("no ");
            if (above) server.runCommand("fill -2 -60 -2 2 -59 0 stone");
            if (below) server.runCommand("fill -4 -60 3 4 -60 9 stone");
            if (run.equals("beside a wall")) server.runCommand("fill 1 -60 1 1 -58 8 stone");
            give(0, Items.DIAMOND_SWORD);
            give(1, loadedCrossbow());
            give(2, Items.RAIL);
            give(3, Items.TNT_MINECART);
            if (lighter) give(4, Items.FLINT_AND_STEEL);
            opponentAt(0.5, FLOOR + (below ? 1 : 0), run.equals("flat, near") ? 3 : 4.5);
            if (above) teleport(START.add(0, 2, 0), 0, 0);
            if (run.startsWith("walking")) {
                opponentAt(-1, FLOOR, 4.5);
                server.runOnServer(s -> opponent.walk = new Vec3(0.2, 0, 0));
                context.waitTicks(4);
            }
            aim(shown());
            context.waitTicks(2);
            bind("XbowCart");
            context.waitTicks(15);
            boolean blast = hits().stream().anyMatch(h -> h.source().contains("explosion"));
            boolean kept = server.computeOnServer(s -> me(s).getInventory().getItem(3).is(Items.TNT_MINECART));
            result("XbowCart, " + run + ": opponent hit by explosion " + blast + " " + hits() + ", cart kept " + kept + ", slot " + slot());
            expect(blast == lighter && kept != lighter, "XbowCart, " + run + ": explosion " + blast + ", cart kept " + kept);
            expect(slot() == 0, "XbowCart: slot not restored");
        }
    }

    private void dTap() {
        reset(START, 0, 90);
        give(0, Items.NETHERITE_SPEAR);
        give(1, Items.MACE);
        opponentAt(0.5, FLOOR, 0.5);
        module("DTap").setEnabled(true);
        teleport(START.add(0, 16, 0), 0, 90);
        context.getInput().holdKey(o -> o.keyUse);
        context.waitTicks(45);
        List<Opponent.Hit> hits = server.computeOnServer(s -> List.copyOf(opponent.hits));
        result("DTap: " + hits + ", slot " + slot());
        expect(hits.stream().anyMatch(h -> h.weapon().endsWith("spear")), "DTap: the spear did not hit");
        expect(hits.stream().anyMatch(h -> h.weapon().endsWith("mace") && h.hurt()), "DTap: no mace hit");
        expect(slot() == 0, "DTap: slot not restored");
    }

    private void lungeSwap() {
        // A charged sword: at once. Then the key is hammered, and the slot still goes back to the sword.
        reset(START, 0, 0);
        opponentAt(10.5, FLOOR, 0.5);
        give(0, Items.NETHERITE_SWORD);
        give(1, enchanted(Items.NETHERITE_SPEAR, Enchantments.LUNGE, 3));
        context.waitTicks(30);
        int first = -1, lunges = 0;
        double speed = 0;
        for (int i = 1; i <= 72; i++) {
            if (i % 3 == 1 && i <= 60) bind("LungeSwap");
            onServer(me -> me.getFoodData().setFoodLevel(20)); // a lunge costs its level in food
            context.waitTick();
            double now = client(mc -> mc.player.getDeltaMovement().z);
            if (now > speed + 0.2) {
                lunges++;
                if (first < 0) first = i;
            }
            speed = now;
        }
        result("LungeSwap, hammered for 60 ticks: first after " + first + " ticks, " + lunges + " lunges, slot " + slot());
        expect(first <= 3 && lunges >= 7 && slot() == 0, "LungeSwap: first after " + first + " ticks, " + lunges + " lunges");

        for (int lungeDelay : new int[] {-1, 0, 200, 800}) { // -1: without Fast Charge
            reset(START, 0, 0);
            opponentAt(10.5, FLOOR, 0.5);
            give(0, Items.NETHERITE_AXE);
            give(1, enchanted(Items.NETHERITE_SPEAR, Enchantments.LUNGE, 3));
            give(2, Items.STICK);
            context.waitTicks(30);
            set("LungeSwap", "Fast Charge", lungeDelay >= 0);
            set("LungeSwap", "Lunge Delay", Math.max(0, lungeDelay));
            aim(START.add(0, 1.62, 5));
            context.getInput().pressKey(o -> o.keyAttack); // an axe swing, so the charge starts over
            context.waitTick();
            bind("LungeSwap");
            int at = -1;
            for (int i = 1; i <= 40 && at < 0; i++) {
                context.waitTick();
                if (client(mc -> mc.player.getDeltaMovement().z > 0.3)) at = i;
            }
            context.waitTicks(3);
            result("LungeSwap, delay " + lungeDelay + ": lunge after " + at + " ticks, moved " + client(mc -> mc.player.getZ() - START.z) + ", slot " + slot());
            expect(at > 0, "LungeSwap: no lunge, delay " + lungeDelay);
            expect(slot() == 0, "LungeSwap: slot not restored");
            if (lungeDelay == 800) expect(at >= 16 && at <= 19, "LungeSwap: 800 ms took " + at + " ticks");
        }
    }

    private void pearlGrappling() {
        pearlFov();
        for (double height : new double[] {0, 0.01, 6, 12, 12.01}) { // 0.01 walks sideways, 6 stands on a pole too thin to land on, 12 falls, on even and odd ticks
            reset(START, 0, 0);
            give(0, Items.DIAMOND_SWORD);
            give(1, Items.ENDER_PEARL);
            give(2, Items.MACE);
            if (height == 6) server.runCommand("setblock 0 -55 12 end_rod");
            opponentAt(0.5, FLOOR + height, 12.5);
            server.runOnServer(s -> {
                opponent.setNoGravity(false);
                if (height == 0.01) opponent.walk = new Vec3(0.2, 0, 0);
            });
            set("PearlGrappling", "Mace Hit", true);
            context.waitTicks(height == 12.01 ? 9 : 8);
            aim(shown());
            bind("PearlGrappling");
            String arrival = "none";
            for (int i = 1; i <= 50; i++) {
                Vec3 was = client(mc -> mc.player.position());
                context.waitTick();
                Vec3 now = client(mc -> mc.player.position());
                if (arrival.equals("none") && now.distanceTo(was) > 3) arrival = "tick " + i + ", relative to the opponent " + now.subtract(server.computeOnServer(s -> opponent.position()));
                aim(shown());
            }
            List<Opponent.Hit> hits = server.computeOnServer(s -> List.copyOf(opponent.hits));
            result("PearlGrappling, opponent " + height + " above the ground: arrival " + arrival + ", hits " + hits + ", slot " + slot());
            expect(!arrival.equals("none"), "PearlGrappling: no teleport, height " + height);
            expect(hits.stream().anyMatch(h -> h.source().equals("thrown")), "PearlGrappling: the pearl missed the opponent, height " + height);
            if (height == 6) expect(hits.stream().anyMatch(h -> h.source().equals("mace_smash") && h.hurt()), "PearlGrappling: no smash after the arrival");
            expect(slot() == 0, "PearlGrappling: slot not restored");
        }
    }

    private void throwables() {
        give(0, Items.DIAMOND_SWORD);
        give(1, new ItemStack(Items.ENDER_PEARL, 16));
        give(2, new ItemStack(Items.WIND_CHARGE, 16));
        give(3, Items.SPLASH_POTION);
    }

    private void pearlCatch() {
        int caught = 0, thrown = 0;
        for (int[] way : new int[][] {{90, 0, 0}, {90, 0, 0}, {90, 150, 0}, {90, 150, 0}, {90, 0, 1}, {70, 0, 0}, {60, 100, 0}, {60, 0, 1}, {45, 0, 0}, {45, 100, 0}}) { // angle, delay, walks
            double top = 0;
            int at = 0, tries = 0;
            // Minecraft spreads every throw at random: about 1 in 10 misses the pearl.
            while (top <= 5 && tries++ < 3) {
                top = 0;
                reset(START, 0, 20);
                throwables();
                set("PearlCatch", "Angle", way[0]);
                set("PearlCatch", "Wind Charge Delay", way[1]);
                if (way[2] == 1) context.getInput().holdKey(o -> o.keyUp);
                context.waitTicks(5);
                bind("PearlCatch");
                for (int i = 1; i <= 40; i++) {
                    context.waitTick();
                    double height = client(mc -> mc.player.getY()) - FLOOR;
                    if (height > top + 3) at = i;
                    top = Math.max(top, height);
                }
                context.getInput().releaseKey(o -> o.keyUp);
            }
            thrown++;
            if (top > 5) caught++;
            result("PearlCatch, angle " + way[0] + ", delay " + way[1] + ", walking " + way[2] + ": " + String.format(Locale.ROOT, "%.1f", top) + " blocks up after " + at + " ticks, try " + tries + ", slot " + slot());
            expect(slot() == 0, "PearlCatch: slot not restored");
        }
        expect(caught == thrown, "PearlCatch: caught " + caught + " of " + thrown);

        reset(START, 0, 0);
        throwables();
        server.runCommand("fill -3 -55 -3 3 -55 3 stone");
        context.waitTicks(5);
        bind("PearlCatch");
        context.waitTicks(10);
        expect(count(1) == 16 && count(2) == 16, "PearlCatch: threw under a ceiling");
    }

    private void quickThrow() {
        for (boolean on : new boolean[] {true, false}) {
            reset(START, 0, 0);
            throwables();
            client(mc -> { module("QuickThrow").setEnabled(on); return null; });
            for (String key : new String[] {"Pearl Key", "Wind Charge Key", "Potion Key"}) {
                client(mc -> {
                    ((dev.pitufos.client.setting.KeybindSetting) module("QuickThrow").settings.stream().filter(s -> s.name.equals(key)).findFirst().orElseThrow()).action.run();
                    return null;
                });
                context.waitTicks(5);
                expect(slot() == 0, "QuickThrow: slot not restored after " + key);
            }
            result("QuickThrow, on " + on + ": left " + count(1) + ", " + count(2) + ", " + count(3));
            expect(count(1) == (on ? 15 : 16) && count(2) == (on ? 15 : 16) && count(3) == (on ? 0 : 1), "QuickThrow, on " + on);
        }
    }

    private void autoDrain() {
        for (String run : new String[] {"water", "lava", "own water", "lava off"}) {
            reset(START, 0, 0);
            give(0, Items.DIAMOND_SWORD);
            give(1, Items.BUCKET);
            if (run.endsWith("off")) set("AutoDrain", "Lava", false);
            aim(new Vec3(0.5, FLOOR + 0.2, 2.5));
            enable("AutoDrain");
            if (run.equals("own water")) {
                give(2, Items.WATER_BUCKET);
                client(mc -> { mc.player.getInventory().setSelectedSlot(2); return null; });
                context.waitTicks(2);
                context.getInput().pressKey(o -> o.keyUse);
            } else server.runCommand("setblock 0 -60 2 " + (run.startsWith("lava") ? "lava" : "water"));
            context.waitTicks(8);
            boolean source = server.computeOnServer(s -> s.overworld().getFluidState(new BlockPos(0, FLOOR, 2)).isSource());
            String slots = server.computeOnServer(s -> me(s).getInventory().getItem(1) + ", " + me(s).getInventory().getItem(2));
            result("AutoDrain, " + run + ": source left " + source + ", buckets " + slots + ", slot " + slot());
            boolean drains = !run.startsWith("own") && !run.endsWith("off");
            expect(source != drains && slot() == (run.startsWith("own") ? 2 : 0), "AutoDrain, " + run + ": source left " + source + ", slot " + slot());
        }
    }

    private void autoPot() {
        for (String run : new String[] {"standing", "running", "healthy", "one is not enough", "harming only"}) {
            reset(START, 0, -30);
            give(0, Items.DIAMOND_SWORD);
            boolean harming = run.startsWith("harming");
            for (int i = 1; i <= 3; i++) give(i, net.minecraft.world.item.alchemy.PotionContents.createItemStack(Items.SPLASH_POTION,
                harming ? net.minecraft.world.item.alchemy.Potions.HARMING : net.minecraft.world.item.alchemy.Potions.STRONG_HEALING));
            float health = run.equals("healthy") ? 12 : run.startsWith("one") ? 1 : 6;
            onServer(me -> {
                me.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20);
                me.setHealth(20);
                me.getFoodData().setFoodLevel(10); // no regeneration
            });
            if (run.equals("running")) context.getInput().holdKey(o -> o.keyUp);
            context.waitTicks(5);
            enable("AutoPot");
            onServer(me -> me.setHealth(health));
            context.waitTicks(35);
            context.getInput().releaseKey(o -> o.keyUp);
            int left = count(1) + count(2) + count(3);
            float now = server.computeOnServer(s -> me(s).getHealth());
            result("AutoPot, " + run + ": from " + health + " to " + now + " health, " + left + " of 3 left, slot " + slot());
            int used = run.equals("healthy") || harming ? 0 : run.startsWith("one") ? 2 : 1;
            expect(left == 3 - used && (used == 0 || now > 10) && slot() == 0, "AutoPot, " + run + ": " + left + " left, health " + now);
        }
    }

    private void aimAssist() {
        for (String run : new String[] {"mouse still", "mouse moves", "module off", "no weapon", "outside FOV", "to the middle"}) {
            reset(START, 0, 0);
            give(0, run.equals("no weapon") ? Items.STICK : Items.DIAMOND_SWORD);
            opponentAt(0.5, FLOOR, 3.2);
            aim(shown());
            float off = run.equals("outside FOV") ? 80 : 30;
            client(mc -> { mc.player.setYRot(mc.player.getYRot() + off); return null; });
            if (run.equals("to the middle")) set("AimAssist", "Stop On Player", false);
            if (!run.equals("module off")) enable("AimAssist");
            context.waitTicks(3);
            for (int i = 0; i < 40; i++) { // to and fro, so the mouse alone changes nothing
                if (!run.equals("mouse still")) context.getInput().moveCursor(i % 2 == 0 ? 2 : -2, 0);
                context.waitTick();
            }
            double angle = client(mc -> (double) Math.abs(net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot()))); // the opponent stands at yaw 0
            boolean on = client(mc -> mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult);
            result("AimAssist, " + run + ": " + String.format(Locale.ROOT, "%.1f", angle) + " degrees off the middle, crosshair on the player " + on);
            boolean helps = run.equals("mouse moves") || run.equals("to the middle");
            expect(on == helps && (helps || angle > off - 2) && (!run.equals("to the middle") || angle < 2), "AimAssist, " + run + ": " + angle);
        }
    }

    private int count(int slot) { return server.computeOnServer(s -> me(s).getInventory().getItem(slot).getCount()); }

    /** Many throws at a player who was launched and flies around above, some of them while running. The same throws every time. */
    private void pearlAir() {
        reset(START, 0, 0);
        set("PearlGrappling", "FOV", 180);
        Random random = new Random(7);
        int[] hit = new int[3], thrown = new int[3];
        for (int i = 0; i < 18; i++) {
            int kind = i % 3; // 0 flies freely, 1 also holds a movement key, 2 and the shooter runs
            double side = random.nextDouble(-6, 6), ahead = random.nextDouble(5, 13), up = random.nextDouble(0, 6);
            Vec3 launch = new Vec3(random.nextDouble(-0.5, 0.5), random.nextDouble(0.5, 1.4), random.nextDouble(-0.5, 0.5));
            double keys = random.nextDouble(Math.TAU);
            int wait = random.nextInt(7, 14); // right after a launch the client cannot know the way yet
            teleport(START, 0, 0);
            server.runOnServer(s -> {
                me(s).getInventory().setItem(1, new ItemStack(Items.ENDER_PEARL, 8));
                me(s).getCooldowns().removeCooldown(me(s).getCooldowns().getCooldownGroup(new ItemStack(Items.ENDER_PEARL)));
            });
            opponentAt(0.5 + side, FLOOR + up, 0.5 + ahead);
            server.runOnServer(s -> {
                opponent.hits.clear();
                opponent.setNoGravity(false);
                opponent.setDeltaMovement(launch);
                if (kind > 0) opponent.strafe = new Vec3(Math.cos(keys), 0, Math.sin(keys)).scale(0.0255);
            });
            if (kind == 2) context.getInput().holdKey(o -> o.keyRight);
            context.waitTicks(wait);
            aim(shown());
            bind("PearlGrappling");
            context.waitTicks(20);
            context.getInput().releaseKey(o -> o.keyRight);
            boolean ok = server.computeOnServer(s -> opponent.hits.stream().anyMatch(h -> h.source().equals("thrown")));
            thrown[kind]++;
            if (ok) hit[kind]++;
            else result(String.format(Locale.ROOT, "PearlAir %d kind %d missed: launch %s, wait %d, start (%.1f %.1f %.1f)", i, kind, launch, wait, side, up, ahead));
            server.runCommand("kill @e[type=ender_pearl]");
        }
        result("PearlAir: hits " + Arrays.toString(hit) + " of " + Arrays.toString(thrown));
        expect(Arrays.stream(hit).sum() >= 17, "PearlAir: hits " + Arrays.toString(hit));
    }

    /** Presses the bind while looking {@code off} degrees beside the opponent; true if a pearl left the hotbar. */
    private boolean pearlThrown(double off, int fov) {
        reset(START, 0, 0);
        give(1, Items.ENDER_PEARL);
        opponentAt(0.5, FLOOR, 15.5);
        set("PearlGrappling", "FOV", fov);
        aim(shown());
        client(mc -> { mc.player.setYRot(mc.player.getYRot() + (float) off); return null; });
        bind("PearlGrappling");
        context.waitTicks(20);
        return server.computeOnServer(s -> me(s).getInventory().getItem(1).isEmpty());
    }

    private void pearlFov() {
        boolean inside = pearlThrown(30, 45);
        boolean hit = server.computeOnServer(s -> opponent.hits.stream().anyMatch(h -> h.source().equals("thrown")));
        boolean outside = pearlThrown(30, 15);
        result("PearlGrappling, looking 30 degrees off: FOV 45 threw " + inside + " and hit " + hit + ", FOV 15 threw " + outside);
        expect(inside && hit && !outside, "PearlGrappling: FOV not respected");

        // Two players in the FOV: the one next to the crosshair, although the other one is nearer.
        reset(START, 0, 0);
        give(1, Items.ENDER_PEARL);
        opponentAt(0.5, FLOOR, 15.5);
        Opponent other = server.computeOnServer(s -> Opponent.join(s, "Other"));
        server.runOnServer(s -> { other.snapTo(5.5, FLOOR, 8.5, 180, 0); other.setNoGravity(true); });
        context.waitTicks(70);
        aim(new Vec3(1, FLOOR + 1, 15.5));
        bind("PearlGrappling");
        context.waitTicks(20);
        boolean right = server.computeOnServer(s -> opponent.hits.size() == 1 && other.hits.isEmpty());
        server.runOnServer(s -> s.getPlayerList().remove(other));
        context.waitTicks(3);
        result("PearlGrappling, two players: hit the one at the crosshair " + right);
        expect(right, "PearlGrappling: wrong player of two");
    }

    /** Covers used from a stack of 8 while a charged anchor stands three blocks away. */
    private int covers(int feet) {
        reset(START, 0, 0);
        opponentAt(10.5, FLOOR, 10.5);
        server.runCommand("difficulty normal");
        server.runCommand("setblock 0 " + feet + " 0 air");
        teleport(new Vec3(0.5, feet, 0.5), 0, 20);
        give(3, new ItemStack(Items.GLOWSTONE, 8));
        set("Safe Anchor", "Only Own", false);
        set("Safe Anchor", "Min Damage", 0);
        set("Safe Anchor", "Max Damage", 30);
        module("Safe Anchor").setEnabled(true);
        server.runCommand("setblock 0 -60 3 respawn_anchor[charges=1]");
        context.waitTicks(25);
        return 8 - server.computeOnServer(s -> me(s).getInventory().getItem(3).getCount());
    }

    private void safeAnchor() {
        int level = covers(FLOOR), below = covers(FLOOR - 1);
        result("SafeAnchor: covers on the anchor's level " + level + ", one layer below " + below);
        expect(level > 0 && below == 0, "SafeAnchor: covers on the level " + level + ", below " + below);
    }

    /** A Lunge spear, an axe that has just been swung, and a bind that waits. */
    private void waitingLunge() {
        reset(START, 0, 0);
        give(0, Items.NETHERITE_AXE);
        give(1, enchanted(Items.NETHERITE_SPEAR, Enchantments.LUNGE, 3));
        give(2, Items.STICK);
        set("LungeSwap", "Lunge Delay", 500);
        context.getInput().pressKey(o -> o.keyAttack);
        bind("LungeSwap");
        context.waitTicks(3);
    }

    private List<Opponent.Hit> hits() { return server.computeOnServer(s -> List.copyOf(opponent.hits)); }

    private void shieldUp() {
        server.runOnServer(s -> opponent.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.SHIELD)));
        context.waitTicks(3); // the client has to know the item before its use, as with a real player
        server.runOnServer(s -> opponent.startUsingItem(InteractionHand.OFF_HAND));
        context.waitTicks(10);
    }

    private void triggerbot() {
        for (boolean shield : new boolean[] {false, true}) {
            reset(START, 0, 0);
            give(0, Items.DIAMOND_SWORD);
            opponentAt(0.5, FLOOR, 2.9);
            if (shield) shieldUp();
            aim(shown());
            context.waitTicks(20);
            module("Triggerbot").setEnabled(true);
            context.waitTicks(45);
            List<Opponent.Hit> hits = hits();
            result("Triggerbot, shield " + shield + ": " + hits);
            if (shield) expect(hits.isEmpty(), "Triggerbot: hit a shield");
            else expect(hits.size() >= 3 && hits.stream().allMatch(Opponent.Hit::hurt), "Triggerbot: hits " + hits);
        }
        // A swing just emptied the charge, and the crosshair comes onto the opponent.
        reset(START, 0, 0);
        give(0, Items.DIAMOND_SWORD);
        opponentAt(0.5, FLOOR, 2.9);
        aim(shown().add(0, 6, 0));
        context.waitTicks(20);
        module("Triggerbot").setEnabled(true);
        context.getInput().pressKey(o -> o.keyAttack);
        context.waitTicks(2);
        set("Triggerbot", "Attack Charge", 0);
        aim(shown());
        int from = server.computeOnServer(s -> s.getTickCount());
        context.waitTicks(15);
        List<Opponent.Hit> first = hits();
        result("Triggerbot, empty charge: aimed at tick " + from + ", " + first);
        expect(!first.isEmpty() && first.getFirst().tick() - from <= 2, "Triggerbot: waited before the first hit");
        set("Triggerbot", "Attack Charge", 100);
        server.runOnServer(s -> opponent.hits.clear());
        context.waitTicks(40);
        expect(hits().size() >= 2 && hits().stream().allMatch(h -> h.damage() > 6.9), "Triggerbot: Attack Charge at 100 hit too early " + hits());
        // Together with the shield breaker, whichever way that is triggered.
        for (String mode : new String[] {"Automatic", "On Attack"}) {
            reset(START, 0, 0);
            give(0, Items.DIAMOND_SWORD);
            give(1, Items.DIAMOND_AXE);
            opponentAt(0.5, FLOOR, 1.7); // the blocked hit pushes them back, and they have to stay in reach
            server.runOnServer(s -> opponent.setNoGravity(false)); // comes back down after a hit
            shieldUp();
            aim(shown());
            context.waitTicks(20);
            set("AutoShieldBreaker", "Mode", mode);
            client(mc -> { module("AutoShieldBreaker").setEnabled(true); module("Triggerbot").setEnabled(true); return null; });
            context.waitTicks(30);
            List<Opponent.Hit> hits = hits();
            result("Triggerbot with shield breaker, " + mode + ": " + hits + ", slot " + slot() + ", opponent " + server.computeOnServer(s -> opponent.position())
                + ", seen " + shown() + ", player " + client(mc -> mc.player.position() + " looks at " + mc.hitResult.getLocation() + " " + mc.hitResult.getType()));
            expect(!hits.isEmpty() && hits.getFirst().weapon().endsWith("axe"), "Triggerbot: the shield was not broken, " + mode);
            List<Opponent.Hit> after = hits.stream().filter(h -> h.weapon().endsWith("sword")).toList();
            expect(after.size() >= 2 && after.stream().allMatch(Opponent.Hit::hurt), "Triggerbot: hits after the shield " + after + ", " + mode);
            expect(slot() == 0, "Triggerbot: slot not restored, " + mode);
        }
        // Sprint jumps: only a hit that falls, is charged and does not sprint deals 1.5 times the 7 of the sword.
        for (int delay : new int[] {0, 100}) {
            reset(START.add(0, 0, -4), 0, 0);
            give(0, Items.DIAMOND_SWORD);
            opponentAt(0.5, FLOOR, 2.9);
            aim(shown());
            context.waitTicks(20);
            set("Triggerbot", "Wait For Crits", true);
            set("Triggerbot", "Delay", delay);
            client(mc -> { module("Triggerbot").setEnabled(true); return null; });
            for (var key : List.<java.util.function.Function<net.minecraft.client.Options, net.minecraft.client.KeyMapping>>of(o -> o.keySprint, o -> o.keyUp, o -> o.keyJump))
                context.getInput().holdKey(key);
            for (int i = 0; i < 60; i++) {
                aim(shown());
                context.waitTick();
            }
            context.getInput().releaseKey(o -> o.keyJump);
            List<Opponent.Hit> hits = hits();
            long crits = hits.stream().filter(h -> h.damage() > 10).count();
            result("Triggerbot, crits, delay " + delay + ": " + crits + " of " + hits.size() + " hits, " + hits.stream().map(Opponent.Hit::damage).toList());
            expect(crits >= 2, "Triggerbot: " + crits + " crits with delay " + delay);
        }
    }

    private void silentAura() {
        for (int fov : new int[] {120, 30}) {
            reset(START, 0, 0);
            give(0, Items.DIAMOND_SWORD);
            opponentAt(2.6, FLOOR, 1.3);
            set("SilentAura", "FOV", fov);
            context.waitTicks(10);
            module("SilentAura").setEnabled(true);
            context.waitTicks(45);
            List<Opponent.Hit> hits = hits();
            float yaw = client(mc -> mc.player.getYRot());
            result("SilentAura, 70 degrees off, FOV " + fov + ": " + hits.size() + " hits, camera yaw " + yaw);
            expect(fov == 30 ? hits.isEmpty() : hits.size() >= 3, "SilentAura: " + hits.size() + " hits with FOV " + fov);
            expect(yaw == 0, "SilentAura: the camera moved");
        }
    }

    private void friends() {
        reset(START, 0, 0);
        give(0, Items.DIAMOND_SWORD);
        opponentAt(0.5, FLOOR, 2.9);
        aim(shown());
        context.waitTicks(5);
        middleClick();
        expect(client(mc -> Friends.has("Opponent")), "Friends: the shortcut did not add the player");
        client(mc -> { Friends.aliasAndSave(Friends.find("Opponent"), "Boss"); return null; });
        server.runCommand("say Opponent is here");
        client(mc -> { module("SilentAura").setEnabled(true); return null; });
        context.waitTicks(30);
        context.takeScreenshot("friend-nametag");
        expect(hits().isEmpty(), "Friends: SilentAura hit a friend");
        client(mc -> { module("PlayerESP").setEnabled(true); return null; });
        context.waitTicks(15);
        context.takeScreenshot("friend-esp");
        client(mc -> { module("PlayerESP").setEnabled(false); module("SilentAura").setEnabled(false); return null; });

        // The same shot that hits the opponent in the InstaCart scenario.
        teleport(START, 0, 25);
        opponentAt(0.5, FLOOR, 4.5);
        give(0, enchanted(Items.BOW, Enchantments.FLAME, 1));
        give(1, Items.RAIL);
        give(2, Items.TNT_MINECART);
        give(9, Items.ARROW);
        module("InstaCart").setEnabled(true);
        context.waitTicks(5);
        server.runOnServer(s -> cartsLoaded.clear());
        context.getInput().holdKeyFor(o -> o.keyUse, 5);
        context.waitTicks(15);
        expect(server.computeOnServer(s -> cartsLoaded.isEmpty()), "Friends: InstaCart placed a cart near a friend");
        client(mc -> { module("InstaCart").setEnabled(false); return null; });

        give(0, Items.DIAMOND_SWORD);
        opponentAt(0.5, FLOOR, 2.9);
        teleport(START, 0, 0);
        aim(shown());
        server.runOnServer(s -> opponent.hits.clear());
        client(mc -> { Friends.find("Opponent").on = false; module("SilentAura").setEnabled(true); return null; });
        context.waitTicks(30);
        int duel = hits().size();
        result("Friends: " + duel + " hits after switching the friend off");
        expect(duel > 0, "Friends: a friend switched off was still spared");
        client(mc -> { module("SilentAura").setEnabled(false); return null; });

        context.setScreen(ClickGuiScreen::new);
        context.getInput().setCursorPos(85, 305);
        context.waitTicks(2);
        context.getInput().pressMouse(0);
        context.waitTicks(15);
        context.takeScreenshot("menu-friends");
        context.setScreen(() -> null);
        aim(shown());
        context.waitTicks(5);
        middleClick();
        expect(client(mc -> Friends.find("Opponent") == null), "Friends: the shortcut did not remove the friend");
    }

    private void profiles() {
        reset(START, 0, 0);
        set("SilentAura", "FOV", 50);
        client(mc -> { module("Triggerbot").setEnabled(true); return null; });
        context.setScreen(ClickGuiScreen::new);
        context.waitTicks(10);
        click(85, 275);
        saveAs("Crystal");
        expect(client(mc -> Profiles.active().equals("Crystal")), "Profiles: the menu did not save one");
        click(765, 146);
        expect(client(mc -> fov() == 50), "Profiles: reset without asking");
        click(765, 146);
        expect(client(mc -> fov() != 50 && PitufosClient.modules().all().stream().noneMatch(Module::isEnabled)), "Profiles: reset left something");
        set("SilentAura", "FOV", 90);
        saveAs("Sword");
        context.takeScreenshot("menu-profiles");
        click(660, 187); // Crystal, first of the list
        expect(client(mc -> Profiles.active().equals("Crystal") && fov() == 50 && module("Triggerbot").isEnabled()), "Profiles: Crystal was changed");
        // a change that is not saved survives a restart, but stays out of the file
        set("SilentAura", "FOV", 70);
        client(mc -> { ConfigManager.save(); Profiles.init(); return null; });
        expect(client(mc -> Profiles.active().equals("Crystal") && fov() == 70), "Profiles: lost at the next start");
        client(mc -> { joinAgain(); return null; });
        context.waitTicks(3);
        expect(client(mc -> Profiles.active().equals("Crystal")), "Profiles: joining a server dropped the chosen one");
        expect(client(mc -> Profiles.load("Crystal") && fov() == 50), "Profiles: saved without being asked");
        // the same for a profile the server picked: next start, leaving and coming back, until another one is loaded by hand
        String here = client(mc -> Profiles.address());
        joinWith(here);
        set("SilentAura", "FOV", 70);
        client(mc -> { ConfigManager.save(); Profiles.init(); return null; });
        expect(client(mc -> Profiles.active().equals("Default")), "Profiles: the server's profile is active before joining");
        joinWith(here);
        expect(client(mc -> Profiles.active().equals("Crystal") && fov() == 70), "Profiles: the server's profile lost its changes at the next start");
        set("SilentAura", "FOV", 80);
        joinWith("elsewhere.example");
        expect(client(mc -> Profiles.active().equals("Default") && fov() != 80), "Profiles: the server's profile stayed on another server");
        joinWith(here);
        expect(client(mc -> Profiles.active().equals("Crystal") && fov() == 80), "Profiles: the server's profile lost its changes after leaving");
        client(mc -> Profiles.load("Default"));
        joinWith(here);
        expect(client(mc -> Profiles.active().equals("Crystal") && fov() == 50), "Profiles: old changes came back after loading another one");
        client(mc -> Profiles.setServer("Crystal", "") && Profiles.load("Crystal"));
        saveAs("Sword"); // the name exists: asks first
        expect(client(mc -> Profiles.active().equals("Crystal")), "Profiles: overwrote without asking");
        click(660, 146);
        expect(client(mc -> Profiles.active().equals("Sword") && fov() == 50), "Profiles: did not overwrite");
        click(797, 187);
        expect(client(mc -> Profiles.exists("Crystal")), "Profiles: deleted without asking");
        click(790, 187);
        expect(client(mc -> !Profiles.exists("Crystal")), "Profiles: not deleted");
        client(mc -> { Profiles.delete("Sword"); module("Triggerbot").setEnabled(false); return null; });
        context.setScreen(() -> null);
        result("Profiles: saved, reset, loaded, overwritten and deleted");
    }

    private void saveAs(String name) {
        click(700, 119);
        context.getInput().typeChars(name);
        click(660, 146);
    }

    /** Joins again, with Crystal bound to this address. */
    private void joinWith(String address) {
        client(mc -> { Profiles.setServer("Crystal", address); joinAgain(); return null; });
        context.waitTicks(3);
    }

    /** The profiles take the connection for a new one. */
    private static void joinAgain() {
        try {
            var joined = Profiles.class.getDeclaredField("joined");
            joined.setAccessible(true);
            joined.set(null, null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private int fov() {
        return ((NumberSetting) module("SilentAura").settings.stream().filter(s -> s.name.equals("FOV")).findFirst().orElseThrow()).intValue();
    }

    private void click(int x, int y) {
        context.getInput().setCursorPos(x, y);
        context.waitTicks(2);
        context.getInput().pressMouse(0);
        context.waitTicks(10);
    }

    private void middleClick() {
        client(mc -> {
            try { // the test input sends clicks without their modifier keys
                var click = net.minecraft.client.MouseHandler.class.getDeclaredMethod("onButton", long.class, net.minecraft.client.input.MouseButtonInfo.class, int.class);
                click.setAccessible(true);
                var button = new net.minecraft.client.input.MouseButtonInfo(GLFW.GLFW_MOUSE_BUTTON_MIDDLE, GLFW.GLFW_MOD_SHIFT);
                click.invoke(mc.mouseHandler, mc.getWindow().handle(), button, GLFW.GLFW_PRESS);
                click.invoke(mc.mouseHandler, mc.getWindow().handle(), button, GLFW.GLFW_RELEASE);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            return null;
        });
        context.waitTicks(3);
    }

    private void hitSelect() {
        long[] wasted = new long[2];
        for (int on = 0; on < 2; on++) {
            reset(START, 0, 0);
            opponentAt(0.5, FLOOR, 2.9);
            aim(shown());
            module("HitSelect").setEnabled(on == 1);
            for (int i = 0; i < 12; i++) {
                context.getInput().pressKey(o -> o.keyAttack);
                context.waitTicks(2);
            }
            List<Opponent.Hit> hits = hits();
            wasted[on] = hits.stream().filter(h -> !h.hurt()).count();
            result("HitSelect " + (on == 1) + ": " + hits.size() + " hits, " + wasted[on] + " wasted");
            expect(hits.stream().filter(Opponent.Hit::hurt).count() >= 3, "HitSelect: too few hits");
        }
        expect(wasted[0] > 0 && wasted[1] == 0, "HitSelect: wasted " + wasted[0] + " without, " + wasted[1] + " with it");
    }

    private void hitSwap() {
        reset(START, 0, 0);
        give(0, Items.DIAMOND_SWORD);
        give(1, enchanted(Items.MACE, Enchantments.BREACH, 4));
        opponentAt(0.5, FLOOR, 2.9);
        aim(shown());
        context.waitTicks(20);
        module("HitSwap").setEnabled(true);
        context.getInput().pressKey(o -> o.keyAttack);
        context.waitTicks(4);
        result("HitSwap, breach: " + hits() + ", slot " + slot());
        expect(hits().size() == 1 && hits().getFirst().weapon().endsWith("mace") && slot() == 0, "HitSwap: no breach hit");

        for (boolean slam : new boolean[] {false, true}) {
            reset(START, 0, 90);
            give(0, Items.DIAMOND_SWORD);
            give(1, enchanted(Items.MACE, Enchantments.DENSITY, 5));
            give(2, Items.DIAMOND_AXE);
            opponentAt(0.5, FLOOR, 0.5);
            set("HitSwap", "Stun Slam", slam);
            module("HitSwap").setEnabled(true);
            if (slam) { // beside a shield, falling in front of it
                opponentAt(0.5, FLOOR, 2.4);
                shieldUp();
            }
            teleport(START.add(0, 7, 0), 0, 90);
            for (int i = 0; i < 30 && client(mc -> mc.player.getY()) > FLOOR + 2.9; i++) context.waitTick();
            aim(shown());
            context.getInput().pressKey(o -> o.keyAttack);
            context.waitTicks(5);
            result("HitSwap, falling, stun slam " + slam + ": " + hits() + ", slot " + slot());
            expect(hits().stream().anyMatch(h -> h.source().equals("mace_smash") && h.hurt()), "HitSwap: no smash, stun slam " + slam);
            expect(slot() == 0, "HitSwap: slot not restored");
        }
    }

    private void autoMace() {
        reset(START, 0, 0);
        give(1, Items.MACE);
        opponentAt(1.6, FLOOR, 1.6);
        set("AutoMace", "Auto Hit", "Silent Aim");
        set("AutoMace", "Player Range", 8);
        module("AutoMace").setEnabled(true);
        teleport(START.add(0, 12, 0), 0, 0);
        context.waitTicks(45);
        long smashes = hits().stream().filter(h -> h.source().equals("mace_smash") && h.hurt()).count();
        result("AutoMace, silent aim: " + hits() + ", slot " + slot());
        expect(smashes >= 1, "AutoMace: no smash");

        // The Density mace, not the first one: 5 levels add about as much again as the fall itself.
        reset(START, 0, 0);
        give(1, enchanted(Items.MACE, Enchantments.BREACH, 4));
        give(2, enchanted(Items.MACE, Enchantments.DENSITY, 5));
        opponentAt(1.6, FLOOR, 1.6);
        smashFrom(12);
        result("AutoMace, two maces: " + hits() + ", slot " + slot());
        expect(hits().stream().anyMatch(h -> h.source().equals("mace_smash") && h.damage() > 45), "AutoMace: not the Density mace " + hits());

        // A raised shield: the axe first, then the smash. The faster the fall, the fewer ticks in reach.
        int broken = 0, smashed = 0;
        for (int height : new int[] {7, 8, 9, 10, 12, 14}) {
            reset(START, 0, 0);
            give(1, Items.MACE);
            give(2, Items.DIAMOND_AXE);
            opponentAt(0.5, FLOOR, 2.4);
            shieldUp();
            smashFrom(height);
            boolean axe = hits().stream().anyMatch(h -> h.weapon().endsWith("axe")), smash = hits().stream().anyMatch(h -> h.source().equals("mace_smash") && h.hurt());
            result("AutoMace, shield, from " + height + " blocks: shield broken " + axe + ", smash " + smash + ", slot " + slot());
            expect(slot() == 0, "AutoMace, shield, from " + height + " blocks: slot " + slot());
            if (axe) broken++;
            if (smash) smashed++;
        }
        expect(broken == 6 && smashed >= 3, "AutoMace: broke " + broken + " of 6 shields and smashed " + smashed);

        // Someone nearer, but under a roof: the smash goes to the player in sight.
        reset(START, 0, 0);
        give(1, Items.MACE);
        server.runCommand("fill -1 -60 -1 1 -57 1 stone hollow");
        opponentAt(2.6, FLOOR + 3, 0.5);
        Opponent hidden = server.computeOnServer(s -> Opponent.join(s, "Other"));
        server.runOnServer(s -> hidden.snapTo(0.5, FLOOR + 1, 0.5, 180, 0));
        context.waitTicks(10);
        smashFrom(14);
        server.runOnServer(s -> s.getPlayerList().remove(hidden));
        result("AutoMace, someone under a roof: " + hits());
        expect(hits().stream().anyMatch(h -> h.source().equals("mace_smash") && h.hurt()), "AutoMace: aimed at a player behind a wall");
    }

    private void smashFrom(int height) {
        set("AutoMace", "Auto Hit", "Silent Aim");
        set("AutoMace", "Player Range", 8);
        client(mc -> { module("AutoMace").setEnabled(true); return null; });
        teleport(START.add(0, height, 0), 0, 0);
        context.waitTicks(45);
    }

    private void enable(String name) { client(mc -> { module(name).setEnabled(true); return null; }); }

    private long blasts() { return hits().stream().filter(h -> h.source().contains("explosion") || h.source().contains("espawn")).count(); }

    private void doubleHand() {
        for (String run : new String[] {"crystal", "far crystal", "obsidian, enemy with crystals", "obsidian, enemy without", "charged anchor", "empty anchor", "crystal, right click held"}) {
            reset(START, 0, 0);
            server.runCommand("difficulty normal");
            give(0, Items.DIAMOND_SWORD);
            give(3, Items.TOTEM_OF_UNDYING);
            onServer(me -> {
                me.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20);
                me.setHealth(20);
                me.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
            });
            opponentAt(0.5, FLOOR, 5);
            boolean held = run.endsWith("held");
            enable("DoubleHand");
            if (held) context.getInput().holdKey(o -> o.keyUse);
            if (run.startsWith("obsidian")) server.runCommand("setblock 2 -61 2 obsidian");
            if (run.endsWith("with crystals")) server.runOnServer(s -> opponent.getInventory().setItem(opponent.getInventory().getSelectedSlot(), new ItemStack(Items.END_CRYSTAL)));
            if (run.startsWith("crystal")) server.runCommand("summon end_crystal 2.5 -60 2.5");
            if (run.startsWith("far")) server.runCommand("summon end_crystal 9.5 -60 9.5");
            if (run.endsWith("anchor")) server.runCommand("setblock 2 -60 1 respawn_anchor[charges=" + (run.startsWith("charged") ? 1 : 0) + "]");
            context.waitTicks(5);
            int during = slot();
            context.getInput().releaseKey(o -> o.keyUse);
            server.runCommand("kill @e[type=end_crystal]");
            server.runCommand("fill -3 -60 -3 3 -59 3 air");
            server.runOnServer(s -> opponent.getInventory().clearContent());
            context.waitTicks(6);
            boolean danger = run.equals("crystal") || run.endsWith("with crystals") || run.startsWith("charged");
            result("DoubleHand, " + run + ": slot " + during + ", then " + slot());
            expect(during == (danger ? 3 : 0) && slot() == 0, "DoubleHand, " + run + ": slot " + during + ", then " + slot());
        }
    }

    private boolean inSlot(int slot, Item item) { return server.computeOnServer(s -> me(s).getInventory().getItem(slot).is(item)); }

    private void health(float max, float now) {
        onServer(me -> {
            me.getAttribute(Attributes.MAX_HEALTH).setBaseValue(max);
            me.setHealth(now);
            me.getFoodData().setFoodLevel(10); // no regeneration
        });
    }

    private void totemPredict() {
        for (String run : new String[] {"stock", "stock while walking", "danger only", "falling mace", "falling mace, offhand empty", "deadly fall", "weak hit near", "deadly hit near"}) {
            reset(START, 0, 0);
            health(20, run.equals("deadly hit near") ? 4 : 20);
            boolean stored = run.startsWith("stock") || run.equals("danger only"), mace = run.startsWith("falling"), hit = run.endsWith("near");
            give(0, Items.DIAMOND_SWORD);
            give(8, Items.STICK);
            give(stored ? 20 : 8, Items.TOTEM_OF_UNDYING);
            if (run.equals("falling mace")) onServer(me -> me.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING)));
            opponentAt(0.5, FLOOR, hit ? 2.5 : 12);
            if (hit) server.runOnServer(s -> opponent.getInventory().setItem(opponent.getInventory().getSelectedSlot(), new ItemStack(Items.IRON_SWORD)));
            set("TotemPredict", "Stock Early", !run.equals("danger only"));
            if (run.endsWith("walking")) context.getInput().holdKey(o -> o.keyUp);
            context.waitTicks(3);
            enable("TotemPredict");
            if (mace) {
                opponentAt(0.5, FLOOR + 14, 1.7);
                server.runOnServer(s -> opponent.setNoGravity(false));
            }
            if (run.equals("deadly fall")) teleport(START.add(0, 30, 0), 0, 0);
            boolean held = false;
            for (int i = 0; i < (stored ? 6 : 60); i++) {
                context.waitTick();
                held |= slot() == 8;
            }
            boolean kept = inSlot(8, Items.TOTEM_OF_UNDYING), alive = server.computeOnServer(s -> me(s).isAlive());
            result("TotemPredict, " + run + ": held " + held + ", in slot 9 " + kept + ", now slot " + slot() + ", alive " + alive);
            expect(held == (mace || run.startsWith("deadly")) && alive && (run.equals("deadly hit near") || slot() == 0), "TotemPredict, " + run + ": held " + held + ", slot " + slot() + ", alive " + alive);
            if (stored) expect(kept == run.equals("stock"), "TotemPredict, " + run + ": slot 9 " + kept);
        }
    }

    private void instantCrossbow() {
        for (String run : new String[] {"hotbar", "inventory", "inventory, pressed again", "not loaded"}) {
            reset(START, 0, -80);
            ItemStack bow = run.startsWith("not") ? new ItemStack(Items.CROSSBOW) : loadedCrossbow();
            int at = run.startsWith("inventory") ? 20 : 4;
            give(0, Items.DIAMOND_SWORD);
            give(at, bow);
            context.waitTicks(3);
            bind("InstantCrossbow");
            context.waitTicks(4);
            boolean out = server.computeOnServer(s -> me(s).getMainHandItem().is(Items.CROSSBOW));
            if (run.endsWith("again")) bind("InstantCrossbow"); else context.getInput().pressKey(o -> o.keyUse);
            context.waitTicks(6);
            boolean back = slot() == 0 && inSlot(0, Items.DIAMOND_SWORD) && inSlot(at, Items.CROSSBOW);
            int arrows = server.computeOnServer(s -> s.overworld().getEntitiesOfClass(net.minecraft.world.entity.projectile.arrow.AbstractArrow.class, me(s).getBoundingBox().inflate(60)).size());
            result("InstantCrossbow, " + run + ": out " + out + ", back " + back + ", arrows " + arrows);
            expect(out == !run.startsWith("not") && back && arrows == (run.equals("hotbar") || run.equals("inventory") ? 1 : 0), "InstantCrossbow, " + run + ": out " + out + ", back " + back + ", arrows " + arrows);
        }
    }

    private void potions() {
        for (String run : new String[] {"inventory", "hotbar", "no mace"}) {
            reset(START, 0, 0);
            onServer(me -> me.removeAllEffects());
            int at = run.equals("hotbar") ? 3 : 20;
            give(0, Items.DIAMOND_SWORD);
            if (!run.startsWith("no")) give(1, Items.MACE);
            give(at, net.minecraft.world.item.alchemy.PotionContents.createItemStack(Items.SPLASH_POTION, net.minecraft.world.item.alchemy.Potions.STRONG_STRENGTH));
            give(at + 1, net.minecraft.world.item.alchemy.PotionContents.createItemStack(Items.SPLASH_POTION, net.minecraft.world.item.alchemy.Potions.STRONG_SWIFTNESS));
            context.waitTicks(3);
            enable("MacePot");
            context.waitTicks(50);
            boolean both = server.computeOnServer(s -> me(s).hasEffect(net.minecraft.world.effect.MobEffects.STRENGTH) && me(s).hasEffect(net.minecraft.world.effect.MobEffects.SPEED));
            boolean sword = slot() == 0 && inSlot(0, Items.DIAMOND_SWORD);
            result("MacePot, " + run + ": both effects " + both + ", sword back " + sword);
            expect(both == !run.startsWith("no") && sword, "MacePot, " + run + ": both effects " + both + ", sword back " + sword);
        }
        reset(START, 0, 0);
        onServer(me -> me.removeAllEffects());
        give(0, Items.DIAMOND_SWORD);
        for (int i = 9; i < 19; i++) give(i, net.minecraft.world.item.alchemy.PotionContents.createItemStack(Items.SPLASH_POTION,
            i == 9 ? net.minecraft.world.item.alchemy.Potions.SWIFTNESS : net.minecraft.world.item.alchemy.Potions.STRONG_HEALING));
        enable("AutoPotRefill");
        context.waitTicks(10);
        long closed = potionsInHotbar();
        context.setScreen(() -> new InventoryScreen(Minecraft.getInstance().player));
        context.waitTicks(12);
        long open = potionsInHotbar();
        client(mc -> { mc.player.closeContainer(); return null; });
        context.waitTicks(3);
        result("AutoPotRefill: " + closed + " potions with the inventory closed, " + open + " after 12 ticks open");
        expect(closed == 0 && open == 8 && inSlot(0, Items.DIAMOND_SWORD) && inSlot(9, Items.SPLASH_POTION), "AutoPotRefill: " + closed + " closed, " + open + " open");
    }

    private long potionsInHotbar() {
        return server.computeOnServer(s -> java.util.stream.IntStream.range(0, 9).filter(i -> me(s).getInventory().getItem(i).is(Items.SPLASH_POTION)).count());
    }

    private void antiFallDamage() {
        for (int height : new int[] {3, 6, 9, 15, 20, 28, 40, 60}) for (boolean on : height == 9 ? new boolean[] {false, true} : new boolean[] {true}) {
            reset(START, 0, -30);
            give(0, Items.DIAMOND_SWORD);
            give(5, new ItemStack(Items.WIND_CHARGE, 16));
            health(1000, 1000);
            if (on) enable("AntiFallDamage");
            teleport(START.add(0, height, 0), 0, -30);
            context.waitTicks(100);
            float lost = server.computeOnServer(s -> 1000 - me(s).getHealth());
            int used = server.computeOnServer(s -> 16 - me(s).getInventory().getItem(5).getCount());
            result("AntiFallDamage, " + height + " blocks, " + (on ? "on" : "off") + ": lost " + lost + ", " + used + " charges, slot " + slot());
            expect((on ? lost == 0 && (height > 3 ? used == 1 || height == 60 && used == 2 : used == 0) : lost > 0) && slot() == 0, "AntiFallDamage, " + height + " blocks, " + (on ? "on" : "off") + ": lost " + lost + ", " + used + " charges");
        }
    }

    /** Pictures only: the flight of a falling enemy with a mace, and the three arrows of a Multishot crossbow. */
    private void predictions() {
        reset(START, 0, -15);
        enable("MacePrediction");
        server.runOnServer(s -> opponent.getInventory().setItem(opponent.getInventory().getSelectedSlot(), new ItemStack(Items.MACE)));
        opponentAt(3, FLOOR + 12, 9);
        server.runOnServer(s -> { opponent.setNoGravity(false); opponent.setDeltaMovement(-0.3, 0, -0.2); });
        context.waitTicks(11);
        context.takeScreenshot("mace-prediction");
        reset(START, 0, -5);
        ItemStack bow = new ItemStack(Items.CROSSBOW);
        bow.set(net.minecraft.core.component.DataComponents.CHARGED_PROJECTILES, net.minecraft.world.item.component.ChargedProjectiles.ofNonEmpty(
            List.of(new ItemStack(Items.ARROW), new ItemStack(Items.ARROW), new ItemStack(Items.ARROW))));
        give(0, bow);
        client(mc -> { module("Trajectories").setEnabled(true); return null; });
        context.waitTicks(5);
        context.takeScreenshot("multishot");
    }

    /** Shield Breaker without an axe in the hotbar. */
    private void inventoryAxe() {
        reset(START, 0, 0);
        give(0, Items.DIAMOND_SWORD);
        give(20, Items.DIAMOND_AXE);
        opponentAt(0.5, FLOOR, 2.4);
        shieldUp();
        aim(shown());
        enable("AutoShieldBreaker");
        context.waitTicks(10);
        boolean axe = hits().stream().anyMatch(h -> h.weapon().endsWith("axe")), back = inSlot(0, Items.DIAMOND_SWORD) && inSlot(20, Items.DIAMOND_AXE);
        result("AutoShieldBreaker, axe in the inventory: hit " + axe + ", back " + back);
        expect(axe && back, "AutoShieldBreaker, axe in the inventory: hit " + axe + ", back " + back);
    }

    private void antiMisclick() {
        for (boolean on : new boolean[] {false, true}) {
            reset(START, 0, 0);
            client(mc -> { module("AntiMisclick").setEnabled(on); return null; });
            give(0, Items.DIAMOND_SWORD);
            give(1, new ItemStack(Items.GLOWSTONE, 8));
            give(2, Items.BREAD);
            server.runCommand("setblock 0 -60 2 ender_chest");
            aim(new Vec3(0.5, FLOOR + 0.5, 2.5));
            context.waitTicks(3);
            boolean sword = opens(), bread = false;
            client(mc -> { mc.player.getInventory().setSelectedSlot(2); return null; });
            if (on) bread = opens();
            client(mc -> { mc.player.getInventory().setSelectedSlot(1); return null; });
            server.runCommand("setblock 0 -60 2 respawn_anchor");
            context.waitTicks(3);
            for (int i = 0; i < 3; i++) {
                context.getInput().pressKey(o -> o.keyUse);
                context.waitTicks(6);
            }
            int charges = server.computeOnServer(s -> s.overworld().getBlockState(new BlockPos(0, FLOOR, 2)).getValue(net.minecraft.world.level.block.RespawnAnchorBlock.CHARGE));
            server.runCommand("setblock 0 -60 2 air");
            aim(new Vec3(0.5, FLOOR, 2.5));
            context.waitTicks(3);
            context.getInput().pressKey(o -> o.keyUse);
            context.waitTicks(4);
            boolean loose = server.computeOnServer(s -> s.overworld().getBlockState(new BlockPos(0, FLOOR, 2)).is(Blocks.GLOWSTONE));
            result("AntiMisclick " + on + ": chest opens with sword " + sword + ", with bread " + bread + ", charges " + charges + ", loose glowstone " + loose);
            expect(on ? !sword && bread && charges == 1 && !loose : sword && charges == 3 && loose, "AntiMisclick " + on);
        }
    }

    /** A right click opens a screen, which is closed again. */
    private boolean opens() {
        context.getInput().pressKey(o -> o.keyUse);
        context.waitTicks(5);
        boolean open = client(mc -> mc.gui.screen() != null);
        client(mc -> { if (open) mc.player.closeContainer(); return null; });
        context.waitTicks(3);
        return open;
    }

    /** The totem breaks: the next one comes from the hotbar, and every slot is the old one again. */
    private void overTotem() {
        for (String run : new String[] {"alone", "single totem", "off"}) {
            reset(START, 0, 0);
            give(0, Items.DIAMOND_SWORD);
            if (!run.startsWith("single")) give(3, Items.TOTEM_OF_UNDYING);
            onServer(me -> me.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING)));
            opponentAt(0.5, FLOOR, 5.5);
            set("Over Totem", "Hotbar Refill", !run.equals("off"));
            client(mc -> { module("Over Totem").setEnabled(true); return null; });
            context.waitTicks(10);
            server.runCommand("damage @a[name=!Opponent,limit=1] 5000 minecraft:generic");
            int took = 0;
            while (took < 40 && !server.computeOnServer(s -> me(s).getOffhandItem().is(Items.TOTEM_OF_UNDYING) && me(s).getInventory().getItem(3).isEmpty())) {
                context.waitTick();
                took++;
            }
            context.waitTicks(5);
            boolean moved = server.computeOnServer(s -> me(s).getOffhandItem().is(Items.TOTEM_OF_UNDYING));
            boolean alive = server.computeOnServer(s -> me(s).isAlive());
            result("OverTotem, " + run + ": moved " + moved + " after " + took + " ticks, slot " + slot() + ", alive " + alive);
            boolean expected = !run.startsWith("single") && !run.equals("off");
            expect(moved == expected && slot() == 0 && alive, "OverTotem, " + run + ": moved " + moved + ", slot " + slot() + ", alive " + alive);
        }
    }

    /** An explosion that would kill: only with the option off or a totem in the offhand. */
    private void antiSuicide() {
        for (String name : new String[] {"AnchorMacro", "AutoHitCrystal"}) for (int run = 0; run < 3; run++) {
            boolean anchor = name.equals("AnchorMacro"), option = run != 1, totem = run == 2;
            reset(START, 0, 0);
            server.runCommand("difficulty normal");
            if (anchor) server.runCommand("setblock 0 -60 2 respawn_anchor[charges=1]");
            else server.runCommand("setblock 0 -61 2 obsidian");
            give(4, new ItemStack(Items.END_CRYSTAL, 16));
            onServer(me -> {
                me.getAttribute(Attributes.MAX_HEALTH).setBaseValue(4);
                me.setHealth(4);
                if (totem) me.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
            });
            set(name, "Anti Suicide", option);
            aim(anchor ? new Vec3(0.5, FLOOR + 0.5, 2.5) : new Vec3(0.5, FLOOR, 2.5));
            context.waitTicks(5);
            if (anchor) {
                client(mc -> { module(name).setEnabled(true); return null; });
                context.getInput().holdKeyFor(o -> o.keyUse, 10);
            } else {
                client(mc -> { module(name).bind.set(GLFW.GLFW_KEY_G); return null; });
                context.waitTicks(2);
                context.getInput().holdKey(GLFW.GLFW_KEY_G);
                context.waitTicks(20);
                context.getInput().releaseKey(GLFW.GLFW_KEY_G);
                client(mc -> { module(name).bind.set(-1); return null; });
            }
            context.waitTicks(5);
            boolean used = server.computeOnServer(s -> anchor ? s.overworld().getBlockState(new BlockPos(0, FLOOR, 2)).isAir()
                : me(s).getInventory().getItem(4).getCount() < 16);
            boolean alive = server.computeOnServer(s -> me(s).isAlive());
            result(name + ", 4 health, anti suicide " + option + ", totem " + totem + ": used " + used + ", alive " + alive);
            expect(used == (!option || totem) && alive == (option || totem), name + ": anti suicide " + option + ", totem " + totem + ", used " + used + ", alive " + alive);
            if (!alive) {
                client(mc -> { mc.player.respawn(); return null; });
                context.waitTicks(80);
                context.setScreen(() -> null);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private Vec3 drawnEnd() {
        return client(mc -> {
            try {
                var path = module("Trajectories").getClass().getDeclaredField("path");
                path.setAccessible(true);
                return ((List<Vec3>) path.get(module("Trajectories"))).getLast();
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private void visuals() {
        reset(START, 0, 0);
        opponentAt(0.5, FLOOR, 3.5);
        for (String mode : new String[] {"Skeleton", "2D"}) {
            set("PlayerESP", "Mode", mode);
            module("PlayerESP").setEnabled(true);
            aim(shown());
            context.waitTicks(10);
            context.takeScreenshot("esp-" + mode.toLowerCase(Locale.ROOT));
        }
        set("PlayerESP", "Mode", "Corners");

        // Totem pops stand behind the name until the player dies.
        Opponent other = server.computeOnServer(s -> Opponent.join(s, "Other"));
        server.runOnServer(s -> {
            other.snapTo(-1.5, FLOOR, 3.5, 180, 0);
            other.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
        });
        context.waitTicks(70); // players take no damage before their client has loaded
        server.runCommand("damage Other 5000 minecraft:generic");
        context.waitTicks(5);
        int popped = client(mc -> ((java.util.Map<?, ?>) read(module("PlayerESP"), "pops")).size());
        context.takeScreenshot("esp-totem-pop");
        server.runCommand("damage Other 5000 minecraft:generic");
        context.waitTicks(15);
        server.runCommand("damage Other 5000 minecraft:generic");
        context.waitTicks(5);
        int after = client(mc -> ((java.util.Map<?, ?>) read(module("PlayerESP"), "pops")).size());
        server.runOnServer(s -> s.getPlayerList().remove(other));
        result("PlayerESP: pops of " + popped + " player, after their death " + after);
        expect(popped == 1 && after == 0, "PlayerESP: totem pops " + popped + ", after the death " + after);
        client(mc -> { module("PlayerESP").setEnabled(false); return null; });

        server.runCommand("setblock -2 -60 4 furnace");
        server.runCommand("setblock 0 -60 5 chest");
        for (boolean machines : new boolean[] {false, true}) {
            set("StorageESP", "Machines", machines);
            client(mc -> { module("StorageESP").setEnabled(true); return null; });
            context.waitTicks(15);
            context.takeScreenshot("storage-machines-" + machines);
            client(mc -> { module("StorageESP").setEnabled(false); return null; });
        }
        set("StorageESP", "Machines", false);

        // A pearl of someone else, already in the air.
        client(mc -> { module("Trajectories").setEnabled(true); return null; });
        server.runCommand("summon minecraft:ender_pearl -4 -57 2 {Motion:[0.35d,0.5d,0.6d]}");
        context.waitTicks(4);
        Vec3 lands = client(mc -> {
            var flights = (List<?>) read(module("Trajectories"), "flights");
            return flights.isEmpty() ? null : (Vec3) ((List<?>) flights.getFirst()).getLast();
        });
        context.takeScreenshot("trajectory-flying-pearl");
        Vec3 last = null;
        for (int i = 0; i < 60; i++) {
            Vec3 at = server.computeOnServer(s -> s.overworld().getEntitiesOfClass(net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl.class,
                new net.minecraft.world.phys.AABB(-40, -64, -5, 40, 0, 90)).stream().findFirst().map(net.minecraft.world.entity.Entity::position).orElse(null));
            if (at != null) last = at;
            context.waitTick();
        }
        result("Trajectories, pearl in flight: drawn end " + lands + ", last seen " + last);
        expect(lands != null && last != null && lands.distanceTo(last) < 1.5, "Trajectories: flying pearl drawn to " + lands + ", flew to " + last);
        client(mc -> { module("Trajectories").setEnabled(false); return null; });

        opponentAt(8.5, FLOOR, 0.5);
        teleport(START, 0, -8);
        module("Trajectories").setEnabled(true);
        for (Item item : new Item[] {Items.BOW, Items.SNOWBALL, Items.SPLASH_POTION}) {
            server.runCommand("kill @e[type=!player]");
            give(9, Items.ARROW);
            give(0, item);
            context.waitTicks(10);
            Vec3 drawn = drawnEnd();
            context.takeScreenshot("trajectory-" + item.toString().replace("minecraft:", ""));
            Vec3[] landed = {null};
            boolean bow = item == Items.BOW;
            context.getInput().holdKeyFor(o -> o.keyUse, bow ? 25 : 1);
            for (int i = 0; i < 60; i++) {
                Vec3 at = server.computeOnServer(s -> s.overworld().getEntitiesOfClass(net.minecraft.world.entity.projectile.Projectile.class,
                    new net.minecraft.world.phys.AABB(-40, -64, -5, 40, 0, 90)).stream().findFirst().map(net.minecraft.world.entity.Entity::position).orElse(null));
                if (at != null) landed[0] = at;
                context.waitTick();
            }
            result("Trajectories " + item + ": drawn end " + drawn + ", last seen " + landed[0]);
            // Vanilla spreads every shot at random (a snowball by up to 2.2 blocks here), and a thrown item is gone in the tick it lands.
            expect(landed[0] != null && landed[0].distanceTo(drawn) < (bow ? 3 : 2.3), "Trajectories: " + item + " drawn to " + drawn + ", flew to " + landed[0]);
        }
        client(mc -> { module("Trajectories").setEnabled(false); return null; });
    }

    /** Free Look, View Model, and the blocks of Item ESP. */
    private void views() {
        result("Views: the game ignores the next mouse move: " + client(mc -> read(mc.mouseHandler, "ignoreFirstMove")));
        context.getInput().moveCursor(1, 0); // the first move after a closed screen does nothing
        context.waitTicks(2);
        reset(START, 0, 0);
        give(0, Items.DIAMOND_SWORD);
        onServer(me -> me.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING)));
        context.waitTicks(5);
        enable("FreeLook");
        context.getInput().moveCursor(300, 60);
        context.waitTicks(3);
        float body = client(mc -> mc.player.getYRot()), camera = client(mc -> mc.gameRenderer.mainCamera().yRot());
        boolean behind = client(mc -> !mc.options.getCameraType().isFirstPerson());
        client(mc -> { module("FreeLook").setEnabled(false); return null; });
        context.waitTicks(3);
        float after = client(mc -> mc.gameRenderer.mainCamera().yRot());
        boolean first = client(mc -> mc.options.getCameraType().isFirstPerson());
        result("FreeLook: body " + body + ", camera " + camera + ", from behind " + behind + "; off: camera " + after + ", first person " + first);
        expect(body == 0 && Math.abs(camera) > 10 && behind && after == 0 && first, "FreeLook");

        shot("viewmodel-off");
        int usual = swingTicks();
        for (var value : Map.of("Position X", 0.1, "Position Y", 0.15, "Position Z", -0.3, "Roll", 25, "Item Size", 0.7, "Offhand Size", 0.4, "Swing Speed", 3).entrySet())
            set("ViewModel", value.getKey(), value.getValue());
        enable("ViewModel");
        context.waitTicks(3);
        shot("viewmodel-on");
        int fast = swingTicks();
        client(mc -> { module("ViewModel").setEnabled(false); module("ViewModel").resetSettings(); return null; });
        result("ViewModel: swing " + usual + " ticks, at 3x " + fast);
        expect(usual >= 5 && fast <= 3, "ViewModel: swing " + usual + " and " + fast + " ticks");

        server.runCommand("setblock 0 -59 4 stone");
        server.runCommand("setblock 0 -59 3 wall_torch[facing=north]");
        server.runCommand("setblock 2 -60 4 spawner");
        ItemListSetting blocks = (ItemListSetting) module("ItemESP").settings.stream().filter(s -> s instanceof ItemListSetting).findFirst().orElseThrow();
        client(mc -> { blocks.toggle("minecraft:torch"); blocks.toggle("minecraft:spawner"); return null; });
        enable("ItemESP");
        context.waitTicks(60);
        int marked = client(mc -> ((List<?>) read(module("ItemESP"), "blocks")).size());
        shot("item-esp-blocks");
        client(mc -> { module("ItemESP").setEnabled(false); blocks.reset(); return null; });
        result("ItemESP: marks " + marked + " blocks, a torch on a wall and a spawner");
        expect(marked == 2, "ItemESP: marks " + marked + " blocks");
    }

    /** How long the arm swings on the screen. */
    private int swingTicks() {
        client(mc -> { mc.player.swing(net.minecraft.world.InteractionHand.MAIN_HAND); return null; });
        int ticks = 0;
        while (ticks < 20 && client(mc -> mc.player.swinging)) {
            context.waitTick();
            ticks++;
        }
        return ticks;
    }

    private void interruptions() {
        waitingLunge();
        int during = slot();
        context.setScreen(() -> new InventoryScreen(Minecraft.getInstance().player));
        context.waitTicks(3);
        context.setScreen(() -> null);
        context.waitTicks(15);
        double moved = client(mc -> mc.player.getZ()) - START.z;
        result("Interruption by a screen: slot " + during + " -> " + slot() + ", moved " + moved);
        expect(during == 2 && slot() == 0 && moved < 0.1, "A screen did not cancel LungeSwap");

        waitingLunge();
        client(mc -> { module("LungeSwap").setEnabled(false); return null; });
        context.waitTicks(15);
        moved = client(mc -> mc.player.getZ()) - START.z;
        result("Interruption by disabling: slot " + slot() + ", moved " + moved);
        expect(slot() == 0 && moved < 0.1, "Disabling did not cancel LungeSwap");

        // The player dies during a sequence, and the next one works again after the respawn.
        waitingLunge();
        server.runCommand("kill @a[name=!Opponent]");
        context.waitTicks(5);
        client(mc -> { mc.player.respawn(); return null; });
        context.waitTicks(80);
        context.setScreen(() -> null);
        autoCobweb();
    }

    private void menu() {
        reset(START, 0, 0);
        client(mc -> { module("PearlGrappling").bind.set(71); module("AutoCobweb").bind.set(67); module("WTap").setEnabled(true); return null; });
        context.setScreen(ClickGuiScreen::new);
        context.waitTicks(20);
        context.takeScreenshot("menu-combat");
        menuCost("Menu");
        context.getInput().setCursorPos(85, 364);
        context.waitTicks(2);
        context.getInput().pressMouse(0);
        context.waitTicks(15);
        context.takeScreenshot("menu-keybinds");
        int row = 0;
        for (String category : new String[] {"movement", "misc", "visual", "drdonut"}) {
            context.getInput().setCursorPos(85, 127 + 31 * row++);
            context.waitTicks(2);
            context.getInput().pressMouse(0);
            context.waitTicks(10);
            context.takeScreenshot("menu-" + category);
        }
        context.setScreen(() -> null);
        context.setScreen(ClickGuiScreen::new);
        context.waitTicks(2);
        context.getInput().typeChars("anchor");
        context.waitTicks(15);
        context.takeScreenshot("menu-search");
        context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
        context.waitTicks(2);
        expect(client(mc -> mc.gui.screen() != null), "Menu: the first Escape only clears a search");
        context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
        context.waitTicks(2);
        expect(client(mc -> mc.gui.screen() == null), "Menu: Escape did not close it");
        context.setScreen(ClickGuiScreen::new);
        context.waitTicks(2);
        context.getInput().pressKey(GLFW.GLFW_KEY_RIGHT_SHIFT);
        context.waitTicks(2);
        expect(client(mc -> mc.gui.screen() == null), "Menu: its own key did not close it");
        client(mc -> { module("PearlGrappling").bind.set(-1); module("AutoCobweb").bind.set(-1); return null; });
        context.setScreen(() -> null);
    }

    private static Object read(Object of, String field) {
        for (Class<?> c = of.getClass(); c != null; c = c.getSuperclass()) {
            try {
                var f = c.getDeclaredField(field);
                f.setAccessible(true);
                return f.get(of);
            } catch (NoSuchFieldException e) {
                continue;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }
        throw new AssertionError("no field " + field);
    }

    private Object screen(String field) { return client(mc -> read(mc.gui.screen(), field)); }

    private String menuName() { return client(mc -> mc.gui.screen() == null ? "none" : mc.gui.screen().getClass().getSimpleName()); }

    /** Moves the mouse to a spot of the menu, in its own pixels. */
    private void point(double x, double y) {
        double scale = (float) screen("uiScale") * client(mc -> mc.getWindow().getGuiScale());
        context.getInput().setCursorPos(x * scale, y * scale);
        context.waitTicks(2);
    }

    private void clickAt(double x, double y, int button) {
        point(x, y);
        context.getInput().pressMouse(button);
        context.waitTicks(10);
    }

    /** Where a petal is: Movement, Misc, Combat, DrDonut, Visual. */
    private double[] petal(int index) {
        double angle = (float) screen("turn") + index * Math.PI * 2 / 5;
        return new double[] {(float) screen("centerX") + Math.sin(angle) * 98, (float) screen("centerY") - Math.cos(angle) * 98};
    }

    private void clickPetal(int index) {
        context.waitTicks(40); // the flower calms down after a push
        double[] at = petal(index);
        clickAt(at[0], at[1], 0);
        context.waitTicks(10);
    }

    private void shot(String name) {
        context.takeScreenshot(name);
    }

    private void menuV2() {
        reset(START, 0, 0);
        client(mc -> { mc.options.screenEffectScale().set(0.0); return null; }); // common in PvP, and no reason for a still menu
        client(mc -> { dev.pitufos.client.config.GuiSettings.V2.set(false); return null; });
        context.setScreen(ClickGuiScreen::open);
        context.waitTicks(15);
        expect(menuName().equals("ClickGuiScreen"), "MenuV2: the classic menu is not the default");
        context.getInput().setCursorPos(85, 334);
        context.waitTicks(2);
        context.getInput().pressMouse(0);
        context.waitTicks(10);
        context.takeScreenshot("v2-button");
        context.getInput().setCursorPos(722, 122);
        context.waitTicks(2);
        context.getInput().pressMouse(0);
        context.waitTicks(20);
        expect(menuName().equals("PitufosV2Screen"), "MenuV2: the button opened " + menuName());
        client(mc -> { mc.getWindow().setWindowed(1600, 900); return null; });
        context.waitTicks(15);
        shot("v2-window-settings");
        menuCost("Menu v2, window");
        context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
        expect(menuName().equals("PitufosV2Screen"), "MenuV2: Escape with a window open closed the menu");
        point(5, 5);
        for (int i = 0; i < 4; i++) shot("v2-spin" + i);
        context.waitTicks(60);
        float from = (float) screen("turn");
        context.waitTicks(10);
        double turned = Math.IEEEremainder((float) screen("turn") - from, 2 * Math.PI);
        expect(turned > 0.05 && turned < 0.4, "MenuV2: the flower should turn slowly clockwise, turned " + turned);
        client(mc -> { mc.options.screenEffectScale().set(1.0); return null; });
        double[] over = petal(0);
        point(over[0], over[1]);
        context.waitTicks(40);
        expect((float) screen("spin") < 0.02f, "MenuV2: the flower does not stop under the mouse");
        shot("v2-flower");
        menuCost("Menu v2, flower");
        sameInJava();

        clickPetal(2);
        expect(String.valueOf(screen("shown")).equals("COMBAT"), "MenuV2: the Combat petal opened " + screen("shown"));
        point(5, 5);
        shot("v2-combat");
        menuCost("Menu v2, combat");
        Module first = module("Safe Anchor");
        int row = 78 + 15 + 12 + 29 * client(mc -> ((List<?>) read(mc.gui.screen(), "listed")).indexOf(first));
        boolean before = first.isEnabled();
        clickAt(60, row, 0);
        expect(first.isEnabled() != before, "MenuV2: a click did not switch " + first.name);
        clickAt(60, row, 1);
        context.waitTicks(10);
        expect(first.isEnabled() != before && screen("opened") == first, "MenuV2: a right click did not open " + first.name);
        shot("v2-card");
        menuCost("Menu v2, card");
        int x = 15 + 146 + 12 + 17, rows = client(mc -> (int) read(mc.gui.screen(), "dY1")) + 3; // Bind Mode, three switches, Delay
        clickAt(x + 150, rows + 12, 0);
        expect(screen("dropdown") instanceof ModeSetting, "MenuV2: no list for Bind Mode");
        shot("v2-dropdown");
        context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
        context.waitTicks(2);
        clickAt(x + 90, rows + 24 + 3 * 22 + 21, 0);
        RangeSetting delay = client(mc -> first.settings.stream().filter(s -> s instanceof RangeSetting).map(RangeSetting.class::cast).findFirst().orElseThrow());
        expect(delay.get().high() > 0, "MenuV2: the slider did not move, " + delay.get());
        client(mc -> { delay.reset(); first.setEnabled(before); return null; });
        clickAt(5, 5, 0);
        expect(screen("opened") == null && screen("shown") != null, "MenuV2: a click outside did not close only the card");
        context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
        context.waitTicks(15);
        expect(screen("shown") == null && menuName().equals("PitufosV2Screen"), "MenuV2: Escape did not close the list");

        clickAt((int) screen("vw") / 2.0, (int) screen("vh") - 20, 0);
        context.getInput().typeChars("anchor");
        context.waitTicks(20);
        shot("v2-search");
        context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
        context.waitTicks(15);
        clickAt((float) screen("centerX"), (float) screen("centerY"), 0);
        context.waitTicks(10);
        expect(screen("drawer").toString().equals("SETTINGS"), "MenuV2: the head opened " + screen("drawer"));
        context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
        context.waitTicks(15);
        int width = (int) screen("vw"), bottom = (int) screen("vh") - 20;
        String[] tabs = {"keybinds", "friends", "configs"};
        for (int i = 0; i < tabs.length; i++) {
            clickAt(width - 34 - i * 50, bottom, 0);
            expect(screen("drawer").toString().equalsIgnoreCase(tabs[i]), "MenuV2: " + tabs[i] + " opened " + screen("drawer"));
            shot("v2-window-" + tabs[i]);
            context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
            context.waitTicks(15);
        }
        clickPetal(4);
        for (String name : new String[] {"PlayerESP", "Disguise", "Base Finder"}) {
            client(mc -> {
                try {
                    var select = mc.gui.screen().getClass().getDeclaredMethod("selectModule", Module.class);
                    select.setAccessible(true);
                    select.invoke(mc.gui.screen(), module(name));
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
                return null;
            });
            context.waitTicks(15);
            shot("v2-module-" + name);
        }
        client(mc -> { mc.getWindow().setWindowed(854, 480); return null; });
        context.waitTicks(10);
        shot("v2-small");
        for (int i = 0; i < 3; i++) {
            context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
            context.waitTicks(3);
        }
        expect(menuName().equals("none"), "MenuV2: three times Escape did not close it");
        client(mc -> { dev.pitufos.client.config.GuiSettings.V2.set(false); return null; });
    }

    /** The menu must look the same on systems without the Rust library. */
    private void sameInJava() {
        result("Menu vertices in Rust and Java: " + client(mc -> {
            try {
                var batch = Class.forName("dev.pitufos.client.gui.MenuBatch");
                var java = Class.forName("dev.pitufos.client.gui.JavaMenu").getDeclaredConstructor(long.class);
                java.setAccessible(true);
                long[] at = new long[1];
                int[] used = new int[1];
                for (String name : new String[] {"commands", "used"}) {
                    var f = batch.getDeclaredField(name);
                    f.setAccessible(true);
                    if (name.equals("used")) used[0] = f.getInt(null);
                    else at[0] = f.getLong(null);
                }
                java.nio.ByteBuffer a = org.lwjgl.system.MemoryUtil.memAlloc(used[0] * 28 * 24 + (1 << 20)), b = org.lwjgl.system.MemoryUtil.memAlloc(used[0] * 28 * 24 + (1 << 20));
                int rust = dev.pitufos.client.nativelib.Native.buildMenu(at[0], used[0], org.lwjgl.system.MemoryUtil.memAddress(a));
                Object menu = java.newInstance(org.lwjgl.system.MemoryUtil.memAddress(b));
                var build = menu.getClass().getDeclaredMethod("build", long.class, int.class);
                build.setAccessible(true);
                int plain = (int) build.invoke(menu, at[0], used[0]);
                float worst = 0;
                int colors = 0;
                for (int i = 0; i < Math.min(rust, plain) * 24; i += 4) {
                    if (i % 24 == 20) colors += a.getInt(i) == b.getInt(i) ? 0 : 1;
                    else worst = Math.max(worst, Math.abs(a.getFloat(i) - b.getFloat(i)));
                }
                org.lwjgl.system.MemoryUtil.memFree(a);
                org.lwjgl.system.MemoryUtil.memFree(b);
                expect(rust == plain && rust > 1000 && worst < 0.001f && colors == 0, "Menu: Java draws something else");
                return rust + " and " + plain + ", largest difference " + worst + ", " + colors + " other colours";
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }));
    }

    /** What one frame of the open screen costs on the CPU: drawing it into the gui state and writing its vertices. */
    private void menuCost(String name) {
        result(name + " frame: " + client(mc -> {
            long[] times = new long[400];
            int elements = 0;
            try (var bytes = new com.mojang.blaze3d.vertex.ByteBufferBuilder(1 << 20)) {
                for (int i = 0; i < times.length; i++) {
                    var state = new net.minecraft.client.renderer.state.gui.GuiRenderState();
                    var builders = new java.util.HashMap<com.mojang.blaze3d.vertex.VertexFormat, com.mojang.blaze3d.vertex.BufferBuilder>();
                    int[] count = {0};
                    long start = System.nanoTime();
                    mc.gui.screen().extractRenderState(new net.minecraft.client.gui.GuiGraphicsExtractor(mc, state, 5, 5), 5, 5, 0);
                    state.forEachElement(e -> {
                        count[0]++;
                        var format = e.pipeline().getVertexFormatBinding(0);
                        var to = builders.computeIfAbsent(format, f -> new com.mojang.blaze3d.vertex.BufferBuilder(
                            bytes, com.mojang.blaze3d.PrimitiveTopology.QUADS, f));
                        e.buildVertices(to);
                    }, net.minecraft.client.renderer.state.gui.GuiRenderState.TraverseRange.ALL);
                    times[i] = System.nanoTime() - start;
                    elements = count[0];
                    bytes.clear();
                }
            }
            Arrays.sort(times);
            return "%.0f us median, %d elements".formatted(times[times.length / 2] / 1000.0, elements);
        }));
    }

    // ---- helpers

    private void approach() {
        for (int i = 0; i < 40; i++) {
            aim(new Vec3(0.5, FLOOR + 1.2, 2.5));
            context.waitTick();
            if (client(mc -> mc.player.isSprinting() && mc.player.getZ() > -0.4)) return;
        }
        throw new AssertionError("Never got near the opponent");
    }

    private void reset(Vec3 at, float yaw, float pitch) {
        for (var key : List.<java.util.function.Function<net.minecraft.client.Options, net.minecraft.client.KeyMapping>>of(o -> o.keyUp, o -> o.keySprint, o -> o.keyUse, o -> o.keyAttack))
            context.getInput().releaseKey(key);
        client(mc -> {
            for (Module m : PitufosClient.modules().all()) {
                m.setEnabled(false);
                if (m.getClass().getPackageName().endsWith("combat")) for (Setting<?> s : m.settings) if (!(s instanceof dev.pitufos.client.setting.KeybindSetting)) s.reset();
            }
            mc.player.getInventory().setSelectedSlot(0);
            return null;
        });
        server.runCommand("fill -15 -60 -15 15 -40 15 air");
        server.runCommand("fill -15 -61 -15 15 -61 15 grass_block");
        server.runCommand("fill -15 -63 -15 15 -62 15 dirt");
        server.runCommand("kill @e[type=!player]");
        server.runOnServer(s -> {
            for (ServerPlayer p : List.of(me(s), opponent)) {
                p.getInventory().clearContent();
                p.setGameMode(GameType.SURVIVAL);
                p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
                p.setHealth(1000);
                p.getFoodData().setFoodLevel(20);
                p.clearFire();
                p.stopUsingItem();
                p.getCooldowns().removeCooldown(p.getCooldowns().getCooldownGroup(new ItemStack(Items.SHIELD)));
                p.getCooldowns().removeCooldown(p.getCooldowns().getCooldownGroup(new ItemStack(Items.ENDER_PEARL)));
            }
        });
        teleport(at, yaw, pitch);
        context.waitTicks(20);
        server.runOnServer(s -> { opponent.hits.clear(); opponent.pushes.clear(); });
    }

    private void teleport(Vec3 at, float yaw, float pitch) {
        onServer(me -> {
            me.setDeltaMovement(Vec3.ZERO);
            me.connection.teleport(at.x, at.y, at.z, yaw, pitch);
        });
        context.waitTicks(2);
    }

    private void opponentAt(double x, double y, double z) {
        server.runOnServer(s -> {
            opponent.snapTo(x, y, z, 180, 0);
            opponent.setYHeadRot(180);
            opponent.setNoGravity(true); // stays where the scenario wants it
            opponent.walk = opponent.strafe = Vec3.ZERO;
            opponent.setDeltaMovement(Vec3.ZERO);
        });
        context.waitTicks(6);
    }

    /** The middle of the opponent, where the client shows it. */
    private Vec3 shown() {
        return client(mc -> mc.level.players().stream().filter(p -> p.getName().getString().equals("Opponent")).findFirst().orElseThrow().getBoundingBox().getCenter());
    }

    private static ServerPlayer me(MinecraftServer s) {
        return s.getPlayerList().getPlayers().stream().filter(p -> !(p instanceof Opponent)).findFirst().orElseThrow();
    }

    private void onServer(Consumer<ServerPlayer> action) { server.runOnServer(s -> action.accept(me(s))); }

    private void give(int slot, Item item) { give(slot, new ItemStack(item)); }

    private void give(int slot, ItemStack stack) {
        onServer(me -> me.getInventory().setItem(slot, stack));
        context.waitTicks(1);
    }

    private ItemStack enchanted(Item item, ResourceKey<Enchantment> key, int level) {
        return server.computeOnServer(s -> {
            ItemStack stack = new ItemStack(item);
            stack.enchant(s.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key), level);
            return stack;
        });
    }

    private void aim(Vec3 point) {
        client(mc -> {
            LocalPlayer p = mc.player;
            Vec3 d = point.subtract(p.getEyePosition());
            p.setYRot((float) Math.toDegrees(Math.atan2(d.z, d.x)) - 90);
            p.setXRot((float) -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance())));
            return null;
        });
    }

    private boolean isWeb(int x, int y, int z) { return server.computeOnServer(s -> s.overworld().getBlockState(new BlockPos(x, y, z)).is(Blocks.COBWEB)); }

    /** The slot the server knows. */
    private int slot() { return server.computeOnServer(s -> me(s).getInventory().getSelectedSlot()); }

    private Module module(String name) {
        return PitufosClient.modules().all().stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    private void bind(String name) { client(mc -> { module(name).onKeybind(); return null; }); }

    private void set(String module, String setting, Object value) {
        Setting<?> s = module(module).settings.stream().filter(x -> x.name.equals(setting)).findFirst().orElseThrow();
        if (s instanceof NumberSetting n) n.set(((Number) value).doubleValue());
        else if (s instanceof RangeSetting x) x.setEnds(((Number) value).intValue(), ((Number) value).intValue());
        else if (s instanceof BoolSetting b) b.set((Boolean) value);
        else if (s instanceof ModeSetting m) m.set((String) value);
    }

    private <T> T client(java.util.function.Function<Minecraft, T> action) { return context.computeOnClient(action::apply); }

    private void result(String line) { System.out.println("RESULT " + line); }

    private void expect(boolean ok, String message) {
        if (ok) return;
        failures.add(message);
        result("FAILED " + message);
    }
}
