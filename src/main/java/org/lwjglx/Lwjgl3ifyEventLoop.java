package org.lwjglx;

import static org.lwjgl.sdl.SDLError.*;
import static org.lwjgl.sdl.SDLEvents.*;
import static org.lwjgl.sdl.SDLEvents.SDL_EVENT_QUIT;
import static org.lwjgl.sdl.SDLEvents.SDL_EVENT_WINDOW_FIRST;
import static org.lwjgl.sdl.SDLEvents.SDL_EVENT_WINDOW_LAST;
import static org.lwjgl.sdl.SDLInit.*;
import static org.lwjgl.sdl.SDLKeyboard.*;
import static org.lwjgl.sdl.SDLKeycode.*;
import static org.lwjgl.sdl.SDLMouse.*;
import static org.lwjgl.sdl.SDLScancode.*;
import static org.lwjgl.sdl.SDLVideo.*;
import static org.lwjgl.system.MemoryUtil.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;

import org.lwjgl.sdl.SDL_Event;
import org.lwjgl.sdl.SDL_KeyboardEvent;
import org.lwjgl.sdl.SDL_MouseButtonEvent;
import org.lwjgl.sdl.SDL_MouseMotionEvent;
import org.lwjgl.sdl.SDL_MouseWheelEvent;
import org.lwjgl.sdl.SDL_TextEditingEvent;
import org.lwjgl.sdl.SDL_TextInputEvent;
import org.lwjgl.sdl.SDL_WindowEvent;
import org.lwjglx.input.KeyCodes;
import org.lwjglx.input.Keyboard;
import org.lwjglx.input.Mouse;
import org.lwjglx.opengl.Display;

import me.eigenraven.lwjgl3ify.Lwjgl3ify;
import me.eigenraven.lwjgl3ify.api.InputEvents;
import me.eigenraven.lwjgl3ify.client.MainThreadExec;
import me.eigenraven.lwjgl3ify.client.TextFieldHandler;
import me.eigenraven.lwjgl3ify.core.Config;

/**
 * Singleton (static) class for handling the SDL event loop on the correct main thread.
 */
public class Lwjgl3ifyEventLoop {

    /**
     * Call on the thread that called Java main() to process incoming SDL events.
     */
    public static void pumpEvents() {
        MainThreadExec.runOnMainThread(Lwjgl3ifyEventLoop::internalPumpEvents);
    }

    public static final SDL_Event.Buffer eventPeepArray = SDL_Event.calloc(100);
    public static final SDL_Event event = SDL_Event.calloc();
    public static final SDL_WindowEvent windowEvent = event.window();
    public static final SDL_KeyboardEvent keyEvent = event.key();
    public static final SDL_TextInputEvent textEvent = event.text();
    public static final SDL_TextEditingEvent textEditingEvent = event.edit();
    public static final SDL_MouseMotionEvent mouseMotionEvent = event.motion();
    public static final SDL_MouseButtonEvent mouseButtonEvent = event.button();
    public static final SDL_MouseWheelEvent mouseWheelEvent = event.wheel();

