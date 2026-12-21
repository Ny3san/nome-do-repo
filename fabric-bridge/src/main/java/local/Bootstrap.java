package local;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.nio.file.Path;
import java.nio.file.Paths;

public class Bootstrap {

    public static void addJar(ClassLoader knot, String jarPath) throws Exception {
        Path path = Paths.get(jarPath);
        URL url = path.toUri().toURL();
        Class<?> cls = knot.getClass();

        // Strategy 1: addURL(URL) on the classloader itself (Fabric ≤0.14 / URLClassLoader)
        try {
            Method m = cls.getDeclaredMethod("addURL", URL.class);
            m.setAccessible(true);
            m.invoke(knot, url);
            System.out.println("[localclient] JAR added via addURL");
            return;
        } catch (NoSuchMethodException ignored) {}

        // Strategy 2: delegate field → KnotClassDelegate method variants
        Field delegateField = findField(cls, "delegate");
        if (delegateField != null) {
            delegateField.setAccessible(true);
            Object delegate = delegateField.get(knot);
            if (delegate != null) {
                Class<?> dc = delegate.getClass();

                try {
                    Method m = dc.getDeclaredMethod("addCodeSource", URL[].class);
                    m.setAccessible(true);
                    m.invoke(delegate, (Object) new URL[]{url});
                    System.out.println("[localclient] JAR added via delegate.addCodeSource(URL[])");
                    return;
                } catch (NoSuchMethodException ignored) {}

                try {
                    Method m = dc.getDeclaredMethod("addCodeSource", Path.class);
                    m.setAccessible(true);
                    m.invoke(delegate, path);
                    System.out.println("[localclient] JAR added via delegate.addCodeSource(Path)");
                    return;
                } catch (NoSuchMethodException ignored) {}

                try {
                    Method m = dc.getDeclaredMethod("addPath", Path.class);
                    m.setAccessible(true);
                    m.invoke(delegate, path);
                    System.out.println("[localclient] JAR added via delegate.addPath");
                    return;
                } catch (NoSuchMethodException ignored) {}

                try {
                    Method m = dc.getDeclaredMethod("addUrl", URL.class);
                    m.setAccessible(true);
                    m.invoke(delegate, url);
                    System.out.println("[localclient] JAR added via delegate.addUrl");
                    return;
                } catch (NoSuchMethodException ignored) {}
            }
        }

        // Strategy 3: URLClassLoader.addURL via superclass reflection
        try {
            Method m = java.net.URLClassLoader.class.getDeclaredMethod("addURL", URL.class);
            m.setAccessible(true);
            m.invoke(knot, url);
            System.out.println("[localclient] JAR added via URLClassLoader.addURL");
            return;
        } catch (Exception ignored) {}

        throw new RuntimeException("No strategy worked for " + cls.getName()
                + " (super: " + cls.getSuperclass().getName() + ")");
    }

    public static void start(ClassLoader knot) {
        try {
            Class<?> bridgeClass = knot.loadClass("local.Bridge");
            Object bridge = bridgeClass.getDeclaredConstructor().newInstance();
            bridgeClass.getMethod("onInitializeClient").invoke(bridge);
            System.out.println("[localclient] Bootstrap: event callbacks registered");
        } catch (Exception e) {
            System.err.println("[localclient] Bootstrap.start failed: " + e);
            e.printStackTrace();
        }
    }

    private static Field findField(Class<?> cls, String name) {
        while (cls != null && cls != Object.class) {
            try { return cls.getDeclaredField(name); }
            catch (NoSuchFieldException ignored) { cls = cls.getSuperclass(); }
        }
        return null;
    }
}
