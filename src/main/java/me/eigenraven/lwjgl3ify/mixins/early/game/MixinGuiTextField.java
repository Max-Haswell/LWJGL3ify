package me.eigenraven.lwjgl3ify.mixins.early.game;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiTextField;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import me.eigenraven.lwjgl3ify.client.GuiTextFieldExt;
import me.eigenraven.lwjgl3ify.client.TextFieldHandler;

@Mixin(GuiTextField.class)
public class MixinGuiTextField implements GuiTextFieldExt {

    @Unique
    private static final int LWJGL3IFY$PREEDIT_COLOR = 0xFFE082;

    @Shadow
    private boolean isFocused;

    @Shadow
    private boolean isEnabled;

    @Shadow
    private boolean visible;

    @Shadow
    private boolean enableBackgroundDrawing;

    @Shadow
    private int cursorCounter;

    @Shadow
    private int enabledColor;

    @Shadow
    private int disabledColor;

    @Shadow
    @Final
    private FontRenderer field_146211_a;

    @Shadow
    private String text;

    @Shadow
    private int lineScrollOffset;

    @Shadow
    private int cursorPosition;

    @Override
    public int lwjgl3ify$getCaretOffset() {
        final GuiTextField self = (GuiTextField) (Object) this;
        final FontRenderer font = field_146211_a != null ? field_146211_a : Minecraft.getMinecraft().fontRenderer;
        if (font == null || text == null) {
            return 0;
        }
        final int scroll = Math.max(0, Math.min(lineScrollOffset, text.length()));
        final String visibleText = font.trimStringToWidth(text.substring(scroll), self.getWidth());
        final int caret = Math.max(0, Math.min(cursorPosition - scroll, visibleText.length()));
        return font.getStringWidth(visibleText.substring(0, caret));
    }

    @Inject(method = "setFocused", at = @At("HEAD"))
    private void lwjgl3ify$onFocusChange(boolean nowFocused, CallbackInfo ci) {
        final GuiTextField self = (GuiTextField) (Object) this;
        final boolean wasFocused = isFocused;
        if (nowFocused) {
            TextFieldHandler.setFocusedTextField(self);
        }
        if (nowFocused == wasFocused) {
            return;
        }
        if (nowFocused) {
            TextFieldHandler.consumeTextBuffer();
            TextFieldHandler.beginTextInput();
        } else {
            TextFieldHandler.endTextInput(self);
        }
    }

    @Inject(method = "drawTextBox", at = @At("HEAD"), cancellable = true)
    private void lwjgl3ify$drawWithPreedit(CallbackInfo ci) {
        final GuiTextField self = (GuiTextField) (Object) this;
        if (!visible || !isFocused) {
            return;
        }
        final String preedit = TextFieldHandler.getPreeditTextFor(self);
        if (preedit.isEmpty()) {
            return;
        }
        final FontRenderer font = field_146211_a != null ? field_146211_a
            : (Minecraft.getMinecraft() != null ? Minecraft.getMinecraft().fontRenderer : null);
        if (font == null) {
            return;
        }

        if (enableBackgroundDrawing) {
            Gui.drawRect(
                self.xPosition - 1,
                self.yPosition - 1,
                self.xPosition + self.width + 1,
                self.yPosition + self.height + 1,
                -6250336);
            Gui.drawRect(
                self.xPosition,
                self.yPosition,
                self.xPosition + self.width,
                self.yPosition + self.height,
                -16777216);
        }

        final int color = isEnabled ? enabledColor : disabledColor;
        final int textX = enableBackgroundDrawing ? self.xPosition + 4 : self.xPosition;
        final int textY = enableBackgroundDrawing ? self.yPosition + (self.height - 8) / 2 : self.yPosition;
        final int bgRight = enableBackgroundDrawing ? self.xPosition + self.width - 4 : self.xPosition + self.width;
        final int maxTotalWidth = Math.max(0, bgRight - textX);

        String visiblePreedit = font.trimStringToWidth(preedit, maxTotalWidth);
        if (visiblePreedit.isEmpty()) {
            ci.cancel();
            return;
        }
        int preeditWidth = font.getStringWidth(visiblePreedit);
        int remainingForText = Math.max(0, maxTotalWidth - preeditWidth);

        final String safeText = text != null ? text : "";
        final int cursorAbs = Math.max(0, Math.min(cursorPosition, safeText.length()));
        final String beforeFull = safeText.substring(0, cursorAbs);
        // Keep the tail of text before the cursor visible so the active caret and preedit are never clipped off-screen
        String before = lwjgl3ify$trimTailToWidth(font, beforeFull, remainingForText);
        int beforeWidth = font.getStringWidth(before);
        int maxAfterWidth = Math.max(0, maxTotalWidth - beforeWidth - preeditWidth);
        String after = font.trimStringToWidth(safeText.substring(cursorAbs), maxAfterWidth);

        int curX = textX;
        if (!before.isEmpty()) {
            font.drawStringWithShadow(before, curX, textY, color);
            curX += beforeWidth;
        }

        final int preeditX = curX;
        font.drawStringWithShadow(visiblePreedit, preeditX, textY, LWJGL3IFY$PREEDIT_COLOR);
        if (preeditWidth > 0) {
            Gui.drawRect(
                preeditX,
                textY + font.FONT_HEIGHT,
                Math.min(bgRight, preeditX + preeditWidth),
                textY + font.FONT_HEIGHT + 1,
                LWJGL3IFY$PREEDIT_COLOR);
        }
        curX += preeditWidth;

        if (!after.isEmpty() && curX < bgRight) {
            font.drawStringWithShadow(after, curX, textY, color);
        }

        if (cursorCounter / 6 % 2 == 0) {
            final int caretX = Math.min(bgRight, preeditX + preeditWidth);
            Gui.drawRect(caretX, textY - 1, caretX + 1, textY + 1 + font.FONT_HEIGHT, -3092272);
        }

        ci.cancel();
    }

    @Unique
    private static String lwjgl3ify$trimTailToWidth(FontRenderer font, String str, int maxWidth) {
        if (str == null || str.isEmpty() || maxWidth <= 0) {
            return "";
        }
        if (font.getStringWidth(str) <= maxWidth) {
            return str;
        }
        int start = str.length();
        int width = 0;
        while (start > 0) {
            char c = str.charAt(start - 1);
            int cw = font.getCharWidth(c);
            if (cw < 0) {
                break;
            }
            if (width + cw > maxWidth) {
                break;
            }
            width += cw;
            start--;
        }
        return str.substring(start);
    }

    @Redirect(
        method = "textboxKeyTyped",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiTextField;writeText(Ljava/lang/String;)V"),
        slice = @Slice(
            from = @At(value = "INVOKE", target = "Lnet/minecraft/util/ChatAllowedCharacters;isAllowedCharacter(C)Z")))
    private void lwjgl3ify$denyStandardTextInput(GuiTextField instance, String s) {
        // Inject queued IME text input; fall back to standard text input if SDL text input is inactive
        final GuiTextField self = (GuiTextField) (Object) this;
        if (!TextFieldHandler.isTextInputActive() || !TextFieldHandler.isSdlTextInputActive()) {
            if (s != null && !s.isEmpty()) {
                self.writeText(s);
            }
            return;
        }
        final String queued = TextFieldHandler.consumeTextBuffer();
        if (!queued.isEmpty()) {
            self.writeText(queued);
        }
    }
}
