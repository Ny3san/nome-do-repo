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
import net.minecraft.client.Minecraft;

public class Bootstrap {
    private static final AtomicBoolean started = new AtomicBoolean(false);

    /**
     * Attaches the bridge JAR to the running KnotClassLoader so every bridge
     * class (Bootstrap, Bridge, Dispatch, Overlay, ClassTransformer) is loaded
     * by the same loader as Minecraft/Fabric.
     */
    public static void addJar(ClassLoader knot, String jarPath) throws Exception {
        Path path = Paths.get(jarPath).toAbsolutePath().normalize();
        URL url = path.toUri().toURL();
        Class<?> cls = knot.getClass();
        List<String> failures = new ArrayList<>();

        // Confirmation: the native phase already attached the JAR in the normal
        // path. Do not add a duplicate code source if the classes are visible.
        URL existing = knot.getResource("local/Bridge.class");
        if (existing != null) {
            RuntimeLog.log("JAR_ATTACH_JAVA", 0,
                    "confirmed=already-visible resource=" + existing + " path=" + path);
            return;
        }

        // Strategy 1: KnotClassDelegate.addCodeSource(Path)
        Field delegateField = findField(cls, "delegate");
        if (delegateField != null) {
            try {
                delegateField.setAccessible(true);
                Object delegate = delegateField.get(knot);
                if (delegate != null) {
                    Method m = delegate.getClass().getDeclaredMethod("addCodeSource", Path.class);
                    m.setAccessible(true);
                    m.invoke(delegate, path);
                    RuntimeLog.log("JAR_ATTACH_JAVA", 0, "strategy=delegate.addCodeSource(Path) path=" + path);
                    return;
                }
            } catch (Throwable error) {
                failures.add("delegate.addCodeSource=" + cause(error));
            }
        } else {
            failures.add("delegate.field=missing");
        }

        // Strategy 2: KnotClassLoader.addUrlFwd(URL)
        try {
            Method m = cls.getDeclaredMethod("addUrlFwd", URL.class);
            m.setAccessible(true);
            m.invoke(knot, url);
            RuntimeLog.log("JAR_ATTACH_JAVA", 0, "strategy=KnotClassLoader.addUrlFwd(URL) path=" + path);
            return;
        } catch (Throwable error) {
            failures.add("addUrlFwd=" + cause(error));
        }

        // Strategy 3: URLClassLoader.addURL on the Knot inner urlLoader field
        try {
            Field urlLoaderField = findField(cls, "urlLoader");
            if (urlLoaderField == null) throw new NoSuchFieldException("urlLoader");
            urlLoaderField.setAccessible(true);
            Object urlLoader = urlLoaderField.get(knot);
            if (urlLoader == null) throw new IllegalStateException("urlLoader is null");
            Method addURL = URLClassLoader.class.getDeclaredMethod("addURL", URL.class);
            addURL.setAccessible(true);
            addURL.invoke(urlLoader, url);
            RuntimeLog.log("JAR_ATTACH_JAVA", 0, "strategy=URLClassLoader.addURL(URL) path=" + path);
            return;
        } catch (Throwable error) {
            failures.add("URLClassLoader.addURL=" + cause(error));
            failures.add("AddToSystemClassLoaderSearch=unavailable(no Instrumentation)");
        }

        RuntimeLog.log("JAR_ATTACH_JAVA", 1, "failures=" + String.join("; ", failures));
        throw new RuntimeException("No strategy worked for " + cls.getName()
                + " (super: " + cls.getSuperclass().getName() + ") failures=" + failures);
    }

    /**
     * Called from the native injector. Dispatches CLIENT_INIT on the Minecraft
     * client thread and returns 0 when scheduled.
     */
    public static int start(ClassLoader knot) {
        RuntimeLog.log("BOOTSTRAP_START", 0, "loader=" + knot.getClass().getName());
        if (!started.compareAndSet(false, true)) {
            RuntimeLog.log("BOOTSTRAP_START", 2, "already started");
            return 2;
        }
        try {
            Class<?> bridgeClass = knot.loadClass("local.Bridge");
            if (bridgeClass.getClassLoader() != knot) {
                RuntimeLog.log("BOOTSTRAP_START", 3,
                        "Bridge loaded by wrong loader=" + bridgeClass.getClassLoader());
                started.set(false);
                return 3;
            }
            Object bridge = bridgeClass.getDeclaredConstructor().newInstance();
            Method initialize = bridgeClass.getMethod("onInitializeClient");
            Minecraft mc = Minecraft.getInstance();
            if (mc == null) {
                RuntimeLog.log("CLIENT_INIT", 1, "Minecraft.getInstance() returned null");
                started.set(false);
                return 4;
            }
            mc.execute(() -> {
                try {
                    initialize.invoke(bridge);
                } catch (Throwable error) {
                    Throwable cause = error instanceof java.lang.reflect.InvocationTargetException
                            && ((java.lang.reflect.InvocationTargetException) error).getCause() != null
                            ? ((java.lang.reflect.InvocationTargetException) error).getCause()
                            : error;
                    RuntimeLog.log("CLIENT_INIT", 1, "exception=" + cause);
                    cause.printStackTrace();
                }
            });
            RuntimeLog.log("CLIENT_INIT_SCHEDULED", 0, "dispatched via Minecraft.execute");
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

    private static Field findField(Class<?> cls, String name) {
        while (cls != null && cls != Object.class) {
            try {
                return cls.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                cls = cls.getSuperclass();
            }
        }
        return null;
    }
}
