package me.eigenraven.lwjgl3ify.rfb;

/**
 * Lightweight, opt-in startup timing helper for profiling lwjgl3ify initialization phases on client and server.
 * Disabled by default (zero allocations / near-zero overhead when disabled).
 * Enable with {@code -Dlwjgl3ify.profileStartup=true} or {@code debug.printStartupTimings=true} in lwjgl3ify.cfg.
 */
public final class StartupProfiler {

    private static volatile boolean enabled = Boolean.getBoolean("lwjgl3ify.profileStartup");
    private static final long JVM_START_NANOS = System.nanoTime();

    private static long pngDecodeCount = 0L;
    private static long pngDecodeTotalNanos = 0L;
    private static long stitchAtlasCount = 0L;
    private static long stitchSpriteCount = 0L;
    private static long stitchTotalNanos = 0L;

    private StartupProfiler() {}

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value || Boolean.getBoolean("lwjgl3ify.profileStartup");
    }

    public static long now() {
        return enabled ? System.nanoTime() : 0L;
    }

    public static void record(String phase, long startNanos) {
        if (!enabled || startNanos == 0L) {
            return;
        }
        final double ms = (System.nanoTime() - startNanos) / 1_000_000.0;
        final double totalMs = (System.nanoTime() - JVM_START_NANOS) / 1_000_000.0;
        System.out.printf("[lwjgl3ify startup] %-34s %8.2f ms  (since boot: %8.2f ms)%n", phase, ms, totalMs);
    }

    public static void recordPngDecode(long elapsedNanos) {
        if (!enabled) {
            return;
        }
        synchronized (StartupProfiler.class) {
            pngDecodeCount++;
            pngDecodeTotalNanos += elapsedNanos;
        }
    }

    public static void recordTextureStitch(int spriteCount, long elapsedNanos) {
        if (!enabled) {
            return;
        }
        synchronized (StartupProfiler.class) {
            stitchAtlasCount++;
            stitchSpriteCount += spriteCount;
            stitchTotalNanos += elapsedNanos;
        }
    }

    public static void printTextureSummary() {
        if (!enabled) {
            return;
        }
        final long decCount;
        final long decNanos;
        final long atlCount;
        final long sprCount;
        final long stNanos;
        synchronized (StartupProfiler.class) {
            decCount = pngDecodeCount;
            decNanos = pngDecodeTotalNanos;
            atlCount = stitchAtlasCount;
            sprCount = stitchSpriteCount;
            stNanos = stitchTotalNanos;
        }
        final double totalMs = (System.nanoTime() - JVM_START_NANOS) / 1_000_000.0;
        if (decCount > 0L) {
            System.out.printf(
                "[lwjgl3ify startup] %-34s count=%d  total=%8.2f ms  (since boot: %8.2f ms)%n",
                "NativeBackedImage PNG decode",
                decCount,
                decNanos / 1_000_000.0,
                totalMs);
        }
        if (atlCount > 0L) {
            System.out.printf(
                "[lwjgl3ify startup] %-34s atlases=%d sprites=%d  total=%8.2f ms  (since boot: %8.2f ms)%n",
                "StbStitcher atlas packing",
                atlCount,
                sprCount,
                stNanos / 1_000_000.0,
                totalMs);
        }
    }
}
