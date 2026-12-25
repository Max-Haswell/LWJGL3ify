package me.eigenraven.lwjgl3ify.mixins.early.game;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiEditSign;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import me.eigenraven.lwjgl3ify.client.TextFieldHandler;

@Mixin(GuiEditSign.class)
public abstract class MixinGuiTextInput extends GuiScreen {

    @Unique
    private boolean lwjgl3ify$signTextInputBegan = false;

    @Inject(method = "initGui()V", at = @At("HEAD"))
    private void lwjgl3ify$onInit(CallbackInfo ci) {
        TextFieldHandler.beginTextInput();
        lwjgl3ify$signTextInputBegan = TextFieldHandler.isTextInputActive();
    }

    @Inject(method = "onGuiClosed()V", at = @At("HEAD"))
    private void lwjgl3ify$onClose(CallbackInfo ci) {
        if (lwjgl3ify$signTextInputBegan) {
            lwjgl3ify$signTextInputBegan = false;
            TextFieldHandler.endTextInput(null);
        }
    }
}
