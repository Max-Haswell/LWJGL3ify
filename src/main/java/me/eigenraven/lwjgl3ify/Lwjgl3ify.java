package me.eigenraven.lwjgl3ify;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Set;

import net.minecraft.launchwrapper.Launch;
import net.minecraft.launchwrapper.LaunchClassLoader;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import me.eigenraven.lwjgl3ify.api.ConfigUtils;
import me.eigenraven.lwjgl3ify.core.Config;
import me.eigenraven.lwjgl3ify.rfb.StartupProfiler;

@Mod(
    modid = "lwjgl3ify",
    name = "Lwjgl3ify",
    version = Tags.VERSION,
    acceptedMinecraftVersions = "[1.7.10]",
    acceptableRemoteVersions = "*",
    guiFactory = "me.eigenraven.lwjgl3ify.client.GuiFactory")
public class Lwjgl3ify {

    public static Logger LOG = LogManager.getLogger("lwjgl3ify");

    @Mod.Instance
    public static Lwjgl3ify INSTANCE;

    @SidedProxy(
        clientSide = "me.eigenraven.lwjgl3ify.client.ClientProxy",
        serverSide = "me.eigenraven.lwjgl3ify.CommonProxy")
    public static CommonProxy PROXY;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        final long startNanos = StartupProfiler.now();
        PROXY.runCompatHooks();
        LOG.info("Lwjgl3ify preInit - Java version {}", System.getProperty("java.specification.version"));

        // Test that ConfigUtils works as expected
        ConfigUtils utils = new ConfigUtils(LOG);
        if (!utils.isLwjgl3ifyLoaded()) {
            throw new IllegalStateException();
        }
        if (!utils.isConfigLoaded()) {
            throw new IllegalStateException();
        }
        if (utils.getExtensibleEnums() != Config.getExtensibleEnums()) {
            throw new IllegalStateException();
        }
        StartupProfiler.record("Lwjgl3ify.preInit", startNanos);
    }

    @Mod.EventHandler
    public void postInit(FMLPostInitializationEvent event) {
        final long startNanos = StartupProfiler.now();
        PROXY.registerEventHandler();
        final LaunchClassLoader loader = Launch.classLoader;
        if (loader == null) {
            return;
        }
        try {
            final Field clExclusionsF = LaunchClassLoader.class.getDeclaredField("classLoaderExceptions");
            final Field tfExclusionsF = LaunchClassLoader.class.getDeclaredField("transformerExceptions");
            Set<String> clExclusions;
            Set<String> tfExclusions;
            try {
                clExclusionsF.setAccessible(true);
                tfExclusionsF.setAccessible(true);
                @SuppressWarnings("unchecked")
                final Set<String> clExTmp = (Set<String>) clExclusionsF.get(loader);
                @SuppressWarnings("unchecked")
                final Set<String> tfExTmp = (Set<String>) tfExclusionsF.get(loader);
                clExclusions = clExTmp;
                tfExclusions = tfExTmp;
            } catch (RuntimeException accessDenied) {
                @SuppressWarnings("unchecked")
                final Set<String> clExTmp = UnsafeHacks.getField(clExclusionsF, loader);
                @SuppressWarnings("unchecked")
                final Set<String> tfExTmp = UnsafeHacks.getField(tfExclusionsF, loader);
                clExclusions = clExTmp;
                tfExclusions = tfExTmp;
            }
            final int clCount = clExclusions != null ? clExclusions.size() : 0;
            final int tfCount = tfExclusions != null ? tfExclusions.size() : 0;
            if (LOG.isDebugEnabled()) {
                if (clExclusions != null) {
                    final ArrayList<String> clExclusionsSorted = new ArrayList<>(clExclusions);
                    clExclusionsSorted.sort(Comparator.nullsFirst(Comparator.naturalOrder()));
                    for (String exclusion : clExclusionsSorted) {
                        LOG.debug("LaunchClassLoader loader exclusion: {}", exclusion);
                    }
                }
                if (tfExclusions != null) {
                    final ArrayList<String> tfExclusionsSorted = new ArrayList<>(tfExclusions);
                    tfExclusionsSorted.sort(Comparator.nullsFirst(Comparator.naturalOrder()));
                    for (String exclusion : tfExclusionsSorted) {
                        LOG.debug("LaunchClassLoader transformer exclusion: {}", exclusion);
                    }
                }
            } else {
                LOG.info("LaunchClassLoader exclusions: {} classloader, {} transformer", clCount, tfCount);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.warn("Failed to inspect LaunchClassLoader exclusions", e);
        }
        StartupProfiler.record("Lwjgl3ify.postInit", startNanos);
    }
}
