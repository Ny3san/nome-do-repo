package local;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;

/** Structured runtime log shared by all Java classes of the bridge. */
public final class RuntimeLog {
    private static final Object LOCK = new Object();
    private static final Path LOG_PATH = resolveLogPath();

    private RuntimeLog() {}

    public static Path path() {
        return LOG_PATH;
    }

    public static void log(String phase, int rc) {
        log(phase, rc, "");
    }

    public static void log(String phase, int rc, String detail) {
        String safeDetail = detail == null ? "" : detail.replace('\n', ' ').replace('\r', ' ');
        String line = System.currentTimeMillis()
                + " [JAVA] phase=" + phase
                + " rc=" + rc
                + (safeDetail.isEmpty() ? "" : " msg=" + safeDetail)
                + " thread=" + Thread.currentThread().getName().replace(' ', '_');
        System.out.println("[localclient] " + line);
        synchronized (LOCK) {
            try {
                Path parent = LOG_PATH.getParent();
                if (parent != null) Files.createDirectories(parent);
                Files.writeString(LOG_PATH, line + System.lineSeparator(), StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException error) {
                System.err.println("[localclient] LOG_WRITE_FAILED path=" + LOG_PATH + " err=" + error);
            }
        }
    }

    private static Path resolveLogPath() {
        String override = System.getenv("LOCALCLIENT_RUNTIME_LOG");
        if (override != null && !override.isBlank()) {
            return Paths.get(override);
        }
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.isBlank()) {
            return Paths.get(localAppData, "LocalClient", "runtime.log");
        }
        String home = System.getProperty("user.home", ".");
        return Paths.get(home, "LocalClient", "runtime.log");
    }
}
