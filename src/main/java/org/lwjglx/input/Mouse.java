package org.lwjglx.input;

import static org.lwjgl.sdl.SDLMouse.*;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

import org.lwjgl.BufferUtils;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.sdl.SDL_MouseMotionEvent;
import org.lwjgl.system.MemoryStack;
import org.lwjglx.Sys;
import org.lwjglx.opengl.Display;

import me.eigenraven.lwjgl3ify.api.FloatMouseHelper;
import me.eigenraven.lwjgl3ify.client.MainThreadExec;
import me.eigenraven.lwjgl3ify.core.Config;

public class Mouse {

    // Fields for reflection compatibility with lwjgl2
    public static final int EVENT_SIZE = 1 + 1 + 4 + 4 + 4 + 8;
    private static ByteBuffer buttons = BufferUtils.createByteBuffer(32);
    private static IntBuffer coord_buffer = BufferUtils.createIntBuffer(32);
    private static ByteBuffer readBuffer = BufferUtils.createByteBuffer(32);

    private static final Object MOUSE_LOCK = new Object();

    private static volatile boolean grabbed = false;

    private static int lastEventX = 0;
    private static int lastEventY = 0;

    private static int latestX = 0;
    private static int latestY = 0;

    private static volatile int x = 0;
    private static volatile int y = 0;

    private static int dx = 0, dy = 0, dwheel = 0;
    private static float dxFloat = 0, dyFloat = 0;

    private static EventQueue queue = new EventQueue(128);

    public static volatile int sdlMouseButtonFlags = 0;

    private static int[] buttonEvents = new int[queue.getMaxEvents()];
    private static boolean[] buttonEventStates = new boolean[queue.getMaxEvents()];
    private static int[] xEvents = new int[queue.getMaxEvents()];
    private static int[] yEvents = new int[queue.getMaxEvents()];
    private static int[] wheelEvents = new int[queue.getMaxEvents()];
    private static int[] lastxEvents = new int[queue.getMaxEvents()];
    private static int[] lastyEvents = new int[queue.getMaxEvents()];
    private static long[] nanoTimeEvents = new long[queue.getMaxEvents()];

    private static boolean clipPostionToDisplay = true;
    private static volatile boolean hasPendingDelta = false;
    private static int ignoreNextDelta = 0;
    private static int ignoreNextMove = 0;

    public static int sdlToLwjglMouseButton(byte sdlMouseButton) {
        return switch (sdlMouseButton) {
            case SDL_BUTTON_LEFT -> 0;
            case SDL_BUTTON_RIGHT -> 1;
            case SDL_BUTTON_MIDDLE -> 2;
            case SDL_BUTTON_X1 -> 3;
            case SDL_BUTTON_X2 -> 4;
            default -> sdlMouseButton;
        };
    }

    public static byte lwjglToSdlMouseButton(int lwjglMouseButton) {
        return switch (lwjglMouseButton) {
            case 0 -> SDL_BUTTON_LEFT;
            case 1 -> SDL_BUTTON_RIGHT;
            case 2 -> SDL_BUTTON_MIDDLE;
            case 3 -> SDL_BUTTON_X1;
            case 4 -> SDL_BUTTON_X2;
            default -> (byte) lwjglMouseButton;
        };
    }

    // Accumulate small floating-point movements
    static float dxAccum = 0.0f, dyAccum = 0.0f;

    public static void addMoveEvent(SDL_MouseMotionEvent event) {
        if (event == null) {
            return;
        }
        addMoveEvent(event.x(), event.y(), event.xrel(), event.yrel(), 0L);
    }

