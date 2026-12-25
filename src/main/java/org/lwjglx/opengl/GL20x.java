package org.lwjglx.opengl;

import static org.lwjgl.system.MemoryStack.stackPush;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;

import org.lwjgl.PointerBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

public class GL20x {

    public static void glVertexAttribPointer(int index, int size, boolean unsigned, boolean normalized, int stride,
        ByteBuffer buffer) {
        int type = unsigned ? GL11.GL_UNSIGNED_BYTE : GL11.GL_BYTE;
        GL20.glVertexAttribPointer(index, size, type, normalized, stride, buffer);
    }

    public static void glVertexAttribPointer(int index, int size, boolean unsigned, boolean normalized, int stride,
        ShortBuffer buffer) {
        int type = unsigned ? GL11.GL_UNSIGNED_SHORT : GL11.GL_SHORT;
        GL20.nglVertexAttribPointer(index, size, type, normalized, stride, MemoryUtil.memAddress(buffer));
    }

    public static void glVertexAttribPointer(int index, int size, boolean unsigned, boolean normalized, int stride,
        IntBuffer buffer) {
        int type = unsigned ? GL11.GL_UNSIGNED_INT : GL11.GL_INT;
        GL20.nglVertexAttribPointer(index, size, type, normalized, stride, MemoryUtil.memAddress(buffer));
    }

    public static String glGetActiveAttrib(int program, int index, int maxLength, IntBuffer sizeType) {
        String s;
        try (MemoryStack stack = stackPush()) {
            IntBuffer size = stack.mallocInt(1);
            IntBuffer type = stack.mallocInt(1);
            s = GL20.glGetActiveAttrib(program, index, maxLength, size, type);
            if (sizeType != null && sizeType.remaining() >= 2) {
                int pos = sizeType.position();
                sizeType.put(pos, size.get(0));
                sizeType.put(pos + 1, type.get(0));
                sizeType.position(pos + 2);
            } else if (sizeType != null && sizeType.remaining() == 1) {
                sizeType.put(size.get(0));
            }
        }
        return s;
    }

    public static void glShaderSource(int shader, java.nio.ByteBuffer string) {
        if (string == null) {
            return;
        }
        try (MemoryStack stack = stackPush()) {
            PointerBuffer strings = stack.mallocPointer(1);
            IntBuffer lengths = stack.mallocInt(1);

            int start = string.position();
            int limit = string.limit();
            int len = string.remaining();
            for (int i = start; i < limit; i++) {
                if (string.get(i) == 0) {
                    len = i - start;
                    break;
                }
            }
            strings.put(0, MemoryUtil.memAddress(string));
            lengths.put(0, len);
            org.lwjgl.opengl.GL20.glShaderSource(shader, strings, lengths);
        }
    }
}
