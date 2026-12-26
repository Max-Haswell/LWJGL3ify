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
package org.lwjglx.util;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.LineNumberReader;
import java.util.Arrays;
import java.util.HashMap;

/**
 * <p>
 * NOTE: This simple XPM reader does not support extensions nor hotspots
 * </p>
 *
 * @author Brian Matzon <brian@matzon.dk>
 * @author Jos Hirth
 * @version $Revision$ $Id$
 */
public class XPMFile {

    /** Array of bytes (RGBA) */
    private byte bytes[];

    private static final int WIDTH = 0;

    private static final int HEIGHT = 1;

    private static final int NUMBER_OF_COLORS = 2;

    private static final int CHARACTERS_PER_PIXEL = 3;

    private int[] format = new int[4];

    /*
     * Private constructor, use load(String filename)
     */
    private XPMFile() {}

    /**
     * Loads the XPM file
     *
     * @param file path to file
     * @return XPMFile loaded, or exception
     * @throws IOException If any IO exceptions occurs while reading file
     */
    public static XPMFile load(String file) throws IOException {
        try (FileInputStream fis = new FileInputStream(new File(file))) {
            return load(fis);
        }
    }

    /**
     * Loads the XPM file
     *
     * @param is InputStream to read file from
     * @return XPMFile loaded, or exception
     */
    public static XPMFile load(InputStream is) {
        XPMFile xFile = new XPMFile();
        xFile.readImage(is);
        return xFile;
    }

    /**
     * @return the height of the image.
     */
    public int getHeight() {
        return format[HEIGHT];
    }

    /**
     * @return the width of the image.
     */
    public int getWidth() {
        return format[WIDTH];
    }

    /**
     * @return The data of the image.
     */
    public byte[] getBytes() {
        return bytes;
    }

