package me.eigenraven.lwjgl3ify.rfb.transformers;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.Manifest;

import org.apache.commons.lang3.ArrayUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.intellij.lang.annotations.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.InstructionAdapter;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import com.gtnewhorizons.retrofuturabootstrap.api.ClassHeaderMetadata;
import com.gtnewhorizons.retrofuturabootstrap.api.ClassNodeHandle;
import com.gtnewhorizons.retrofuturabootstrap.api.ExtensibleClassLoader;
import com.gtnewhorizons.retrofuturabootstrap.api.FastClassAccessor;
import com.gtnewhorizons.retrofuturabootstrap.api.RfbClassTransformer;

import me.eigenraven.lwjgl3ify.IExtensibleEnum;
import me.eigenraven.lwjgl3ify.api.MakeEnumExtensible;
import me.eigenraven.lwjgl3ify.rfb.EarlyConfig;

public class ExtensibleEnumTransformer implements RfbClassTransformer {

    private final Logger LOGGER = LogManager.getLogger("lwjgl3ify");
    private static final Type STRING = Type.getType(String.class);
    private static final Type ENUM = Type.getType(Enum.class);
    public static final Type MARKER_IFACE = Type.getType(IExtensibleEnum.class);
    public static final Type MARKER_ANNOTATION = Type.getType(MakeEnumExtensible.class);
    private static final Type ARRAY_UTILS = Type.getType("Lorg/apache/commons/lang3/ArrayUtils;"); // Don't directly
                                                                                                      // reference this to
                                                                                                      // prevent class loading.
    private static final String ADD_DESC = Type
        .getMethodDescriptor(Type.getType(Object[].class), Type.getType(Object[].class), Type.getType(Object.class));
    private static final Type UNSAFE_HACKS = Type.getType("Lme/eigenraven/lwjgl3ify/UnsafeHacks;"); // Again, not direct
                                                                                                     // reference to prevent
                                                                                                     // class loading.
    private static final String CLEAN_DESC = Type.getMethodDescriptor(Type.VOID_TYPE, Type.getType(Class.class));
    private static final String NAME_DESC = Type.getMethodDescriptor(STRING);
    private static final String EQUALS_DESC = Type.getMethodDescriptor(Type.BOOLEAN_TYPE, STRING);
    public static final String CREATE_METHOD_NAME = "dynamicCreate";

    private static final String MARKER_IFACE_INTERNAL = MARKER_IFACE.getInternalName();
    private static final byte[] MARKER_IFACE_ASCII = MARKER_IFACE_INTERNAL.getBytes(StandardCharsets.US_ASCII);
    private static final int MARKER_IFACE_LEN = MARKER_IFACE_ASCII.length;
    private static final String MARKER_ANNOTATION_DESC = MARKER_ANNOTATION.getDescriptor();
    private static final int MARKER_ANN_DESC_LEN = MARKER_ANNOTATION_DESC.length();

    @Pattern("[a-z0-9-]+")
    @Override
    public @NotNull String id() {
        return "extensible-enum";
    }

