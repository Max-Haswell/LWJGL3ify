package me.eigenraven.lwjgl3ify.client;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.common.config.ConfigElement;

import com.google.common.collect.Lists;

import cpw.mods.fml.client.config.GuiConfig;
import org.lwjglx.opengl.Display;
import me.eigenraven.lwjgl3ify.core.Config;

@SuppressWarnings("unused")
public class GuiConfigLwjgl3ify extends GuiConfig {

    public GuiConfigLwjgl3ify(GuiScreen parent) {
        super(
            parent,
            Lists.newArrayList(
                new ConfigElement<>(Config.config.getCategory(Config.CATEGORY_WINDOW)),
                new ConfigElement<>(Config.config.getCategory(Config.CATEGORY_INPUT)),
                new ConfigElement<>(Config.config.getCategory(Config.CATEGORY_IME)),
                new ConfigElement<>(Config.config.getCategory(Config.CATEGORY_GLCONTEXT)),
                new ConfigElement<>(Config.config.getCategory(Config.CATEGORY_OPENALCONTEXT)),
                new ConfigElement<>(Config.config.getCategory(Config.CATEGORY_CORE)),
                new ConfigElement<>(Config.config.getCategory(Config.CATEGORY_MIXIN)),
                new ConfigElement<>(Config.config.getCategory(Config.CATEGORY_DEBUG))),
            "lwjgl3ify",
            "config",
            false,
            false,
            "LWJGL3ify");
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        super.actionPerformed(button);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        super.drawScreen(mouseX, mouseY, partialTicks);

        if (Config.config != null && Config.config.hasChanged()) {
            Config.config.save();
            Config.reloadConfigObject();
            Display.lwjgl3ify$updateRawMouseMode(Config.INPUT_RAW_MOUSE);
        }
    }
}
