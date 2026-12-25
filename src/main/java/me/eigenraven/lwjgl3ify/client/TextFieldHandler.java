package me.eigenraven.lwjgl3ify.client;

import static org.lwjgl.sdl.SDLClipboard.*;
import static org.lwjgl.sdl.SDLKeyboard.*;
import static org.lwjgl.system.MemoryUtil.*;

import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.util.ChatAllowedCharacters;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.sdl.SDLClipboard;
import org.lwjgl.sdl.SDL_Rect;
import org.lwjgl.system.MemoryStack;
import org.lwjglx.opengl.Display;

import me.eigenraven.lwjgl3ify.Lwjgl3ify;
import me.eigenraven.lwjgl3ify.api.InputEvents;
import me.eigenraven.lwjgl3ify.core.Config;

/** @see me.eigenraven.lwjgl3ify.mixins.early.game.MixinGuiTextField */
public final class TextFieldHandler {

    private static volatile int textInputDepth = 0;
    private static final WeakReference<GuiTextField> NULL_TEXT_FIELD = new WeakReference<>(null);
    private static volatile WeakReference<GuiTextField> focusedTextInput = NULL_TEXT_FIELD;
    public static final StringBuilder textBuffer = new StringBuilder(8);
    private static final int[] lastTextInputArea = new int[5];
    private static boolean textInputAreaSent = false;
    private static boolean textInputAreaSet = false;

    public static boolean isTextInputActive() {
        return textInputDepth > 0;
    }

    public static void beginTextInput() {
        if (textInputDepth == Integer.MAX_VALUE) {
            return;
        }
        if (textInputDepth++ == 0) {
            if (Config.DEBUG_PRINT_KEY_EVENTS) {
                Lwjgl3ify.LOG.info("[DEBUG] Beginning text input");
            }
            if (Display.isCreated() && Display.getWindow() != 0L) {
                MainThreadExec.runOnMainThread(() -> { SDL_StartTextInput(Display.getWindow()); });
            }
            textInputAreaSent = false;
        }
    }

    public static void endTextInput(@Nullable GuiTextField textField) {
        if (textInputDepth <= 0) {
            return;
        }
        if (--textInputDepth == 0) {
            if (Config.DEBUG_PRINT_KEY_EVENTS) {
                Lwjgl3ify.LOG.info("[DEBUG] Stopping text input");
            }
            if (Display.isCreated() && Display.getWindow() != 0L) {
                MainThreadExec.runOnMainThread(() -> { SDL_StopTextInput(Display.getWindow()); });
            }
            synchronized (textBuffer) {
                textBuffer.setLength(0);
            }
        }
        if (textField != null && textField == focusedTextInput.get()) {
            focusedTextInput = NULL_TEXT_FIELD;
        }
    }

    public static void resetTextInput() {
        if (textInputDepth != 0) {
            if (Config.DEBUG_PRINT_KEY_EVENTS) {
                Lwjgl3ify.LOG.info("[DEBUG] Stopping text input (reset)");
            }
            if (Display.isCreated() && Display.getWindow() != 0L) {
                MainThreadExec.runOnMainThread(() -> { SDL_StopTextInput(Display.getWindow()); });
            }
            textInputDepth = 0;
        }
        focusedTextInput = NULL_TEXT_FIELD;
        textInputAreaSet = false;
        textInputAreaSent = false;
        synchronized (textBuffer) {
            textBuffer.setLength(0);
        }
    }

    public static String consumeTextBuffer() {
        synchronized (textBuffer) {
            if (textBuffer.length() == 0) {
                return "";
            }
            String result = textBuffer.toString();
            textBuffer.setLength(0);
            return result;
        }
    }

    public static void setFocusedTextField(GuiTextField textField) {
        if (focusedTextInput.get() != textField) {
            focusedTextInput = textField != null ? new WeakReference<>(textField) : NULL_TEXT_FIELD;
            textInputAreaSent = false;
        }
    }

