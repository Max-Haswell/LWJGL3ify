package me.eigenraven.lwjgl3ify.mixins.late.etfuturum;

import java.lang.reflect.Field;

import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.tileentity.TileEntitySign;
import net.minecraft.util.ChatAllowedCharacters;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import ganymedes01.etfuturum.blocks.BlockWoodSign;
import ganymedes01.etfuturum.client.gui.inventory.GuiEditWoodSign;
import me.eigenraven.lwjgl3ify.api.InputEvents;
import me.eigenraven.lwjgl3ify.client.TextFieldHandler;

@Mixin(value = GuiEditWoodSign.class)
public abstract class EtfuturumWoodSign extends GuiScreen implements InputEvents.KeyboardListener {

    @Unique
    private static final int LWJGL3IFY$PREEDIT_COLOR = 0xFFE082;

    @Unique
    private static Class<?> lwjgl3ify$cachedEditingTextClass;

    @Unique
    private static Field lwjgl3ify$cachedEditingTextField;

    @Shadow(remap = false)
    private TileEntitySign tileSign;

    @Shadow(remap = false)
    private int editLine;

    @Unique
    private boolean lwjgl3ify$woodSignTextInputBegan = false;

    @Unique
    private String[] lwjgl3ify$getEditingLines() {
        // Newer Et Futurum Requiem versions store front/back sign lines in a private editingText field;
        // older versions (e.g. 2.6.64-GTNH) edit tileSign.signText directly.
        final Class<?> cls = this.getClass();
        if (lwjgl3ify$cachedEditingTextClass != cls) {
            lwjgl3ify$cachedEditingTextClass = cls;
            Field found = null;
            try {
                final Field f = cls.getDeclaredField("editingText");
                if (f.getType() == String[].class) {
                    f.setAccessible(true);
                    found = f;
                }
            } catch (Throwable ignored) {}
            lwjgl3ify$cachedEditingTextField = found;
        }
        if (lwjgl3ify$cachedEditingTextField != null) {
            try {
                final Object val = lwjgl3ify$cachedEditingTextField.get(this);
                if (val instanceof String[] arr && arr.length >= 4) {
                    return arr;
                }
            } catch (Throwable ignored) {}
        }
        return tileSign != null ? tileSign.signText : null;
    }

    @Unique
    private boolean lwjgl3ify$isStandingSign() {
        // Newer Et Futurum Requiem renders both sides as standing signs (no BlockWoodSign.standing flag);
        // older versions check BlockWoodSign.standing.
        if (tileSign != null && tileSign.getBlockType() instanceof BlockWoodSign) {
            try {
                final Field f = BlockWoodSign.class.getField("standing");
                return f.getBoolean(tileSign.getBlockType());
            } catch (Throwable ignored) {}
        }
        return true;
    }

    @Unique
    private int lwjgl3ify$getSignBaseY() {
        return lwjgl3ify$isStandingSign() ? 84 : 114;
    }

    @Unique
    private void lwjgl3ify$updateImeArea() {
        final GuiScreen self = (GuiScreen) (Object) this;
        final int line = Math.max(0, Math.min(3, editLine));
        TextFieldHandler.setCustomTextInputArea(self.width / 2 - 55, lwjgl3ify$getSignBaseY() + line * 10, 110, 12, 0);
    }

    @Inject(method = "initGui()V", at = @At("HEAD"))
    private void lwjgl3ify$onInit(CallbackInfo ci) {
        lwjgl3ify$updateImeArea();
        TextFieldHandler.beginTextInput();
        lwjgl3ify$woodSignTextInputBegan = TextFieldHandler.isTextInputActive();
    }

    @Inject(method = "updateScreen()V", at = @At("TAIL"), require = 0)
    private void lwjgl3ify$onUpdateScreen(CallbackInfo ci) {
        if (lwjgl3ify$woodSignTextInputBegan) {
            lwjgl3ify$updateImeArea();
        }
    }

    @Inject(method = "onGuiClosed()V", at = @At("HEAD"))
    private void lwjgl3ify$onClosed(CallbackInfo ci) {
        TextFieldHandler.clearCustomTextInputArea();
        TextFieldHandler.clearPreedit();
        if (lwjgl3ify$woodSignTextInputBegan) {
            lwjgl3ify$woodSignTextInputBegan = false;
            TextFieldHandler.endTextInput(null);
        }
    }

    @Redirect(
        method = "keyTyped",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/util/ChatAllowedCharacters;isAllowedCharacter(C)Z"),
        require = 0)
    private boolean lwjgl3ify$denyStandardTextInput(char typedChar) {
        if (!TextFieldHandler.isTextInputActive() || !TextFieldHandler.isSdlTextInputActive()) {
            return ChatAllowedCharacters.isAllowedCharacter(typedChar);
        }
        return false;
    }

    @Inject(
        method = "keyTyped",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/util/ChatAllowedCharacters;isAllowedCharacter(C)Z"),
        cancellable = true,
        require = 0)
    private void lwjgl3ify$fixDoubleChar(char typedChar, int keyCode, CallbackInfo ci) {
        if (keyCode != 0 && TextFieldHandler.isTextInputActive() && TextFieldHandler.isSdlTextInputActive()) {
            ci.cancel();
        }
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
        final String[] signText = lwjgl3ify$getEditingLines();
        if (signText == null || editLine < 0 || editLine >= signText.length) {
            return;
        }
        final String existing = signText[editLine];
        if (existing == null) {
            return;
        }
        final String toAppend = filtered.toString();
        final int charsToAdd = Math.min(90 - existing.length(), toAppend.length());
        if (charsToAdd > 0) {
            signText[editLine] = existing + toAppend.substring(0, charsToAdd);
        }
    }

    @Override
    public void onTextEditingEvent(InputEvents.TextEditingEvent event) {
        TextFieldHandler.onTextEditingEvent(event);
    }

    @Inject(method = "drawScreen", at = @At("TAIL"), require = 0)
    private void lwjgl3ify$drawPreedit(int mouseX, int mouseY, float partialTicks, CallbackInfo ci) {
        final GuiScreen self = (GuiScreen) (Object) this;
        if (fontRendererObj == null) {
            return;
        }
        final String preedit = TextFieldHandler.getPreeditTextFor(self);
        if (preedit.isEmpty()) {
            return;
        }
        final int line = Math.max(0, Math.min(3, editLine));
        final int boxY = lwjgl3ify$getSignBaseY() + line * 10 + 10;
        final String visible = fontRendererObj.trimStringToWidth(preedit, 124);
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
