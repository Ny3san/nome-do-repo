package local;

/**
 * ABI 5 contract between the standalone bridge JAR and client-native.dll.
 * No Fabric Loader / Fabric API classes are referenced here.
 */
public final class Dispatch {
    private Dispatch() {}

    public static volatile boolean active;

    /** Must stay in sync with the native DLL (compatibility.json "abi"). */
    public static int abi() {
        return 5;
    }

    /**
     * Called on Minecraft's render thread from the Window frame hook.
     * The native side auto-opens the ImGui panel, polls Right Shift / Esc,
     * ticks the module runtime and draws the overlay. Returns true when the
     * panel "Stop runtime" button was pressed.
     */
    public static native boolean present();

    /** Disables the runtime, restores state and releases the ImGui context. */
    public static native void stop();
}
