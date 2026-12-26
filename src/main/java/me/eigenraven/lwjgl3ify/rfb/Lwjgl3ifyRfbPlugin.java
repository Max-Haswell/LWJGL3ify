package me.eigenraven.lwjgl3ify.rfb;

import java.awt.GraphicsEnvironment;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.JOptionPane;

import net.minecraft.launchwrapper.Launch;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.gtnewhorizons.retrofuturabootstrap.api.PluginContext;
import com.gtnewhorizons.retrofuturabootstrap.api.RfbClassTransformer;
import com.gtnewhorizons.retrofuturabootstrap.api.RfbPlugin;

import me.eigenraven.lwjgl3ify.rfb.transformers.ExtensibleEnumTransformer;
import me.eigenraven.lwjgl3ify.rfb.transformers.ForgePatchTransformer;
import me.eigenraven.lwjgl3ify.rfb.transformers.LwjglRedirectTransformer;
import me.eigenraven.lwjgl3ify.rfb.transformers.UnfinalizeObjectHoldersTransformer;

public class Lwjgl3ifyRfbPlugin implements RfbPlugin {

    private static final Pattern LEADING_VERSION_PATTERN = Pattern.compile("^(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?");

    @Override
    public void onConstruction(@NotNull PluginContext ctx) {
        final long startNanos = StartupProfiler.now();
        final String pendingArgFile = System.getProperty("lwjgl3ify.relaunchArgFile");
        if (pendingArgFile != null && !pendingArgFile.isEmpty()) {
            System.clearProperty("lwjgl3ify.relaunchArgFile");
            try {
                Files.deleteIfExists(Paths.get(pendingArgFile));
            } catch (Throwable t) {
                System.err.println("[lwjgl3ify] Could not delete the relaunch argument file: " + t);
            }
        }
        Launch.classLoader.addClassLoaderExclusion("me.eigenraven.lwjgl3ify.rfb.EarlyConfig");
        Launch.blackboard.put("lwjgl3ify:rfb-booted", Boolean.TRUE);
        Launch.blackboard.put("lwjgl3ify:major-version", 3);
        try {
            @SuppressWarnings("unchecked")
            final Class<EarlyConfig> earlyConfig = (Class<EarlyConfig>) Class
                .forName("me.eigenraven.lwjgl3ify.rfb.EarlyConfig");
            MethodHandles.lookup()
                .findStatic(earlyConfig, "load", MethodType.methodType(void.class))
                .invokeExact();
        } catch (Throwable e) {
            if (e instanceof RuntimeException) {
                throw (RuntimeException) e;
            }
            if (e instanceof Error) {
                throw (Error) e;
            }
            throw new RuntimeException(e);
        }
        verifyJavaVersion();
        detectFalseTweaks();
        Launch.classLoader.addClassLoaderExclusion("org.openjdk.nashorn");
        Launch.classLoader.addClassLoaderExclusion("jakarta.xml.bind.");
        Launch.classLoader.addClassLoaderExclusion("org.glassfish.jaxb.");
        Launch.classLoader.addClassLoaderExclusion("com.sun.istack.");
        Launch.classLoader.addTransformerExclusion("org.lwjgl.");
        Launch.classLoader.addTransformerExclusion("org.lwjglx.");
        Launch.classLoader.addTransformerExclusion("me.eigenraven.lwjgl3ify.rfb.");
        Launch.classLoader.addTransformerExclusion("me.eigenraven.lwjgl3ify.relauncher.");
        Launch.classLoader.addTransformerExclusion("me.eigenraven.lwjgl3ify.mixins.");
        Launch.classLoader.addTransformerExclusion("me.eigenraven.lwjgl3ify.textures.");
        Launch.classLoader.addTransformerExclusion("me.eigenraven.lwjgl3ify.api.");
        Launch.classLoader.addTransformerExclusion("me.eigenraven.lwjgl3ify.core.");
        StartupProfiler.record("RFB onConstruction", startNanos);
    }

    private void detectFalseTweaks() {
        final long startNanos = StartupProfiler.now();
        try {
            if (Launch.classLoader.getResource("com/falsepattern/falsetweaks/asm/CoreLoadingPlugin.class") != null
                || Launch.classLoader.getResource("mixins.falsetweaks.init.json") != null) {
                EarlyConfig.FALSETWEAKS_DETECTED = true;
                System.out.println(
                    "[lwjgl3ify] FalseTweaks detected; automatically disabling STB texture stitching/loading mixins to prevent conflicts.");
            }
        } catch (Throwable t) {
            System.err.println("[lwjgl3ify] FalseTweaks detection failed, continuing without it: " + t);
        }
        StartupProfiler.record("RFB detectFalseTweaks", startNanos);
    }

    @Override
    public @NotNull RfbClassTransformer @Nullable [] makeTransformers() {
        final long startNanos = StartupProfiler.now();
        final RfbClassTransformer[] transformers = new RfbClassTransformer[] { new LwjglRedirectTransformer(),
            new ExtensibleEnumTransformer(), new UnfinalizeObjectHoldersTransformer(), new ForgePatchTransformer() };
        StartupProfiler.record("RFB makeTransformers", startNanos);
        return transformers;
    }

