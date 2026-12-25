package dev.pitufos.client.gui;

import com.mojang.blaze3d.platform.NativeImage;
import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.memory.Layers;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;

/**
 * Player head icons for the Friends list. Skins come from Mojang's profile API (official, works for
 * every premium account); the head is cropped on a background thread and registered as a texture
 * on the render thread. Until a head is
 * ready (or if the download failed) callers get null and draw their fallback icon instead.
 * Results are cached in memory; failed names are retried after RETRY_MS.
 */
public final class HeadCache {
    // Official Mojang endpoints: name -> UUID, then UUID -> profile with the skin texture.
    private static final String MOJANG = "https://api.mojang.com/users/profiles/minecraft/%s";
    private static final String PROFILE = "https://sessionserver.mojang.com/session/minecraft/profile/%s";
    private static final Pattern UUID_FIELD = Pattern.compile("\"id\"\\s*:\\s*\"([0-9a-fA-F]{32})\"");
    private static final Pattern TEXTURES_VALUE = Pattern.compile("\"value\"\\s*:\\s*\"([A-Za-z0-9+/=]+)\"");
    private static final Pattern SKIN_URL = Pattern.compile("\"SKIN\"\\s*:\\s*\\{\\s*\"url\"\\s*:\\s*\"([^\"]+)\"");
    private static final int HEAD_PX = 32; // output texture size; 4x the 8px face, nearest-neighbour
    private static final long RETRY_MS = 60_000L;
    private static final long TTL_MS = 24L * 60 * 60 * 1000;
    // Cropped heads (32x32 PNG, ~1 KB each) are kept here so reopening the menu or restarting is instant.
    private static final Path DIR = FabricLoader.getInstance().getGameDir().resolve("pitufos-heads");
    // Minecraft usernames: letters, digits, underscore. Anything else never reaches the network.
    private static final Pattern VALID = Pattern.compile("[a-z0-9_]{1,16}");

