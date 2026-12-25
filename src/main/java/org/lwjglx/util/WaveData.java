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

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;

import org.lwjgl.openal.AL11;

// import com.sun.media.sound.WaveFileReader;

/**
 *
 * Utitlity class for loading wavefiles.
 *
 * @author Brian Matzon <brian@matzon.dk>
 * @version $Revision$ $Id$
 */
public class WaveData {

    /** actual wave data */
    public final ByteBuffer data;

    /** format type of data */
    public final int format;

    /** sample rate of data */
    public final int samplerate;

    /**
     * Creates a new WaveData
     *
     * @param data       actual wavedata
     * @param format     format of wave data
     * @param samplerate sample rate of data
     */
    private WaveData(ByteBuffer data, int format, int samplerate) {
        this.data = data;
        this.format = format;
        this.samplerate = samplerate;
    }

    /**
     * Disposes the wavedata
     */
    public void dispose() {
        data.clear();
    }

    /**
     * Creates a WaveData container from the specified url
     *
     * @param path URL to file
     * @return WaveData containing data, or null if a failure occured
     */
    public static WaveData create(URL path) {
        if (path == null) {
            return null;
        }
        try (AudioInputStream ais = AudioSystem.getAudioInputStream(path)) {
            return create(ais);
        } catch (Exception e) {
            org.lwjglx.LWJGLUtil.log("Unable to create from: " + path + ", " + e.getMessage());
            return null;
        }
    }

    /**
     * Creates a WaveData container from the specified in the classpath
     *
     * @param path path to file (relative, and in classpath)
     * @return WaveData containing data, or null if a failure occured
     */
    public static WaveData create(String path) {
        if (path == null) {
            return null;
        }
        ClassLoader cl = Thread.currentThread()
            .getContextClassLoader();
        if (cl == null) {
            cl = WaveData.class.getClassLoader();
        }
        if (cl == null) {
            return null;
        }
        return create(cl.getResource(path));
    }

    /**
     * Creates a WaveData container from the specified inputstream
     *
     * @param is InputStream to read from
     * @return WaveData containing data, or null if a failure occured
     */
    public static WaveData create(InputStream is) {
        if (is == null) {
            return null;
        }
        try (AudioInputStream ais = AudioSystem.getAudioInputStream(is)) {
            return create(ais);
        } catch (Exception e) {
            org.lwjglx.LWJGLUtil.log("Unable to create from inputstream, " + e.getMessage());
            return null;
        }
    }

    /**
     * Creates a WaveData container from the specified bytes
     *
     * @param buffer array of bytes containing the complete wave file
     * @return WaveData containing data, or null if a failure occured
     */
    public static WaveData create(byte[] buffer) {
        if (buffer == null || buffer.length == 0) {
            return null;
        }
        try (AudioInputStream ais = AudioSystem
            .getAudioInputStream(new BufferedInputStream(new ByteArrayInputStream(buffer)))) {
            return create(ais);
        } catch (Exception e) {
            org.lwjglx.LWJGLUtil.log("Unable to create from byte array, " + e.getMessage());
            return null;
        }
    }

    /**
     * Creates a WaveData container from the specified ByetBuffer. If the buffer is backed by an array, it will be used
     * directly, else the contents of the buffer will be copied using get(byte[]).
     *
     * @param buffer ByteBuffer containing sound file
     * @return WaveData containing data, or null if a failure occured
     */
    public static WaveData create(ByteBuffer buffer) {
        if (buffer == null) {
            return null;
        }
        try {
            ByteBuffer dup = buffer.duplicate();
            byte[] bytes;
            if (dup.hasArray()) {
                int offset = dup.arrayOffset() + dup.position();
                int len = dup.remaining();
                if (offset == 0 && len == dup.array().length) {
                    bytes = dup.array();
                } else {
                    bytes = new byte[len];
                    System.arraycopy(dup.array(), offset, bytes, 0, len);
                }
            } else {
                bytes = new byte[dup.remaining()];
                dup.get(bytes);
            }
            return create(bytes);
        } catch (Exception e) {
            org.lwjglx.LWJGLUtil.log("Unable to create from ByteBuffer, " + e.getMessage());
            return null;
        }
    }