    public static void addMoveEvent(float evX, float evY, float evXrel, float evYrel, long nanoTime) {
        synchronized (MOUSE_LOCK) {
            if (ignoreNextMove > 0) {
                ignoreNextMove--;
                return;
            }
            float scale = Display.getPixelScaleFactor();
            if (scale <= 0.0f) {
                scale = 1.0f;
            }
            final float mouseX = evX * scale;
            final float mouseY = evY * scale;
            final float scaledDx = evXrel * scale;
            final float scaledDy = evYrel * scale;
            // convert from screen-space coordinates to framebuffer coordinates
            dxFloat += scaledDx;
            dyFloat -= scaledDy;
            dxAccum += scaledDx;
            dyAccum -= scaledDy;
            final int wholeDx = Math.round(dxAccum), wholeDy = Math.round(dyAccum);
            dxAccum -= wholeDx;
            dyAccum -= wholeDy;
            dx += wholeDx;
            dy += wholeDy;
            hasPendingDelta = true;
            final int displayHeight = Display.getHeight();
            latestX = (int) mouseX;
            latestY = displayHeight > 0 ? displayHeight - (int) mouseY : (int) mouseY;
            if (ignoreNextDelta > 0) {
                ignoreNextDelta--;
                x = latestX;
                y = latestY;
                lastEventX = latestX;
                lastEventY = latestY;
                dx = 0;
                dy = 0;
                dxAccum = 0;
                dyAccum = 0;
                dxFloat = 0;
                dyFloat = 0;
                hasPendingDelta = false;
            }

            final long eventNanos = nanoTime > 0L ? nanoTime : Sys.getNanoTime();

            // Coalesce with the last unread motion event, so a burst of motion can't evict button events from the queue
            if (queue.getEventCountUnlocked() > 0) {
                final int last = queue.getLastWrittenPosUnlocked();
                if (buttonEvents[last] == -1 && wheelEvents[last] == 0) {
                    lastEventX = latestX;
                    lastEventY = latestY;
                    xEvents[last] = latestX;
                    yEvents[last] = latestY;
                    nanoTimeEvents[last] = eventNanos;
                    return;
                }
            }

            final int nextPos = queue.getNextPosUnlocked();
            lastxEvents[nextPos] = lastEventX;
            lastyEvents[nextPos] = lastEventY;
            lastEventX = latestX;
            lastEventY = latestY;

            xEvents[nextPos] = latestX;
            yEvents[nextPos] = latestY;

            wheelEvents[nextPos] = 0;

            buttonEvents[nextPos] = -1;
            buttonEventStates[nextPos] = false;

            nanoTimeEvents[nextPos] = eventNanos;

            queue.addUnlocked();
        }
    }

    public static void addButtonEvent(int button, boolean pressed) {
        if (button < 0) {
            return;
        }
        synchronized (MOUSE_LOCK) {
            final int nextPos = queue.getNextPosUnlocked();
            lastxEvents[nextPos] = lastEventX;
            lastyEvents[nextPos] = lastEventY;
            lastEventX = latestX;
            lastEventY = latestY;

            xEvents[nextPos] = latestX;
            yEvents[nextPos] = latestY;

            wheelEvents[nextPos] = 0;

            buttonEvents[nextPos] = button;
            buttonEventStates[nextPos] = pressed;

            nanoTimeEvents[nextPos] = Sys.getNanoTime();

            queue.addUnlocked();
        }
    }

    static double fractionalWheelPosition = 0.0;
    // Used for our config screen for ease of access
    public static double totalScrollAmount = 0.0;

    public static void addWheelEvent(double delta) {
        if (delta == 0.0) {
            return;
        }
        if (Config.INPUT_INVERT_WHEEL) {
            delta = -delta;
        }
        delta *= Config.INPUT_SCROLL_SPEED;
        if (Config.FORCE_DISCRETE_SCROLLING) {
            delta = Math.signum(delta);
        }

        synchronized (MOUSE_LOCK) {
            // Round instead of truncating toward zero, otherwise the first notch after a direction change is lost
            // when hi-res sub-steps don't sum to exactly one notch (e.g. Logitech MagSpeed wheels)
            final int lastWheel = (int) Math.round(fractionalWheelPosition);
            fractionalWheelPosition += delta;
            totalScrollAmount += delta;
            final int newWheel = (int) Math.round(fractionalWheelPosition);
            if (newWheel != lastWheel) {
                final int nextPos = queue.getNextPosUnlocked();
                lastxEvents[nextPos] = lastEventX;
                lastyEvents[nextPos] = lastEventY;
                lastEventX = latestX;
                lastEventY = latestY;
                dwheel += newWheel - lastWheel;

                xEvents[nextPos] = latestX;
                yEvents[nextPos] = latestY;

                wheelEvents[nextPos] = newWheel - lastWheel;

                buttonEvents[nextPos] = -1;
                buttonEventStates[nextPos] = false;

                nanoTimeEvents[nextPos] = Sys.getNanoTime();

                queue.addUnlocked();
            }
            fractionalWheelPosition -= newWheel;
        }
    }

