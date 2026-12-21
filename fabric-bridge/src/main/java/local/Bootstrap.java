package local;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Minimal bridge bootstrap for Minecraft Java 1.21.11 vanilla.
 *
 * The native pipeline attaches this JAR to the system/application classloader
 * (JVMTI AddToSystemClassLoaderSearch) and then loads this class through that
 * same loader. No Fabric Loader, KnotClassLoader or Fabric API is involved.
 */
public final class Bootstrap {
    private static final AtomicBoolean started = new AtomicBoolean(false);

    private Bootstrap() {}

    /**
     * Confirms (or falls back to reflection-attaching) the bridge JAR on the
     * given classloader. Called from native phase 4 and useful as a fallback if
     * JVMTI AddToSystemClassLoaderSearch was not available.
     */
    public static void addJar(ClassLoader loader, String jarPath) throws Exception {
        if (loader == null) throw new IllegalArgumentException("loader is null");
        Path path = Paths.get(jarPath).toAbsolutePath().normalize();
        URL url = path.toUri().toURL();

        URL existing = loader.getResource("local/Bridge.class");
        if (existing != null) {
            RuntimeLog.log("JAR_ATTACH_JAVA", 0,
                    "confirmed=already-visible resource=" + existing + " loader=" + loader.getClass().getName());
            return;
        }

        List<String> failures = new ArrayList<>();

        // Fallback 1: classic URLClassLoader.addURL (custom launchers / JDK 8).
        if (loader instanceof URLClassLoader) {
            try {
                Method addURL = URLClassLoader.class.getDeclaredMethod("addURL", URL.class);
                addURL.setAccessible(true);
                addURL.invoke(loader, url);
                if (loader.getResource("local/Bridge.class") != null) {
                    RuntimeLog.log("JAR_ATTACH_JAVA", 0,
                            "strategy=URLClassLoader.addURL url=" + url);
                    return;
                }
                failures.add("URLClassLoader.addURL=class not visible after addURL");
            } catch (Throwable error) {
                failures.add("URLClassLoader.addURL=" + cause(error));
            }
        } else {
            failures.add("URLClassLoader=not an instance (" + loader.getClass().getName() + ")");
        }

        // Fallback 2: JDK 9+ BuiltinClassLoader.ucp (URLClassPath). Needs
        // --add-opens java.base/jdk.internal.loader=ALL-UNNAMED on most JVMs;
        // kept as a best-effort fallback because the native JVMTI path is the
        // primary mechanism.
        try {
            Field ucpField = null;
            for (Class<?> c = loader.getClass(); c != null; c = c.getSuperclass()) {
                try {
                    ucpField = c.getDeclaredField("ucp");
                    break;
                } catch (NoSuchFieldException ignored) {
                    // keep walking the hierarchy
                }
            }
            if (ucpField == null) throw new NoSuchFieldException("ucp");
            ucpField.setAccessible(true);
            Object ucp = ucpField.get(loader);
            if (ucp == null) throw new IllegalStateException("ucp is null");
            Method addURL = ucp.getClass().getMethod("addURL", URL.class);
            addURL.setAccessible(true);
            addURL.invoke(ucp, url);
            if (loader.getResource("local/Bridge.class") != null) {
                RuntimeLog.log("JAR_ATTACH_JAVA", 0,
                        "strategy=system.ucp.addURL url=" + url);
                return;
            }
            failures.add("system.ucp.addURL=class not visible after addURL");
        } catch (Throwable error) {
            failures.add("system.ucp.addURL=" + cause(error));
        }

        if (loader.getResource("local/Bridge.class") != null) {
            RuntimeLog.log("JAR_ATTACH_JAVA", 0, "confirmed=visible");
            return;
        }

        RuntimeLog.log("JAR_ATTACH_JAVA", 1, "failures=" + String.join("; ", failures));
        throw new IllegalStateException("Bridge JAR is not visible to "
                + loader.getClass().getName() + " (native AddToSystemClassLoaderSearch failed?) failures="
                + failures);
    }

    /**
     * Called from native phase 8 after the JAR is visible on the system/app
     * classloader. Rendering and input are driven by the native Window hook
     * (Bridge.draw -> Dispatch.present), so this only validates the classloader
     * boundary and logs initialization. Returns 0 when armed.
     */
    public static int start(ClassLoader loader) {
        if (loader == null) {
            RuntimeLog.log("BOOTSTRAP_START", 1, "loader=null");
            return 1;
        }
        RuntimeLog.log("BOOTSTRAP_START", 0, "loader=" + loader.getClass().getName());
        if (!started.compareAndSet(false, true)) {
            RuntimeLog.log("BOOTSTRAP_START", 2, "already started");
            return 2;
        }
        try {
            Class<?> bridgeClass = Class.forName("local.Bridge", true, loader);
            if (bridgeClass.getClassLoader() != loader) {
                RuntimeLog.log("BOOTSTRAP_START", 3,
                        "Bridge loaded by wrong loader=" + bridgeClass.getClassLoader());
                started.set(false);
                return 3;
            }
            RuntimeLog.log("CLIENT_INIT", 0,
                    "mode=window-hook vanilla=1 thread=" + Thread.currentThread().getName());
            RuntimeLog.log("BRIDGE_ARMED", 0, "hook=Window.updateDisplay entry=Bridge.draw");
            return 0;
        } catch (Throwable error) {
            RuntimeLog.log("BOOTSTRAP_START", 1, "exception=" + cause(error));
            error.printStackTrace();
            started.set(false);
            return 1;
        }
    }

    private static Throwable cause(Throwable error) {
        if (error instanceof java.lang.reflect.InvocationTargetException && error.getCause() != null) {
            return error.getCause();
        }
        if (error instanceof java.lang.reflect.UndeclaredThrowableException && error.getCause() != null) {
            return error.getCause();
        }
        return error;
    }
}
