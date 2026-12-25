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
import static org.lwjglx.util.glu.GLU.*;

/**
 * Sphere.java
 *
 *
 * Created 23-dec-2003
 *
 * @author Erik Duijs
 */
public class Sphere extends Quadric {

    /**
     * Constructor
     */
    public Sphere() {
        super();
    }

    /**
     * draws a sphere of the given radius centered around the origin. The sphere is subdivided around the z axis into
     * slices and along the z axis into stacks (similar to lines of longitude and latitude).
     *
     * If the orientation is set to GLU.OUTSIDE (with glu.quadricOrientation), then any normals generated point away
     * from the center of the sphere. Otherwise, they point toward the center of the sphere.
     *
     * If texturing is turned on (with glu.quadricTexture), then texture coordinates are generated so that t ranges from
     * 0.0 at z=-radius to 1.0 at z=radius (t increases linearly along longitudinal lines), and s ranges from 0.0 at the
     * +y axis, to 0.25 at the +x axis, to 0.5 at the -y axis, to 0.75 at the -x axis, and back to 1.0 at the +y axis.
     */
    public void draw(float radius, int slices, int stacks) {
        float rho, drho, theta, dtheta;
        float x, y, z;
        float s, t, ds, dt;
        int i, j, imin, imax;
        boolean normals;
        float nsign;

        normals = super.normals != GLU_NONE;

        if (super.orientation == GLU_INSIDE) {
            nsign = -1.0f;
        } else {
            nsign = 1.0f;
        }

        drho = PI / stacks;
        dtheta = 2.0f * PI / slices;

        if (super.drawStyle == GLU_FILL) {
            ensureTrigCache(slices + 1);
            final float[] thetaSin = this.sinCache;
            final float[] thetaCos = this.cosCache;
            for (j = 0; j < slices; j++) {
                theta = j * dtheta;
                thetaSin[j] = sin(theta);
                thetaCos[j] = cos(theta);
            }
            thetaSin[slices] = 0.0f;
            thetaCos[slices] = 1.0f;

            if (!super.textureFlag) {
                // draw +Z end as a triangle fan
                final float sinDrho = sin(drho);
                final float zTop = nsign * cos(drho);
                glBegin(GL_TRIANGLE_FAN);
                glNormal3f(0.0f, 0.0f, 1.0f);
                glVertex3f(0.0f, 0.0f, nsign * radius);
                for (j = 0; j <= slices; j++) {
                    x = -thetaSin[j] * sinDrho;
                    y = thetaCos[j] * sinDrho;
                    z = zTop;
                    if (normals) {
                        glNormal3f(x * nsign, y * nsign, z * nsign);
                    }
                    glVertex3f(x * radius, y * radius, z * radius);
                }
                glEnd();
            }

            ds = 1.0f / slices;
            dt = 1.0f / stacks;
            t = 1.0f; // because loop now runs from 0
            if (super.textureFlag) {
                imin = 0;
                imax = stacks;
            } else {
                imin = 1;
                imax = stacks - 1;
            }

            // draw intermediate stacks as quad strips
            for (i = imin; i < imax; i++) {
                rho = i * drho;
                final float sinRho = sin(rho);
                final float zRho = nsign * cos(rho);
                final float sinRhoNext = sin(rho + drho);
                final float zRhoNext = nsign * cos(rho + drho);
                glBegin(GL_QUAD_STRIP);
                s = 0.0f;
                for (j = 0; j <= slices; j++) {
                    final float ts = thetaSin[j];
                    final float tc = thetaCos[j];
                    x = -ts * sinRho;
                    y = tc * sinRho;
                    z = zRho;
                    if (normals) {
                        glNormal3f(x * nsign, y * nsign, z * nsign);
                    }
                    TXTR_COORD(s, t);
                    glVertex3f(x * radius, y * radius, z * radius);
                    x = -ts * sinRhoNext;
                    y = tc * sinRhoNext;
                    z = zRhoNext;
                    if (normals) {
                        glNormal3f(x * nsign, y * nsign, z * nsign);
                    }
                    TXTR_COORD(s, t - dt);
                    s += ds;
                    glVertex3f(x * radius, y * radius, z * radius);
                }
                glEnd();
                t -= dt;
            }

            if (!super.textureFlag) {
                // draw -Z end as a triangle fan
                glBegin(GL_TRIANGLE_FAN);
                glNormal3f(0.0f, 0.0f, -1.0f);
                glVertex3f(0.0f, 0.0f, -radius * nsign);
                rho = PI - drho;
                final float sinLast = sin(rho);
                final float zLast = nsign * cos(rho);
                s = 1.0f;
                for (j = slices; j >= 0; j--) {
                    x = -thetaSin[j] * sinLast;
                    y = thetaCos[j] * sinLast;
                    z = zLast;
                    if (normals) glNormal3f(x * nsign, y * nsign, z * nsign);
                    s -= ds;
                    glVertex3f(x * radius, y * radius, z * radius);
                }
                glEnd();
            }
        } else if (super.drawStyle == GLU_LINE || super.drawStyle == GLU_SILHOUETTE) {
            // draw stack lines
            ensureTrigCache(Math.max(slices, stacks + 1));
            final float[] angleSin = this.sinCache;
            final float[] angleCos = this.cosCache;
            for (j = 0; j < slices; j++) {
                theta = j * dtheta;
                angleSin[j] = sin(theta);
                angleCos[j] = cos(theta);
            }
            for (i = 1; i < stacks; i++) { // stack line at i==stacks-1 was missing here
                rho = i * drho;
                final float sinRho = sin(rho);
                final float cosRho = cos(rho);
                glBegin(GL_LINE_LOOP);
                for (j = 0; j < slices; j++) {
                    x = angleCos[j] * sinRho;
                    y = angleSin[j] * sinRho;
                    z = cosRho;
                    if (normals) glNormal3f(x * nsign, y * nsign, z * nsign);
                    glVertex3f(x * radius, y * radius, z * radius);
                }
                glEnd();
            }
            // draw slice lines
            for (i = 0; i <= stacks; i++) {
                rho = i * drho;
                angleSin[i] = sin(rho);
                angleCos[i] = cos(rho);
            }
            for (j = 0; j < slices; j++) {
                theta = j * dtheta;
                final float sinTheta = sin(theta);
                final float cosTheta = cos(theta);
                glBegin(GL_LINE_STRIP);
                for (i = 0; i <= stacks; i++) {
                    final float sinRho = angleSin[i];
                    x = cosTheta * sinRho;
                    y = sinTheta * sinRho;
                    z = angleCos[i];
                    if (normals) glNormal3f(x * nsign, y * nsign, z * nsign);
                    glVertex3f(x * radius, y * radius, z * radius);
                }
                glEnd();
            }
        } else if (super.drawStyle == GLU_POINT) {
            // top and bottom-most points
            glBegin(GL_POINTS);
            if (normals) glNormal3f(0.0f, 0.0f, nsign);
            glVertex3f(0.0f, 0.0f, radius);
            if (normals) glNormal3f(0.0f, 0.0f, -nsign);
            glVertex3f(0.0f, 0.0f, -radius);

            // loop over stacks
            if (slices > 0) {
                ensureTrigCache(slices);
                final float[] thetaSin = this.sinCache;
                final float[] thetaCos = this.cosCache;
                for (j = 0; j < slices; j++) {
                    theta = j * dtheta;
                    thetaSin[j] = sin(theta);
                    thetaCos[j] = cos(theta);
                }
                for (i = 1; i < stacks - 1; i++) {
                    rho = i * drho;
                    final float sinRho = sin(rho);
                    final float cosRho = cos(rho);
                    for (j = 0; j < slices; j++) {
                        x = thetaCos[j] * sinRho;
                        y = thetaSin[j] * sinRho;
                        z = cosRho;
                        if (normals) glNormal3f(x * nsign, y * nsign, z * nsign);
                        glVertex3f(x * radius, y * radius, z * radius);
                    }
                }
            }
            glEnd();
        }
    }
}