    private static boolean matchesExactAscii(byte[] bytes, int start, byte[] target) {
        if (bytes[start] != target[0]) {
            return false;
        }
        for (int i = 1; i < target.length; i++) {
            if (bytes[start + i] != target[i]) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesExtensibleEnumMarker(byte[] classBytes, ClassHeaderMetadata metadata) {
        final int[] utf8Offsets = metadata.constantPoolUtf8EntryOffsets;
        if (utf8Offsets == null || utf8Offsets.length == 0 || classBytes == null) {
            return false;
        }
        for (int i = 0; i < utf8Offsets.length; i++) {
            final int offset = utf8Offsets[i];
            final int b1 = classBytes[offset + 1] & 0xFF;
            final int b2 = classBytes[offset + 2] & 0xFF;
            final int length = (b1 << 8) | b2;
            if (length == MARKER_IFACE_LEN) {
                final int start = offset + 3;
                if (matchesExactAscii(classBytes, start, MARKER_IFACE_ASCII)) {
                    return true;
                }
            } else if (length == MARKER_ANN_DESC_LEN) {
                final int start = offset + 3;
                if (classBytes[start] == 'L' && classBytes[start + MARKER_ANN_DESC_LEN - 1] == ';'
                    && matchesExactAscii(classBytes, start + 1, MARKER_IFACE_ASCII)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isFastSkippedClass(String className) {
        if (className == null || className.length() < 5) {
            return true;
        }
        final char c0 = className.charAt(0);
        final char c1 = className.charAt(1);
        switch ((c0 << 8) | c1) {
            case ('j' << 8) | 'a':
                if (!className.startsWith("javax.")) {
                    return className.startsWith("java.");
                }
                return className.startsWith("javax.swing.") || className.startsWith("javax.imageio.")
                    || className.startsWith("javax.sound.") || className.startsWith("javax.crypto.")
                    || className.startsWith("javax.net.") || className.startsWith("javax.naming.")
                    || className.startsWith("javax.sql.") || className.startsWith("javax.accessibility.")
                    || className.startsWith("javax.annotation.") || className.startsWith("javax.lang.")
                    || className.startsWith("javax.management.") || className.startsWith("javax.print.")
                    || className.startsWith("javax.rmi.") || className.startsWith("javax.security.")
                    || className.startsWith("javax.tools.") || className.startsWith("javax.transaction.");
            case ('j' << 8) | 'd':
                return className.startsWith("jdk.");
            case ('s' << 8) | 'u':
                return className.startsWith("sun.");
            case ('o' << 8) | 'r':
                if (className.startsWith("org.apache.")) {
                    return className.startsWith("org.apache.logging.log4j.") || className.startsWith("org.apache.commons.");
                }
                return className.startsWith("org.objectweb.asm.") || className.startsWith("org.spongepowered.asm.")
                    || className.startsWith("org.slf4j.") || className.startsWith("org.joml.")
                    || className.startsWith("org.yaml.snakeyaml.") || className.startsWith("org.checkerframework.")
                    || className.startsWith("org.hotswap.agent.") || className.startsWith("org.jetbrains.");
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

    @Override
    public boolean shouldTransformClass(@NotNull ExtensibleClassLoader extensibleClassLoader,
        @NotNull RfbClassTransformer.Context context, @Nullable Manifest manifest, @NotNull String className,
        @NotNull ClassNodeHandle classNodeHandle) {
        if (context == RfbClassTransformer.Context.LCL_NO_TRANSFORMS) {
            return false;
        }
        if (EarlyConfig.EXTENSIBLE_ENUMS.contains(className)) {
            return true;
        }
        if (isFastSkippedClass(className)) {
            return false;
        }
        final FastClassAccessor accessor = classNodeHandle.getFastAccessor();
        if (accessor == null || !accessor.isEnum()) {
            return false;
        }
        // Single-pass constant pool scan avoids binaryInterfaceNames() allocations and a second constant-pool scan
        if (classNodeHandle.isOriginal()) {
            final ClassHeaderMetadata metadata = classNodeHandle.getOriginalMetadata();
            final byte[] originalBytes = classNodeHandle.getOriginalBytes();
            return metadata != null && originalBytes != null && matchesExtensibleEnumMarker(originalBytes, metadata);
        }
        final List<String> interfaces = accessor.binaryInterfaceNames();
        if (interfaces != null && !interfaces.isEmpty() && interfaces.contains(MARKER_IFACE_INTERNAL)) {
            return true;
        }
        return true;
    }

    @Override
    public boolean transformClassIfNeeded(@NotNull ExtensibleClassLoader extensibleClassLoader,
        @NotNull RfbClassTransformer.Context context, @Nullable Manifest manifest, @NotNull String className,
        @NotNull ClassNodeHandle classNodeHandle) {
        final ClassNode classNode = classNodeHandle.getNode();
        boolean transformed = false;
        if (classNode == null) {
            return false;
        }

        final String markerIfaceName = MARKER_IFACE.getInternalName();
        if (EarlyConfig.EXTENSIBLE_ENUMS.contains(className)) {
            if (classNode.interfaces == null) {
                classNode.interfaces = new ArrayList<>(1);
            }
            if (!classNode.interfaces.contains(markerIfaceName)) {
                classNode.interfaces.add(markerIfaceName);
                transformed = true;
            }
        }

        if (classNode.methods == null || classNode.fields == null) {
            return transformed;
        }
        final String classInternalName = className.replace('.', '/');
        final Type classType = Type.getObjectType(classInternalName);
        final Type array = Type.getType("[" + classType.getDescriptor());
        final String arrayDesc = array.getDescriptor();
        final int flags = Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL | Opcodes.ACC_SYNTHETIC;

        FieldNode values = null;
        FieldNode dollarValues = null;
        for (int i = 0; i < classNode.fields.size(); i++) {
            final FieldNode f = classNode.fields.get(i);
            if (f.desc.contentEquals(arrayDesc)) {
                if (values == null && (f.access & flags) == flags) {
                    values = f;
                } else if (dollarValues == null && "$VALUES".equals(f.name)) {
                    dollarValues = f;
                }
            }
        }
        if (values == null) {
            values = dollarValues;
        }

        boolean process = classNode.interfaces != null && classNode.interfaces.contains(markerIfaceName);
        if (!process && classNode.visibleAnnotations != null && !classNode.visibleAnnotations.isEmpty()) {
            final String markerAnnDesc = MARKER_ANNOTATION.getDescriptor();
            for (int i = 0; i < classNode.visibleAnnotations.size(); i++) {
                if (markerAnnDesc.equals(classNode.visibleAnnotations.get(i).desc)) {
                    process = true;
                    break;
                }
            }
        }
        if (!process) {
            return transformed;
        }

        for (int i = 0; i < classNode.methods.size(); i++) {
            if (CREATE_METHOD_NAME.equals(classNode.methods.get(i).name)) {
                return transformed;
            }
        }

        classNodeHandle.computeMaxs();
        classNodeHandle.computeFrames();

        List<MethodNode> constructors = new ArrayList<>(2);
        for (int i = 0; i < classNode.methods.size(); i++) {
            final MethodNode m = classNode.methods.get(i);
            if ("<init>".equals(m.name)) {
                constructors.add(m);
            }
        }

        // Static methods named "create" with first argument as a string
        List<MethodNode> candidates = new ArrayList<>(constructors.size());
        for (int i = 0; i < constructors.size(); i++) {
            final MethodNode ctor = constructors.get(i);
            final Type ctorDesc = Type.getMethodType(ctor.desc);
            final Type[] ctorArgs = ctorDesc.getArgumentTypes();
            if (ctorArgs.length < 2) {
                continue;
            }
            final String[] exceptions = ctor.exceptions == null ? null : ctor.exceptions.toArray(new String[0]);
            final Type creatorDesc = Type.getMethodType(classType, ArrayUtils.remove(ctorArgs, 1));
            final MethodNode creator = new MethodNode(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                CREATE_METHOD_NAME,
                creatorDesc.getDescriptor(),
                null,
                exceptions);
            candidates.add(creator);
        }

        if (candidates.isEmpty()) {
            throw new IllegalStateException(
                "IExtensibleEnum has no candidate factory methods: " + classType.getClassName());
        }

        classNode.methods.addAll(candidates);

        for (int cIdx = 0; cIdx < candidates.size(); cIdx++) {
            final MethodNode mtd = candidates.get(cIdx);
            Type[] args = Type.getArgumentTypes(mtd.desc);
            if (args.length == 0 || !args[0].equals(STRING)) {
                if (LOGGER.isErrorEnabled()) {
                    String sb = "Enum has create method without String as first parameter:\n" + "  Enum: "
                        + classType.getDescriptor()
                        + "\n"
                        + "  Target: "
                        + mtd.name
                        + mtd.desc
                        + "\n";
                    LOGGER.error(sb);
                }
                throw new IllegalStateException(
                    "Enum has create method without String as first parameter: " + mtd.name + mtd.desc);
            }

            Type ret = Type.getReturnType(mtd.desc);
            if (!ret.equals(classType)) {
                if (LOGGER.isErrorEnabled()) {
                    String sb = "Enum has create method with incorrect return type:\n" + "  Enum: "
                        + classType.getDescriptor()
                        + "\n"
                        + "  Target: "
                        + mtd.name
                        + mtd.desc
                        + "\n"
                        + "  Found: "
                        + ret.getClassName()
                        + ", Expected: "
                        + classType.getClassName();
                    LOGGER.error(sb);
                }
                throw new IllegalStateException(
                    "Enum has create method with incorrect return type: " + mtd.name + mtd.desc);
            }

            Type[] ctrArgs = new Type[args.length + 1];
            ctrArgs[0] = STRING;
            ctrArgs[1] = Type.INT_TYPE;
            for (int x = 1; x < args.length; x++) ctrArgs[1 + x] = args[x];

            String desc = Type.getMethodDescriptor(Type.VOID_TYPE, ctrArgs);

            MethodNode ctr = null;
            for (int i = 0; i < classNode.methods.size(); i++) {
                final MethodNode m = classNode.methods.get(i);
                if ("<init>".equals(m.name) && m.desc.equals(desc)) {
                    ctr = m;
                    break;
                }
            }
            if (ctr == null) {
                if (LOGGER.isErrorEnabled()) {
                    StringBuilder sb = new StringBuilder();
                    sb.append("Enum has create method with no matching constructor:\n");
                    sb.append("  Enum: ")
                        .append(classType.getDescriptor())
                        .append("\n");
                    sb.append("  Candidate: ")
                        .append(mtd.desc)
                        .append("\n");
                    sb.append("  Target: ")
                        .append(desc)
                        .append("\n");
                    for (int i = 0; i < classNode.methods.size(); i++) {
                        final MethodNode m = classNode.methods.get(i);
                        if ("<init>".equals(m.name)) {
                            sb.append("        : ")
                                .append(m.desc)
                                .append("\n");
                        }
                    }
                    LOGGER.error(sb.toString());
                }
                throw new IllegalStateException("Enum has create method with no matching constructor: " + desc);
            }

            if (values == null) {
                if (LOGGER.isErrorEnabled()) {
                    StringBuilder sb = new StringBuilder();
                    sb.append("Enum has create method but we could not find $VALUES. Found:\n");
                    for (int i = 0; i < classNode.fields.size(); i++) {
                        final FieldNode f = classNode.fields.get(i);
                        if ((f.access & Opcodes.ACC_STATIC) != 0) {
                            sb.append("  ")
                                .append(f.name)
                                .append(" ")
                                .append(f.desc)
                                .append("\n");
                        }
                    }
                    LOGGER.error(sb.toString());
                }
                throw new IllegalStateException("Enum has create method but we could not find $VALUES");
            }

            values.access &= ~Opcodes.ACC_FINAL; // Strip the final so JITer doesn't inline things.

            mtd.access |= Opcodes.ACC_SYNCHRONIZED;
            mtd.instructions.clear();
            if (mtd.localVariables != null) {
                mtd.localVariables.clear();
            }
            if (mtd.tryCatchBlocks != null) {
                mtd.tryCatchBlocks.clear();
            }
            if (mtd.visibleLocalVariableAnnotations != null) {
                mtd.visibleLocalVariableAnnotations.clear();
            }
            if (mtd.invisibleLocalVariableAnnotations != null) {
                mtd.invisibleLocalVariableAnnotations.clear();
            }
            InstructionAdapter ins = new InstructionAdapter(mtd);

            int vars = 0;
            for (Type arg : args) vars += arg.getSize();

            {
                vars += 1; // int x
                Label for_start = new Label();
                Label for_condition = new Label();
                Label for_inc = new Label();

                ins.iconst(0);
                ins.store(vars, Type.INT_TYPE);
                ins.goTo(for_condition);
                // if (!VALUES[x].name().equalsIgnoreCase(name)) goto for_inc
                ins.mark(for_start);
                ins.getstatic(classInternalName, values.name, values.desc);
                ins.load(vars, Type.INT_TYPE);
                ins.aload(array);
                ins.invokevirtual(ENUM.getInternalName(), "name", NAME_DESC, false);
                ins.load(0, STRING);
                ins.invokevirtual(STRING.getInternalName(), "equalsIgnoreCase", EQUALS_DESC, false);
                ins.ifeq(for_inc);
                // return VALUES[x];
                ins.getstatic(classInternalName, values.name, values.desc);
                ins.load(vars, Type.INT_TYPE);
                ins.aload(array);
                ins.areturn(classType);
                // x++
                ins.mark(for_inc);
                ins.iinc(vars, 1);
                // if (x < VALUES.length) goto for_start
                ins.mark(for_condition);
                ins.load(vars, Type.INT_TYPE);
                ins.getstatic(classInternalName, values.name, values.desc);
                ins.arraylength();
                ins.ificmplt(for_start);
            }

            {
                vars += 1; // enum ret;
                // ret = new ThisType(name, VALUES.length, args..)
                ins.anew(classType);
                ins.dup();
                ins.load(0, STRING);
                ins.getstatic(classInternalName, values.name, values.desc);
                ins.arraylength();
                int idx = 1;
                for (int x = 1; x < args.length; x++) {
                    ins.load(idx, args[x]);
                    idx += args[x].getSize();
                }
                ins.invokespecial(classInternalName, "<init>", desc, false);
                ins.store(vars, classType);
                // VALUES = ArrayUtils.add(VALUES, ret)
                ins.getstatic(classInternalName, values.name, values.desc);
                ins.load(vars, classType);
                ins.invokestatic(ARRAY_UTILS.getInternalName(), "add", ADD_DESC, false);
                ins.checkcast(array);
                ins.putstatic(classInternalName, values.name, values.desc);
                // EnumHelper.cleanEnumCache(ThisType.class)
                ins.visitLdcInsn(classType);
                ins.invokestatic(UNSAFE_HACKS.getInternalName(), "cleanEnumCache", CLEAN_DESC, false);
                // init ret
                ins.load(vars, classType);
                ins.invokeinterface(markerIfaceName, "init", "()V");
                // return ret
                ins.load(vars, classType);
                ins.areturn(classType);
            }
        }

        return true;
    }
}