    /**
     * Creates a WaveData container from the specified stream
     *
     * @param ais AudioInputStream to read from
     * @return WaveData containing data, or null if a failure occured
     */
    public static WaveData create(AudioInputStream ais) {
        if (ais == null) {
            return null;
        }
        try {
            // get format of data
            AudioFormat audioformat = ais.getFormat();
            if (audioformat == null) {
                return null;
            }

            // get channels
            int channels = 0;
            if (audioformat.getChannels() == 1) {
                if (audioformat.getSampleSizeInBits() == 8) {
                    channels = AL11.AL_FORMAT_MONO8;
                } else if (audioformat.getSampleSizeInBits() == 16) {
                    channels = AL11.AL_FORMAT_MONO16;
                } else {
                    return null;
                }
            } else if (audioformat.getChannels() == 2) {
                if (audioformat.getSampleSizeInBits() == 8) {
                    channels = AL11.AL_FORMAT_STEREO8;
                } else if (audioformat.getSampleSizeInBits() == 16) {
                    channels = AL11.AL_FORMAT_STEREO16;
                } else {
                    return null;
                }
            } else {
                return null;
            }

            // read data into buffer
            ByteBuffer buffer;
            try {
                int available = ais.available();
                if (available <= 0) {
                    long frameLen = ais.getFrameLength();
                    if (frameLen > 0) {
                        long byteLen = frameLen * audioformat.getFrameSize();
                        available = byteLen > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) byteLen;
                    } else {
                        available = 4096;
                    }
                }
                byte[] buf = new byte[Math.max(0, available)];
                int total = 0;
                int read;
                while ((read = ais.read(buf, total, buf.length - total)) != -1) {
                    if (read > 0) {
                        total += read;
                    } else {
                        int next = ais.read();
                        if (next == -1) {
                            break;
                        }
                        if (total == buf.length) {
                            buf = java.util.Arrays.copyOf(buf, Math.max(1, buf.length * 2));
                        }
                        buf[total++] = (byte) next;
                    }
                    if (total == buf.length) {
                        int peekByte = ais.read();
                        if (peekByte == -1) {
                            break;
                        }
                        buf = java.util.Arrays.copyOf(buf, Math.max(1, buf.length * 2));
                        buf[total++] = (byte) peekByte;
                    }
                }
                if (total != buf.length) {
                    buf = java.util.Arrays.copyOf(buf, total);
                }
                buffer = convertAudioBytes(
                    buf,
                    audioformat.getSampleSizeInBits() == 16,
                    audioformat.isBigEndian() ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN);
            } catch (IOException ioe) {
                return null;
            }

            return new WaveData(buffer, channels, (int) audioformat.getSampleRate());
        } finally {
            try {
                ais.close();
            } catch (IOException ignored) {}
        }
    }

    private static ByteBuffer convertAudioBytes(byte[] audio_bytes, boolean two_bytes_data, ByteOrder order) {
        ByteBuffer dest = ByteBuffer.allocateDirect(audio_bytes.length);
        final ByteOrder nativeOrder = ByteOrder.nativeOrder();
        dest.order(nativeOrder);
        if (!two_bytes_data || order == nativeOrder) {
            dest.put(audio_bytes, 0, audio_bytes.length);
        } else {
            ByteBuffer src = ByteBuffer.wrap(audio_bytes);
            src.order(order);
            ShortBuffer dest_short = dest.asShortBuffer();
            ShortBuffer src_short = src.asShortBuffer();
            while (src_short.hasRemaining()) dest_short.put(src_short.get());
        }
        dest.rewind();
        return dest;
    }
}
