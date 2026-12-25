package me.eigenraven.lwjgl3ify.rfb.transformers;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.jar.Manifest;

import org.intellij.lang.annotations.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;

import com.gtnewhorizons.retrofuturabootstrap.api.BytePatternMatcher;
import com.gtnewhorizons.retrofuturabootstrap.api.ClassHeaderMetadata;
import com.gtnewhorizons.retrofuturabootstrap.api.ClassNodeHandle;
import com.gtnewhorizons.retrofuturabootstrap.api.ExtensibleClassLoader;
import com.gtnewhorizons.retrofuturabootstrap.api.RfbClassTransformer;

import me.eigenraven.lwjgl3ify.WasFinalObjectHolder;
import me.eigenraven.lwjgl3ify.core.Lwjgl3ifyCoremod;

public class UnfinalizeObjectHoldersTransformer implements RfbClassTransformer {

    private static final String[] OBJECT_HOLDER_DESCS = new String[] {
        "Lcpw/mods/fml/common/registry/GameRegistry$ObjectHolder;",
        "Lcpw/mods/fml/common/registry/GameRegistry$ItemStackHolder;",
        "Lcpw/mods/fml/common/registry/GameRegistry/ObjectHolder;",
        "Lcpw/mods/fml/common/registry/GameRegistry/ItemStackHolder;",
    };

    private static final Set<String> OBJECT_HOLDERS = Set.of(OBJECT_HOLDER_DESCS);

    private static final BytePatternMatcher holderMatcher = new BytePatternMatcher(
        OBJECT_HOLDER_DESCS,
        BytePatternMatcher.Mode.Equals);

    private static final int MIN_HOLDER_DESC_LEN;
    private static final int MAX_HOLDER_DESC_LEN;
    private static final String WAS_FINAL_DESC = Type.getDescriptor(WasFinalObjectHolder.class);

    private static final String[] FAST_SKIP_PREFIXES = new String[] { "java.", "sun.", "jdk.", "javax.swing.", "javax.imageio.",
        "javax.sound.", "javax.crypto.", "javax.net.", "javax.naming.", "javax.sql.", "org.objectweb.asm.",
        "org.apache.logging.log4j.", "com.google.gson.", "com.google.common.", "org.spongepowered.asm.",
        "it.unimi.dsi.fastutil.", "gnu.trove.", "org.joml.", "org.yaml.snakeyaml.", "org.checkerframework.",
        "org.slf4j." };

    static {
        int minLen = Integer.MAX_VALUE;
        int maxLen = 0;
        for (String desc : OBJECT_HOLDER_DESCS) {
            final int len = desc.length();
            if (len < minLen) minLen = len;
            if (len > maxLen) maxLen = len;
        }
        MIN_HOLDER_DESC_LEN = minLen;
        MAX_HOLDER_DESC_LEN = maxLen;
    }

    @Pattern("[a-z0-9-]+")
    @Override
    public @NotNull String id() {
        return "unfinalize-object-holders";
    }

    private static boolean isFastSkippedClass(String className) {
        if (className == null || className.isEmpty()) {
            return true;
        }
        final char first = className.charAt(0);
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

    @Override
    public boolean shouldTransformClass(@NotNull ExtensibleClassLoader classLoader,
        @NotNull RfbClassTransformer.Context context, @Nullable Manifest manifest, @NotNull String className,
        @NotNull ClassNodeHandle classNode) {
        if (!classNode.isPresent() || context == RfbClassTransformer.Context.LCL_NO_TRANSFORMS) {
            return false;
        }
        if (className.startsWith("net.minecraft.init.")
            && ("net.minecraft.init.Blocks".equals(className) || "net.minecraft.init.Items".equals(className))) {
            return true;
        }
        if (isFastSkippedClass(className)) {
            return false;
        }

        final ClassHeaderMetadata metadata = classNode.getOriginalMetadata();
        if (metadata == null) {
            return false;
        }
        final int[] utf8Offsets = metadata.constantPoolUtf8EntryOffsets;
        final byte[] classBytes = classNode.getOriginalBytes();
        if (utf8Offsets == null || utf8Offsets.length == 0 || classBytes == null) {
            return false;
        }
        for (int i = 0; i < utf8Offsets.length; i++) {
            final int offset = utf8Offsets[i];
            final int b1 = classBytes[offset + 1] & 0xFF;
            final int b2 = classBytes[offset + 2] & 0xFF;
            final int length = (b1 << 8) | b2;
            if (length < MIN_HOLDER_DESC_LEN || length > MAX_HOLDER_DESC_LEN) {
                continue;
            }
            final int start = offset + 3;
            if (classBytes[start] == 'L' && classBytes[start + 1] == 'c'
                && classBytes[start + 2] == 'p'
                && holderMatcher.matches(classBytes, start, length)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean transformClassIfNeeded(@NotNull ExtensibleClassLoader classLoader,
        @NotNull RfbClassTransformer.Context context, @Nullable Manifest manifest, @NotNull String name,
        @NotNull ClassNodeHandle classNodeHandle) {
        final ClassNode node = classNodeHandle.getNode();
        if (node == null || node.fields == null || node.fields.isEmpty()) {
            return false;
        }

        final boolean isClassObjectHolder = name.startsWith("net.minecraft.init.")
            && ("net.minecraft.init.Blocks".equals(name) || "net.minecraft.init.Items".equals(name))
            || isObjectHolder(node.visibleAnnotations);
        int fieldsModified = 0;

        for (int i = 0; i < node.fields.size(); i++) {
            final FieldNode field = node.fields.get(i);
            final boolean isFinal = (field.access & Opcodes.ACC_FINAL) != 0;
            if (!isFinal) {
                continue;
            }
            final boolean isObjectHolder = isClassObjectHolder || isObjectHolder(field.visibleAnnotations);
            if (isObjectHolder) {
                if (field.visibleAnnotations == null) {
                    field.visibleAnnotations = new ArrayList<>(1);
                }
                boolean alreadyAnnotated = false;
                for (int a = 0; a < field.visibleAnnotations.size(); a++) {
                    if (WAS_FINAL_DESC.equals(field.visibleAnnotations.get(a).desc)) {
                        alreadyAnnotated = true;
                        break;
                    }
                }
                if (!alreadyAnnotated) {
                    field.visibleAnnotations.add(new AnnotationNode(WAS_FINAL_DESC));
                }
                field.access = field.access & (~Opcodes.ACC_FINAL);
                fieldsModified++;
            }
        }

        if (fieldsModified > 0) {
            Lwjgl3ifyCoremod.LOGGER.debug("Unfinalized {} Holder fields in {}", fieldsModified, name);
            return true;
        }
        return false;
    }

    private static boolean isObjectHolder(List<AnnotationNode> annotations) {
        if (annotations == null || annotations.isEmpty()) {
            return false;
        }
        for (int i = 0; i < annotations.size(); i++) {
            if (OBJECT_HOLDERS.contains(annotations.get(i).desc)) {
                return true;
            }
        }
        return false;
    }
}
