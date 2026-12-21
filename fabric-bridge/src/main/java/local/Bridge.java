package local;

/**
 * Entry point injected into the vanilla Window frame-update method by the
 * native ASM transformer. All UI/input handling lives in client-native.dll.
 */
public final class Bridge {
    private Bridge() {}

    public static void draw() {
        if (!Dispatch.active) return;
        try {
            if (Dispatch.present()) {
                Dispatch.stop();
            }
        } catch (Throwable error) {
            RuntimeLog.log("NATIVE_ERROR", 1, "present=" + error);
            error.printStackTrace();
        }
    }
}
