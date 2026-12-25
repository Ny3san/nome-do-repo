package dev.pitufos.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** A real server player without a client: takes damage and blocks, but stands still. Writes down what hits it. */
final class Opponent extends ServerPlayer {
    record Hit(int tick, String source, float damage, boolean hurt, String weapon) {}

    final List<Hit> hits = new ArrayList<>();
    final List<Vec3> pushes = new ArrayList<>();

    private Opponent(MinecraftServer server, CommonListenerCookie cookie) {
        super(server, server.overworld(), cookie.gameProfile(), cookie.clientInformation());
    }

    static Opponent join(MinecraftServer server, String name) {
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), name), false);
        Opponent player = new Opponent(server, cookie);
        var connection = new net.minecraft.network.Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    /** Walks this far per tick. */
    Vec3 walk = Vec3.ZERO;
    /** Keys held in the air: added to the speed every tick. */
    Vec3 strafe = Vec3.ZERO;

    /** Without a connection that ticks, nobody else does this. */
    @Override public void tick() {
        super.tick();
        setDeltaMovement(getDeltaMovement().add(strafe));
        if (walk != Vec3.ZERO) setPos(position().add(walk));
        doTick();
    }

    @Override public boolean hurtServer(ServerLevel level, DamageSource source, float damage) {
        boolean hurt = super.hurtServer(level, source, damage);
        hits.add(new Hit(level.getServer().getTickCount(), source.getMsgId(), damage, hurt,
            source.getWeaponItem() == null ? "" : source.getWeaponItem().getItem().toString()));
        return hurt;
    }

    /** Direction the hit pushes to, with its strength. */
    @Override public void knockback(double power, double xd, double zd, DamageSource source, float damage, boolean effect) {
        pushes.add(new Vec3(-xd, 0, -zd).normalize().scale(power));
        super.knockback(power, xd, zd, source, damage, effect);
    }
}
