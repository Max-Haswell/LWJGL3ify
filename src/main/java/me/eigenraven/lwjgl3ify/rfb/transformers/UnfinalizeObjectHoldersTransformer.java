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

    private final static Set<String> OBJECT_HOLDERS = Set.of(
        "Lcpw/mods/fml/common/registry/GameRegistry$ObjectHolder;",
        "Lcpw/mods/fml/common/registry/GameRegistry$ItemStackHolder;",
        "Lcpw/mods/fml/common/registry/GameRegistry/ObjectHolder;",
        "Lcpw/mods/fml/common/registry/GameRegistry/ItemStackHolder;");

    private final static BytePatternMatcher holderMatcher = new BytePatternMatcher(
        OBJECT_HOLDERS.toArray(new String[0]),
        BytePatternMatcher.Mode.Equals);

    @Pattern("[a-z0-9-]+")
    @Override
    public @NotNull String id() {
        return "unfinalize-object-holders";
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

        final ClassHeaderMetadata metadata = classNode.getOriginalMetadata();
        if (metadata == null) {
            return false;
        }
        final int[] utf8Offsets = metadata.constantPoolUtf8EntryOffsets;
        if (utf8Offsets == null || utf8Offsets.length == 0) {
            return false;
        }
        return metadata.matchesBytes(classNode.getOriginalBytes(), holderMatcher);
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

        final String wasFinalDesc = Type.getDescriptor(WasFinalObjectHolder.class);
        for (int i = 0; i < node.fields.size(); i++) {
            final FieldNode field = node.fields.get(i);
            final boolean isObjectHolder = isClassObjectHolder || isObjectHolder(field.visibleAnnotations);
            final boolean isFinal = (field.access & Opcodes.ACC_FINAL) != 0;
            if (isObjectHolder && isFinal) {
                if (field.visibleAnnotations == null) {
                    field.visibleAnnotations = new ArrayList<>(1);
                }
                boolean alreadyAnnotated = false;
                for (int a = 0; a < field.visibleAnnotations.size(); a++) {
                    if (wasFinalDesc.equals(field.visibleAnnotations.get(a).desc)) {
                        alreadyAnnotated = true;
                        break;
                    }
                }
                if (!alreadyAnnotated) {
                    field.visibleAnnotations.add(new AnnotationNode(wasFinalDesc));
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
