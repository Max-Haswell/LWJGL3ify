package me.eigenraven.lwjgl3ify.mixins.early.game;

import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiScreenBook;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.ChatAllowedCharacters;

import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import me.eigenraven.lwjgl3ify.api.InputEvents;
import me.eigenraven.lwjgl3ify.client.TextFieldHandler;

@Mixin(GuiScreenBook.class)
public abstract class MixinGuiScreenBook extends GuiScreen implements InputEvents.KeyboardListener {

    @Unique
    private static final int LWJGL3IFY$PREEDIT_COLOR = 0x1E4E8C;

    @Shadow
    private boolean bookIsUnsigned;

    @Shadow
    private boolean field_146481_r;

    @Shadow
    private boolean field_146480_s;

    @Shadow
    private int updateCount;

    @Shadow
    private int bookImageWidth;

    @Shadow
    private int bookImageHeight;

    @Shadow
    private NBTTagList bookPages;

    @Shadow
    private String bookTitle;

    @Unique
    private boolean lwjgl3ify$textInputBegan = false;

    @Shadow
    private void func_146459_b(String p_146459_1_) {}

    @Shadow
    private String func_146456_p() {
        return "";
    }

    @Shadow
    private void updateButtons() {}

    @Inject(method = "initGui", at = @At("HEAD"))
    private void lwjgl3ify$onOpen(CallbackInfo ci) {
        lwjgl3ify$updateImeArea();
        if (bookIsUnsigned) {
            TextFieldHandler.beginTextInput();
            lwjgl3ify$textInputBegan = TextFieldHandler.isTextInputActive();
        }
    }

    @Inject(method = "onGuiClosed", at = @At("HEAD"))
    private void lwjgl3ify$onClose(CallbackInfo ci) {
        TextFieldHandler.clearCustomTextInputArea();
        TextFieldHandler.clearPreedit();
        if (lwjgl3ify$textInputBegan) {
            lwjgl3ify$textInputBegan = false;
            TextFieldHandler.endTextInput(null);
        }
    }

    @Inject(method = "updateScreen", at = @At("TAIL"))
    private void lwjgl3ify$onUpdateScreen(CallbackInfo ci) {
        if (bookIsUnsigned && lwjgl3ify$textInputBegan) {
            lwjgl3ify$updateImeArea();
        }
    }

    @Redirect(
        method = "keyTypedInBook",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/util/ChatAllowedCharacters;isAllowedCharacter(C)Z"))
    private boolean lwjgl3ify$denyStandardTextInputInBook(char character) {
        if (!TextFieldHandler.isTextInputActive() || !TextFieldHandler.isSdlTextInputActive()) {
            return ChatAllowedCharacters.isAllowedCharacter(character);
        }
        return false;
    }

    @Redirect(
        method = "func_146460_c",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/util/ChatAllowedCharacters;isAllowedCharacter(C)Z"))
    private boolean lwjgl3ify$denyStandardTextInputInTitle(char character) {
        if (!TextFieldHandler.isTextInputActive() || !TextFieldHandler.isSdlTextInputActive()) {
            return ChatAllowedCharacters.isAllowedCharacter(character);
        }
        return false;
    }

    @Override
    public void onTextEvent(InputEvents.TextEvent event) {
        if (!bookIsUnsigned || !TextFieldHandler.isTextInputActive()
            || !TextFieldHandler.isSdlTextInputActive()
            || event == null
            || event.text == null
            || event.text.isEmpty()) {
            return;
        }
        final StringBuilder filtered = new StringBuilder(event.text.length());
        for (int i = 0; i < event.text.length(); i++) {
            final char c = event.text.charAt(i);
            if (ChatAllowedCharacters.isAllowedCharacter(c)) {
                filtered.append(c);
            }
        }
        if (filtered.length() == 0) {
            return;
        }
        if (field_146480_s) {
            // Editing book title during signing screen
            final String current = bookTitle != null ? bookTitle : "";
            final int remaining = 16 - current.length();
            if (remaining > 0) {
                final int take = Math.min(remaining, filtered.length());
                bookTitle = current + filtered.substring(0, take);
                field_146481_r = true;
                updateButtons();
            }
        } else if (bookPages != null) {
            func_146459_b(filtered.toString());
        }
        lwjgl3ify$updateImeArea();
    }

    @Override
    public void onTextEditingEvent(InputEvents.TextEditingEvent event) {
        if (!bookIsUnsigned) {
            TextFieldHandler.clearPreedit();
            return;
        }
        TextFieldHandler.onTextEditingEvent(event);
    }

    @Inject(method = "drawScreen", at = @At("TAIL"))
    private void lwjgl3ify$drawPreedit(int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
        if (!bookIsUnsigned || fontRendererObj == null) {
            return;
        }
        final GuiScreen self = (GuiScreen) (Object) this;
        final String preedit = TextFieldHandler.getPreeditTextFor(self);
        if (preedit.isEmpty()) {
            return;
        }
        final int k = (this.width - this.bookImageWidth) / 2;
        final int b0 = 2;

        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        if (field_146480_s) {
            final String title = bookTitle != null ? bookTitle : "";
            final String trimmedPreedit = fontRendererObj.trimStringToWidth(preedit, Math.max(0, 116 - fontRendererObj.getStringWidth(title)));
            if (!trimmedPreedit.isEmpty()) {
                final int titleW = fontRendererObj.getStringWidth(title);
                final int preeditW = fontRendererObj.getStringWidth(trimmedPreedit);
                final int combinedW = titleW + preeditW;
                final int startX = k + 36 + Math.max(0, (116 - combinedW) / 2);
                final int x = startX + titleW;
                final int y = b0 + 48;
                fontRendererObj.drawString(trimmedPreedit, x, y, LWJGL3IFY$PREEDIT_COLOR);
                Gui.drawRect(x, y + fontRendererObj.FONT_HEIGHT - 1, x + preeditW, y + fontRendererObj.FONT_HEIGHT, LWJGL3IFY$PREEDIT_COLOR);
            }
        } else if (bookPages != null) {
            final String withoutCursor = func_146456_p();
            final String combined = withoutCursor + preedit;
            if (fontRendererObj.splitStringWidth(combined + "_", 116) <= 118) {
                // Redraw page area cleanly with underlined preedit appended
                GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
                this.mc.getTextureManager().bindTexture(new net.minecraft.util.ResourceLocation("textures/gui/book.png"));
                this.drawTexturedModalRect(k + 34, b0 + 30, 34, 30, 120, 122);
                final String cursor = (updateCount / 6 % 2 == 0)
                    ? "\u00a70_"
                    : "\u00a77_";
                fontRendererObj.drawSplitString(
                    withoutCursor + "\u00a79\u00a7n" + preedit + "\u00a7r" + cursor,
                    k + 36,
                    b0 + 32,
                    116,
                    0);
            }
        }
    }

    @Unique
    private void lwjgl3ify$updateImeArea() {
        if (!bookIsUnsigned) {
            return;
        }
        final int k = (this.width - this.bookImageWidth) / 2;
        final int b0 = 2;
        if (field_146480_s) {
            final int titleW = (fontRendererObj != null && bookTitle != null) ? fontRendererObj.getStringWidth(bookTitle)
                : 0;
            TextFieldHandler.setCustomTextInputArea(k + 36, b0 + 44, 116, 12, Math.min(116, titleW));
        } else {
            TextFieldHandler.setCustomTextInputArea(k + 36, b0 + 32, 116, 118, 0);
        }
    }
}
