package dev.pitufos.client.modules.misc;

import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.ModeSetting;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.world.entity.player.Player;

import java.util.Locale;
import java.util.Objects;

public final class AntiBot extends Module {
    private static AntiBot instance;
    private final BoolSetting auto = add(new BoolSetting("Auto Set", true)
            .desc("Uses Hypixel on hypixel.net, AAC for an AAC server brand, otherwise Packet."));
    private final ModeSetting mode = add(new ModeSetting("Mode", "Packet", "AAC", "Hypixel", "Packet")
            .desc("Packet checks removed profiles. AAC and Hypixel also check hidden players for NPC traits."));
    private String address, brand;
    private String automatic = "Packet";

    public AntiBot() {
        super("AntiBot", "Filters suspected bots across ESP, combat and player alerts.", Category.MISC, "Filters");
        mode.visibleWhen(() -> !auto.on());
        instance = this;
    }

    @Override public void onTick() {
        var server = mc.getCurrentServer();
        var connection = mc.getConnection();
        String ip = server == null ? null : server.ip;
        String currentBrand = connection == null ? null : connection.serverBrand();
        if (Objects.equals(ip, address) && Objects.equals(currentBrand, brand)) return;
        address = ip;
        brand = currentBrand;
        String host = ip == null ? "" : ServerAddress.parseString(ip).getHost();
        automatic = detect(host, brand);
    }

    private static String detect(String host, String brand) {
        host = host.toLowerCase(Locale.ROOT);
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        if (host.equals("hypixel.net") || host.endsWith(".hypixel.net")) return "Hypixel";
        if (brand != null && brand.matches("(?i).*\\bAAC\\b.*")) return "AAC";
        return "Packet";
    }

    public static boolean isBot(Player player) {
        AntiBot filter = instance;
        if (filter == null || !filter.isEnabled() || player == mc.player || player.tickCount < 60) return false;
        var connection = mc.getConnection();
        if (connection == null) return false;
        var info = connection.getPlayerInfo(player.getUUID());
        if (info != null && connection.getListedOnlinePlayers().contains(info)) return false;
        // Servers can hide real players from Tab or remove their profile after spawn.
        String active = filter.auto.on() ? filter.automatic : filter.mode.get();
        return suspicious(active, info == null, player.getGameProfile().name(),
                player.getUUID().version(), player.isNoGravity(), player.isInvisible());
    }

    private static boolean suspicious(String mode, boolean removed, String name, int uuidVersion,
                                      boolean noGravity, boolean invisible) {
        boolean npcName = name.isBlank() || name.indexOf('\u00a7') >= 0;
        if (removed && (npcName || noGravity)) return true;
        return switch (mode) {
            case "Hypixel" -> npcName || uuidVersion == 2;
            case "AAC" -> npcName || (noGravity && invisible);
            default -> false;
        };
    }
}