    private static final HttpClient HTTP = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "pitufos-heads");
        t.setDaemon(true);
        return t;
    });

    private static final Map<String, Entry> CACHE = new ConcurrentHashMap<>();
    private static final Queue<Ready> READY = new ConcurrentLinkedQueue<>();

    private static final int LOADING = 0, OK = 1, FAILED = 2;

    private record Ready(String key, NativeImage img) {}

    private static final class Entry {
        final Identifier id;
        volatile int state = LOADING;
        volatile long failedAt;
        volatile int w, h;

        Entry(Identifier id) { this.id = id; }
    }

    private HeadCache() {}

    // HEADS layer: closes every head texture and forgets the cache; reopened panels fetch again.
    static {
        Layers.onRelease(Layers.Layer.HEADS, () -> {
            TextureManager tm = Minecraft.getInstance().getTextureManager();
            for (Entry e : CACHE.values()) if (e.state == OK) tm.release(e.id);
            CACHE.clear();
            Ready r;
            while ((r = READY.poll()) != null) r.img().close();
        });
    }

    /** Draws the head at (x, y) with the given size. Returns false if it is not ready yet. */
    public static boolean draw(GuiGraphicsExtractor c, String name, int x, int y, int size) {
        Entry e = entry(name);
        if (e == null || e.state != OK) return false;
        MenuBatch.flush(c);
        c.blit(RenderPipelines.GUI_TEXTURED, e.id, x, y, 0, 0, size, size, e.w, e.h, e.w, e.h);
        return true;
    }

    private static Entry entry(String name) {
        drain();
        String key = name.toLowerCase(Locale.ROOT);
        if (!VALID.matcher(key).matches()) return null;
        // Only the render thread creates or restarts entries; workers only set FAILED.
        Entry e = CACHE.get(key);
        if (e == null) {
            e = new Entry(Identifier.fromNamespaceAndPath(PitufosClient.MOD_ID, "heads/" + key));
            CACHE.put(key, e);
            start(e, key);
        } else if (e.state == FAILED && System.currentTimeMillis() - e.failedAt >= RETRY_MS) {
            start(e, key);
        }
        return e;
    }

    private static void start(Entry e, String key) {
        e.state = LOADING;
        POOL.execute(() -> fetch(key));
    }

    /** Starts loading these heads now (the menu calls this when it opens, before the panel is shown). */
    public static void prefetch(Iterable<String> names) {
        for (String n : names) entry(n);
    }

    private static NativeImage readFile(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) { return NativeImage.read(in); }
    }

    private static void fetch(String key) {
        Entry e = CACHE.get(key);
        Path file = DIR.resolve(key + ".png");
        try {
            NativeImage img = null;
            // Disk copy first: the three Mojang requests only run when it is missing or older than a day.
            try {
                if (Files.exists(file) && System.currentTimeMillis() - Files.getLastModifiedTime(file).toMillis() < TTL_MS) img = readFile(file);
            } catch (IOException ignored) {}
            if (img == null) {
                try {
                    img = headFromSkin(decode(get(skinUrl(uuidOf(key)))));
                    Files.createDirectories(DIR);
                    img.writeToFile(file);
                } catch (Exception net) {
                    if (!Files.exists(file)) throw net;
                    img = readFile(file); // stale copy beats no head
                }
            }
            READY.add(new Ready(key, img));
        } catch (Exception ex) {
            PitufosClient.LOGGER.warn("Head for {} failed: {}", key, ex.toString());
            if (e != null) {
                synchronized (e) {
                    e.state = FAILED;
                    e.failedAt = System.currentTimeMillis();
                }
            }
        }
    }

    public static byte[] get(String url) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(8))
            .header("User-Agent", "PitufosClient")
            .GET()
            .build();
        HttpResponse<byte[]> res = HTTP.send(req, HttpResponse.BodyHandlers.ofByteArray());
        if (res.statusCode() != 200) throw new IOException("HTTP " + res.statusCode() + " for " + url);
        return res.body();
    }

    /** Mojang name -> UUID lookup (undashed). Throws if the name has no account. */
    public static String uuidOf(String key) throws IOException, InterruptedException {
        String json = new String(get(String.format(MOJANG, key)), StandardCharsets.UTF_8);
        Matcher m = UUID_FIELD.matcher(json);
        if (!m.find()) throw new IOException("no UUID for " + key);
        return m.group(1);
    }

    private static NativeImage decode(byte[] bytes) throws IOException {
        return NativeImage.read(new ByteArrayInputStream(bytes));
    }

    /** UUID -> skin texture URL, read from the base64 "textures" property of the profile. */
    public static String skinUrl(String uuid) throws IOException, InterruptedException {
        String profile = new String(get(String.format(PROFILE, uuid)), StandardCharsets.UTF_8);
        Matcher v = TEXTURES_VALUE.matcher(profile);
        if (!v.find()) throw new IOException("no textures for " + uuid);
        String textures = new String(Base64.getDecoder().decode(v.group(1)), StandardCharsets.UTF_8);
        Matcher s = SKIN_URL.matcher(textures);
        if (!s.find()) throw new IOException("no skin for " + uuid);
        return s.group(1).replace("http://", "https://");
    }

    /** Crops the face (8,8) and blends the hat layer (40,8) on top, scaled up with nearest-neighbour. */
    private static NativeImage headFromSkin(NativeImage skin) {
        NativeImage out = new NativeImage(HEAD_PX, HEAD_PX, false);
        int scale = HEAD_PX / 8;
        for (int oy = 0; oy < HEAD_PX; oy++) {
            for (int ox = 0; ox < HEAD_PX; ox++) {
                int sx = ox / scale, sy = oy / scale;
                int hat = skin.getPixel(40 + sx, 8 + sy);
                out.setPixel(ox, oy, (hat >>> 24) != 0 ? hat : skin.getPixel(8 + sx, 8 + sy));
            }
        }
        skin.close();
        return out;
    }

    /** Registers finished downloads as textures. Runs on the render thread. */
    private static void drain() {
        Ready r;
        while ((r = READY.poll()) != null) {
            Entry e = CACHE.get(r.key());
            if (e == null) { r.img().close(); continue; }
            e.w = r.img().getWidth();
            e.h = r.img().getHeight();
            String label = "pitufos_head_" + r.key();
            Minecraft.getInstance().getTextureManager().register(e.id,
                new DynamicTexture(() -> label, r.img()));
            e.state = OK;
        }
    }
}
