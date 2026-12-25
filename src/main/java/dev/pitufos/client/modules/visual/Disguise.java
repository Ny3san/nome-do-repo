package dev.pitufos.client.modules.visual;

import com.mojang.blaze3d.platform.NativeImage;
import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.ModeSetting;
import dev.pitufos.client.setting.TextSetting;
import dev.pitufos.client.text.Censor;
import java.net.ConnectException;
import java.net.http.HttpTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.regex.Pattern;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.texture.SkinTextureDownloader;
import net.minecraft.core.ClientAsset;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;

/** Shows another name, skin and cape for the local player. Nothing is sent to the server. */
public class Disguise extends Module {
    private static final long RETRY_MS = 10_000L;
    private static final Path CAPE_DIR = FabricLoader.getInstance().getGameDir().resolve("pitufos-capes");
    private static Disguise instance;

    public final TextSetting alias = add(new TextSetting("Name", 32)).desc("Name for tab, chat and scoreboard");
    public final TextSetting skin = add(new TextSetting("Skin", 300)).desc("Player, NameMC / Crafty link or PNG");
    public final ModeSetting arms = add(new ModeSetting("Arms", "Auto", "Auto", "Wide", "Slim"));
    public final ModeSetting cape = add(new ModeSetting("Cape", "Original", Capes.NAMES));

    private String loadedSkin = ""; // text the current skin (or its pending download) came from
    private int skinRequest;
    private long retryAt; // 0 = no retry pending
    private long capeRetryAt;
    private ClientAsset.Texture skinTexture;
    private boolean slim;
    private String status = "";

    @SuppressWarnings("unchecked")
    private final CompletableFuture<ClientAsset.Texture>[] capes = new CompletableFuture[Capes.NAMES.length];

    // Last input and result of skin() for each of its two hooks, rebuilt every tick.
    private final PlayerSkin[] originals = new PlayerSkin[2], disguises = new PlayerSkin[2];
    private Pattern realName;

    public Disguise() {
        super("Disguise", "Change your name, skin and cape (only you see it)", Category.VISUAL, "Appearance");
        instance = this;
        Layers.onRelease(Layers.Layer.GUI, () -> releaseCapes(isEnabled() ? cape.index() : 0));
    }

    @Override public void onTick() {
        int linked = Capes.fromLink(skin.get());
        if (linked > 0) {
            cape.set(Capes.NAMES[linked]);
            skin.set(loadedSkin);
        }
        if (!skin.get().equals(loadedSkin) || (retryAt != 0 && System.currentTimeMillis() >= retryAt)) loadSkin(skin.get());
        Arrays.fill(originals, null);
    }

    @Override public void onDisable() {
        releaseSkin();
        loadedSkin = "";
        releaseCapes(0);
        Arrays.fill(originals, null);
    }

    // ---- hooks

    /** Replaces the account name inside a tab, chat or scoreboard line, keeping colours and click events. */
    public static Component rename(Component text) {
        Disguise d = instance;
        if (d == null || !d.isEnabled() || d.alias.get().isBlank()) return text;
        String account = mc.getUser().getName();
        // Servers may put the name right after a colour code ("\u00A7a") or a rank in its own part.
        if (d.realName == null) d.realName = Pattern.compile("(?:(?<=\u00A7.)|(?<!\\w))" + Censor.letters(account));
        if (!d.realName.matcher(text.getString()).find()) return text;
        return Censor.replace(text, d.realName, match -> d.alias.get(), style -> style);
    }

    public static PlayerSkin skin(int hook, UUID player, PlayerSkin real) {
        Disguise d = instance;
        if (d == null || !d.isEnabled() || mc.player == null || !player.equals(mc.player.getUUID())) return real;
        if (d.originals[hook] != real) {
            d.originals[hook] = real;
            d.disguises[hook] = d.disguise(real);
        }
        return d.disguises[hook];
    }

    private PlayerSkin disguise(PlayerSkin real) {
        ClientAsset.Texture body = real.body(), back = real.cape(), elytra = real.elytra();
        PlayerModelType model = real.model();
        if (skinTexture != null) {
            body = skinTexture;
            model = (arms.is("Auto") ? slim : arms.is("Slim")) ? PlayerModelType.SLIM : PlayerModelType.WIDE;
        }
        ClientAsset.Texture chosen = cape(cape.index());
        if (chosen != null) {
            back = chosen;
            elytra = null; // vanilla then takes the wings from the cape texture
        }
        return new PlayerSkin(body, back, elytra, model, real.secure());
    }

