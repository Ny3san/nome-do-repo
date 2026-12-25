package dev.pitufos.client.nativelib;

import dev.pitufos.client.PitufosClient;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.CRC32;

/**
 * Loader and entry points of the Rust library (native/ crate). Everything that calls in here must
 * check {@link #available()} first and keep a Java fallback, so the mod still works if the library
 * cannot be loaded (other OS, missing resource).
 */
public final class Native {
    private static final String PREFIX = "pitufos_native";
    private static boolean tried, ok;

    public static synchronized boolean available() {
        if (!tried) { tried = true; load(); }
        return ok;
    }

    private static void load() {
        String os = System.getProperty("os.name", "").toLowerCase();
        String arch = System.getProperty("os.arch", "").toLowerCase();
        if (!os.contains("win") || !(arch.equals("amd64") || arch.equals("x86_64"))) {
            PitufosClient.LOGGER.info("Native library not built for {} {}, using Java paths", os, arch);
            return;
        }
        try (InputStream in = Native.class.getResourceAsStream("/natives/pitufos_native.dll")) {
            if (in == null) { PitufosClient.LOGGER.info("Native library not bundled, using Java paths"); return; }
            byte[] library = in.readAllBytes();
            CRC32 sum = new CRC32();
            sum.update(library);
            // One file per version of the library: Windows cannot delete it while the game runs.
            Path dir = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath();
            Path file = dir.resolve(PREFIX + "-" + Long.toHexString(sum.getValue()) + ".dll");
            if (!Files.exists(file) || !Arrays.equals(Files.readAllBytes(file), library)) Files.write(file, library);
            System.load(file.toString());
            ok = true;
            PitufosClient.LOGGER.info("Native library loaded");
            deleteOthers(dir, file);
        } catch (Throwable t) {
            PitufosClient.LOGGER.warn("Native library failed to load, using Java paths", t);
        }
    }

    /** Copies of other versions; older ones left a new copy on every start. */
    private static void deleteOthers(Path dir, Path keep) {
        try (var files = Files.newDirectoryStream(dir, PREFIX + "*.dll")) {
            for (Path file : files) {
                if (file.equals(keep)) continue;
                try {
                    Files.delete(file);
                } catch (IOException inUse) {
                    // another game still runs with it
                }
            }
        } catch (IOException | DirectoryIteratorException e) {
            PitufosClient.LOGGER.debug("Could not clean up old native libraries", e);
        }
    }

    /** Culls, fades and expands targets into line/quad records. Returns {@code lines | quads << 32}. */
    public static native long buildTargets(long targets, int count, long palette, long params, long linesOut, long quadsOut);

    /** Advances menu particles stored as 8 floats each. */
    public static native void stepParticles(long data, int count, float dt, float time);

    /** Clips the menu's drawing commands and expands them into vertices. Returns the number of vertices. */
    public static native int buildMenu(long commands, int count, long out);

    /** Moves the petals of the second menu, 10 floats each. */
    public static native void stepPetals(long data, int count, float dt, float time);

    private Native() {}
}
