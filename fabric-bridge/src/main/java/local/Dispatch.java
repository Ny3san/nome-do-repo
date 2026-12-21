package local;

public final class Dispatch {
    public static volatile boolean active;
    public static int abi() { return 5; }
    public static native int[] overlay();
    public static native int tick(boolean world, int fps, long generation, boolean focused, boolean paused, boolean screen, int flags);
    public static native boolean frame(int w,int h,double x,double y,boolean down,boolean visible);
    public static native void input(int code);
    public static native void stop();
    public static native boolean uiReady();
}
