package dev.pitufos.gametest;

import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.module.Module;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.impl.client.gametest.context.TestSingleplayerContextImpl;
import net.fabricmc.fabric.impl.client.gametest.world.TestWorldSaveImpl;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.BackupConfirmScreen;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.ScoreHolder;
import org.apache.commons.io.FileUtils;

/**
 * Plays drills of the Drayic practice map with a module off and on; the map itself counts the points. Only runs with
 * DRAY_DIR set to the folder that has the bot mod and {@code map/Dray Map}. Works on a copy of the map.
 */
public final class DrayicGameTest implements FabricClientGameTest {
    private static final int TRIES = 6;

    private final List<String> failures = new ArrayList<>();
    private ClientGameTestContext context;
    private TestServerContext server;

    @Override
    public void runTest(ClientGameTestContext context) {
        String dir = System.getenv("DRAY_DIR");
        if (dir == null) return;
        this.context = context;
        Path save = FabricLoader.getInstance().getGameDir().resolve("saves").resolve("dray");
        try {
            FileUtils.copyDirectory(Path.of(dir, "map", "Dray Map").toFile(), save.toFile(), f -> !f.getName().equals("session.lock"));
        } catch (java.io.IOException e) {
            throw new AssertionError("Could not copy the map", e);
        }
        try (TestSingleplayerContext world = open(save)) {
            server = world.getServer();
            until("the map greets the player", 600, () -> server.computeOnServer(s -> me(s).entityTags().contains("dr.joined")));
            context.waitTicks(40);
            String only = System.getenv().getOrDefault("PITUFOS_ONLY", "");
            if (only.isEmpty() || only.contains("JumpReset")) jumpReset();
            if (only.isEmpty() || only.contains("HitSwap")) breachSwap();
            if (only.isEmpty() || only.contains("KbDisplacement")) kbDisplacement();
            if (only.isEmpty() || only.contains("XbowCart")) crossbowCart();
            if (only.isEmpty() || only.contains("AimAssist")) aimAssist();
            expect(PitufosClient.modules().crashes == 0, "a module threw, see the log");
        }
        if (!failures.isEmpty()) throw new AssertionError(failures.size() + " failed:\n" + String.join("\n", failures));
        System.out.println("RESULT all Drayic drills passed");
    }

    /** Like {@code TestWorldSave.open}, which does not know the question about a backup that Minecraft asks for maps like this. */
    private TestSingleplayerContext open(Path save) {
        context.runOnClient(mc -> mc.createWorldOpenFlows().openWorld(save.getFileName().toString(), () -> {}));
        context.waitForScreen(BackupConfirmScreen.class);
        context.clickScreenButton("selectWorld.backupJoinSkipButton");
        context.waitFor(mc -> mc.level != null && mc.player != null && mc.gui.screen() == null, 2400);
        return new TestSingleplayerContextImpl(context, new TestWorldSaveImpl(context, save), client(Minecraft::getSingleplayerServer));
    }

    /** The bot attacks for 30 seconds; the map compares each hit with the moment of the jump. */
    private void jumpReset() {
        enter("jreset", 27);
        int[] with = new int[2];
        for (int on = 0; on < 2; on++) {
            module("JumpReset").setEnabled(on == 1);
            until("the jump reset round starts", 400, () -> score("#jr_st") == 1);
            StringBuilder trace = new StringBuilder();
            until("the jump reset round ends", 700, () -> {
                String state = client(mc -> mc.player.hurtTime + (mc.player.onGround() ? "g" : "a") + (mc.player.input.keyPresses.jump() ? "J" : ""));
                trace.append(state).append(':').append(score("#jr_h")).append('/').append(score("#jr_ok")).append(' ');
                return score("#jr_st") == 2;
            });
            System.out.println("TRACE " + trace);
            with[on] = score("#jr_pc");
            System.out.println("RESULT Drayic jump reset, module " + (on == 1 ? "on" : "off") + ": " + score("#jr_ok") + " of " + score("#jr_h")
                + " hits, " + score("#jr_pf") + " perfect");
        }
        module("JumpReset").setEnabled(false);
        expect(with[0] == 0 && with[1] >= 80, "JumpReset: the map counted " + with[1] + "% with it and " + with[0] + "% without");
    }

