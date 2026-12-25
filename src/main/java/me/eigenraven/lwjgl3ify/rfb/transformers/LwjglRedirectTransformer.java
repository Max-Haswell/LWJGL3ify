package me.eigenraven.lwjgl3ify.rfb.transformers;

import java.nio.charset.StandardCharsets;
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

    private static final String LWJGL3_AWARE_DESC = Type.getDescriptor(Lwjgl3Aware.class);

    private static final byte[] PFX_ORG_LWJGL = "org/lwjgl/".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PFX_JAVAX_XML_BIND = "javax/xml/bind/".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PFX_JAVA_PACK200 = "java/util/jar/Pack200".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PFX_JDK_NASHORN = "jdk/nashorn/".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PFX_JAVAX_SCRIPT_SEM = "javax/script/ScriptEngineManager".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PFX_COM_MUMFREY = "com/mumfrey/liteloader/launch/ClassPathUtilities"
        .getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PFX_JAVAX_ACTIVITY = "javax/activity/InvalidActivityException"
        .getBytes(StandardCharsets.US_ASCII);

    private final String[] excludedPackages;

    private static final int MIN_PATTERN_LEN;
    /**
     * First byte of a JVM constant pool UTF-8 entry that can possibly hold an internal class name, type descriptor,
     * or generic signature referencing one of {@link #fromPrefixes}. Avoids scanning method/field names and short
     * descriptors across tens of thousands of classes in large modpacks.
     */
    private static final boolean[] ALLOWED_UTF8_FIRST_BYTE = new boolean[256];

    static {
        int minLen = Integer.MAX_VALUE;
        for (String p : fromPrefixes) {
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
        if (className == null || className.length() < 5) {
            return true;
        }
        final char c0 = className.charAt(0);
        final char c1 = className.charAt(1);
        switch ((c0 << 8) | c1) {
            case ('j' << 8) | 'a':
                if (className.startsWith("java.") || className.startsWith("jakarta.xml.bind.")) {
                    return true;
                }
                if (!className.startsWith("javax.")) {
                    return false;
                }
                return className.startsWith("javax.swing.") || className.startsWith("javax.imageio.")
                    || className.startsWith("javax.sound.") || className.startsWith("javax.crypto.")
                    || className.startsWith("javax.net.") || className.startsWith("javax.naming.")
                    || className.startsWith("javax.sql.") || className.startsWith("javax.accessibility.")
                    || className.startsWith("javax.annotation.") || className.startsWith("javax.lang.")
                    || className.startsWith("javax.management.") || className.startsWith("javax.print.")
                    || className.startsWith("javax.rmi.") || className.startsWith("javax.security.")
                    || className.startsWith("javax.tools.") || className.startsWith("javax.transaction.")
                    || className.startsWith("javax.xml.parsers.") || className.startsWith("javax.xml.transform.")
                    || className.startsWith("javax.xml.xpath.") || className.startsWith("javax.xml.stream.");
            case ('j' << 8) | 'd':
                return className.startsWith("jdk.");
            case ('s' << 8) | 'u':
                return className.startsWith("sun.");
            case ('o' << 8) | 'r':
                if (className.startsWith("org.lwjgl.") || className.startsWith("org.lwjglx.")
                    || className.startsWith("org.slf4j.") || className.startsWith("org.joml.")
                    || className.startsWith("org.jetbrains.")) {
                    return true;
                }
                if (className.startsWith("org.apache.")) {
                    return className.startsWith("org.apache.logging.log4j.") || className.startsWith("org.apache.commons.")
                        || className.startsWith("org.apache.http.") || className.startsWith("org.apache.maven.");
                }
                return className.startsWith("org.objectweb.asm.") || className.startsWith("org.spongepowered.asm.")
                    || className.startsWith("org.checkerframework.") || className.startsWith("org.yaml.snakeyaml.")
                    || className.startsWith("org.hotswap.agent.") || className.startsWith("org.openjdk.nashorn.");
            case ('c' << 8) | 'o':
                if (className.startsWith("com.google.")) {
                    return className.startsWith("com.google.gson.") || className.startsWith("com.google.common.")
                        || className.startsWith("com.google.errorprone.") || className.startsWith("com.google.j2objc.");
                }
                if (className.startsWith("com.sun.")) {
                    return className.startsWith("com.sun.imageio.") || className.startsWith("com.sun.java.")
                        || className.startsWith("com.sun.management.") || className.startsWith("com.sun.crypto.")
                        || className.startsWith("com.sun.nio.");
                }
                return className.startsWith("com.ibm.icu.") || className.startsWith("com.fasterxml.jackson.");
            case ('i' << 8) | 't':
                return className.startsWith("it.unimi.dsi.fastutil.");
            case ('g' << 8) | 'n':
                return className.startsWith("gnu.trove.");
            case ('o' << 8) | 's':
                return className.startsWith("oshi.");
            default:
                return false;
        }
    }

    private static boolean matchesExact(byte[] bytes, int pos, int endPos, byte[] pattern) {
        final int len = pattern.length;
        if (pos + len > endPos) {
            return false;
        }
        for (int i = 0; i < len; i++) {
            if (bytes[pos + i] != pattern[i]) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesRedirectAt(byte[] bytes, int pos, int endPos) {
        final byte b0 = bytes[pos];
        if (b0 == 'o') {
            return bytes[pos + 1] == 'r' && bytes[pos + 2] == 'g' && matchesExact(bytes, pos, endPos, PFX_ORG_LWJGL);
        }
        if (b0 == 'j') {
            final byte b1 = bytes[pos + 1];
            if (b1 == 'd') {
                return matchesExact(bytes, pos, endPos, PFX_JDK_NASHORN);
            }
            if (b1 == 'a' && pos + 7 <= endPos && bytes[pos + 2] == 'v' && bytes[pos + 3] == 'a') {
                final byte b4 = bytes[pos + 4];
                if (b4 == '/') {
                    return matchesExact(bytes, pos, endPos, PFX_JAVA_PACK200);
                }
                if (b4 == 'x' && bytes[pos + 5] == '/') {
                    final byte b6 = bytes[pos + 6];
                    if (b6 == 'x') {
                        return matchesExact(bytes, pos, endPos, PFX_JAVAX_XML_BIND);
                    }
                    if (b6 == 's') {
                        return matchesExact(bytes, pos, endPos, PFX_JAVAX_SCRIPT_SEM);
                    }
                    if (b6 == 'a') {
                        return matchesExact(bytes, pos, endPos, PFX_JAVAX_ACTIVITY);
                    }
                }
            }
            return false;
        }
        if (b0 == 'c') {
            return pos + 5 <= endPos && bytes[pos + 1] == 'o' && bytes[pos + 2] == 'm' && bytes[pos + 3] == '/'
                && bytes[pos + 4] == 'm' && matchesExact(bytes, pos, endPos, PFX_COM_MUMFREY);
        }
        return false;
    }

    private static boolean matchesConstantPool(byte[] classBytes, ClassHeaderMetadata metadata) {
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
            final int endPos = start + length;
            if (firstByte == 'o' || firstByte == 'j' || firstByte == 'c') {
                if (matchesRedirectAt(classBytes, start, endPos)) {
                    return true;
                }
            } else {
                final int endLimit = endPos - MIN_PATTERN_LEN;
                for (int p = start; p <= endLimit; p++) {
                    if (matchesRedirectAt(classBytes, p, endPos)) {
                        return true;
                    }
                }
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
            if (LWJGL3_AWARE_DESC.equals(desc)) {
                throw new Lwjgl3AwareException();
            }
            return super.visitAnnotation(desc, visible);
        }
    }
}
