package me.eigenraven.lwjgl3ify.mixins.early.game;

import net.minecraft.client.gui.inventory.GuiEditSign;
import net.minecraft.tileentity.TileEntitySign;
import net.minecraft.util.ChatAllowedCharacters;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import me.eigenraven.lwjgl3ify.api.InputEvents;
import me.eigenraven.lwjgl3ify.client.TextFieldHandler;

@Mixin(GuiEditSign.class)
public class MixinGuiEditSign implements InputEvents.KeyboardListener {

    @Shadow
    private TileEntitySign tileSign;

    @Shadow
    private int editLine;

    // Note: initGui/onGuiClosed text input lifecycle is handled by MixinGuiTextInput (avoid double begin/end)

    @Redirect(
        method = "keyTyped",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/util/ChatAllowedCharacters;isAllowedCharacter(C)Z"))
    private boolean lwjgl3ify$denyStandardTextInput(char character) {
        // Inject queued IME text input; allow vanilla input if SDL text input is inactive
        if (!TextFieldHandler.isTextInputActive()) {
            return ChatAllowedCharacters.isAllowedCharacter(character);
        }
        return false;
    }

    @Override
    public void onTextEvent(InputEvents.TextEvent event) {
        if (!TextFieldHandler.isTextInputActive() || event == null || event.text == null || event.text.isEmpty()) {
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
}
