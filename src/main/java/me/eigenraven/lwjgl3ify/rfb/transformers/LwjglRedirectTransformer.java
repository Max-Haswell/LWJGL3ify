package me.eigenraven.lwjgl3ify.rfb.transformers;

import java.util.Arrays;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.stream.Stream;

import net.minecraft.launchwrapper.LaunchClassLoader;

import org.intellij.lang.annotations.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.tree.ClassNode;

import com.gtnewhorizons.retrofuturabootstrap.api.BytePatternMatcher;
import com.gtnewhorizons.retrofuturabootstrap.api.ClassHeaderMetadata;
import com.gtnewhorizons.retrofuturabootstrap.api.ClassNodeHandle;
import com.gtnewhorizons.retrofuturabootstrap.api.ExtensibleClassLoader;
import com.gtnewhorizons.retrofuturabootstrap.api.RfbClassTransformer;

import me.eigenraven.lwjgl3ify.api.Lwjgl3Aware;
import me.eigenraven.lwjgl3ify.core.Lwjgl3ifyCoremod;

public class LwjglRedirectTransformer extends Remapper implements RfbClassTransformer {

    /** Attribute to set to "true" on a JAR to skip class transforms from this transformer entirely */
    public static final Attributes.Name MANIFEST_SAFE_ATTRIBUTE = new Attributes.Name("Lwjgl3ify-Aware");

    private static final String[] fromPrefixes = new String[] { "org/lwjgl/", "javax/xml/bind/", "java/util/jar/Pack200",
        "jdk/nashorn/", "javax/script/ScriptEngineManager", "com/mumfrey/liteloader/launch/ClassPathUtilities",
        "javax/activity/InvalidActivityException" };
    private static final String[] toPrefixes = new String[] { "org/lwjglx/", "jakarta/xml/bind/",
        "me/eigenraven/lwjgl3ify/redirects/Pack200", "org/openjdk/nashorn/",
        "me/eigenraven/lwjgl3ify/redirects/ScriptEngineManager",
        "me/eigenraven/lwjgl3ify/redirects/LiteLoaderClassPathUtilities",
        "me/eigenraven/lwjgl3ify/redirects/InvalidActivityException" };

    private final BytePatternMatcher deprecatedClassMatcher = new BytePatternMatcher(
        fromPrefixes,
        BytePatternMatcher.Mode.Contains);
    private final String[] excludedPackages;

    /** Pure JDK / standard library / framework prefixes that never reference redirected LWJGL2 / JAXB / Nashorn / LiteLoader types. */
    private static final String[] FAST_SKIP_PREFIXES = new String[] { "java.", "sun.", "jdk.",
        "javax.swing.", "javax.imageio.", "javax.sound.", "javax.crypto.", "javax.net.", "javax.naming.", "javax.sql.",
        "org.objectweb.asm.", "org.apache.logging.log4j.", "com.google.gson.", "com.google.common.",
        "com.google.errorprone.", "com.google.j2objc.", "com.ibm.icu.", "org.spongepowered.asm.",
        "org.apache.commons.", "it.unimi.dsi.fastutil.", "gnu.trove.", "org.jetbrains.", "org.slf4j.",
        "org.checkerframework.", "org.joml.", "org.yaml.snakeyaml.", "org.hotswap.agent." };

    private static final int MIN_PATTERN_LEN;
    /**
     * First byte of a JVM constant pool UTF-8 entry that can possibly hold an internal class name, type descriptor,
     * or generic signature referencing one of {@link #fromPrefixes}. Avoids scanning method/field names and short
     * descriptors across tens of thousands of classes in large modpacks.
     */
    private static final boolean[] ALLOWED_UTF8_FIRST_BYTE = new boolean[256];

    static {
        int minLen = Integer.MAX_VALUE;
        for (String p : new String[] { "org/lwjgl/", "javax/xml/bind/", "java/util/jar/Pack200", "jdk/nashorn/",
            "javax/script/ScriptEngineManager", "com/mumfrey/liteloader/launch/ClassPathUtilities",
            "javax/activity/InvalidActivityException" }) {
            if (p.length() < minLen) {
                minLen = p.length();
            }
        }
        MIN_PATTERN_LEN = minLen;
        ALLOWED_UTF8_FIRST_BYTE['o'] = true; // org/lwjgl/...
        ALLOWED_UTF8_FIRST_BYTE['j'] = true; // javax/..., java/..., jdk/...
        ALLOWED_UTF8_FIRST_BYTE['c'] = true; // com/mumfrey/...
        ALLOWED_UTF8_FIRST_BYTE['L'] = true; // Lorg/lwjgl/...; descriptors / signatures
        ALLOWED_UTF8_FIRST_BYTE['('] = true; // (Lorg/lwjgl/...;)V method descriptors
        ALLOWED_UTF8_FIRST_BYTE['['] = true; // [Lorg/lwjgl/...; array descriptors
        ALLOWED_UTF8_FIRST_BYTE['<'] = true; // <T:Lorg/lwjgl/...;> generic signatures
        ALLOWED_UTF8_FIRST_BYTE['T'] = true; // Type variable signatures
    }

    public LwjglRedirectTransformer() {
        this.excludedPackages = Stream.concat(Arrays.stream(fromPrefixes), Arrays.stream(toPrefixes))
            .map(s -> s.replace('/', '.'))
            .toArray(String[]::new);
    }

    @Override
    public @NotNull String @Nullable [] sortAfter() {
        return new String[] { "*", "mixin:mixin" };
    }

    @Pattern("[a-z0-9-]+")
    @Override
    public @NotNull String id() {
        return "redirect";
    }