    /** Critical sword hits on full netherite. The map wants 3.9 damage, which only works through a Breach mace. */
    private void breachSwap() {
        enter("breach", 2);
        score("#refill", 0);
        context.waitTicks(20);
        int[] points = new int[2];
        for (int on = 0; on < 2; on++) {
            module("HitSwap").setEnabled(on == 1);
            int before = score("#bs_ok");
            StringBuilder damage = new StringBuilder();
            for (int i = 0; i < TRIES; i++) {
                command("clear @s");
                command("item replace entity @s container.0 with netherite_sword[enchantments={sharpness:5}]");
                command("item replace entity @s container.1 with mace[enchantments={breach:4}]");
                command("tp @s 4000 101 2.4 180 0");
                client(mc -> { mc.player.getInventory().setSelectedSlot(0); return null; });
                context.waitTicks(20); // full charge
                int dealt = dealt();
                context.getInput().holdKeyFor(o -> o.keyJump, 1);
                until("the player falls", 20, () -> client(mc -> !mc.player.onGround() && mc.player.getDeltaMovement().y < -0.1));
                aim("DrayicBot");
                context.getInput().pressKey(o -> o.keyAttack);
                context.waitTicks(5);
                damage.append((dealt() - dealt) / 10.0).append(' ');
            }
            points[on] = score("#bs_ok") - before;
            System.out.println("RESULT Drayic breach swap, module " + (on == 1 ? "on" : "off") + ": " + points[on] + " of " + TRIES + ", damage " + damage);
        }
        module("HitSwap").setEnabled(false);
        expect(points[1] == TRIES && points[1] > points[0], "HitSwap: " + points[1] + " points with it, " + points[0] + " without");
    }

    /** Both stand on a line one block wide. A straight sprint hit leaves the bot on it, a turned one throws it off. */
    private void kbDisplacement() {
        enter("kbdisp", 24);
        score("#kd_mv", 0);
        int[] points = new int[2], fell = new int[2];
        for (int on = 0; on < 2; on++) {
            module("KbDisplacement").setEnabled(on == 1);
            int won = score("#kd_ok"), lost = score("#kd_fail");
            for (int i = 0; i < TRIES; i++) {
                server.runCommand("execute as @a[name=DrayicT1] at @s run function drayic:player/kd_reset");
                command("tp @s 44012.5 101 -699.5 -90 0");
                until("the bot stands on the line", 100, () -> score("#kd_st") == 1 && client(mc -> bot(mc, "DrayicT1") != null));
                context.waitTicks(15);
                context.getInput().holdKey(o -> o.keySprint);
                context.getInput().holdKey(o -> o.keyUp);
                until("the player reaches the bot", 60, () -> {
                    aim("DrayicT1");
                    return client(mc -> mc.player.isSprinting() && mc.player.getEyePosition().distanceTo(bot(mc, "DrayicT1").getEyePosition()) < 2.9);
                });
                context.getInput().pressKey(o -> o.keyAttack);
                context.waitTicks(2);
                context.getInput().releaseKey(o -> o.keyUp);
                context.getInput().releaseKey(o -> o.keySprint);
                context.waitTicks(30);
            }
            points[on] = score("#kd_ok") - won;
            fell[on] = score("#kd_fail") - lost;
            System.out.println("RESULT Drayic knockback, module " + (on == 1 ? "on" : "off") + ": bot off the line " + points[on] + " of " + TRIES + ", player fell " + fell[on]);
        }
        module("KbDisplacement").setEnabled(false);
        expect(points[1] >= TRIES - 1 && points[1] > points[0] && fell[1] == 0,
            "KbDisplacement: " + points[1] + " points with it, " + points[0] + " without, fell " + fell[1]);
    }

