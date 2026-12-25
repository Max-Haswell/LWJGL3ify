package me.eigenraven.lwjgl3ify;

import java.lang.reflect.Field;
import java.util.HashMap;

import net.minecraft.launchwrapper.Launch;

import me.eigenraven.lwjgl3ify.rfb.StartupProfiler;

public class CommonProxy {

    public void registerEventHandler() {}

    @SuppressWarnings("unchecked")
    public void runCompatHooks() {
        final long startNanos = StartupProfiler.now();
        // Fix crash with OpenComputers/COFHCore due to a class extending OpenALException
        // Avoid triggering ClassNotFoundException + stack trace allocation when CoFHCore is not installed
        if (Launch.classLoader != null
            && Launch.classLoader.getResource("cofh/asm/CoFHAccessTransformer.class") != null) {
            try {
                Class<?> cofhATTransformer = Class.forName("cofh.asm.CoFHAccessTransformer");
                Field superClassesField = cofhATTransformer.getDeclaredField("superClasses");
                HashMap<String, String> superClasses;
                try {
                    superClassesField.setAccessible(true);
                    superClasses = (HashMap<String, String>) superClassesField.get(null);
                } catch (RuntimeException accessDenied) {
                    superClasses = UnsafeHacks.getField(superClassesField, null);
                }
                if (superClasses != null) {
                    superClasses.put("org/lwjgl/openal/OpenALException", "java/lang/RuntimeException");
                    superClasses.put("org/lwjglx/openal/OpenALException", "java/lang/RuntimeException");
                    Lwjgl3ify.LOG.info("Installed CoFH AT compatibility");
                }
            } catch (ReflectiveOperationException | RuntimeException e) {
                // ignore - cofh not present or inaccessible
            }
        }
        StartupProfiler.record("CommonProxy.runCompatHooks", startNanos);
    }
}