    private static int parseMajorVersion(String versionStr) {
        if (versionStr == null || versionStr.isEmpty()) {
            return -1;
        }
        final Matcher m = LEADING_VERSION_PATTERN.matcher(versionStr.trim());
        if (!m.find()) {
            return -1;
        }
        try {
            final int first = Integer.parseInt(m.group(1));
            if (first == 1 && m.group(2) != null) {
                return Integer.parseInt(m.group(2));
            }
            return first;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static boolean isHeadlessSafe() {
        try {
            return GraphicsEnvironment.isHeadless();
        } catch (Throwable t) {
            return true;
        }
    }

    private static void failJavaVersion(String message, String runtimeVersion) {
        System.err.println("=================================================================");
        System.err.println(message);
        System.err.println("Your Java version is: " + runtimeVersion);
        System.err.println("=================================================================");
        if (!isHeadlessSafe()) {
            try {
                JOptionPane.showMessageDialog(null, message + "\nYour Java version is: " + runtimeVersion,
                    "Java version requirement not met", JOptionPane.ERROR_MESSAGE);
            } catch (Throwable ignored) {
                // Headless / unavailable desktop environment
            }
        }
        System.exit(1);
    }

    private void verifyJavaVersion() {
        if (Boolean.getBoolean("lwjgl3ify.skipjavacheck")) {
            return;
        }
        String runtimeVersionStr = System.getProperty("java.version", "unknown");
        int major = -1;
        try {
            final Class<?> cRuntime = Class.forName("java.lang.Runtime");
            final Class<?> cRuntimeVersion = Class.forName("java.lang.Runtime$Version");
            final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            final MethodHandle mRuntimeVersion = lookup
                .findStatic(cRuntime, "version", MethodType.methodType(cRuntimeVersion));
            final MethodHandle mMajor = lookup.findVirtual(cRuntimeVersion, "major", MethodType.methodType(int.class));
            final Object runtimeVersion = mRuntimeVersion.invoke();
            runtimeVersionStr = String.valueOf(runtimeVersion);
            major = (int) mMajor.invoke(runtimeVersion);

            if (major < 17) {
                failJavaVersion(
                    "lwjgl3ify requires Java 17.0.6 or newer (Java 27 is fully supported for client and server).",
                    runtimeVersionStr);
                return;
            }
            if (major == 17) {
                final MethodHandle mVersionParse = lookup
                    .findStatic(cRuntimeVersion, "parse", MethodType.methodType(cRuntimeVersion, String.class));
                final MethodHandle mVersionCompareTo = lookup.findVirtual(
                    cRuntimeVersion,
                    "compareToIgnoreOptional",
                    MethodType.methodType(int.class, cRuntimeVersion));
                final Object ver17_0_6 = mVersionParse.invoke("17.0.6");
                final int cmpResult = (int) mVersionCompareTo.invoke(runtimeVersion, ver17_0_6);
                if (cmpResult < 0) {
                    failJavaVersion(
                        "Upgrade your Java 17 install to Java 17.0.6 or newer (Java 27 recommended) for lwjgl3ify to work.",
                        runtimeVersionStr);
                    return;
                }
            }
        } catch (Throwable e) {
            final String specVer = System.getProperty("java.specification.version", "");
            major = parseMajorVersion(specVer);
            if (major < 17) {
                failJavaVersion(
                    "lwjgl3ify requires Java 17.0.6 or newer (Java 27 is fully supported for client and server).",
                    runtimeVersionStr);
                return;
            }
        }

        if (major >= 23) {
            try {
                final List<String> inputArgs = ManagementFactory.getRuntimeMXBean().getInputArguments();
                boolean hasUnsafeAllow = false;
                boolean hasFinalMutation = false;
                for (String arg : inputArgs) {
                    final String lower = arg.toLowerCase(Locale.ROOT);
                    if (lower.startsWith("--sun-misc-unsafe-memory-access=allow")) {
                        hasUnsafeAllow = true;
                    }
                    if (lower.startsWith("--enable-final-field-mutation")) {
                        hasFinalMutation = true;
                    }
                }
                if (!hasUnsafeAllow) {
                    System.err.println(
                        "[lwjgl3ify] WARNING: Running on Java "
                            + major
                            + " without --sun-misc-unsafe-memory-access=allow. If the JVM exits on sun.misc.Unsafe access, add this flag.");
                }
                if (major >= 26 && !hasFinalMutation) {
                    System.err.println(
                        "[lwjgl3ify] WARNING: Running on Java "
                            + major
                            + " without --enable-final-field-mutation=ALL-UNNAMED (required by JEP 500 if reflective final field mutation is needed).");
                }
            } catch (Throwable ignored) {
                // Management module may be absent in custom runtimes
            }
        }
    }
}