    @Override
    public @NotNull String @Nullable [] additionalExclusions() {
        return excludedPackages;
    }

    @Override
    public void onRegistration(@NotNull ExtensibleClassLoader classLoader) {
        if (classLoader instanceof LaunchClassLoader lcl) {
            lcl.addClassLoaderExclusion("me.eigenraven.lwjgl3ify.redirects.");
        }
    }

    private static boolean isFastSkippedClass(String className) {
        if (className == null || className.isEmpty()) {
            return true;
        }
        final int first = className.charAt(0);
        if (first != 'j' && first != 's' && first != 'o' && first != 'c' && first != 'i' && first != 'g') {
            return false;
        }
        for (int i = 0; i < FAST_SKIP_PREFIXES.length; i++) {
            if (className.startsWith(FAST_SKIP_PREFIXES[i])) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesConstantPool(byte[] classBytes, ClassHeaderMetadata metadata) {
        final int[] utf8Offsets = metadata.constantPoolUtf8EntryOffsets;
        if (utf8Offsets == null || utf8Offsets.length == 0 || classBytes == null) {
            return false;
        }
        for (int i = 0; i < utf8Offsets.length; i++) {
            final int offset = utf8Offsets[i];
            final int b1 = classBytes[offset + 1] & 0xFF;
            final int b2 = classBytes[offset + 2] & 0xFF;
            final int length = (b1 << 8) | b2;
            if (length < MIN_PATTERN_LEN) {
                continue;
            }
            final int start = offset + 3;
            final int firstByte = classBytes[start] & 0xFF;
            if (!ALLOWED_UTF8_FIRST_BYTE[firstByte]) {
                continue;
            }
            if (deprecatedClassMatcher.matches(classBytes, start, length)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean shouldTransformClass(@NotNull ExtensibleClassLoader classLoader,
        @NotNull RfbClassTransformer.Context context, @Nullable Manifest manifest, @NotNull String className,
        @NotNull ClassNodeHandle nodeHandle) {
        if (!nodeHandle.isPresent() || context == RfbClassTransformer.Context.LCL_NO_TRANSFORMS) {
            return false;
        }
        if (isFastSkippedClass(className)) {
            return false;
        }
        if (manifest != null) {
            final Attributes mainAttrs = manifest.getMainAttributes();
            if (mainAttrs != null && !mainAttrs.isEmpty()
                && "true".equals(mainAttrs.getValue(MANIFEST_SAFE_ATTRIBUTE))) {
                return false;
            }
        }

        final ClassHeaderMetadata metadata = nodeHandle.getOriginalMetadata();
        return metadata != null && matchesConstantPool(nodeHandle.getOriginalBytes(), metadata);
    }

    @Override
    public boolean transformClassIfNeeded(@NotNull ExtensibleClassLoader classLoader,
        @NotNull RfbClassTransformer.Context context, @Nullable Manifest manifest, @NotNull String className,
        @NotNull ClassNodeHandle nodeHandle) {
        final ClassNode inputNode = nodeHandle.getNode();
        if (inputNode == null) {
            return false;
        }

        final RedirectRemapper remapper = new RedirectRemapper();
        final ClassNode outputNode = new ClassNode(org.objectweb.asm.Opcodes.ASM9);
        final ClassVisitor visitor = new EscapingClassRemapper(outputNode, remapper);

        try {
            inputNode.accept(visitor);
        } catch (Lwjgl3AwareException e) {
            return false;
        } catch (Exception e) {
            Lwjgl3ifyCoremod.LOGGER.warn("Couldn't remap class {}", className, e);
            return false;
        }

        if (remapper.transformed) {
            nodeHandle.setNode(outputNode);
            return true;
        }
        return false;
    }

    @Override
    public String map(String typeName) {
        if (typeName == null || typeName.isEmpty()) {
            return typeName;
        }
        final char first = typeName.charAt(0);
        if (first != 'o' && first != 'j' && first != 'c') {
            return typeName;
        }
        for (int pfx = 0; pfx < fromPrefixes.length; pfx++) {
            if (typeName.startsWith(fromPrefixes[pfx])) {
                return toPrefixes[pfx] + typeName.substring(fromPrefixes[pfx].length());
            }
        }

        return typeName;
    }

    private final class RedirectRemapper extends Remapper {

        boolean transformed = false;

        @Override
        public String map(String typeName) {
            if (typeName == null || typeName.isEmpty()) {
                return typeName;
            }
            final char first = typeName.charAt(0);
            if (first != 'o' && first != 'j' && first != 'c') {
                return typeName;
            }
            for (int pfx = 0; pfx < fromPrefixes.length; pfx++) {
                if (typeName.startsWith(fromPrefixes[pfx])) {
                    transformed = true;
                    return toPrefixes[pfx] + typeName.substring(fromPrefixes[pfx].length());
                }
            }
            return typeName;
        }
    }

    public static class Lwjgl3AwareException extends RuntimeException {

        Lwjgl3AwareException() {
            super(null, null, false, false);
        }
    }

    public class EscapingClassRemapper extends ClassRemapper {

        public EscapingClassRemapper(ClassVisitor visitor) {
            super(visitor, LwjglRedirectTransformer.this);
        }

        public EscapingClassRemapper(ClassVisitor visitor, Remapper remapper) {
            super(visitor, remapper);
        }

        @Override
        public AnnotationVisitor visitAnnotation(String desc, boolean visible) {
            if (desc.equals(Type.getDescriptor(Lwjgl3Aware.class))) {
                throw new Lwjgl3AwareException();
            }
            return super.visitAnnotation(desc, visible);
        }
    }
}