    private static void internalPumpEvents() {
        if (!SDL_IsMainThread()) {
            throw new IllegalStateException("SDL Event pump called from a non-main thread " + Thread.currentThread());
        }
        SDL_PumpEvents();
        final long eventAddr = event.address();
        final long evSize = event.sizeof();
        int peepedEvents = 0;
        while ((peepedEvents = SDL_PeepEvents(eventPeepArray, SDL_GETEVENT, SDL_EVENT_FIRST, SDL_EVENT_LAST)) > 0) {
            long batchNanoTime = 0L;
            for (int i = 0; i < peepedEvents; i++) {
                final long srcAddr = eventPeepArray.address(i);
                final int eventType = memGetInt(srcAddr);
                if (eventType == SDL_EVENT_QUIT
                    || (eventType >= SDL_EVENT_WINDOW_FIRST && eventType <= SDL_EVENT_WINDOW_LAST)) {
                    batchNanoTime = 0L;
                    memCopy(srcAddr, eventAddr, evSize);
                    if (Display.lwjgl3ify$handleSdlEvent()) {
                        continue;
                    }
                }
                switch (eventType) {
                    case SDL_EVENT_MOUSE_MOTION -> {
                        memCopy(srcAddr, eventAddr, evSize);
                        final float mx = mouseMotionEvent.x();
                        final float my = mouseMotionEvent.y();
                        final float mxrel = mouseMotionEvent.xrel();
                        final float myrel = mouseMotionEvent.yrel();
                        if (Config.DEBUG_PRINT_MOUSE_EVENTS) {
                            Lwjgl3ify.LOG.info(
                                "[DEBUG-MOUSE] Motion ns:{} x:{} y:{} xrel:{} yrel:{}",
                                mouseMotionEvent.timestamp(),
                                mx,
                                my,
                                mxrel,
                                myrel);
                        }
                        if (batchNanoTime == 0L) {
                            batchNanoTime = Sys.getNanoTime();
                        }
                        Mouse.addMoveEvent(mx, my, mxrel, myrel, batchNanoTime);
                    }
                    case SDL_EVENT_MOUSE_BUTTON_DOWN, SDL_EVENT_MOUSE_BUTTON_UP -> {
                        batchNanoTime = 0L;
                        memCopy(srcAddr, eventAddr, evSize);
                        if (Config.DEBUG_PRINT_MOUSE_EVENTS) {
                            Lwjgl3ify.LOG.info(
                                "[DEBUG-MOUSE] Press ns:{} button:{} press:{} clicks:{} x:{} y:{}",
                                mouseButtonEvent.timestamp(),
                                mouseButtonEvent.button(),
                                mouseButtonEvent.down(),
                                mouseButtonEvent.clicks(),
                                mouseButtonEvent.x(),
                                mouseButtonEvent.y());
                        }
                        Mouse.addButtonEvent(
                            Mouse.sdlToLwjglMouseButton(mouseButtonEvent.button()),
                            eventType == SDL_EVENT_MOUSE_BUTTON_DOWN);
                    }
                    case SDL_EVENT_MOUSE_WHEEL -> {
                        batchNanoTime = 0L;
                        memCopy(srcAddr, eventAddr, evSize);
                        final float xoffset = mouseWheelEvent.x();
                        final float yoffset = mouseWheelEvent.y();
                        final float delta = yoffset == 0 ? (Config.INPUT_INVERT_X_WHEEL ? -xoffset : xoffset) : yoffset;
                        if (delta != 0.0f) {
                            Mouse.addWheelEvent(delta);
                        }
                    }
                    case SDL_EVENT_KEYMAP_CHANGED -> {
                        batchNanoTime = 0L;
                        Lwjgl3ify.LOG.info("System keyboard layout changed, reloading key names");
                        Keyboard.populateKeyLookupTables();
                    }
                    case SDL_EVENT_KEY_DOWN, SDL_EVENT_KEY_UP -> {
                        batchNanoTime = 0L;
                        memCopy(srcAddr, eventAddr, evSize);
                        handleKeyEvent();
                    }
                    case SDL_EVENT_TEXT_INPUT -> {
                        batchNanoTime = 0L;
                        memCopy(srcAddr, eventAddr, evSize);
                        handleTextEvent();
                    }
                    case SDL_EVENT_TEXT_EDITING -> {
                        batchNanoTime = 0L;
                        memCopy(srcAddr, eventAddr, evSize);
                        handleTextEditingEvent();
                    }
                    default -> {
                        batchNanoTime = 0L;
                    }
                }
            }
        }
        if (peepedEvents < 0) {
            Lwjgl3ify.LOG.warn("SDL_PeepEvents failed: {}", SDL_GetError());
        }
        Mouse.sdlMouseButtonFlags = nSDL_GetMouseState(0, 0);
        Keyboard.refreshSdlModState();
    }

    private static char rawKeyCodeToChar(int rawKeyCode) {
        if (rawKeyCode >= 0 && rawKeyCode < 0xFFFF && Character.isValidCodePoint(rawKeyCode)
            && !Character.isSurrogate((char) rawKeyCode)) {
            return (char) rawKeyCode;
        } else {
            return '\0';
        }
    }

    private static boolean hasKeyboardInputListeners() {
        if (InputEvents.hasKeyboardListeners()) {
            return true;
        }
        final Minecraft mc = Minecraft.getMinecraft();
        final GuiScreen gui = mc != null ? mc.currentScreen : null;
        return gui instanceof InputEvents.KeyboardListener;
    }