    public static void poll() {
        synchronized (MOUSE_LOCK) {
            if (!grabbed && clipPostionToDisplay) {
                final int maxX = Display.getWidth() - 1;
                final int maxY = Display.getHeight() - 1;
                if (latestX < 0) latestX = 0;
                if (latestY < 0) latestY = 0;
                if (maxX >= 0 && latestX > maxX) latestX = maxX;
                if (maxY >= 0 && latestY > maxY) latestY = maxY;
            }

            x = latestX;
            y = latestY;
        }
    }

    public static void create() {
        if (currentCursor != null) {
            setNativeCursor(currentCursor);
        }
    }

    public static boolean isCreated() {
        return Display.isCreated();
    }

    public static void setGrabbed(boolean grab) {
        if (grabbed == grab || !Display.isCreated()) {
            return;
        }
        final long window = Display.getWindow();
        if (window == 0L) {
            return;
        }
        MainThreadExec.runOnMainThread(() -> {
            try (final MemoryStack ms = MemoryStack.stackPush()) {
                if (!Display.isCreated() || Display.getWindow() == 0L) {
                    return;
                }
                final IntBuffer w = ms.ints(0);
                final IntBuffer h = ms.ints(0);
                SDLVideo.SDL_GetWindowSize(window, w, h);
                if (!grab) {
                    SDL_WarpMouseInWindow(window, w.get(0) / 2.0f, h.get(0) / 2.0f);
                }
                SDL_SetWindowRelativeMouseMode(window, grab);
                if (!grab) {
                    SDL_WarpMouseInWindow(window, w.get(0) / 2.0f, h.get(0) / 2.0f);
                }
                synchronized (MOUSE_LOCK) {
                    if (grab && MainThreadExec.IS_MACOS) {
                        // On macOS, grabbing the mouse again after switching away from the game can make
                        // the first mouse movement include movement caused by SDL recentering the cursor,
                        // producing an incorrect delta. SDL2 fixed the same issue by ignoring the first
                        // mouse motion event after enabling relative mouse mode, which was never ported to SDL3:
                        // https://github.com/libsdl-org/SDL/issues/7918
                        ignoreNextDelta = 1;
                    }
                    dx = 0;
                    dy = 0;
                    dxAccum = 0;
                    dyAccum = 0;
                    dxFloat = 0;
                    dyFloat = 0;
                    hasPendingDelta = false;
                    grabbed = grab;
                }
            }
        });
    }

    public static boolean isGrabbed() {
        return grabbed;
    }

    public static boolean isButtonDown(int button) {
        if (button < 0 || button >= 32) {
            return false;
        }
        final int sdlButton = lwjglToSdlMouseButton(button);
        if (sdlButton < 1 || sdlButton > 32) {
            return false;
        }
        return (sdlMouseButtonFlags & (1 << (sdlButton - 1))) != 0;
    }

    public static boolean next() {
        return queue.next();
    }

    public static int getEventX() {
        return xEvents[queue.getCurrentPos()];
    }

    public static int getEventY() {
        return yEvents[queue.getCurrentPos()];
    }

    public static int getEventDX() {
        final int pos = queue.getCurrentPos();
        return xEvents[pos] - lastxEvents[pos];
    }

    public static int getEventDY() {
        final int pos = queue.getCurrentPos();
        return yEvents[pos] - lastyEvents[pos];
    }

    public static long getEventNanoseconds() {
        return nanoTimeEvents[queue.getCurrentPos()];
    }

    public static int getEventButton() {
        return buttonEvents[queue.getCurrentPos()];
    }

    public static boolean getEventButtonState() {
        return buttonEventStates[queue.getCurrentPos()];
    }

    public static int getEventDWheel() {
        return wheelEvents[queue.getCurrentPos()];
    }

    public static int getX() {
        return x;
    }

    public static int getY() {
        return y;
    }

    public static int getDX() {
        synchronized (MOUSE_LOCK) {
            int value = dx;
            dx = 0;
            dxFloat = 0;
            return value;
        }
    }

    public static int getDY() {
        synchronized (MOUSE_LOCK) {
            int value = dy;
            dy = 0;
            dyFloat = 0;
            return value;
        }
    }

    public static float lwjgl3ify$getDXFloat() {
        synchronized (MOUSE_LOCK) {
            float value = dxFloat;
            dx = 0;
            dxFloat = 0;
            return value;
        }
    }

    public static float lwjgl3ify$getDYFloat() {
        synchronized (MOUSE_LOCK) {
            float value = dyFloat;
            dy = 0;
            dyFloat = 0;
            return value;
        }
    }

