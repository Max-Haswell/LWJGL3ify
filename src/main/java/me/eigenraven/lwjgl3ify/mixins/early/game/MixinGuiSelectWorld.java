package me.eigenraven.lwjgl3ify.mixins.early.game;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces Unicode Narrow No-Break Space (U+202F) with a regular space in world selection timestamps (and all GUI
 * strings drawn via Gui.drawString / Gui.drawCenteredString) so Java 20+ CLDR locales render dates cleanly (#405).
 */
@Mixin(Gui.class)
public class MixinGuiSelectWorld {

    @Unique
    private static final String LWJGL3IFY$NNBSP = String.valueOf((char) 0x202F);

    @Unique
    private static String lwjgl3ify$sanitize(String text) {
        return text != null && text.indexOf((char) 0x202F) >= 0 ? text.replace(LWJGL3IFY$NNBSP, " ") : null;
    }

    @Inject(method = "drawString", at = @At("HEAD"), cancellable = true)
    private void lwjgl3ify$drawStringSanitized(
        FontRenderer fontRenderer,
        String text,
        int x,
        int y,
        int color,
        CallbackInfo ci) {
        final String sanitized = lwjgl3ify$sanitize(text);
        if (sanitized != null) {
            fontRenderer.drawStringWithShadow(sanitized, x, y, color);
            ci.cancel();
        }
    }

    @Inject(method = "drawCenteredString", at = @At("HEAD"), cancellable = true)
    private void lwjgl3ify$drawCenteredStringSanitized(
        FontRenderer fontRenderer,
        String text,
        int x,
        int y,
        int color,
        CallbackInfo ci) {
        final String sanitized = lwjgl3ify$sanitize(text);
        if (sanitized != null) {
            fontRenderer.drawStringWithShadow(sanitized, x - fontRenderer.getStringWidth(sanitized) / 2, y, color);
            ci.cancel();
        }
    }
}
