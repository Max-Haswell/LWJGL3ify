package me.eigenraven.lwjgl3ify.textures;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.ReadableByteChannel;

import javax.imageio.ImageIO;

import org.apache.commons.io.IOUtils;
import org.lwjgl.PointerBuffer;
import org.lwjgl.sdl.SDLCPUInfo;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.Platform;
import org.lwjgl.util.spng.SPNG;
import org.lwjgl.util.spng.spng_ihdr;

import me.eigenraven.lwjgl3ify.Lwjgl3ify;
import me.eigenraven.lwjgl3ify.rfb.StartupProfiler;

public class NativeBackedImage extends BufferedImage implements AutoCloseable {

    private static volatile Boolean spngCpuSupported = null;
    private static volatile boolean loggedFallback = false;
    private static final boolean IS_BIG_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.BIG_ENDIAN;
    private static final ThreadLocal<byte[]> PNG_READ_SCRATCH = ThreadLocal.withInitial(() -> new byte[8192]);
    private static final int RGB_CHUNK_PIXELS = 2048;

    /**
     * Checks whether the host CPU supports the SSE4.2 / AVX / AVX2 instructions required by LWJGL's bundled libspng.
     * Prevents EXCEPTION_ILLEGAL_INSTRUCTION crashes on older x86 CPUs by allowing callers to fall back to ImageIO.
     */
    public static boolean isSpngCpuSupported() {
        Boolean cached = spngCpuSupported;
        if (cached != null) {
            return cached;
        }
        boolean supported;
        try {
            final Platform.Architecture arch = Platform.getArchitecture();
            if (arch == Platform.Architecture.X64 || arch == Platform.Architecture.X86) {
                supported = SDLCPUInfo.SDL_HasSSE42() && SDLCPUInfo.SDL_HasAVX() && SDLCPUInfo.SDL_HasAVX2();
            } else {
                supported = true;
            }
        } catch (Throwable t) {
            supported = false;
        }
        spngCpuSupported = supported;
        if (!supported) {
            Lwjgl3ify.LOG.warn(
                "CPU does not support SSE4.2/AVX/AVX2 required by libspng; falling back to standard ImageIO PNG decoding.");
        }
        return supported;
    }

    private final int width;
    private final int height;
    private long pointer;
    private IntBuffer intView;
    private final int sizeBytes;

