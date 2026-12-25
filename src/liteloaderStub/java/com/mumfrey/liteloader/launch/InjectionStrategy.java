package com.mumfrey.liteloader.launch;

/**
 * Compile-only stub for LiteLoader's {@code InjectionStrategy} type.
 * <p>
 * LiteLoader's upstream download host ({@code dl.liteloader.com}) has been returning HTTP 500 since Dec 2026. This
 * compile-only source set allows {@code LiteLoaderClassPathUtilities} to compile with the exact JVM method descriptor
 * {@code (Ljava/net/URLClassLoader;Ljava/net/URL;Lcom/mumfrey/liteloader/launch/InjectionStrategy;)V} without
 * packaging this stub class into the released mod jar (avoiding any conflict when real LiteLoader is present at
 * runtime).
 */
public class InjectionStrategy {
    public enum InjectionPosition {
        Bottom,
        Base,
        Top,
        Above
    }
}
