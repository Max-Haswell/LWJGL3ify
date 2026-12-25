package me.eigenraven.lwjgl3ify.mixins.early.game;

import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiEditSign;
import net.minecraft.init.Blocks;
import net.minecraft.tileentity.TileEntitySign;
import net.minecraft.util.ChatAllowedCharacters;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import me.eigenraven.lwjgl3ify.api.InputEvents;
import me.eigenraven.lwjgl3ify.client.TextFieldHandler;

@Mixin(GuiEditSign.class)
public abstract class MixinGuiEditSign extends GuiScreen implements InputEvents.KeyboardListener {

    @Unique
    private static final int LWJGL3IFY$PREEDIT_COLOR = 0xFFE082;

    @Shadow
    private TileEntitySign tileSign;

    @Shadow
    private int editLine;

    @Unique
    private void lwjgl3ify$updateImeArea() {
        final GuiScreen self = (GuiScreen) (Object) this;
        final boolean standing = tileSign != null && tileSign.getBlockType() == Blocks.standing_sign;
        final int baseY = standing ? 70 : 100;
        final int line = Math.max(0, Math.min(3, editLine));
        TextFieldHandler.setCustomTextInputArea(self.width / 2 - 55, baseY + line * 10, 110, 12, 0);
    }

    @Inject(method = "initGui", at = @At("HEAD"))
    private void lwjgl3ify$onInit(CallbackInfo ci) {
        lwjgl3ify$updateImeArea();
    }

    @Inject(method = "updateScreen", at = @At("TAIL"))
    private void lwjgl3ify$onUpdateScreen(CallbackInfo ci) {
        lwjgl3ify$updateImeArea();
    }

    @Inject(method = "onGuiClosed", at = @At("HEAD"))
    private void lwjgl3ify$onClosed(CallbackInfo ci) {
        TextFieldHandler.clearCustomTextInputArea();
        TextFieldHandler.clearPreedit();
    }

    @Redirect(
        method = "keyTyped",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/util/ChatAllowedCharacters;isAllowedCharacter(C)Z"))
    private boolean lwjgl3ify$denyStandardTextInput(char character) {
        // Inject queued IME text input; allow vanilla input if SDL text input is inactive
        if (!TextFieldHandler.isTextInputActive() || !TextFieldHandler.isSdlTextInputActive()) {
            return ChatAllowedCharacters.isAllowedCharacter(character);
        }
        return false;
    }

    @Override
    public void onTextEvent(InputEvents.TextEvent event) {
        if (!TextFieldHandler.isTextInputActive() || !TextFieldHandler.isSdlTextInputActive()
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
        final String toAppend = filtered.toString();
        if (tileSign == null || tileSign.signText == null || editLine < 0 || editLine >= tileSign.signText.length) {
            return;
        }
        final String[] signText = tileSign.signText;
        final String existing = signText[editLine];
        if (existing == null) {
            return;
        }
        final int charsToAdd = Math.min(15 - existing.length(), toAppend.length());
        if (charsToAdd > 0) {
            signText[editLine] = existing + toAppend.substring(0, charsToAdd);
        }
    }

    @Override
    public void onTextEditingEvent(InputEvents.TextEditingEvent event) {
        TextFieldHandler.onTextEditingEvent(event);
    }

    @Inject(method = "drawScreen", at = @At("TAIL"))
    private void lwjgl3ify$drawPreedit(int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
        final GuiScreen self = (GuiScreen) (Object) this;
        if (fontRendererObj == null) {
            return;
        }
        final String preedit = TextFieldHandler.getPreeditTextFor(self);
        if (preedit.isEmpty()) {
            return;
        }
        final boolean standing = tileSign != null && tileSign.getBlockType() == Blocks.standing_sign;
        final int baseY = standing ? 70 : 100;
        final int line = Math.max(0, Math.min(3, editLine));
        final int boxX = self.width / 2 - 66;
        final int boxY = baseY + line * 10 + 10;
        final int boxW = 132;
        final String visible = fontRendererObj.trimStringToWidth(preedit, boxW - 8);
        if (visible.isEmpty()) {
            return;
        }
        final int textW = fontRendererObj.getStringWidth(visible);
        final int textX = self.width / 2 - textW / 2;
        Gui.drawRect(textX - 3, boxY - 2, textX + textW + 3, boxY + fontRendererObj.FONT_HEIGHT + 2, 0xC8101018);
        fontRendererObj.drawStringWithShadow(visible, textX, boxY, LWJGL3IFY$PREEDIT_COLOR);
        Gui.drawRect(
            textX,
            boxY + fontRendererObj.FONT_HEIGHT,
            textX + textW,
            boxY + fontRendererObj.FONT_HEIGHT + 1,
            LWJGL3IFY$PREEDIT_COLOR);
    }
}
