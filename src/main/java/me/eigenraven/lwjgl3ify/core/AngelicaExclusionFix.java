package me.eigenraven.lwjgl3ify.core;

import java.lang.reflect.Field;
import java.util.Set;

import net.minecraft.launchwrapper.LaunchClassLoader;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Angelica's AngelicaClientTweaker registers a transformer exclusion for its GLStateManager class. A launch
 * transformer exclusion applies to every transformer, so LwjglRedirectTransformer never sees that class and its
 * org/lwjgl/ references stay unmapped. GLStateManager is not Lwjgl3ify-Aware, so it must be redirected like any
 * other mod class. Angelica's own GL redirector still skips its package through its core exclusions, so only this
 * single entry is removed.
 */
final class AngelicaExclusionFix {

    static final String GL_STATE_MANAGER = "com.gtnewhorizons.angelica.glsm.GLStateManager";

    private static final Logger LOG = LogManager.getLogger("lwjgl3ify");

    private AngelicaExclusionFix() {}

    static void narrowGlStateManagerExclusion(LaunchClassLoader loader) {
        try {
            final Field field = LaunchClassLoader.class.getDeclaredField("transformerExceptions");
            field.setAccessible(true);
            @SuppressWarnings("unchecked")
            final Set<String> exceptions = (Set<String>) field.get(loader);
            if (exceptions != null && exceptions.remove(GL_STATE_MANAGER)) {
                LOG.info("Removed Angelica transformer exclusion for {} so lwjgl3ify can redirect its LWJGL calls",
                    GL_STATE_MANAGER);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.warn("Failed to narrow Angelica transformer exclusion for " + GL_STATE_MANAGER, e);
        }
    }
}