    /** The map counts a cart that deals 30 damage or pops a totem. Its four places: flat, in a crater, on a ledge, close. */
    private void crossbowCart() {
        enter("xcart", 34);
        int[] points = new int[2];
        for (int on = 0; on < 2; on++) {
            int before = score("#xc_ok");
            StringBuilder places = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                int place = i % 4;
                until("the last round ends", 400, () -> score("#xc_st") != 1);
                score("#xc_sit", place);
                server.runCommand("execute as @a[name=DrayicT1] at @s run function drayic:player/xc_reset");
                until("the crossbow round starts", 400, () -> score("#xc_st") == 1 && client(mc -> bot(mc, "DrayicT1") != null));
                command("item replace entity @s container.5 with tnt_minecart"); // the map keeps the carts in the inventory
                // the crater: once from its rim, where the floor beside the bot is out of reach, once from its first step
                command("tp @s " + (i == 1 ? "66017.6 101" : i == 5 ? "66018.5 100" : "66016.0 101") + " -699.5 -90 0");
                context.waitTicks(5);
                aim("DrayicT1");
                int won = score("#xc_ok");
                if (on == 1) client(mc -> { module("XbowCart").onKeybind(); return null; });
                context.waitTicks(25);
                places.append(place).append(score("#xc_ok") > won ? "+ " : on == 0 ? "- " : "- (" + message() + ") ");
            }
            points[on] = score("#xc_ok") - before;
            System.out.println("RESULT Drayic crossbow cart, module " + (on == 1 ? "on" : "off") + ": " + points[on] + " of 8, places " + places);
        }
        expect(points[0] == 0 && points[1] >= 7, "XbowCart: " + points[1] + " points with it, " + points[0] + " without");
    }

    /** The jump reset bot fights back while a flick misses it by 30 degrees every 3 seconds. After it, the mouse only trembles. */
    private void aimAssist() {
        enter("jreset", 27);
        int[] share = new int[2];
        for (int on = 0; on < 2; on++) {
            until("the round starts", 700, () -> score("#jr_st") == 1);
            command("item replace entity @s hotbar.0 with netherite_sword");
            client(mc -> { mc.player.getInventory().setSelectedSlot(0); return null; });
            context.getInput().moveCursor(1, 0); // the first move after a closed screen does nothing
            boolean enabled = on == 1;
            client(mc -> { module("AimAssist").setEnabled(enabled); return null; });
            int near = 0, hit = 0;
            for (int i = 0; i < 300; i++) {
                if (i % 60 == 0) {
                    aim(nearestBot());
                    float off = i % 120 == 0 ? 30 : -30;
                    client(mc -> { mc.player.setYRot(mc.player.getYRot() + off); return null; });
                }
                context.getInput().moveCursor(i % 2 == 0 ? 2 : -2, 0);
                context.waitTick();
                if (client(mc -> mc.level.players().stream().anyMatch(p -> p != mc.player && p.distanceTo(mc.player) < 3))) near++;
                if (client(mc -> mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult e && e.getEntity() instanceof Player)) hit++;
            }
            client(mc -> { module("AimAssist").setEnabled(false); return null; });
            share[on] = near == 0 ? 0 : 100 * hit / near;
            System.out.println("RESULT Drayic aim, module " + (on == 1 ? "on" : "off") + ": crosshair on the bot " + hit + " of " + near + " ticks in reach");
            until("the round ends", 700, () -> score("#jr_st") == 2);
        }
        expect(share[1] >= 60 && share[1] > share[0] + 20, "AimAssist: on the bot " + share[1] + "% with it, " + share[0] + "% without");
    }

    /** The last message above the hotbar, where modules say why they stopped. */
    private String message() {
        return client(mc -> {
            try {
                var field = mc.gui.hud.getClass().getDeclaredField("overlayMessageString");
                field.setAccessible(true);
                return field.get(mc.gui.hud) instanceof net.minecraft.network.chat.Component text ? text.getString() : "";
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private String nearestBot() {
        return client(mc -> mc.level.players().stream().filter(p -> p != mc.player && p.distanceTo(mc.player) < 20)
            .min(java.util.Comparator.comparingDouble(p -> p.distanceTo(mc.player))).orElseThrow().getScoreboardName());
    }

    // ---- helpers

    private void enter(String drill, int mode) {
        for (Module m : PitufosClient.modules().all()) client(mc -> { m.setEnabled(false); return null; });
        until("the last drill is loaded", 600, () -> score("#ld") <= 0);
        command("function drayic:enter/" + drill);
        until(drill + " is loaded", 900, () -> score("#ld") <= 0 && score("#mode") == mode);
        context.setScreen(() -> null);
        context.waitTicks(60); // the arena builds its parts and spawns the bot
        System.out.println("RESULT Drayic " + drill + " loaded");
    }

    private void until(String what, int ticks, BooleanSupplier done) {
        for (int i = 0; i < ticks; i++) {
            if (done.getAsBoolean()) return;
            context.waitTick();
        }
        throw new AssertionError("Waited " + ticks + " ticks in vain until " + what);
    }

    private void expect(boolean ok, String message) {
        if (ok) return;
        failures.add(message);
        System.out.println("RESULT FAILED " + message);
    }

    private static ServerPlayer me(net.minecraft.server.MinecraftServer s) {
        return s.getPlayerList().getPlayers().stream().filter(p -> !p.getScoreboardName().startsWith("Drayic")).findFirst().orElseThrow();
    }

    private void command(String command) { server.runCommand("execute as @a[tag=dr.h] at @s run " + command); }

    private int dealt() { return server.computeOnServer(s -> me(s).getStats().getValue(Stats.CUSTOM.get(Stats.DAMAGE_DEALT))); }

    private int score(String name) {
        return server.computeOnServer(s -> {
            var info = s.getScoreboard().getPlayerScoreInfo(ScoreHolder.forNameOnly(name), s.getScoreboard().getObjective("dr.v"));
            return info == null ? 0 : info.value();
        });
    }

    private void score(String name, int value) { server.runCommand("scoreboard players set " + name + " dr.v " + value); }

    private static Player bot(Minecraft mc, String name) {
        for (Player p : mc.level.players()) if (p.getScoreboardName().equals(name)) return p;
        return null;
    }

    private void aim(String name) {
        client(mc -> {
            Vec3 d = bot(mc, name).getBoundingBox().getCenter().subtract(mc.player.getEyePosition());
            mc.player.setYRot((float) Math.toDegrees(Math.atan2(d.z, d.x)) - 90);
            mc.player.setXRot((float) -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance())));
            return null;
        });
    }

    private <T> T client(java.util.function.Function<Minecraft, T> action) { return context.computeOnClient(action::apply); }

    private static Module module(String name) {
        return PitufosClient.modules().all().stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }
}
