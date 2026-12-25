package dev.pitufos.client.gui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.memory.Layers;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * The profile card picture, taken from the Discord app running on this PC. Its local IPC pipe
 * answers a handshake with the logged-in user; no token or password is read. The picture is kept
 * on disk, so one sync survives restarts.
 */
public final class DiscordAvatar {
    // Application ID from https://discord.com/developers/applications (public, not a secret).
    private static final String CLIENT_ID = "1568013470325280768";
    private static final Path FILE = FabricLoader.getInstance().getGameDir().resolve("pitufos-discord.png");
    private static final Identifier ID = Identifier.fromNamespaceAndPath(PitufosClient.MOD_ID, "discord_avatar");

    private static volatile String status = "";
    private static volatile boolean busy;
    /** Reading the pipe has no time limit of its own: after this long a sync counts as failed and may start again. */
    private static final long TIMEOUT_MS = 20_000;
    private static volatile long startedAt;
    private static volatile boolean stale; // a new file is waiting to be uploaded
    private static int w, h; // 0 = no texture registered (render thread only)
    private static boolean missing; // don't stat the disk every frame

    static { Layers.onRelease(Layers.Layer.GUI, DiscordAvatar::release); }

    private DiscordAvatar() {}

    private static boolean running() { return busy && System.currentTimeMillis() - startedAt < TIMEOUT_MS; }

    public static String status() { return busy && !running() ? "Sync failed. Is Discord open?" : status; }

    public static void sync() {
        if (running()) return;
        if (CLIENT_ID.isEmpty()) { status = "No Discord app ID set."; return; }
        busy = true;
        startedAt = System.currentTimeMillis();
        status = "Syncing...";
        Thread.ofPlatform().daemon().name("pitufos-discord").start(() -> {
            try {
                download(avatarUrl(readUser()));
                stale = true;
                status = "Discord synced.";
            } catch (Exception e) {
                PitufosClient.LOGGER.warn("Discord sync failed: {}", e.toString());
                status = "Sync failed. Is Discord open?";
            } finally {
                busy = false;
            }
        });
    }

    /** Draws the synced picture; false if there is none. */
    public static boolean draw(GuiGraphicsExtractor c, int x, int y, int size) {
        if (stale) { stale = false; release(); }
        if (w == 0 && !load()) return false;
        MenuBatch.flush(c);
        c.blit(RenderPipelines.GUI_TEXTURED, ID, x, y, 0, 0, size, size, w, h, w, h);
        return true;
    }

    private static boolean load() {
        if (missing) return false;
        try (InputStream in = Files.newInputStream(FILE)) {
            NativeImage img = NativeImage.read(in);
            round(img);
            w = img.getWidth();
            h = img.getHeight();
            Minecraft.getInstance().getTextureManager().register(ID, new DynamicTexture(() -> "pitufos_discord", img));
            return true;
        } catch (IOException e) {
            missing = true;
            return false;
        }
    }

    private static void release() {
        if (w != 0) Minecraft.getInstance().getTextureManager().release(ID);
        w = h = 0;
        missing = false;
    }

    /** Circular mask with a 1px soft edge, matching the bundled avatar. */
    private static void round(NativeImage img) {
        float r = Math.min(img.getWidth(), img.getHeight()) / 2f;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                float cover = Math.clamp(r - (float) Math.hypot(x + 0.5f - r, y + 0.5f - r), 0f, 1f);
                int p = img.getPixel(x, y);
                img.setPixel(x, y, (Math.round((p >>> 24) * cover) << 24) | (p & 0xFFFFFF));
            }
        }
    }

    // shortcut: Windows named pipe only; Linux/macOS need a Unix socket if the client ships there.
    private static JsonObject readUser() throws IOException {
        IOException last = null;
        for (int i = 0; i < 10; i++) {
            try (RandomAccessFile pipe = new RandomAccessFile("\\\\.\\pipe\\discord-ipc-" + i, "rw")) {
                byte[] body = ("{\"v\":1,\"client_id\":\"" + CLIENT_ID + "\"}").getBytes(StandardCharsets.UTF_8);
                // Frame: opcode (0 = handshake) and length, little-endian, then JSON.
                pipe.write(ByteBuffer.allocate(8 + body.length).order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(0).putInt(body.length).put(body).array());
                pipe.readInt();
                int len = Integer.reverseBytes(pipe.readInt());
                if (len <= 0 || len > 1 << 16) throw new IOException("bad frame length " + len);
                byte[] reply = new byte[len];
                pipe.readFully(reply);
                JsonObject json = JsonParser.parseString(new String(reply, StandardCharsets.UTF_8)).getAsJsonObject();
                if (!json.has("data")) throw new IOException("Discord refused: " + json);
                return json.getAsJsonObject("data").getAsJsonObject("user");
            } catch (IOException e) {
                last = e;
            }
        }
        throw last;
    }

    private static String avatarUrl(JsonObject user) throws IOException {
        String id = user.get("id").getAsString();
        if (!id.matches("\\d{1,20}")) throw new IOException("bad user id");
        if (!user.has("avatar") || user.get("avatar").isJsonNull()) {
            return "https://cdn.discordapp.com/embed/avatars/" + (Long.parseUnsignedLong(id) >>> 22) % 6 + ".png";
        }
        String hash = user.get("avatar").getAsString();
        if (!hash.matches("\\w{1,64}")) throw new IOException("bad avatar hash");
        return "https://cdn.discordapp.com/avatars/" + id + "/" + hash + ".png?size=64";
    }

    private static void download(String url) throws IOException, InterruptedException {
        // Write aside and move, so the render thread never reads half a file.
        Path tmp = FILE.resolveSibling(FILE.getFileName() + ".tmp");
        Files.write(tmp, HeadCache.get(url));
        Files.move(tmp, FILE, StandardCopyOption.REPLACE_EXISTING);
    }
}