    // Assumes event type of SDL_EVENT_KEY_DOWN or SDL_EVENT_KEY_UP
    private static void handleKeyEvent() {
        final long ns = keyEvent.timestamp();
        final boolean isDown = keyEvent.down();
        final boolean isRepeat = keyEvent.repeat();
        final short kmods = keyEvent.mod();
        final int keyCode = keyEvent.key();
        final int scanCode = keyEvent.scancode();
        final boolean hasListeners = hasKeyboardInputListeners();
        final long keyNamePtr = (hasListeners || Config.DEBUG_PRINT_KEY_EVENTS) ? nSDL_GetKeyName(keyCode) : NULL;
        final int rawKeyCode = SDL_GetKeyFromScancode(scanCode, kmods, false);
        final int lwjgl2KeyCode = KeyCodes.sdlKeycodeToLwjgl(keyCode);
        final int rawLwjgl2ScanCode = KeyCodes.sdlScancodeToLwjgl(scanCode);
        // When a non-modifier key is remapped to a modifier (e.g. Caps Lock -> Left Ctrl on Linux/Wayland),
        // report the modifier key code as both key and scancode so keybindings and modifier checks match it.
        final int lwjgl2ScanCode = (KeyCodes.isModifierKeycode(keyCode) && lwjgl2KeyCode != Keyboard.KEY_NONE)
            ? lwjgl2KeyCode
            : rawLwjgl2ScanCode;

        if (Config.DEBUG_PRINT_KEY_EVENTS) {
            Lwjgl3ify.LOG.info(
                "[DEBUG-KEY] key ns:{} key:{} ({}) rawKey:{} scancode:{} isDown:{} {} mods:{} naive-char:{}",
                ns,
                keyCode,
                memUTF8Safe(keyNamePtr),
                rawKeyCode,
                scanCode,
                isDown ? "PRESS" : "RELEASE",
                isRepeat ? "REPEAT" : "",
                kmods,
                (rawKeyCode >= 32 && rawKeyCode < 0xFF_FFFF) ? ((char) rawKeyCode) : '?');
        }

        final InputEvents.KeyAction enumAction;
        if (isDown) {
            enumAction = isRepeat ? InputEvents.KeyAction.REPEATED : InputEvents.KeyAction.PRESSED;
        } else {
            enumAction = InputEvents.KeyAction.RELEASED;
        }
        if (hasListeners) {
            InputEvents.injectKeyEvent(
                new InputEvents.KeyEvent(
                    lwjgl2KeyCode,
                    lwjgl2ScanCode,
                    keyCode,
                    scanCode,
                    rawKeyCode,
                    enumAction,
                    kmods,
                    keyNamePtr));
        }

        final boolean isLatinLetterScancode = scanCode >= SDL_SCANCODE_A && scanCode <= SDL_SCANCODE_Z;
        if (rawKeyCode >= SDLK_SPACE && rawKeyCode <= SDLK_TILDE || isLatinLetterScancode) {
            /*
             * AltGr and LAlt require special consideration.
             * On Windows, AltGr and Ctrl+Alt send the same `mods` value of ALT|CTRL in this event.
             * This means that to distinguish potential text input from special key combos we have to look at
             * the last pressed Alt key side.
             * Ctrl combos have to send a (key & 0x1f) ASCII Escape code to work correctly with a lot of older
             * mods, but this obviously breaks text input.
             * The escape code must be picked by letter when the layout actually produces a Latin letter here
             * (e.g. AZERTY/QWERTZ/Dvorak, which just rearrange Latin letters across scancodes - there Ctrl+A
             * must trigger on whichever key prints 'A', not on the scancode that's labeled A on a US keyboard).
             * Only when the layout doesn't produce a Latin letter at all for this scancode (e.g. Russian, where
             * the physically-V-positioned key types `м`) do we fall back to the scancode position, matching how
             * Windows itself assigns Ctrl+letter shortcuts for non-Latin layouts.
             * Therefore, we assume text input with AltGr, and control combination input with Left Alt, but both
             * can be switched in the config if the player desires.
             */
            final boolean isAlt = (kmods & SDL_KMOD_ALT) != 0;
            final boolean isAltGr = (kmods & SDL_KMOD_RALT) != 0;
            final boolean ctrlGraphicalMode;
            final char escapeChar;

            if (rawKeyCode >= 'A' && rawKeyCode <= 'Z' || rawKeyCode >= 'a' && rawKeyCode <= 'z') {
                escapeChar = (char) ((rawKeyCode | 0x20) - 'a' + 1);
            } else if (isLatinLetterScancode && (rawKeyCode < SDLK_SPACE || rawKeyCode > SDLK_TILDE)) {
                escapeChar = (char) (scanCode - SDL_SCANCODE_A + 1);
            } else if (isLatinLetterScancode || keyCode >= SDLK_AT && keyCode <= SDLK_TILDE) {
                escapeChar = (char) (keyCode & 0x1f);
            } else {
                // Masking digits or punctuation would give a letter's code (6 -> Ctrl+V, 8 -> Ctrl+X)
                escapeChar = Keyboard.CHAR_NONE;
            }

            if (isAlt) {
                if (isAltGr) {
                    ctrlGraphicalMode = !Config.INPUT_ALTGR_ESCAPE_CODES;
                } else {
                    // is left alt
                    ctrlGraphicalMode = Config.INPUT_CTRL_ALT_TEXT;
                }
            } else {
                ctrlGraphicalMode = false;
            }
            if ((SDL_KMOD_GUI & kmods) != 0) {
                Keyboard.addSdlKeyEvent(keyCode, scanCode, enumAction, kmods, rawKeyCodeToChar(rawKeyCode), ns);
            } else if ((SDL_KMOD_CTRL & kmods) != 0 && !ctrlGraphicalMode) { // Handle ctrl + x/c/v.
                if (Config.DEBUG_PRINT_KEY_EVENTS) {
                    Lwjgl3ify.LOG.info(
                        "[DEBUG-KEY] Handling key as escape code, skipping next char input. isAlt:{} isAltGr:{}",
                        isAlt,
                        isAltGr);
                }
                Keyboard.addSdlKeyEvent(keyCode, scanCode, enumAction, kmods, escapeChar, ns);
            } else {
                Keyboard.addSdlKeyEvent(keyCode, scanCode, enumAction, kmods, rawKeyCodeToChar(rawKeyCode), ns);
            }
        } else if (rawKeyCode >= SDLK_KP_1 && rawKeyCode <= SDLK_KP_0
            && (kmods & SDL_KMOD_NUM) != 0
            && (kmods & (SDL_KMOD_SHIFT | SDL_KMOD_CTRL | SDL_KMOD_ALT | SDL_KMOD_GUI)) == 0) {
                final long window = Display.getWindow();
                if (window == NULL || !SDL_TextInputActive(window)) {
                    int digit = rawKeyCode == SDLK_KP_0 ? '0' : '1' + rawKeyCode - SDLK_KP_1;
                    Keyboard.addSdlKeyEvent(keyCode, scanCode, enumAction, kmods, digit, ns);
                } else {
                    Keyboard.addSdlKeyEvent(keyCode, scanCode, enumAction, kmods, rawKeyCodeToChar(rawKeyCode), ns);
                }
            } else { // Other key with no char event associated
                Keyboard.addSdlKeyEvent(keyCode, scanCode, enumAction, kmods, rawKeyCodeToChar(rawKeyCode), ns);
            }
    }

