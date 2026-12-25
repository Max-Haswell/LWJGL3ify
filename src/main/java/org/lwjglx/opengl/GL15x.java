package org.lwjglx.opengl;

import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.system.MemoryUtil.NULL;

import java.nio.ByteBuffer;

import org.lwjgl.PointerBuffer;
import org.lwjgl.opengl.GL15;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

public class GL15x {

    public static ByteBuffer glGetBufferPointer(int target, int pname) {
        int size = GL15.glGetBufferParameteri(target, GL15.GL_BUFFER_SIZE);
        try (MemoryStack stack = stackPush()) {
            PointerBuffer pb = stack.mallocPointer(1);
            GL15.glGetBufferPointerv(target, pname, pb);
            long ptr = pb.get(0);
            if (ptr == NULL || size <= 0) {
                return null;
            }
            return MemoryUtil.memByteBuffer(ptr, size);
        }
    }
}