    /**
     * Read the image from the specified file.
     */
    private void readImage(InputStream is) {
        try {
            LineNumberReader reader = new LineNumberReader(new InputStreamReader(is));
            format = parseFormat(nextLineOfInterest(reader));
            final int width = format[WIDTH];
            final int height = format[HEIGHT];
            final int numColors = format[NUMBER_OF_COLORS];
            final int cpp = format[CHARACTERS_PER_PIXEL];

            if (cpp == 1) {
                final int[] singleColors = new int[128];
                Arrays.fill(singleColors, -1);
                HashMap<String, Integer> fallbackColors = null;
                for (int i = 0; i < numColors; i++) {
                    final String colorLine = nextLineOfInterest(reader);
                    final int rgb = parseColorRgb(colorLine, 1);
                    final char k = colorLine.charAt(0);
                    if (k < 128) {
                        singleColors[k] = rgb;
                    } else {
                        if (fallbackColors == null) {
                            fallbackColors = new HashMap<>();
                        }
                        fallbackColors.put(colorLine.substring(0, 1), rgb);
                    }
                }
                bytes = new byte[width * height * 4];
                for (int y = 0; y < height; y++) {
                    parseImageLineSingle(nextLineOfInterest(reader), width, singleColors, fallbackColors, y);
                }
            } else if (cpp == 2) {
                final int[] doubleColors = new int[128 * 128];
                Arrays.fill(doubleColors, -1);
                HashMap<String, Integer> fallbackColors = null;
                for (int i = 0; i < numColors; i++) {
                    final String colorLine = nextLineOfInterest(reader);
                    final int rgb = parseColorRgb(colorLine, 2);
                    final char k0 = colorLine.charAt(0);
                    final char k1 = colorLine.charAt(1);
                    if (((k0 | k1) & ~0x7F) == 0) {
                        doubleColors[(k0 << 7) | k1] = rgb;
                    } else {
                        if (fallbackColors == null) {
                            fallbackColors = new HashMap<>();
                        }
                        fallbackColors.put(colorLine.substring(0, 2), rgb);
                    }
                }
                bytes = new byte[width * height * 4];
                for (int y = 0; y < height; y++) {
                    parseImageLineDouble(nextLineOfInterest(reader), width, doubleColors, fallbackColors, y);
                }
            } else if (cpp == 3 || cpp == 4) {
                final HashMap<Integer, Integer> packedColors = new HashMap<>(Math.max(16, (numColors * 4) / 3 + 1));
                HashMap<String, Integer> fallbackColors = null;
                for (int i = 0; i < numColors; i++) {
                    final String colorLine = nextLineOfInterest(reader);
                    final int rgb = parseColorRgb(colorLine, cpp);
                    int packed = 0;
                    boolean ascii = true;
                    for (int k = 0; k < cpp; k++) {
                        final char ch = colorLine.charAt(k);
                        if (ch >= 128) {
                            ascii = false;
                            break;
                        }
                        packed = (packed << 8) | ch;
                    }
                    if (ascii) {
                        packedColors.put(packed, rgb);
                    } else {
                        if (fallbackColors == null) {
                            fallbackColors = new HashMap<>();
                        }
                        fallbackColors.put(colorLine.substring(0, cpp), rgb);
                    }
                }
                bytes = new byte[width * height * 4];
                for (int y = 0; y < height; y++) {
                    parseImageLinePacked(nextLineOfInterest(reader), width, cpp, packedColors, fallbackColors, y);
                }
            } else {
                final HashMap<String, Integer> colors = new HashMap<>(Math.max(16, (numColors * 4) / 3 + 1));
                for (int i = 0; i < numColors; i++) {
                    final String colorLine = nextLineOfInterest(reader);
                    colors.put(colorLine.substring(0, cpp), parseColorRgb(colorLine, cpp));
                }
                bytes = new byte[width * height * 4];
                for (int y = 0; y < height; y++) {
                    parseImageLineFallback(nextLineOfInterest(reader), width, cpp, colors, y);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
            throw new IllegalArgumentException("Unable to parse XPM File");
        }
    }

    /**
     * Finds the next interesting line of text.
     *
     * @param reader The LineNumberReader to read from
     * @return The next interesting String (with stripped quotes)
     * @throws IOException If any IO exceptions occurs while reading file
     */
    private static String nextLineOfInterest(LineNumberReader reader) throws IOException {
        String ret;
        do {
            ret = reader.readLine();
            if (ret == null) {
                throw new IOException("Unexpected end of XPM input");
            }
        } while (!ret.startsWith("\""));
        // lacks sanity check
        return ret.substring(1, ret.lastIndexOf('\"'));
    }

    /**
     * Parses the format of the xpm file given a format string
     *
     * @param line String to parse
     * @return Array specifying width, height, colors, characters per pixel
     */
    private static int[] parseFormat(String line) {
        // format should look like this:
        // 16 16 122 2
        final int[] out = new int[4];
        final int len = line.length();
        int pos = 0;
        for (int idx = 0; idx < 4; idx++) {
            while (pos < len && line.charAt(pos) <= ' ') {
                pos++;
            }
            int val = 0;
            while (pos < len) {
                final char c = line.charAt(pos);
                if (c <= ' ') {
                    break;
                }
                val = val * 10 + (c - '0');
                pos++;
            }
            out[idx] = val;
        }
        return out;
    }

    /**
     * Parses the RGB hex color from an XPM color definition line without substring allocation.
     */
    private static int parseColorRgb(String line, int cpp) {
        // line should look like this:
        // # c #0A0A0A
        // we always assume type is color, and supplied as #<r><g><b>
        final int start = cpp + 4;
        int end = line.length();
        while (end > start && line.charAt(end - 1) <= ' ') {
            end--;
        }
        return Integer.parseInt(line, start, end, 16);
    }

    private void parseImageLineSingle(String line, int width, int[] singleColors, HashMap<String, Integer> fallbackColors, int index) {
        int offset = index * 4 * width;
        final byte[] out = this.bytes;
        for (int i = 0; i < width; i++) {
            final char c = line.charAt(i);
            final int color;
            if (c < 128) {
                color = singleColors[c];
            } else {
                color = fallbackColors.get(line.substring(i, i + 1));
            }
            final int o = offset + (i << 2);
            out[o] = (byte) ((color & 0x00ff0000) >> 16);
            out[o + 1] = (byte) ((color & 0x0000ff00) >> 8);
            out[o + 2] = (byte) (color & 0x000000ff);
            out[o + 3] = (byte) 0xff;
        }
    }

    private void parseImageLineDouble(String line, int width, int[] doubleColors, HashMap<String, Integer> fallbackColors, int index) {
        int offset = index * 4 * width;
        final byte[] out = this.bytes;
        for (int i = 0; i < width; i++) {
            final int p = i << 1;
            final char c0 = line.charAt(p);
            final char c1 = line.charAt(p + 1);
            final int color;
            if (((c0 | c1) & ~0x7F) == 0) {
                color = doubleColors[(c0 << 7) | c1];
            } else {
                color = fallbackColors.get(line.substring(p, p + 2));
            }
            final int o = offset + (i << 2);
            out[o] = (byte) ((color & 0x00ff0000) >> 16);
            out[o + 1] = (byte) ((color & 0x0000ff00) >> 8);
            out[o + 2] = (byte) (color & 0x000000ff);
            out[o + 3] = (byte) 0xff;
        }
    }

    private void parseImageLinePacked(String line, int width, int cpp, HashMap<Integer, Integer> packedColors,
        HashMap<String, Integer> fallbackColors, int index) {
        int offset = index * 4 * width;
        final byte[] out = this.bytes;
        for (int i = 0; i < width; i++) {
            final int start = i * cpp;
            int packed = 0;
            boolean ascii = true;
            for (int k = 0; k < cpp; k++) {
                final char ch = line.charAt(start + k);
                if (ch >= 128) {
                    ascii = false;
                    break;
                }
                packed = (packed << 8) | ch;
            }
            final int color = ascii ? packedColors.get(packed) : fallbackColors.get(line.substring(start, start + cpp));
            final int o = offset + (i << 2);
            out[o] = (byte) ((color & 0x00ff0000) >> 16);
            out[o + 1] = (byte) ((color & 0x0000ff00) >> 8);
            out[o + 2] = (byte) (color & 0x000000ff);
            out[o + 3] = (byte) 0xff;
        }
    }

    private void parseImageLineFallback(String line, int width, int cpp, HashMap<String, Integer> colors, int index) {
        int offset = index * 4 * width;
        final byte[] out = this.bytes;
        for (int i = 0; i < width; i++) {
            final int start = i * cpp;
            final int color = colors.get(line.substring(start, start + cpp));
            final int o = offset + (i << 2);
            out[o] = (byte) ((color & 0x00ff0000) >> 16);
            out[o + 1] = (byte) ((color & 0x0000ff00) >> 8);
            out[o + 2] = (byte) (color & 0x000000ff);
            out[o + 3] = (byte) 0xff;
        }
    }

    /**
     * @param args
     */
    public static void main(String[] args) {
        if (args.length != 1) {
            System.out.println("usage:\nXPMFile <file>");
            return;
        }

        try {
            String out = args[0].substring(0, args[0].indexOf(".")) + ".raw";
            XPMFile file = XPMFile.load(args[0]);
            try (BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(new File(out)))) {
                bos.write(file.getBytes());
            }

            // showResult(file.getBytes());
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
    /*
     * private static void showResult(byte[] bytes) { final BufferedImage i = new BufferedImage(16, 16,
     * BufferedImage.TYPE_INT_ARGB); int c = 0; for (int y = 0; y < 16; y++) { for (int x = 0; x < 16; x++) {
     * i.setRGB(x, y, (bytes[c] << 16) + (bytes[c + 1] << 8) + (bytes[c + 2] << 0) + (bytes[c + 3] <<
     * 24));//+(128<<24));// c += 4; } } final Frame frame = new Frame("XPM Result"); frame.add(new Canvas() { public
     * void paint(Graphics g) { g.drawImage(i, 0, 0, frame); } }); frame.addWindowListener(new WindowAdapter() { public
     * void windowClosing(WindowEvent e) { frame.dispose(); } }); frame.setSize(100, 100); frame.setVisible(true); }
     */
}