    // ---- textures

    private static Identifier id(String path) { return Identifier.fromNamespaceAndPath(PitufosClient.MOD_ID, "disguise/" + path); }

    private static SkinTextureDownloader downloader() {
        return new SkinTextureDownloader(mc.getProxy(), mc.getTextureManager(), mc);
    }

    private void loadSkin(String input) {
        releaseSkin();
        loadedSkin = input;
        if (input.isBlank()) return;
        status = "Loading skin...";
        int request = skinRequest;
        Identifier id = id("skin_" + request);
        CompletableFuture.supplyAsync(() -> {
            try {
                byte[] png = SkinSource.download(input.strip());
                boolean thin;
                try (NativeImage img = NativeImage.read(png)) {
                    // Slim skins leave the fourth column of the right arm empty.
                    thin = img.getWidth() == 64 && img.getHeight() == 64 && img.getPixel(54, 20) >>> 24 == 0;
                }
                Path file = Files.createTempFile("pitufos-skin", ".png");
                try {
                    Files.write(file, png);
                    // Vanilla's loader checks the size and upgrades old 64x32 skins.
                    ClientAsset.Texture texture = downloader().downloadAndRegisterSkin(id, file, input, true).join();
                    return new Loaded(texture, thin);
                } finally {
                    Files.deleteIfExists(file);
                }
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        }, Util.nonCriticalIoPool()).whenCompleteAsync((loaded, error) -> {
            if (request != skinRequest) { // another skin was chosen meanwhile
                if (loaded != null) mc.getTextureManager().release(id);
            } else if (error != null) {
                Throwable cause = error;
                while (cause instanceof CompletionException && cause.getCause() != null) cause = cause.getCause();
                PitufosClient.LOGGER.warn("Skin {} failed", input, cause);
                if (cause instanceof HttpTimeoutException || cause instanceof ConnectException) {
                    retryAt = System.currentTimeMillis() + RETRY_MS;
                    status = "No connection, retrying...";
                } else status = cause instanceof IllegalArgumentException ? cause.getMessage() : "Skin not found or download failed";
            } else {
                skinTexture = loaded.texture();
                slim = loaded.slim();
                status = "Skin loaded";
            }
        }, mc);
    }

    private record Loaded(ClientAsset.Texture texture, boolean slim) {}

    private void releaseSkin() {
        skinRequest++;
        retryAt = 0;
        status = "";
        if (skinTexture != null) mc.getTextureManager().release(skinTexture.texturePath());
        skinTexture = null;
    }

    /** Cape texture, or null while it downloads, after a failure and for "Original". Starts the download. */
    private ClientAsset.Texture cape(int i) {
        if (i == 0) return null;
        if (capeFailed(i) && System.currentTimeMillis() >= capeRetryAt) capes[i] = null;
        if (capes[i] == null) {
            capeRetryAt = System.currentTimeMillis() + RETRY_MS;
            String hash = Capes.HASHES[i];
            capes[i] = downloader().downloadAndRegisterSkin(id("cape_" + i), CAPE_DIR.resolve(hash),
                "https://textures.minecraft.net/texture/" + hash, false);
        }
        return capes[i].isCompletedExceptionally() ? null : capes[i].getNow(null);
    }

    private void releaseCapes(int keep) {
        for (int i = 1; i < capes.length; i++) {
            if (i == keep || capes[i] == null || !capes[i].isDone()) continue;
            if (!capes[i].isCompletedExceptionally()) mc.getTextureManager().release(id("cape_" + i));
            capes[i] = null;
        }
    }

    public String skinStatus() {
        if (!isEnabled()) return "Enable to apply";
        if (skinTexture != null) return "Skin loaded  /  " + (arms.is("Auto") ? (slim ? "Slim" : "Wide") : arms.get());
        return status.isEmpty() ? "Original skin" : status;
    }

    public Identifier capeTexture(int index) {
        ClientAsset.Texture texture = cape(index);
        return texture == null ? null : texture.texturePath();
    }

    public boolean capeFailed(int index) {
        return capes[index] != null && capes[index].isCompletedExceptionally();
    }
}
