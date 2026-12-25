package me.eigenraven.lwjgl3ify.client;

import static org.lwjgl.sdl.SDLClipboard.*;
import static org.lwjgl.sdl.SDLKeyboard.*;
import static org.lwjgl.system.MemoryUtil.*;

import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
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
    private static volatile boolean sdlTextInputStarted = false;
    private static final WeakReference<GuiTextField> NULL_TEXT_FIELD = new WeakReference<>(null);
    private static final WeakReference<Object> NULL_PREEDIT_TARGET = new WeakReference<>(null);
    private static volatile WeakReference<GuiTextField> focusedTextInput = NULL_TEXT_FIELD;
    public static final StringBuilder textBuffer = new StringBuilder(8);
    private static final int[] lastTextInputArea = new int[5];
    private static boolean textInputAreaSent = false;
    private static boolean textInputAreaSet = false;
    private static int cachedResWidth = -1;
    private static int cachedResHeight = -1;
    private static int cachedResGuiScale = -1;
    private static int cachedGuiScaleFactor = 1;

    private static volatile boolean customTextInputAreaActive = false;
    private static final int[] customTextInputArea = new int[5];

    private static volatile String preeditText = "";
    private static volatile int preeditStart = 0;
    private static volatile int preeditLength = 0;
    private static volatile WeakReference<Object> preeditTarget = NULL_PREEDIT_TARGET;

    public static boolean isTextInputActive() {
        return Config.IME_ENABLE_TEXT_INPUT && textInputDepth > 0;
    }

    public static boolean isSdlTextInputActive() {
        return isTextInputActive() && sdlTextInputStarted && Display.isCreated() && Display.getWindow() != 0L;
    }

    public static boolean isPreeditEnabled() {
        return Config.IME_ENABLE_TEXT_INPUT && Config.IME_SHOW_PREEDIT && isTextInputActive();
    }

    public static void beginTextInput() {
        if (!Config.IME_ENABLE_TEXT_INPUT) {
            return;
        }
        if (textInputDepth == Integer.MAX_VALUE) {
            return;
        }
        if (textInputDepth++ == 0) {
            if (Config.DEBUG_PRINT_KEY_EVENTS) {
                Lwjgl3ify.LOG.info("[DEBUG] Beginning text input");
            }
            if (Display.isCreated() && Display.getWindow() != 0L) {
                sdlTextInputStarted = MainThreadExec.runOnMainThread(
                    () -> Display.isCreated() && Display.getWindow() != 0L && SDL_StartTextInput(Display.getWindow()));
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
                MainThreadExec.runOnMainThread(() -> {
                    if (Display.isCreated() && Display.getWindow() != 0L) {
                        SDL_StopTextInput(Display.getWindow());
                    }
                });
            }
            sdlTextInputStarted = false;
            synchronized (textBuffer) {
                textBuffer.setLength(0);
            }
            clearPreedit();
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
                MainThreadExec.runOnMainThread(() -> {
                    if (Display.isCreated() && Display.getWindow() != 0L) {
                        SDL_StopTextInput(Display.getWindow());
                    }
                });
            }
            textInputDepth = 0;
        }
        sdlTextInputStarted = false;
        focusedTextInput = NULL_TEXT_FIELD;
        customTextInputAreaActive = false;
        textInputAreaSet = false;
        textInputAreaSent = false;
        synchronized (textBuffer) {
            textBuffer.setLength(0);
        }
        clearPreedit();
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

    public static void setFocusedTextField(@Nullable GuiTextField textField) {
        if (focusedTextInput.get() != textField) {
            focusedTextInput = textField != null ? new WeakReference<>(textField) : NULL_TEXT_FIELD;
            textInputAreaSent = false;
            clearPreedit();
        }
    }

    /**
     * Sets a custom IME text input area in Minecraft GUI-scaled coordinates. Used by screens that do not rely on a
     * standard {@link GuiTextField} (such as sign editing and book GUIs).
     */
    public static void setCustomTextInputArea(int guiX, int guiY, int guiW, int guiH, int guiCursorOffset) {
        synchronized (customTextInputArea) {
            customTextInputArea[0] = guiX;
            customTextInputArea[1] = guiY;
            customTextInputArea[2] = Math.max(1, guiW);
            customTextInputArea[3] = Math.max(1, guiH);
            customTextInputArea[4] = Math.max(0, guiCursorOffset);
            customTextInputAreaActive = true;
            textInputAreaSent = false;
        }
    }

    /** Clears any custom IME text input area set via {@link #setCustomTextInputArea}. */
    public static void clearCustomTextInputArea() {
        if (customTextInputAreaActive) {
            customTextInputAreaActive = false;
            textInputAreaSent = false;
        }
    }

    public static void updateTextInputArea() {
        if (textInputDepth <= 0 || !Display.isCreated() || Display.getWindow() == 0L) {
            return;
        }
        final Minecraft mc = Minecraft.getMinecraft();
        if (mc == null) {
            return;
        }
        final int guiScale = mc.gameSettings != null ? mc.gameSettings.guiScale : 0;
        final int scale;
        if (mc.displayWidth == cachedResWidth && mc.displayHeight == cachedResHeight && guiScale == cachedResGuiScale) {
            scale = cachedGuiScaleFactor;
        } else {
            scale = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight).getScaleFactor();
            cachedResWidth = mc.displayWidth;
            cachedResHeight = mc.displayHeight;
            cachedResGuiScale = guiScale;
            cachedGuiScaleFactor = scale;
        }
        final float pixelScale = Display.getPixelScaleFactor();
        final float windowScale = scale / (pixelScale > 0.0f ? pixelScale : 1.0f);

        final int x;
        final int y;
        final int w;
        final int h;
        final int cursor;

        final GuiTextField textField = focusedTextInput.get();
        if (textField != null && textField.isFocused() && textField.getVisible() && mc.fontRenderer != null) {
            final boolean background = textField.getEnableBackgroundDrawing();
            final int textX = background ? textField.xPosition + 4 : textField.xPosition;
            final int textY = background ? textField.yPosition + (textField.height - 8) / 2 : textField.yPosition;
            x = Math.round(textX * windowScale);
            y = Math.round((textY - 1) * windowScale);
            w = Math.round(textField.getWidth() * windowScale);
            h = Math.round((mc.fontRenderer.FONT_HEIGHT + 2) * windowScale);
            cursor = Math.round(((GuiTextFieldExt) textField).lwjgl3ify$getCaretOffset() * windowScale);
        } else if (customTextInputAreaActive) {
            final int cx;
            final int cy;
            final int cw;
            final int ch;
            final int cCursor;
            synchronized (customTextInputArea) {
                cx = customTextInputArea[0];
                cy = customTextInputArea[1];
                cw = customTextInputArea[2];
                ch = customTextInputArea[3];
                cCursor = customTextInputArea[4];
            }
            x = Math.round(cx * windowScale);
            y = Math.round(cy * windowScale);
            w = Math.max(1, Math.round(cw * windowScale));
            h = Math.max(1, Math.round(ch * windowScale));
            cursor = Math.max(0, Math.round(cCursor * windowScale));
        } else {
            // Fallback for screens/mods that start text input without specifying a field rectangle:
            // anchor the IME candidate window cleanly in the lower-middle area instead of top-left (0,0).
            if (mc.displayWidth <= 0 || mc.displayHeight <= 0) {
                if (textInputAreaSet) {
                    if (!MainThreadExec.runOnMainThread(() -> SDL_SetTextInputArea(Display.getWindow(), null, 0))) {
                        return;
                    }
                    textInputAreaSet = false;
                    textInputAreaSent = false;
                }
                return;
            }
            x = Math.max(0, mc.displayWidth / 4);
            y = Math.max(0, Math.round(mc.displayHeight * 0.72f));
            w = Math.max(1, mc.displayWidth / 2);
            h = Math.max(1, Math.round(mc.displayHeight / 12.0f));
            cursor = 0;
        }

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
                rect.x(x)
                    .y(y)
                    .w(w)
                    .h(h);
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
        clearPreedit();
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

    public static void onTextEditingEvent(InputEvents.TextEditingEvent event) {
        if (!isPreeditEnabled()) {
            clearPreedit();
            return;
        }
        if (event == null || event.text == null || event.text.isEmpty()) {
            clearPreedit();
            return;
        }
        final GuiTextField textField = focusedTextInput.get();
        final Object target;
        if (textField != null && textField.isFocused()) {
            target = textField;
        } else {
            final Minecraft mc = Minecraft.getMinecraft();
            final GuiScreen gui = mc != null ? mc.currentScreen : null;
            target = gui;
        }
        if (target == null) {
            clearPreedit();
            return;
        }
        preeditText = event.text;
        preeditStart = event.start;
        preeditLength = event.length;
        preeditTarget = new WeakReference<>(target);
    }

    public static void clearPreedit() {
        preeditText = "";
        preeditStart = 0;
        preeditLength = 0;
        preeditTarget = NULL_PREEDIT_TARGET;
    }

    public static String getPreeditTextFor(@Nullable Object target) {
        if (!isPreeditEnabled() || target == null) {
            return "";
        }
        final String text = preeditText;
        if (text.isEmpty() || preeditTarget.get() != target) {
            return "";
        }
        return text;
    }

    public static String getActivePreeditText() {
        if (!isPreeditEnabled()) {
            return "";
        }
        return preeditText;
    }

    public static int getPreeditStart() {
        return preeditStart;
    }

    public static int getPreeditLength() {
        return preeditLength;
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