    private NativeBackedImage(int width, int height, long pointer) {
        super(width, height, TYPE_INT_ARGB);
        this.width = width;
        this.height = height;
        this.pointer = pointer;
        this.intView = MemoryUtil.memIntBuffer(pointer, width * height);

        // 4 channels: RGBA
        this.sizeBytes = width * height * 4;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    private static int rgbaNativeToArgb(int nativeRgba) {
        // SPNG_FMT_RGBA8 stores bytes [R, G, B, A] sequentially in memory.
        if (IS_BIG_ENDIAN) {
            return ((nativeRgba & 0x000000FF) << 24) | ((nativeRgba & 0xFF000000) >>> 8)
                | ((nativeRgba & 0x00FF0000) >>> 8)
                | ((nativeRgba & 0x0000FF00) >>> 8);
        }
        // Little-endian: memGetInt reads [R, G, B, A] as 0xAABBGGRR -> return 0xAARRGGBB
        return (nativeRgba & 0xFF00FF00) | ((nativeRgba & 0x000000FF) << 16) | ((nativeRgba >>> 16) & 0x000000FF);
    }

    private static int argbToRgbaNative(int argb) {
        int a = (argb >>> 24) & 0xFF;
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        if (IS_BIG_ENDIAN) {
            return (r << 24) | (g << 16) | (b << 8) | a;
        }
        // Little-endian: write [R, G, B, A] in memory as (A << 24) | (B << 16) | (G << 8) | R
        return (a << 24) | (b << 16) | (g << 8) | r;
    }

    private void checkOpen() {
        if (this.pointer == 0L) {
            throw new IllegalStateException("NativeBackedImage has already been closed");
        }
    }

    @Override
    public int[] getRGB(int startX, int startY, int w, int h, int[] rgbArray, int offset, int scansize) {
        if (rgbArray == null) {
            rgbArray = new int[offset + h * scansize];
        }
        if (w <= 0 || h <= 0) {
            return rgbArray;
        }
        checkOpen();
        checkBounds(startX, startY);
        checkBounds(startX + w - 1, startY + h - 1);

        final IntBuffer view = this.intView;
        final int imgWidth = this.width;

        if (startX == 0 && w == imgWidth && scansize == imgWidth) {
            final int totalPixels = w * h;
            int srcIdx = startY * imgWidth;
            int outIdx = offset;
            int remaining = totalPixels;
            if (!IS_BIG_ENDIAN) {
                while (remaining > 0) {
                    final int chunk = Math.min(remaining, RGB_CHUNK_PIXELS);
                    view.get(srcIdx, rgbArray, outIdx, chunk);
                    final int end = outIdx + chunk;
                    for (int i = outIdx; i < end; i++) {
                        final int color = rgbArray[i];
                        rgbArray[i] = (color & 0xFF00FF00) | ((color & 0x000000FF) << 16) | ((color >>> 16) & 0x000000FF);
                    }
                    srcIdx += chunk;
                    outIdx = end;
                    remaining -= chunk;
                }
            } else {
                while (remaining > 0) {
                    final int chunk = Math.min(remaining, RGB_CHUNK_PIXELS);
                    view.get(srcIdx, rgbArray, outIdx, chunk);
                    final int end = outIdx + chunk;
                    for (int i = outIdx; i < end; i++) {
                        rgbArray[i] = rgbaNativeToArgb(rgbArray[i]);
                    }
                    srcIdx += chunk;
                    outIdx = end;
                    remaining -= chunk;
                }
            }
        } else {
            int srcIdx = startX + startY * imgWidth;
            if (!IS_BIG_ENDIAN) {
                for (int dy = 0; dy < h; dy++) {
                    int outIdx = offset + dy * scansize;
                    int curSrc = srcIdx;
                    int xRem = w;
                    while (xRem > 0) {
                        final int chunk = Math.min(xRem, RGB_CHUNK_PIXELS);
                        view.get(curSrc, rgbArray, outIdx, chunk);
                        final int end = outIdx + chunk;
                        for (int i = outIdx; i < end; i++) {
                            final int color = rgbArray[i];
                            rgbArray[i] = (color & 0xFF00FF00) | ((color & 0x000000FF) << 16)
                                | ((color >>> 16) & 0x000000FF);
                        }
                        curSrc += chunk;
                        outIdx = end;
                        xRem -= chunk;
                    }
                    srcIdx += imgWidth;
                }
            } else {
                for (int dy = 0; dy < h; dy++) {
                    int outIdx = offset + dy * scansize;
                    int curSrc = srcIdx;
                    int xRem = w;
                    while (xRem > 0) {
                        final int chunk = Math.min(xRem, RGB_CHUNK_PIXELS);
                        view.get(curSrc, rgbArray, outIdx, chunk);
                        final int end = outIdx + chunk;
                        for (int i = outIdx; i < end; i++) {
                            rgbArray[i] = rgbaNativeToArgb(rgbArray[i]);
                        }
                        curSrc += chunk;
                        outIdx = end;
                        xRem -= chunk;
                    }
                    srcIdx += imgWidth;
                }
            }
        }

        return rgbArray;
    }

    @Override
    public int getRGB(int x, int z) {
        checkOpen();
        checkBounds(x, z);

        return rgbaNativeToArgb(this.intView.get(x + z * width));
    }

    @Override
    public void setRGB(int x, int z, int rgb) {
        checkOpen();
        checkBounds(x, z);

        this.intView.put(x + z * width, argbToRgbaNative(rgb));
    }

    @Override
    public BufferedImage getSubimage(int x, int y, int w, int h) {
        throw new UnsupportedOperationException("Not implemented");
    }

    @Override
    public void close() {
        if (this.pointer != 0L) {
            MemoryUtil.nmemFree(this.pointer);

            this.pointer = 0L;
            this.intView = null;
        }
    }

    private void checkBounds(int x, int z) {
        if (x < 0 || x >= this.width || z < 0 || z >= this.height) {
            throw new IllegalStateException(
                "Out of bounds: " + x + ", " + z + " (width: " + this.width + ", height: " + this.height + ")");
        }
    }

    // Parsing

    static final int MAX_IMAGE_DIM = 32768;

    private static final void spngCheck(int ec) throws IOException {
        if (ec == 0) {
            return;
        }
        throw new IOException("Error while decoding PNG data: " + SPNG.spng_strerror(ec));
    }

    public static NativeBackedImage make(byte[] pngBytes) throws IOException {
        if (!isSpngCpuSupported()) {
            throw new IOException("Host CPU lacks SSE4.2/AVX/AVX2 required by libspng");
        }
        if (pngBytes == null || pngBytes.length == 0) {
            throw new IOException("Empty PNG data buffer");
        }
        final long startNanos = StartupProfiler.isEnabled() ? System.nanoTime() : 0L;
        ByteBuffer imgBuf = null;
        try {
            imgBuf = MemoryUtil.memAlloc(pngBytes.length);
            imgBuf.put(pngBytes);
            imgBuf.flip();
            return decodeDirectBuffer(imgBuf, startNanos);
        } finally {
            if (imgBuf != null) {
                MemoryUtil.memFree(imgBuf);
            }
        }
    }

    /**
     * Fast PNG decode directly from an {@link InputStream} into a single native direct buffer without intermediate
     * heap array copies. Falls back cleanly to {@link ImageIO#read(InputStream)} if libspng rejects a non-standard PNG.
     */
    public static BufferedImage decodePngFast(InputStream stream) throws IOException {
        if (stream == null) {
            throw new IOException("Null image stream");
        }
        if (!isSpngCpuSupported()) {
            try {
                return ImageIO.read(stream);
            } finally {
                IOUtils.closeQuietly(stream);
            }
        }
        final long startNanos = StartupProfiler.isEnabled() ? System.nanoTime() : 0L;
        ByteBuffer imgBuf = null;
        boolean readCompleted = false;
        try {
            if (stream instanceof FileInputStream) {
                final FileChannel fileChannel = ((FileInputStream) stream).getChannel();
                final long fileSize = fileChannel.size();
                if (fileSize < 0L || fileSize > Integer.MAX_VALUE - 8L) {
                    throw new IOException("PNG file size out of bounds: " + fileSize);
                }
                imgBuf = MemoryUtil.memAlloc(Math.max(4096, (int) fileSize + 1));
                while (fileChannel.read(imgBuf) != -1) {
                    if (imgBuf.remaining() == 0) {
                        final int newCap = Math.max(imgBuf.capacity() * 2, imgBuf.position() + 4096);
                        if (newCap < 0 || newCap > Integer.MAX_VALUE - 8) {
                            throw new IOException("PNG stream exceeds maximum buffer size");
                        }
                        imgBuf = MemoryUtil.memRealloc(imgBuf, newCap);
                    }
                }
            } else if (stream instanceof ByteArrayInputStream && stream.available() > 0) {
                imgBuf = MemoryUtil.memAlloc(stream.available());
                final byte[] scratch = PNG_READ_SCRATCH.get();
                while (true) {
                    final int read = stream.read(scratch, 0, scratch.length);
                    if (read < 0) {
                        break;
                    }
                    if (read == 0) {
                        continue;
                    }
                    if (imgBuf.remaining() < read) {
                        final int newCap = Math.max(imgBuf.capacity() * 2, imgBuf.position() + read);
                        if (newCap < 0 || newCap > Integer.MAX_VALUE - 8) {
                            throw new IOException("PNG stream exceeds maximum buffer size");
                        }
                        imgBuf = MemoryUtil.memRealloc(imgBuf, newCap);
                    }
                    imgBuf.put(scratch, 0, read);
                }
            } else {
                int allocSize = 4096;
                try {
                    final int avail = stream.available();
                    if (avail > 0) {
                        allocSize = Math.max(4096, Math.min(16 * 1024 * 1024, avail + 1));
                    }
                } catch (IOException ignored) {}
                imgBuf = MemoryUtil.memAlloc(allocSize);
                final byte[] scratch = PNG_READ_SCRATCH.get();
                while (true) {
                    final int read = stream.read(scratch, 0, scratch.length);
                    if (read < 0) {
                        break;
                    }
                    if (read == 0) {
                        continue;
                    }
                    if (imgBuf.remaining() < read) {
                        int newCap = Math.max(imgBuf.capacity() * 2, imgBuf.position() + read);
                        if (newCap < 0 || newCap > Integer.MAX_VALUE - 8) {
                            throw new IOException("PNG stream exceeds maximum buffer size");
                        }
                        imgBuf = MemoryUtil.memRealloc(imgBuf, newCap);
                    }
                    imgBuf.put(scratch, 0, read);
                }
            }
            imgBuf.flip();
            readCompleted = true;
            if (!imgBuf.hasRemaining()) {
                throw new IOException("Empty PNG data buffer");
            }
            return decodeDirectBuffer(imgBuf, startNanos);
        } catch (Throwable spngError) {
            if (readCompleted && imgBuf != null && imgBuf.hasRemaining()) {
                if (!loggedFallback) {
                    loggedFallback = true;
                    Lwjgl3ify.LOG.warn(
                        "libspng failed to decode a texture image ({}); falling back to standard ImageIO PNG decoding.",
                        spngError.toString());
                } else {
                    Lwjgl3ify.LOG.debug("libspng failed to decode a texture image, falling back to ImageIO", spngError);
                }
                final int rem = imgBuf.remaining();
                final byte[] fallbackBytes = new byte[rem];
                imgBuf.get(fallbackBytes);
                final BufferedImage fallback = ImageIO.read(new ByteArrayInputStream(fallbackBytes));
                if (fallback == null) {
                    if (spngError instanceof IOException ioe) {
                        throw ioe;
                    }
                    if (spngError instanceof Error err) {
                        throw err;
                    }
                    throw new RuntimeException(spngError);
                }
                return fallback;
            }
            if (spngError instanceof IOException ioe) {
                throw ioe;
            }
            if (spngError instanceof Error err) {
                throw err;
            }
            throw new RuntimeException(spngError);
        } finally {
            if (imgBuf != null) {
                MemoryUtil.memFree(imgBuf);
            }
            IOUtils.closeQuietly(stream);
        }
    }

    public static NativeBackedImage make(InputStream stream) throws IOException {
        if (!isSpngCpuSupported()) {
            IOUtils.closeQuietly(stream);
            throw new IOException("Host CPU lacks SSE4.2/AVX/AVX2 required by libspng");
        }
        final long startNanos = StartupProfiler.isEnabled() ? System.nanoTime() : 0L;
        ByteBuffer imgBuf = null;

        try {
            if (stream instanceof ByteArrayInputStream) {
                final int avail = stream.available();
                if (avail > 0) {
                    imgBuf = MemoryUtil.memAlloc(avail);
                    final byte[] tmp = PNG_READ_SCRATCH.get();
                    while (true) {
                        final int read = stream.read(tmp, 0, tmp.length);
                        if (read < 0) {
                            break;
                        }
                        if (read == 0) {
                            continue;
                        }
                        if (imgBuf.remaining() < read) {
                            final int newCap = Math.max(imgBuf.capacity() * 2, imgBuf.position() + read);
                            if (newCap < 0 || newCap > Integer.MAX_VALUE - 8) {
                                throw new IOException("PNG stream exceeds maximum buffer size");
                            }
                            imgBuf = MemoryUtil.memRealloc(imgBuf, newCap);
                        }
                        imgBuf.put(tmp, 0, read);
                    }
                    imgBuf.flip();
                } else {
                    imgBuf = readResource(stream);
                }
            } else {
                imgBuf = readResource(stream);
            }
            return decodeDirectBuffer(imgBuf, startNanos);
        } finally {
            // free
            if (imgBuf != null) {
                MemoryUtil.memFree(imgBuf);
            }
            IOUtils.closeQuietly(stream);
        }
    }

    private static NativeBackedImage decodeDirectBuffer(ByteBuffer imgBuf, long startNanos) throws IOException {
        try (MemoryStack memoryStack = MemoryStack.stackPush()) {
            PointerBuffer outSize = memoryStack.mallocPointer(1);
            spng_ihdr ihdr = spng_ihdr.calloc(memoryStack);

            long ctx = SPNG.spng_ctx_new(0);
            if (ctx == 0L) {
                throw new IOException("Failed to allocate libspng context");
            }
            long imageBuffer = 0L;
            boolean success = false;
            try {
                spngCheck(SPNG.spng_set_image_limits(ctx, 2_097_152, 2_097_152));
                // 1 GB PNG file ought to be enough for anyone
                spngCheck(SPNG.spng_set_chunk_limits(ctx, 1 << 30, 1 << 30));
                spngCheck(SPNG.spng_set_png_buffer(ctx, imgBuf));
                spngCheck(SPNG.spng_decoded_image_size(ctx, SPNG.SPNG_FMT_RGBA8, outSize));
                final long outSizeLong = outSize.get(0);
                if (outSizeLong <= 0L || outSizeLong > (long) MAX_IMAGE_DIM * (long) MAX_IMAGE_DIM) {
                    throw new IOException(
                        String.format(
                            "Could not load image: output buffer size %d invalid or larger than max supported %d x %d",
                            outSizeLong,
                            MAX_IMAGE_DIM,
                            MAX_IMAGE_DIM));
                }
                final int outSizeI = Math.toIntExact(outSizeLong);
                spngCheck(SPNG.spng_get_ihdr(ctx, ihdr));
                if (ihdr.width() <= 0 || ihdr.height() <= 0) {
                    throw new IOException("Invalid PNG dimensions: " + ihdr.width() + "x" + ihdr.height());
                }

                imageBuffer = MemoryUtil.nmemAlloc(outSizeI);
                if (imageBuffer == 0L) {
                    throw new IOException("Failed to allocate " + outSizeI + " bytes for decoded PNG");
                }
                final int decodeEc = SPNG.nspng_decode_image(
                    ctx,
                    imageBuffer,
                    outSizeI,
                    SPNG.SPNG_FMT_RGBA8,
                    SPNG.SPNG_DECODE_TRNS | SPNG.SPNG_DECODE_GAMMA);
                spngCheck(decodeEc);
                NativeBackedImage img = new NativeBackedImage(ihdr.width(), ihdr.height(), imageBuffer);
                success = true;
                if (startNanos != 0L) {
                    StartupProfiler.recordPngDecode(System.nanoTime() - startNanos);
                }
                return img;
            } finally {
                SPNG.spng_ctx_free(ctx);
                if (!success && imageBuffer != 0L) {
                    MemoryUtil.nmemFree(imageBuffer);
                }
            }
        }
    }

    private static ByteBuffer readResource(InputStream inputStream) throws IOException {
        ByteBuffer byteBuffer = null;
        try {
            if (inputStream instanceof FileInputStream) {
                FileChannel fileChannel = ((FileInputStream) inputStream).getChannel();
                long fileSize = fileChannel.size();
                if (fileSize < 0L || fileSize > Integer.MAX_VALUE - 8L) {
                    throw new IOException("PNG file size out of bounds: " + fileSize);
                }
                int allocSize = Math.max(4096, (int) fileSize + 1);
                byteBuffer = MemoryUtil.memAlloc(allocSize);

                while (fileChannel.read(byteBuffer) != -1) {
                    if (byteBuffer.remaining() == 0) {
                        int newCap = byteBuffer.capacity() * 2;
                        if (newCap < 0 || newCap > Integer.MAX_VALUE - 8) {
                            throw new IOException("PNG stream exceeds maximum buffer size");
                        }
                        byteBuffer = MemoryUtil.memRealloc(byteBuffer, newCap);
                    }
                }
            } else {
                int allocSize = 4096;
                try {
                    allocSize = Math.max(4096, Math.min(16 * 1024 * 1024, inputStream.available()));
                } catch (IOException ignored) {}

                byteBuffer = MemoryUtil.memAlloc(allocSize);
                ReadableByteChannel readableByteChannel = new FastByteChannel(inputStream);

                while (readableByteChannel.read(byteBuffer) != -1) {
                    // If we've filled the buffer, make it twice as large and re-parse
                    if (byteBuffer.remaining() == 0) {
                        int newCap = byteBuffer.capacity() * 2;
                        if (newCap < 0 || newCap > Integer.MAX_VALUE - 8) {
                            throw new IOException("PNG stream exceeds maximum buffer size");
                        }
                        byteBuffer = MemoryUtil.memRealloc(byteBuffer, newCap);
                    }
                }
            }

            byteBuffer.flip();
            return byteBuffer;
        } catch (Throwable t) {
            if (byteBuffer != null) {
                MemoryUtil.memFree(byteBuffer);
            }
            throw t;
        }
    }
}
