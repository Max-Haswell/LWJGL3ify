package me.eigenraven.lwjgl3ify.mixins.early.game;

import java.awt.image.BufferedImage;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.data.AnimationMetadataSection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import me.eigenraven.lwjgl3ify.Lwjgl3ify;
import me.eigenraven.lwjgl3ify.textures.NativeBackedImage;

@Mixin(TextureAtlasSprite.class)
public class MixinTextureAtlasSprite {

    @Inject(method = "loadSprite", at = @At("TAIL"))
    void cleanupAfterLoadSprite(BufferedImage[] frames, AnimationMetadataSection aniData, boolean anisotropicFiltering,
        CallbackInfo info) {
        if (frames == null) {
            return;
        }
        for (BufferedImage img : frames) {
            if (img instanceof NativeBackedImage nativeImg) {
                nativeImg.close();
            } else if (img instanceof AutoCloseable closeable) {
                try {
                    closeable.close();
                } catch (Throwable e) {
                    Lwjgl3ify.LOG.error("Failed to close native-backed texture image", e);
                }
            }
        }
    }
}