    private static void handleTextEvent() {
        final long ns = textEvent.timestamp();
        final String text = textEvent.textString();
        if (text == null || text.isEmpty()) {
            return;
        }
        if (Config.DEBUG_PRINT_KEY_EVENTS) {
            Lwjgl3ify.LOG.info("[DEBUG-KEY] ns:{} text:<{}>", ns, text);
        }
        if (hasKeyboardInputListeners()) {
            InputEvents.injectTextEvent(new InputEvents.TextEvent(text));
        }
        for (int i = 0; i < text.length();) {
            final int cp = text.codePointAt(i);
            Keyboard.addCharEvent(Keyboard.KEY_NONE, cp);
            i += Character.charCount(cp);
        }
    }

    private static void handleTextEditingEvent() {
        final String text = textEditingEvent.textString();
        final int start = textEditingEvent.start();
        final int length = textEditingEvent.length();
        if (Config.DEBUG_PRINT_KEY_EVENTS) {
            Lwjgl3ify.LOG.info("[DEBUG-IME] text:<{}> start:{} length:{}", text, start, length);
        }
        final InputEvents.TextEditingEvent ev = new InputEvents.TextEditingEvent(text, start, length);
        TextFieldHandler.onTextEditingEvent(ev);
        InputEvents.injectTextEditingEvent(ev);
    }
}
