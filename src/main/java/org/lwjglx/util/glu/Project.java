/*
 * Copyright (c) 2002-2008 LWJGL Project All rights reserved. Redistribution and use in source and binary forms, with or
 * without modification, are permitted provided that the following conditions are met: * Redistributions of source code
 * must retain the above copyright notice, this list of conditions and the following disclaimer. * Redistributions in
 * binary form must reproduce the above copyright notice, this list of conditions and the following disclaimer in the
 * documentation and/or other materials provided with the distribution. * Neither the name of 'LWJGL' nor the names of
 * its contributors may be used to endorse or promote products derived from this software without specific prior written
 * permission. THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND ANY EXPRESS OR IMPLIED
 * WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR
 * PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT,
 * INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE
 * GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF
 * LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT
 * OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package org.lwjglx.util.glu;

import static org.lwjgl.opengl.GL11.*;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;

import org.lwjglx.BufferUtils;

/**
 * Project.java
 * <p/>
 * <p/>
 * Created 11-jan-2004
 *
 * @author Erik Duijs
 */
public class Project extends Util {

    private static final float[] IDENTITY_MATRIX = new float[] { 1.0f, 0.0f, 0.0f, 0.0f, 0.0f, 1.0f, 0.0f, 0.0f, 0.0f,
        0.0f, 1.0f, 0.0f, 0.0f, 0.0f, 0.0f, 1.0f };

    private static final FloatBuffer matrix = BufferUtils.createFloatBuffer(16);
    private static final FloatBuffer finalMatrix = BufferUtils.createFloatBuffer(16);

    private static final float[] in = new float[4];
    private static final float[] out = new float[4];

    private static final float[] forward = new float[3];
    private static final float[] side = new float[3];
    private static final float[] up = new float[3];
    private static final float[] invertTemp = new float[16];
    private static final float[] invertInv = new float[16];

    /**
     * Make matrix an identity matrix
     */
    private static void __gluMakeIdentityf(FloatBuffer m) {
        int oldPos = m.position();
        m.put(IDENTITY_MATRIX);
        m.position(oldPos);
    }

    /**
     * Method __gluMultMatrixVecf
     *
     * @param finalMatrix
     * @param in
     * @param out
     */
    private static void __gluMultMatrixVecf(FloatBuffer m, float[] in, float[] out) {
        final int mPos = m.position();
        final float in0 = in[0];
        final float in1 = in[1];
        final float in2 = in[2];
        final float in3 = in[3];
        final float m00 = m.get(mPos);
        final float m10 = m.get(mPos + 4);
        final float m20 = m.get(mPos + 8);
        final float m30 = m.get(mPos + 12);
        final float m01 = m.get(mPos + 1);
        final float m11 = m.get(mPos + 5);
        final float m21 = m.get(mPos + 9);
        final float m31 = m.get(mPos + 13);
        final float m02 = m.get(mPos + 2);
        final float m12 = m.get(mPos + 6);
        final float m22 = m.get(mPos + 10);
        final float m32 = m.get(mPos + 14);
        final float m03 = m.get(mPos + 3);
        final float m13 = m.get(mPos + 7);
        final float m23 = m.get(mPos + 11);
        final float m33 = m.get(mPos + 15);
        out[0] = in0 * m00 + in1 * m10 + in2 * m20 + in3 * m30;
        out[1] = in0 * m01 + in1 * m11 + in2 * m21 + in3 * m31;
        out[2] = in0 * m02 + in1 * m12 + in2 * m22 + in3 * m32;
        out[3] = in0 * m03 + in1 * m13 + in2 * m23 + in3 * m33;
    }

