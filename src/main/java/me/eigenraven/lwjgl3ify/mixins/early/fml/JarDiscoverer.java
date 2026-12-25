package me.eigenraven.lwjgl3ify.mixins.early.fml;

import java.util.zip.ZipEntry;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = { cpw.mods.fml.common.discovery.JarDiscoverer.class }, remap = false)
public class JarDiscoverer {

    private static final String SKIP_MARKER = "__MACOSX_ignoreme";

    @Redirect(
        method = {
            "Lcpw/mods/fml/common/discovery/JarDiscoverer;discover(Lcpw/mods/fml/common/discovery/ModCandidate;Lcpw/mods/fml/common/discovery/ASMDataTable;)Ljava/util/List;" },
        at = @At(ordinal = 1, value = "INVOKE", target = "Ljava/util/zip/ZipEntry;getName()Ljava/lang/String;"),
        remap = false,
        require = 1)
    public String getZipEntryName(ZipEntry ze) {
        final String name = ze.getName();
        if (name == null || name.isEmpty()) {
            return name;
        }
        // Fast first-character dispatch avoids 4 substring scans on millions of zip entries in large modpacks
        final char first = name.charAt(0);
        switch (first) {
            case 'm': // module-info.class
                if ("module-info.class".equals(name) || name.endsWith("/module-info.class")) {
                    return SKIP_MARKER;
                }
                break;
            case 'M': // META-INF/versions/
                if (name.startsWith("META-INF/versions/")) {
                    return SKIP_MARKER;
                }
                break;
            case 'o': // org/openjdk/nashorn...
                if (name.startsWith("org/openjdk/nashorn")) {
                    return SKIP_MARKER;
                }
                break;
            case 'j': // jakarta/servlet/...
                if (name.startsWith("jakarta/servlet/")) {
                    return SKIP_MARKER;
                }
                break;
            default:
                break;
        }
        return name;
    }
}
