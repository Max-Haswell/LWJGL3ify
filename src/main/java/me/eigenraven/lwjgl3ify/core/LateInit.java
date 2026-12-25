package me.eigenraven.lwjgl3ify.core;

import org.lwjglx.Sys;

import cpw.mods.fml.relauncher.FMLLaunchHandler;
import me.eigenraven.lwjgl3ify.rfb.StartupProfiler;

public class LateInit {

    public static void lateConstruct() {
        final long startNanos = StartupProfiler.now();
        if (FMLLaunchHandler.side() != null && FMLLaunchHandler.side().isClient()) {
            Sys.initialize();
        }
        StartupProfiler.record("LateInit.lateConstruct", startNanos);
    }
}