    /**
     * @param src
     * @param inverse
     *
     * @return
     */
    private static boolean __gluInvertMatrixf(FloatBuffer src, FloatBuffer inverse) {
        int i, j, k, swap;
        float t;
        final int srcPos = src.position();
        final int invPos = inverse.position();
        final float[] temp = invertTemp;
        final float[] inv = invertInv;
        System.arraycopy(IDENTITY_MATRIX, 0, inv, 0, 16);

        for (i = 0; i < 16; i++) {
            temp[i] = src.get(i + srcPos);
        }

        for (i = 0; i < 4; i++) {
            /*
             * * Look for largest element in column
             */
            swap = i;
            for (j = i + 1; j < 4; j++) {
                /*
                 * if (fabs(temp[j][i]) > fabs(temp[i][i])) { swap = j;
                 */
                if (Math.abs(temp[j * 4 + i]) > Math.abs(temp[i * 4 + i])) {
                    swap = j;
                }
            }

            if (swap != i) {
                /*
                 * * Swap rows.
                 */
                final int rowI = i * 4;
                final int rowSwap = swap * 4;
                for (k = 0; k < 4; k++) {
                    t = temp[rowI + k];
                    temp[rowI + k] = temp[rowSwap + k];
                    temp[rowSwap + k] = t;

                    t = inv[rowI + k];
                    inv[rowI + k] = inv[rowSwap + k];
                    inv[rowSwap + k] = t;
                }
            }

            final int pivotIdx = i * 4 + i;
            if (temp[pivotIdx] == 0) {
                /*
                 * * No non-zero pivot. The matrix is singular, which shouldn't * happen. This means the user gave us a
                 * bad matrix.
                 */
                return false;
            }

            final int rowI = i * 4;
            final float invPivot = 1.0f / temp[pivotIdx];
            for (k = 0; k < 4; k++) {
                temp[rowI + k] *= invPivot;
                inv[rowI + k] *= invPivot;
            }
            for (j = 0; j < 4; j++) {
                if (j != i) {
                    final int rowJ = j * 4;
                    t = temp[rowJ + i];
                    if (t != 0.0f) {
                        for (k = 0; k < 4; k++) {
                            temp[rowJ + k] -= temp[rowI + k] * t;
                            inv[rowJ + k] -= inv[rowI + k] * t;
                        }
                    }
                }
            }
        }
        for (i = 0; i < 16; i++) {
            inverse.put(invPos + i, inv[i]);
        }
        return true;
    }

    /**
     * @param a
     * @param b
     * @param r
     */
    private static void __gluMultMatricesf(FloatBuffer a, FloatBuffer b, FloatBuffer r) {
        final int aPos = a.position();
        final int bPos = b.position();
        final int rPos = r.position();
        for (int i = 0; i < 4; i++) {
            final int aRow = aPos + (i << 2);
            final float a0 = a.get(aRow);
            final float a1 = a.get(aRow + 1);
            final float a2 = a.get(aRow + 2);
            final float a3 = a.get(aRow + 3);
            final int rRow = rPos + (i << 2);
            for (int j = 0; j < 4; j++) {
                final int bCol = bPos + j;
                r.put(rRow + j, a0 * b.get(bCol) + a1 * b.get(bCol + 4) + a2 * b.get(bCol + 8) + a3 * b.get(bCol + 12));
            }
        }
    }

    /**
     * Method gluPerspective.
     *
     * @param fovy
     * @param aspect
     * @param zNear
     * @param zFar
     */
    public static void gluPerspective(float fovy, float aspect, float zNear, float zFar) {
        float sine, cotangent, deltaZ;
        float radians = fovy / 2 * GLU.PI / 180;

        deltaZ = zFar - zNear;
        sine = (float) Math.sin(radians);

        if ((deltaZ == 0) || (sine == 0) || (aspect == 0)) {
            return;
        }

        cotangent = (float) Math.cos(radians) / sine;

        __gluMakeIdentityf(matrix);

        final float invDeltaZ = 1.0f / deltaZ;
        matrix.put(0 * 4 + 0, cotangent / aspect);
        matrix.put(1 * 4 + 1, cotangent);
        matrix.put(2 * 4 + 2, -(zFar + zNear) * invDeltaZ);
        matrix.put(2 * 4 + 3, -1);
        matrix.put(3 * 4 + 2, -2 * zNear * zFar * invDeltaZ);
        matrix.put(3 * 4 + 3, 0);

        glMultMatrixf(matrix);
    }

    /**
     * Method gluLookAt
     *
     * @param eyex
     * @param eyey
     * @param eyez
     * @param centerx
     * @param centery
     * @param centerz
     * @param upx
     * @param upy
     * @param upz
     */
    public static void gluLookAt(float eyex, float eyey, float eyez, float centerx, float centery, float centerz,
        float upx, float upy, float upz) {
        float[] forward = Project.forward;
        float[] side = Project.side;
        float[] up = Project.up;

        forward[0] = centerx - eyex;
        forward[1] = centery - eyey;
        forward[2] = centerz - eyez;

        up[0] = upx;
        up[1] = upy;
        up[2] = upz;

        normalize(forward);

        /* Side = forward x up */
        cross(forward, up, side);
        normalize(side);

        /* Recompute up as: up = side x forward */
        cross(side, forward, up);

        __gluMakeIdentityf(matrix);
        matrix.put(0 * 4 + 0, side[0]);
        matrix.put(1 * 4 + 0, side[1]);
        matrix.put(2 * 4 + 0, side[2]);

        matrix.put(0 * 4 + 1, up[0]);
        matrix.put(1 * 4 + 1, up[1]);
        matrix.put(2 * 4 + 1, up[2]);

        matrix.put(0 * 4 + 2, -forward[0]);
        matrix.put(1 * 4 + 2, -forward[1]);
        matrix.put(2 * 4 + 2, -forward[2]);

        glMultMatrixf(matrix);
        glTranslatef(-eyex, -eyey, -eyez);
    }

