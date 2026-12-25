package me.eigenraven.lwjgl3ify.mixins.late.biblio;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import jds.bibliocraft.gui.GuiFancySign;
import me.eigenraven.lwjgl3ify.client.TextFieldHandler;

@Mixin(value = GuiFancySign.class)
public class BiblioCraftFancySign {

    @Unique
    private boolean lwjgl3ify$fancySignTextInputBegan = false;

    @Inject(method = "initGui()V", at = @At("HEAD"))
    private void lwjgl3ify$onInit(CallbackInfo ci) {
        TextFieldHandler.beginTextInput();
        lwjgl3ify$fancySignTextInputBegan = TextFieldHandler.isTextInputActive();
    }

    @Inject(method = "onGuiClosed()V", at = @At("HEAD"))
    private void lwjgl3ify$onClosed(CallbackInfo ci) {
        TextFieldHandler.clearCustomTextInputArea();
        TextFieldHandler.clearPreedit();
        if (lwjgl3ify$fancySignTextInputBegan) {
            lwjgl3ify$fancySignTextInputBegan = false;
            TextFieldHandler.endTextInput(null);
        }
    }
}
