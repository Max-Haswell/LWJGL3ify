package me.eigenraven.lwjgl3ify.mixins.early.game;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

import javax.imageio.ImageIO;

import net.minecraft.client.renderer.texture.TextureMap;

import org.apache.commons.io.IOUtils;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import me.eigenraven.lwjgl3ify.Lwjgl3ify;
import me.eigenraven.lwjgl3ify.textures.NativeBackedImage;

@Mixin(TextureMap.class)
public abstract class MixinTextureMap {

    @Unique
    private static volatile boolean lwjgl3ify$loggedFallback = false;

    @Redirect(
        method = "loadTextureAtlas",
        at = @At(
            value = "INVOKE",
            target = "Ljavax/imageio/ImageIO;read(Ljava/io/InputStream;)Ljava/awt/image/BufferedImage;",
            remap = false))
    private BufferedImage redirectImageRead(InputStream stream) {
        if (!NativeBackedImage.isSpngCpuSupported()) {
            try {
                return ImageIO.read(stream);
            } catch (IOException ex) {
                throw new RuntimeException(ex);
            } finally {
                IOUtils.closeQuietly(stream);
            }
        }
        try {
            // Buffer the stream so we can fall back cleanly to standard ImageIO if libspng rejects non-standard PNGs
            // or fails on the host CPU (#268, #390).
            final byte[] data = IOUtils.toByteArray(stream);
            try {
                return NativeBackedImage.make(new ByteArrayInputStream(data));
            } catch (Throwable spngError) {
                if (!lwjgl3ify$loggedFallback) {
                    lwjgl3ify$loggedFallback = true;
                    Lwjgl3ify.LOG.warn(
                        "libspng failed to decode a texture image ({}); falling back to standard ImageIO PNG decoding.",
                        spngError.toString());
                } else {
                    Lwjgl3ify.LOG.debug("libspng failed to decode a texture image, falling back to ImageIO", spngError);
                }
                final BufferedImage fallback = ImageIO.read(new ByteArrayInputStream(data));
                if (fallback == null) {
                    if (spngError instanceof IOException) {
                        throw new RuntimeException(spngError);
                    }
                    if (spngError instanceof Error) {
                        throw (Error) spngError;
                    }
                    throw new RuntimeException(spngError);
                }
                return fallback;
            }
        } catch (IOException ex) {
            throw new RuntimeException(ex);
        } finally {
            IOUtils.closeQuietly(stream);
        }
    }
}