    public static void lwjgl3ify$updateMouseHelper(FloatMouseHelper mouseHelper) {
        if (!hasPendingDelta) {
            mouseHelper.lwjgl3ify$setIntDX(0);
            mouseHelper.lwjgl3ify$setIntDY(0);
            mouseHelper.lwjgl3ify$setFloatDX(0.0f);
            mouseHelper.lwjgl3ify$setFloatDY(0.0f);
            return;
        }
        synchronized (MOUSE_LOCK) {
            mouseHelper.lwjgl3ify$setIntDX(dx);
            mouseHelper.lwjgl3ify$setIntDY(dy);
            mouseHelper.lwjgl3ify$setFloatDX(dxFloat);
            mouseHelper.lwjgl3ify$setFloatDY(dyFloat);
            dx = 0;
            dxFloat = 0;
            dy = 0;
            dyFloat = 0;
            hasPendingDelta = false;
        }
    }

    public static int getDWheel() {
        synchronized (MOUSE_LOCK) {
            int value = dwheel;
            dwheel = 0;
            return value;
        }
    }

    public static int getButtonCount() {
        return 8; // max mouse buttons supported by SDL3
    }

    public static void setClipMouseCoordinatesToWindow(boolean clip) {
        clipPostionToDisplay = clip;
    }

    public static void setCursorPosition(int new_x, int new_y) {
        if (grabbed || !Display.isCreated() || Display.getWindow() == 0L) {
            return;
        }
        // convert back from framebuffer coordinates to screen-space coordinates
        float scale = Display.getPixelScaleFactor();
        float inv_scale = scale > 0.0f ? 1.0f / scale : 1.0f;
        MainThreadExec.runOnMainThread(
            () -> { SDL_WarpMouseInWindow(Display.getWindow(), new_x * inv_scale, new_y * inv_scale); });
    }

    private static Cursor currentCursor;
    private static long systemCursor;

    public static synchronized Cursor getNativeCursor() {
        return currentCursor;
    }

    public static synchronized Cursor setNativeCursor(final Cursor cursor) {
        final Cursor prevCursor = currentCursor;
        currentCursor = cursor;
        if (!Display.isCreated() || Display.getWindow() == 0L) {
            return prevCursor;
        }

        if (cursor == null) {
            MainThreadExec.runOnMainThread(() -> {
                if (!Display.isCreated() || Display.getWindow() == 0L) {
                    return;
                }
                if (systemCursor == 0) {
                    systemCursor = Sys.checkSdl(SDL_CreateSystemCursor(SDL_SYSTEM_CURSOR_DEFAULT));
                }
                SDL_SetCursor(systemCursor);
            });
        } else {
            cursor.sdlSet();
        }

        return prevCursor;
    }

    public static synchronized void destroy() {
        if (grabbed && Display.isCreated() && Display.getWindow() != 0L) {
            try {
                MainThreadExec.runOnMainThread(() -> SDL_SetWindowRelativeMouseMode(Display.getWindow(), false));
            } catch (Throwable t) {
                org.lwjglx.LWJGLUtil.log("Failed to release relative mouse mode: " + t);
            }
        }
        grabbed = false;
        currentCursor = null;
        if (systemCursor != 0L) {
            final long toDestroy = systemCursor;
            systemCursor = 0L;
            MainThreadExec.runOnMainThread(() -> SDL_DestroyCursor(toDestroy));
        }
        synchronized (MOUSE_LOCK) {
            dx = 0;
            dy = 0;
            dwheel = 0;
            dxFloat = 0;
            dyFloat = 0;
            dxAccum = 0;
            dyAccum = 0;
            fractionalWheelPosition = 0.0;
            hasPendingDelta = false;
            ignoreNextDelta = 0;
            ignoreNextMove = 0;
        }
    }

    public static int getButtonIndex(String buttonName) {
        if (buttonName == null || !buttonName.startsWith("BUTTON") || buttonName.length() <= 6) {
            return -1;
        }
        int value = 0;
        for (int i = 6; i < buttonName.length(); i++) {
            final char c = buttonName.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
            value = value * 10 + (c - '0');
        }
        return value;
    }

    public static String getButtonName(int button) {
        return "BUTTON" + button;
    }

    public static boolean hasWheel() {
        return true;
    }

    public static boolean isClipMouseCoordinatesToWindow() {
        return clipPostionToDisplay;
    }

    public static boolean isInsideWindow() {
        return Display.isVisible();
    }

    public static void updateCursor() {
        // no-op
    }
}