    /**
     * Method gluProject
     *
     * @param objx
     * @param objy
     * @param objz
     * @param modelMatrix
     * @param projMatrix
     * @param viewport
     * @param win_pos
     */
    public static boolean gluProject(float objx, float objy, float objz, FloatBuffer modelMatrix,
        FloatBuffer projMatrix, IntBuffer viewport, FloatBuffer win_pos) {

        float[] in = Project.in;
        float[] out = Project.out;

        in[0] = objx;
        in[1] = objy;
        in[2] = objz;
        in[3] = 1.0f;

        __gluMultMatrixVecf(modelMatrix, in, out);
        __gluMultMatrixVecf(projMatrix, out, in);

        if (in[3] == 0.0) return false;

        in[3] = (1.0f / in[3]) * 0.5f;

        // Map x, y and z to range 0-1
        in[0] = in[0] * in[3] + 0.5f;
        in[1] = in[1] * in[3] + 0.5f;
        in[2] = in[2] * in[3] + 0.5f;

        // Map x,y to viewport
        final int vpPos = viewport.position();
        win_pos.put(0, in[0] * viewport.get(vpPos + 2) + viewport.get(vpPos));
        win_pos.put(1, in[1] * viewport.get(vpPos + 3) + viewport.get(vpPos + 1));
        win_pos.put(2, in[2]);

        return true;
    }

    /**
     * Method gluUnproject
     *
     * @param winx
     * @param winy
     * @param winz
     * @param modelMatrix
     * @param projMatrix
     * @param viewport
     * @param obj_pos
     */
    public static boolean gluUnProject(float winx, float winy, float winz, FloatBuffer modelMatrix,
        FloatBuffer projMatrix, IntBuffer viewport, FloatBuffer obj_pos) {
        float[] in = Project.in;
        float[] out = Project.out;

        __gluMultMatricesf(modelMatrix, projMatrix, finalMatrix);

        if (!__gluInvertMatrixf(finalMatrix, finalMatrix)) return false;

        in[0] = winx;
        in[1] = winy;
        in[2] = winz;
        in[3] = 1.0f;

        // Map x and y from window coordinates
        final int vpPos = viewport.position();
        final int vpX = viewport.get(vpPos);
        final int vpY = viewport.get(vpPos + 1);
        final float invVpW = 1.0f / viewport.get(vpPos + 2);
        final float invVpH = 1.0f / viewport.get(vpPos + 3);
        in[0] = (in[0] - vpX) * invVpW;
        in[1] = (in[1] - vpY) * invVpH;

        // Map to range -1 to 1
        in[0] = in[0] * 2 - 1;
        in[1] = in[1] * 2 - 1;
        in[2] = in[2] * 2 - 1;

        __gluMultMatrixVecf(finalMatrix, in, out);

        if (out[3] == 0.0) return false;

        out[3] = 1.0f / out[3];

        final int objPos = obj_pos.position();
        obj_pos.put(objPos, out[0] * out[3]);
        obj_pos.put(objPos + 1, out[1] * out[3]);
        obj_pos.put(objPos + 2, out[2] * out[3]);

        return true;
    }

    /**
     * Method gluPickMatrix
     *
     * @param x
     * @param y
     * @param deltaX
     * @param deltaY
     * @param viewport
     */
    public static void gluPickMatrix(float x, float y, float deltaX, float deltaY, IntBuffer viewport) {
        if (deltaX <= 0 || deltaY <= 0) {
            return;
        }

        final int vpPos = viewport.position();
        final int vpX = viewport.get(vpPos);
        final int vpY = viewport.get(vpPos + 1);
        final int vpW = viewport.get(vpPos + 2);
        final int vpH = viewport.get(vpPos + 3);
        final float invDeltaX = 1.0f / deltaX;
        final float invDeltaY = 1.0f / deltaY;
        /* Translate and scale the picked region to the entire window */
        glTranslatef((vpW - 2 * (x - vpX)) * invDeltaX, (vpH - 2 * (y - vpY)) * invDeltaY, 0);
        glScalef(vpW * invDeltaX, vpH * invDeltaY, 1.0f);
    }
}
