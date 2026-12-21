package dev.pitufos.client.modules.movement;

import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

public final class Fly extends Module {
    private LocalPlayer player;
    private boolean wasFlying;
    private boolean permitted;
    private volatile UUID localFlyer;

    public Fly() {
        super("Fly", "Vanilla flight. Jump to rise, sneak to descend. Servers must allow flight.", Category.MOVEMENT, "Flight");
        Layers.onRelease(Layers.Layer.WORLD, this::release);
        // Only the hosted player needs fall tracking on the integrated server.
        // Never grant or persist a flight permission in the world save.
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            UUID id = localFlyer;
            if (id == null || !server.isSingleplayer()) return;
            var host = server.getPlayerList().getPlayer(id);
            if (host != null) host.resetFallDistance();
        });
    }

    @Override public void onTick() {
        var current = mc.player;
        if (current == null || mc.level == null || !current.isAlive()) {
            release();
            return;
        }
        var abilities = current.getAbilities();
        if (current != player || permitted != abilities.mayfly) {
            player = current;
            permitted = abilities.mayfly;
            wasFlying = abilities.flying;
        }
        if (!permitted && !mc.hasSingleplayerServer()) {
            current.sendSystemMessage(Component.literal("§b[Los Pitufos] §fFly requires server flight permission."));
            setEnabled(false);
            return;
        }
        if (current.isPassenger() || current.isSpectator()) {
            release();
            return;
        }
        localFlyer = mc.hasSingleplayerServer() ? current.getUUID() : null;
        // Vanilla cancels flight on landing. Wait for takeoff to avoid toggling every ground tick.
        if (!abilities.flying && (!current.onGround() || current.input.keyPresses.jump())) {
            abilities.flying = true;
            if (permitted) current.onUpdateAbilities();
        }
    }

    @Override public void onDisable() { release(); }

    private void release() {
        localFlyer = null;
        if (player != null && player == mc.player && !player.isSpectator()) {
            var abilities = player.getAbilities();
            if (abilities.mayfly == permitted && abilities.flying != wasFlying) {
                abilities.flying = wasFlying;
                if (permitted) player.onUpdateAbilities();
            }
        }
        player = null;
    }
}