    public static void updateTextInputArea() {
        if (textInputDepth <= 0 || !Display.isCreated() || Display.getWindow() == 0L) {
            return;
        }
        final GuiTextField textField = focusedTextInput.get();
        if (textField == null || !textField.isFocused() || !textField.getVisible()) {
            if (textInputAreaSet) {
                if (!MainThreadExec.runOnMainThread(() -> SDL_SetTextInputArea(Display.getWindow(), null, 0))) {
                    return;
                }
                textInputAreaSet = false;
                textInputAreaSent = false;
                if (Config.DEBUG_PRINT_KEY_EVENTS) {
                    Lwjgl3ify.LOG.info("[DEBUG] Text input area cleared");
                }
            }
            return;
        }
        final Minecraft mc = Minecraft.getMinecraft();
        if (mc == null || mc.fontRenderer == null) {
            return;
        }
        final int scale = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight).getScaleFactor();
        final boolean background = textField.getEnableBackgroundDrawing();
        final int textX = background ? textField.xPosition + 4 : textField.xPosition;
        final int textY = background ? textField.yPosition + (textField.height - 8) / 2 : textField.yPosition;
        final float pixelScale = Display.getPixelScaleFactor();
        final float windowScale = scale / (pixelScale > 0.0f ? pixelScale : 1.0f);
        final int x = Math.round(textX * windowScale);
        final int y = Math.round((textY - 1) * windowScale);
        final int w = Math.round(textField.getWidth() * windowScale);
        final int h = Math.round((mc.fontRenderer.FONT_HEIGHT + 2) * windowScale);
        final int cursor = Math.round(((GuiTextFieldExt) textField).lwjgl3ify$getCaretOffset() * windowScale);
        final int[] area = lastTextInputArea;
        if (textInputAreaSent && area[0] == x && area[1] == y && area[2] == w && area[3] == h && area[4] == cursor) {
            return;
        }
        area[0] = x;
        area[1] = y;
        area[2] = w;
        area[3] = h;
        area[4] = cursor;
        textInputAreaSet = true;
        textInputAreaSent = MainThreadExec.runOnMainThread(() -> {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                final SDL_Rect.Buffer rect = SDL_Rect.malloc(1, stack);
                rect.get(0)
                    .set(x, y, w, h);
                return SDL_SetTextInputArea(Display.getWindow(), rect, cursor);
            }
        });
        if (Config.DEBUG_PRINT_KEY_EVENTS) {
            Lwjgl3ify.LOG.info(
                "[DEBUG] Text input area x={} y={} w={} h={} cursor={} sent={}",
                x,
                y,
                w,
                h,
                cursor,
                textInputAreaSent);
        }
    }

    public static void onTextInput(InputEvents.TextEvent event) {
        final GuiTextField textField = focusedTextInput.get();
        if (textInputDepth <= 0 || textField == null || event == null || event.text == null || event.text.isEmpty()) {
            return;
        }
        synchronized (textBuffer) {
            for (int i = 0; i < event.text.length(); i++) {
                final char c = event.text.charAt(i);
                if (ChatAllowedCharacters.isAllowedCharacter(c)) {
                    textBuffer.append(c);
                }
            }
        }
    }

    public static String getClipboardText() {
        if (!Display.isCreated() || Display.getWindow() == 0L) {
            return "";
        }
        String text = MainThreadExec.runOnMainThread(SDLClipboard::SDL_GetClipboardText);
        return text != null ? text : "";
    }

    public static void setClipboardText(final String newText) {
        if (!Display.isCreated() || Display.getWindow() == 0L) {
            return;
        }
        if (newText == null || newText.isEmpty()) {
            MainThreadExec.runOnMainThread(SDLClipboard::SDL_ClearClipboardData);
            return;
        }
        final boolean putOnStack = newText.length() < 1024;
        if (putOnStack) {
            MainThreadExec.runOnMainThread(() -> SDL_SetClipboardText(newText));
            return;
        }
        final ByteBuffer nativeText = memUTF8(newText, true);
        try {
            MainThreadExec.runOnMainThread(() -> SDL_SetClipboardText(nativeText));
        } finally {
            memFree(nativeText);
        }
    }
}
