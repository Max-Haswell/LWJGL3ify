package org.lwjglx.opengl;

import static org.lwjgl.sdl.SDLError.*;
import static org.lwjgl.sdl.SDLEvents.SDL_EVENT_QUIT;
import static org.lwjgl.sdl.SDLEvents.SDL_EVENT_WINDOW_CLOSE_REQUESTED;
import static org.lwjgl.sdl.SDLEvents.SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED;
import static org.lwjgl.sdl.SDLEvents.SDL_EVENT_WINDOW_EXPOSED;
import static org.lwjgl.sdl.SDLEvents.SDL_EVENT_WINDOW_FIRST;
import static org.lwjgl.sdl.SDLEvents.SDL_EVENT_WINDOW_FOCUS_GAINED;
import static org.lwjgl.sdl.SDLEvents.SDL_EVENT_WINDOW_FOCUS_LOST;
import static org.lwjgl.sdl.SDLEvents.SDL_EVENT_WINDOW_LAST;
import static org.lwjgl.sdl.SDLEvents.SDL_EVENT_WINDOW_MINIMIZED;
import static org.lwjgl.sdl.SDLEvents.SDL_EVENT_WINDOW_MOVED;
import static org.lwjgl.sdl.SDLEvents.SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED;
import static org.lwjgl.sdl.SDLEvents.SDL_EVENT_WINDOW_RESIZED;
import static org.lwjgl.sdl.SDLEvents.SDL_EVENT_WINDOW_RESTORED;
import static org.lwjgl.sdl.SDLHints.*;
import static org.lwjgl.sdl.SDLPixels.*;
import static org.lwjgl.sdl.SDLProperties.*;
import static org.lwjgl.sdl.SDLSurface.*;
import static org.lwjgl.sdl.SDLVideo.*;
import static org.lwjgl.system.MemoryStack.*;
import static org.lwjgl.system.MemoryUtil.*;

import java.awt.Canvas;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

import org.lwjgl.PointerBuffer;
import org.lwjgl.opengl.ARBFramebufferSRGB;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.sdl.SDLKeyboard;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.sdl.SDL_DisplayMode;
import org.lwjgl.sdl.SDL_Rect;
import org.lwjgl.sdl.SDL_Surface;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.Platform;
import org.lwjgl.system.windows.User32;
import org.lwjglx.Lwjgl3ifyEventLoop;
import org.lwjglx.Sys;
import org.lwjglx.input.Keyboard;
import org.lwjglx.input.Mouse;

import me.eigenraven.lwjgl3ify.Lwjgl3ify;
import me.eigenraven.lwjgl3ify.api.DisplayEvents;
import me.eigenraven.lwjgl3ify.api.DisplayWindowContext;
import me.eigenraven.lwjgl3ify.api.SwapchainInvalidatingChange;
import me.eigenraven.lwjgl3ify.client.MainThreadExec;
import me.eigenraven.lwjgl3ify.core.Config;
import me.eigenraven.lwjgl3ify.rfb.StartupProfiler;
import me.eigenraven.lwjgl3ify.core.Lwjgl3ifyCoremod;

public class Display {

    enum WindowedState {

        WINDOWED(false),
        BORDERLESS(true),
        FULLSCREEN(true);

        public final boolean isFullscreen;

        WindowedState(boolean isFullscreen) {
            this.isFullscreen = isFullscreen;
        }

        public static WindowedState fullscreen() {
            return Config.WINDOW_BORDERLESS_REPLACES_FULLSCREEN ? BORDERLESS : FULLSCREEN;
        }
    }

    private static volatile String windowTitle = "Game";
    private static volatile String lastAppliedTitle = null;
    private static volatile float cachedPixelScaleFactor = 1.0f;
    private static volatile String cachedGlVendor = null;
    private static volatile String cachedGlVersion = null;

    public static final ReentrantLock glContextMutex = new ReentrantLock();

    private static volatile boolean displayCreated = false;
    private static volatile boolean displayFocused = false;
    private static volatile boolean displayVisible = true;
    private static final AtomicBoolean displayDirty = new AtomicBoolean(false);
    private static volatile boolean displayResizable = false;
    private static final AtomicBoolean displayCloseRequested = new AtomicBoolean(false);
    private static volatile WindowedState displayWindowed = WindowedState.WINDOWED;

    private static DisplayMode mode = new DisplayMode(854, 480);

    private static int latestEventKey = 0;

    private static volatile int displayX = 0;
    private static volatile int displayY = 0;

    /** Whether the window is currently in the manual Windows borderless mode, only touched on the main thread. */
    private static boolean windowsBorderlessActive = false;
    /** Window position and state before entering the manual Windows borderless mode, restored when leaving it. */
    private static int windowedX = 0;
    private static int windowedY = 0;
    private static boolean windowedMaximized = false;

    private static final AtomicBoolean displayResized = new AtomicBoolean(false);
    private static volatile int displayWidth = 1;
    private static volatile int displayHeight = 1;
    private static volatile int displayFramebufferWidth = 1;
    private static volatile int displayFramebufferHeight = 1;

    private static volatile boolean latestResized = false;
    private static boolean cancelNextChar = false;
    private static Keyboard.KeyEvent ingredientKeyEvent;
    private static ByteBuffer[] savedIcons;
    private static boolean lastAltIsRightAlt = false;

    public static volatile long sdlWindow, sdlHiddenWindow, sdlMainGlContext, sdlCloneableGlContext;
    public static volatile int sdlWindowId;

    /**
     * Does the display have a GL context.
     */
    private static boolean hasGLContext = true;

    /** Returns true if {@link #create} will create (or did create) a GL context for the window. */
    public static boolean hasGLContext() {
        return hasGLContext;
    }

    /**
     * Create the OpenGL context with the given minimum parameters. If isFullscreen() is true or if windowed context are
     * not supported on the platform, the display mode will be switched to the mode returned by getDisplayMode(), and a
     * fullscreen context will be created. If isFullscreen() is false, a windowed context will be created with the
     * dimensions given in the mode returned by getDisplayMode(). If a context can't be created with the given
     * parameters, a LWJGLException will be thrown.
     * <p/>
     * <p>
     * The window created will be set up in orthographic 2D projection, with 1:1 pixel ratio with GL coordinates.
     *
     * @param pixelFormat    Describes the minimum specifications the context must fulfill.
     * @param sharedDrawable The Drawable to share context with. (optional, may be null)
     * @throws org.lwjglx.LWJGLException
     */
    public static void create(PixelFormat pixelFormat, Drawable sharedDrawable) {
        create(pixelFormat, (ContextAttribs) null, sharedDrawable != null ? sharedDrawable.getSdlWindowId() : NULL);
    }

    public static void create() {
        create(null, (ContextAttribs) null);
    }

    public static void create(PixelFormat pixelFormat) {
        create(pixelFormat, (ContextAttribs) null);
    }

    public static void create(PixelFormat pixelFormat, ContextAttribs attribs) {
        create(pixelFormat, attribs, NULL);
    }

    public static void create(PixelFormat pixelFormat, ContextAttribs attribs, long sharedWindow) {
        if (displayCreated) {
            return;
        }
        final long createStartNanos = StartupProfiler.now();
        Sys.initialize();

        hasGLContext = DisplayEvents.isCreateGLContextEnabled();
        final boolean glCtxEnabled = hasGLContext;

        MainThreadExec.runOnMainThread(() -> {
            final int ctxMajor = (attribs != null) ? attribs.getMajorVersion() : 2;
            final int ctxMinor = (attribs != null) ? attribs.getMinorVersion() : 1;
            final boolean ctxIsES = attribs != null && attribs.isProfileES();
            final boolean ctxForwardCompat = attribs != null && attribs.isForwardCompatible() && !ctxIsES;
            final boolean ctxDebug = (attribs != null && attribs.isDebug()) || Config.OPENGL_DEBUG_CONTEXT
                || Config.DEBUG_REGISTER_OPENGL_LOGGER;
            final boolean ctxSrgb = pixelFormat != null ? pixelFormat.isSRGB() : Config.OPENGL_SRGB_CONTEXT;

            final int props = SDL_CreateProperties();
            try {
                long windowFlags = 0;

                if (Config.WINDOW_START_FOCUSED) {
                    windowFlags |= SDL_WINDOW_INPUT_FOCUS | SDL_WINDOW_MOUSE_FOCUS;
                }

                if (Config.WINDOW_START_ICONIFIED) {
                    windowFlags |= SDL_WINDOW_MINIMIZED;
                }

                if (!Config.WINDOW_DECORATED) {
                    windowFlags |= SDL_WINDOW_BORDERLESS;
                }

                Sys.checkSdl(
                    SDL_SetNumberProperty(
                        props,
                        SDL_PROP_WINDOW_CREATE_X_NUMBER,
                        Config.WINDOW_CENTERED ? SDL_WINDOWPOS_CENTERED : SDL_WINDOWPOS_UNDEFINED));
                Sys.checkSdl(
                    SDL_SetNumberProperty(
                        props,
                        SDL_PROP_WINDOW_CREATE_Y_NUMBER,
                        Config.WINDOW_CENTERED ? SDL_WINDOWPOS_CENTERED : SDL_WINDOWPOS_UNDEFINED));
                Sys.checkSdl(SDL_SetNumberProperty(props, SDL_PROP_WINDOW_CREATE_WIDTH_NUMBER, mode.getWidth()));
                Sys.checkSdl(SDL_SetNumberProperty(props, SDL_PROP_WINDOW_CREATE_HEIGHT_NUMBER, mode.getHeight()));
                Sys.checkSdl(SDL_SetNumberProperty(props, SDL_PROP_WINDOW_CREATE_FLAGS_NUMBER, windowFlags));
                Sys.checkSdl(SDL_SetStringProperty(props, SDL_PROP_WINDOW_CREATE_TITLE_STRING, windowTitle));
                if (glCtxEnabled) {
                    Sys.checkSdl(SDL_SetBooleanProperty(props, SDL_PROP_WINDOW_CREATE_OPENGL_BOOLEAN, true));
                }
                Sys.checkSdl(
                    SDL_SetBooleanProperty(
                        props,
                        SDL_PROP_WINDOW_CREATE_HIGH_PIXEL_DENSITY_BOOLEAN,
                        Config.WINDOW_HIDPI_RENDERING));
                // Created hidden so the icon is set before the taskbar button appears, shown below
                Sys.checkSdl(SDL_SetBooleanProperty(props, SDL_PROP_WINDOW_CREATE_HIDDEN_BOOLEAN, true));
                Sys.checkSdl(SDL_SetBooleanProperty(props, SDL_PROP_WINDOW_CREATE_RESIZABLE_BOOLEAN, true));
                Sys.checkSdl(
                    SDL_SetBooleanProperty(props, SDL_PROP_WINDOW_CREATE_BORDERLESS_BOOLEAN, !Config.WINDOW_DECORATED));
                Sys.checkSdl(
                    SDL_SetBooleanProperty(
                        props,
                        SDL_PROP_WINDOW_CREATE_MAXIMIZED_BOOLEAN,
                        Config.WINDOW_START_MAXIMIZED));

                if (glCtxEnabled) {
                    int ctxFlags = 0;
                    if (ctxForwardCompat) {
                        ctxFlags |= SDL_GL_CONTEXT_FORWARD_COMPATIBLE_FLAG;
                    }
                    if (ctxDebug) {
                        ctxFlags |= SDL_GL_CONTEXT_DEBUG_FLAG;
                    }
                    SDL_GL_ResetAttributes();
                    Sys.checkSdl(SDL_GL_SetAttribute(SDL_GL_CONTEXT_FLAGS, ctxFlags));
                    Sys.checkSdl(SDL_GL_SetAttribute(SDL_GL_CONTEXT_MAJOR_VERSION, ctxMajor));
                    Sys.checkSdl(SDL_GL_SetAttribute(SDL_GL_CONTEXT_MINOR_VERSION, ctxMinor));
                    Sys.checkSdl(SDL_GL_SetAttribute(SDL_GL_FRAMEBUFFER_SRGB_CAPABLE, ctxSrgb ? 1 : 0));
                    Sys.checkSdl(SDL_GL_SetAttribute(SDL_GL_DOUBLEBUFFER, Config.OPENGL_DOUBLEBUFFER ? 1 : 0));
                    Sys.checkSdl(SDL_GL_SetAttribute(SDL_GL_CONTEXT_NO_ERROR, Config.OPENGL_CONTEXT_NO_ERROR ? 1 : 0));
                    Sys.checkSdl(SDL_GL_SetAttribute(SDL_GL_DEPTH_SIZE, 24));
                    Sys.checkSdl(SDL_GL_SetAttribute(SDL_GL_STENCIL_SIZE, 8));
                    if (Config.OPENGL_SHARED_CONTEXT) {
                        Sys.checkSdl(SDL_GL_SetAttribute(SDL_GL_SHARE_WITH_CURRENT_CONTEXT, 1));
                    }
                    if (attribs != null) {
                        if (attribs.isProfileCore()) {
                            Sys.checkSdl(SDL_GL_SetAttribute(SDL_GL_CONTEXT_PROFILE_MASK, SDL_GL_CONTEXT_PROFILE_CORE));
                        } else if (attribs.isProfileCompatibility()) {
                            Sys.checkSdl(
                                SDL_GL_SetAttribute(SDL_GL_CONTEXT_PROFILE_MASK, SDL_GL_CONTEXT_PROFILE_COMPATIBILITY));
                        } else if (attribs.isProfileES()) {
                            Sys.checkSdl(SDL_GL_SetAttribute(SDL_GL_CONTEXT_PROFILE_MASK, SDL_GL_CONTEXT_PROFILE_ES));
                        }
                    }
                }

                DisplayEvents.firePreWindowCreate(
                    new DisplayWindowContext(
                        props,
                        /* window */ 0L,
                        /* glContext */ 0L,
                        pixelFormat,
                        attribs,
                        mode,
                        windowTitle,
                        glCtxEnabled));

                // Prevent X11/WMs from minimizing or dropping fullscreen mode when the window loses focus
                SDL_SetHint(SDL_HINT_VIDEO_MINIMIZE_ON_FOCUS_LOSS, "0");
                if (Platform.get() == Platform.WINDOWS && Config.INPUT_BLOCK_WINDOWS_KEY) {
                    SDL_SetHint(SDL_HINT_WINDOWS_RAW_KEYBOARD, "1");
                    SDL_SetHint(SDL_HINT_WINDOWS_RAW_KEYBOARD_EXCLUDE_HOTKEYS, "1");
                }

                sdlWindow = SDL_CreateWindowWithProperties(props);
                if (sdlWindow == NULL) {
                    throw new RuntimeException("Could not create the Display window: " + SDL_GetError());
                }
                try {
                    sdlWindowId = SDL_GetWindowID(sdlWindow);

                    if (savedIcons != null) {
                        setIcon(savedIcons);
                        savedIcons = null;
                    }
                    Sys.checkSdl(SDL_ShowWindow(sdlWindow));

                    if (glCtxEnabled) {
                        Sys.checkSdl(SDL_GL_MakeCurrent(sdlWindow, NULL));
                        sdlMainGlContext = SDL_GL_CreateContext(sdlWindow);
                        if (sdlMainGlContext == NULL) {
                            throw new RuntimeException("Could not create an OpenGL context: " + SDL_GetError());
                        }

                        if (Config.OPENGL_SHARED_CONTEXT) {
                            sdlHiddenWindow = SDL_CreateWindow(
                                "lwjgl3ify-cloneableGlContext",
                                1,
                                1,
                                SDL_WINDOW_OPENGL | SDL_WINDOW_HIDDEN);
                            if (sdlHiddenWindow == NULL) {
                                throw new RuntimeException(
                                    "Could not create the hidden Display window for sharing GL contexts: "
                                        + SDL_GetError());
                            }

                            sdlCloneableGlContext = SDL_GL_CreateContext(sdlHiddenWindow);
                            if (sdlCloneableGlContext == NULL) {
                                throw new RuntimeException(
                                    "Could not create a secondary OpenGL context: " + SDL_GetError());
                            }
                        }

                        Sys.checkSdl(SDL_GL_MakeCurrent(sdlWindow, sdlMainGlContext));
                        Sys.checkSdl(nSDL_GL_LoadLibrary(NULL));
                        Sys.checkSdl(SDL_GL_MakeCurrent(sdlWindow, NULL));
                    }
                } catch (Throwable t) {
                    if (sdlCloneableGlContext != NULL) {
                        SDL_GL_DestroyContext(sdlCloneableGlContext);
                        sdlCloneableGlContext = NULL;
                    }
                    if (sdlHiddenWindow != NULL) {
                        SDL_DestroyWindow(sdlHiddenWindow);
                        sdlHiddenWindow = NULL;
                    }
                    if (sdlMainGlContext != NULL) {
                        SDL_GL_DestroyContext(sdlMainGlContext);
                        sdlMainGlContext = NULL;
                    }
                    if (sdlWindow != NULL) {
                        SDL_DestroyWindow(sdlWindow);
                        sdlWindow = NULL;
                        sdlWindowId = 0;
                    }
                    throw t;
                }

                DisplayEvents.firePostWindowCreate(
                    new DisplayWindowContext(
                        /* props */ 0,
                        sdlWindow,
                        sdlMainGlContext,
                        pixelFormat,
                        attribs,
                        mode,
                        windowTitle,
                        glCtxEnabled));

                if (Config.WINDOW_LOADING_PROGRESS) {
                    SDL_SetWindowProgressState(sdlWindow, SDL_PROGRESS_STATE_INDETERMINATE);
                }
            } finally {
                SDL_DestroyProperties(props);
            }

            final long actualWindowFlags = SDL_GetWindowFlags(sdlWindow);
            displayFocused = (actualWindowFlags & SDL_WINDOW_INPUT_FOCUS) != 0;
            displayVisible = (actualWindowFlags & SDL_WINDOW_MINIMIZED) == 0;

            updateWindowSizeFromSdl(false);

            lastAppliedTitle = windowTitle;
            displayCreated = true;

            lwjgl3ify$updateRawMouseMode(Config.INPUT_RAW_MOUSE);

            Keyboard.sdlKeyPressedArray = SDLKeyboard.SDL_GetKeyboardState();

            Mouse.create();
            Keyboard.create();
            Keyboard.refreshSdlModState();

            if (displayWindowed.isFullscreen) {
                doSetFullscreenLocked(true);
            }
        });

        if (glCtxEnabled) {
            glContextMutex.lock();
            try {
                if (sdlWindow == NULL || sdlMainGlContext == NULL) {
                    throw new IllegalStateException("SDL window or OpenGL context was not created");
                }
                Sys.checkSdl(SDL_GL_MakeCurrent(sdlWindow, sdlMainGlContext));
                GL.create(SDLVideo::SDL_GL_GetProcAddress);
                drawable = new DrawableGL();
                drawable.makeCurrent();
                SDL_GL_SetSwapInterval(1);
            } finally {
                glContextMutex.unlock();
            }
            // Work around SDL 3.4.0 sRGB context bugs (will be fixed in SDL 3.4.2)
            if (GL.getCapabilities().GL_ARB_framebuffer_sRGB) {
                GL11C.glDisable(ARBFramebufferSRGB.GL_FRAMEBUFFER_SRGB);
                GL11C.glGetError(); // clear error if the above call fails
            }
        }
        GLContext.refreshCapabilities();
        if (Config.DEBUG_PRINT_WINDOW_EVENTS) {
            Lwjgl3ify.LOG.info("[DEBUG-WINDOW] window-created glCtx={}", glCtxEnabled);
        }
        StartupProfiler.record("Display.create (window + GL)", createStartNanos);
        StartupProfiler.printTextureSummary();
    }

    private static final ByteBuffer HINT_MOUSE_RELATIVE_SYSTEM_SCALE = memASCII(SDL_HINT_MOUSE_RELATIVE_SYSTEM_SCALE);
    private static final ByteBuffer STR_0 = memASCII("0");
    private static final ByteBuffer STR_1 = memASCII("1");

    public static void lwjgl3ify$updateRawMouseMode(boolean mode) {
        MainThreadExec.runOnMainThread(() -> {
            SDL_SetHintWithPriority(HINT_MOUSE_RELATIVE_SYSTEM_SCALE, mode ? STR_0 : STR_1, SDL_HINT_OVERRIDE);
            Lwjgl3ifyCoremod.LOGGER.info("Updated raw mouse input mode to " + mode);
        });
    }

    public static boolean isCreated() {
        return displayCreated;
    }

    public static boolean isActive() {
        return displayCreated && displayFocused;
    }

    public static boolean isVisible() {
        return !displayCreated || displayVisible;
    }

    public static void setLocation(int new_x, int new_y) {
        if (sdlWindow == NULL) return;
        Sys.checkSdl(SDL_SetWindowPosition(sdlWindow, new_x, new_y));
    }

    public static void setVSyncEnabled(boolean sync) {
        if (!hasGLContext || sdlWindow == NULL) return;
        Sys.checkSdl(SDL_GL_SetSwapInterval(sync ? 1 : 0));
    }

    /** @return The SDL window pointer */
    public static long getWindow() {
        return sdlWindow;
    }

    /** @return The SDL GL context pointer */
    public static long getGlContext() {
        return sdlMainGlContext;
    }

    public static void update() {
        update(true);
    }

    public static void update(boolean processMessages) {
        swapBuffers();
        if (displayDirty.get()) {
            displayDirty.set(false);
        }

        if (processMessages) processMessages();

        if (latestResized) {
            latestResized = false;
            displayResized.set(true);
        } else if (displayResized.get()) {
            displayResized.set(false);
        }
    }

    public static void processMessages() {
        Lwjgl3ifyEventLoop.pumpEvents();
        Keyboard.poll();
        Mouse.poll();
    }

    private static void refreshPixelScaleFactorOnMainThread() {
        if (sdlWindow != NULL) {
            final float density = SDL_GetWindowPixelDensity(sdlWindow);
            if (density > 0.0f) {
                cachedPixelScaleFactor = density;
            }
        }
    }

    private static void updateWindowSizeFromSdl(boolean markResize) {
        try (MemoryStack stack = stackPush()) {
            IntBuffer w = stack.ints(0);
            IntBuffer h = stack.ints(0);
            SDL_GetWindowSize(sdlWindow, w, h);
            displayWidth = w.get(0);
            displayHeight = h.get(0);
            SDL_GetWindowSizeInPixels(sdlWindow, w, h);
            updateFramebufferSize(w.get(0), h.get(0), markResize);
            refreshPixelScaleFactorOnMainThread();
        }
    }

    private static void updateFramebufferSize(int width, int height, boolean markResize) {
        if (width <= 0 || height <= 0) {
            return;
        }

        if (displayFramebufferWidth != width || displayFramebufferHeight != height) {
            displayFramebufferWidth = width;
            displayFramebufferHeight = height;
            latestResized |= markResize;
        }
    }

    public static void swapBuffers() {
        if (!hasGLContext || sdlWindow == NULL) return;
        Sys.checkSdl(SDL_GL_SwapWindow(sdlWindow));
    }

    public static void destroy() {
        if (!displayCreated && sdlWindow == NULL) {
            return;
        }
        if (Config.DEBUG_PRINT_WINDOW_EVENTS) {
            Lwjgl3ify.LOG.info("[DEBUG-WINDOW] window-destroy");
        }
        final boolean glCtxEnabled = hasGLContext;
        if (glCtxEnabled) {
            try {
                GL.setCapabilities(null);
            } catch (Throwable t) {/* no-op */}
            try {
                GL.destroy();
            } catch (Throwable t) {/* no-op */}
        }
        try {
            Mouse.destroy();
        } catch (Throwable t) {/* no-op */}
        try {
            Keyboard.destroy();
        } catch (Throwable t) {/* no-op */}
        MainThreadExec.runOnMainThread(() -> {
            if (glCtxEnabled) {
                if (sdlCloneableGlContext != NULL) {
                    SDL_GL_DestroyContext(sdlCloneableGlContext);
                    sdlCloneableGlContext = NULL;
                }
                if (sdlHiddenWindow != NULL) {
                    SDL_DestroyWindow(sdlHiddenWindow);
                    sdlHiddenWindow = NULL;
                }
                if (sdlMainGlContext != NULL) {
                    SDL_GL_DestroyContext(sdlMainGlContext);
                    sdlMainGlContext = NULL;
                }
            }
            if (sdlWindow != NULL) {
                SDL_DestroyWindow(sdlWindow);
                sdlWindow = NULL;
                sdlWindowId = 0;
            }
            windowsBorderlessActive = false;
        });

        drawable = null;
        Keyboard.sdlKeyPressedArray = null;
        lastAppliedTitle = null;
        cachedPixelScaleFactor = 1.0f;
        cachedGlVendor = null;
        cachedGlVersion = null;
        displayCreated = false;
        displayFocused = false;
        displayVisible = true;
        if (displayDirty.get()) {
            displayDirty.set(false);
        }
        if (displayCloseRequested.get()) {
            displayCloseRequested.set(false);
        }
        if (displayResized.get()) {
            displayResized.set(false);
        }
        latestResized = false;
        displayWindowed = WindowedState.WINDOWED;
    }

    /**
     * Set the current display mode. If no OpenGL context has been created, the given mode will apply to
     * the context when create() is called, and no immediate mode switching will happen. If there is a
     * context already, it will be resized according to the given mode. If the context is also a
     * fullscreen context, the mode will also be switched immediately. The native cursor position
     * is also reset.
     *
     * @param dm The new display mode to set
     */
    public static synchronized void setDisplayMode(DisplayMode dm) {
        mode = dm;
        if (isCreated()) {
            if (Config.DEBUG_PRINT_WINDOW_EVENTS) {
                Lwjgl3ify.LOG.info("[DEBUG-WINDOW] window-set desktop mode: {}", dm);
            }
            DisplayEvents.firePreSwapchainInvalidatingChange(
                new SwapchainInvalidatingChange(
                    SwapchainInvalidatingChange.Kind.DISPLAY_MODE,
                    displayWindowed.isFullscreen,
                    dm));
            MainThreadExec.runOnMainThread(() -> {
                // In the manual Windows borderless mode the size follows the monitor, as in real fullscreen
                if (!windowsBorderlessActive && sdlWindow != NULL) {
                    SDL_SetWindowSize(sdlWindow, dm.getWidth(), dm.getHeight());
                }
            });
        }
    }

    /**
     * Return the current display mode, as set by setDisplayMode().
     *
     * @return The current display mode
     */
    public static DisplayMode getDisplayMode() {
        return mode;
    }

    public static DisplayMode[] getAvailableDisplayModes() {
        return MainThreadExec.runOnMainThread(Display::getAvailableDisplayModesOnMainThread);
    }

    private static DisplayMode[] getAvailableDisplayModesOnMainThread() {
        int monitor = Sys.checkSdl(SDL_GetPrimaryDisplay());
        final PointerBuffer modes = Sys.checkSdl(SDL_GetFullscreenDisplayModes(monitor));
        try {
            DisplayMode[] displayModes = new DisplayMode[modes.remaining()];
            for (int i = 0; i < displayModes.length; i++) {
                final long modeAddr = Sys.checkSdl(modes.get(i));
                final int bpp = Sys.checkSdl(SDL_GetPixelFormatDetails(SDL_DisplayMode.nformat(modeAddr)))
                    .bits_per_pixel();
                displayModes[i] = new DisplayMode(
                    SDL_DisplayMode.nw(modeAddr),
                    SDL_DisplayMode.nh(modeAddr),
                    bpp,
                    Math.round(SDL_DisplayMode.nrefresh_rate(modeAddr)));
            }
            return displayModes;
        } finally {
            modes.free();
        }
    }

    public static DisplayMode getDesktopDisplayMode() {
        return MainThreadExec.runOnMainThread(() -> {
            int monitor = Sys.checkSdl(SDL_GetPrimaryDisplay());
            final SDL_DisplayMode mode = Sys.checkSdl(SDL_GetDesktopDisplayMode(monitor));
            final DisplayMode lwjglMode = new DisplayMode(
                mode.w(),
                mode.h(),
                Sys.checkSdl(SDL_GetPixelFormatDetails(mode.format()))
                    .bits_per_pixel(),
                Math.round(mode.refresh_rate()));
            if (Config.DEBUG_PRINT_WINDOW_EVENTS) {
                Lwjgl3ify.LOG.info("[DEBUG-WINDOW] window-get desktop mode: {}", lwjglMode);
            }
            return lwjglMode;
        });
    }

    public static boolean wasResized() {
        return displayResized.getAndSet(false);
    }

    public static int getX() {
        return displayX;
    }

    public static int getY() {
        return displayY;
    }

    // vanilla and forge both expect these to return the framebuffer width
    // rather than the window width, and they both call glViewport with the
    // result
    public static int getWidth() {
        return displayFramebufferWidth;
    }

    public static int getHeight() {
        return displayFramebufferHeight;
    }

    public static void setTitle(String title) {
        final String nextTitle = title != null ? title : "";
        final String prevTitle = windowTitle;
        if (nextTitle.equals(prevTitle) && (!isCreated() || sdlWindow == NULL || nextTitle.equals(lastAppliedTitle))) {
            return;
        }
        synchronized (Display.class) {
            windowTitle = nextTitle;
            if (isCreated() && sdlWindow != NULL && !nextTitle.equals(lastAppliedTitle)) {
                MainThreadExec.runOnMainThread(() -> {
                    if (sdlWindow != NULL) {
                        Sys.checkSdl(SDL_SetWindowTitle(sdlWindow, nextTitle));
                        lastAppliedTitle = nextTitle;
                    }
                });
            }
        }
    }

    public static boolean isCloseRequested() {
        return displayCloseRequested.getAndSet(false);
    }

    public static boolean isDirty() {
        return displayDirty.get();
    }

    public static void setInitialBackground(float red, float green, float blue) {
        // no-op
    }

    /**
     * Sets one or more icons for the Display.
     * <ul>
     * <li>On Windows you should supply at least one 16x16 icon and one 32x32.</li>
     * <li>Linux (and similar platforms) expect one 32x32 icon.</li>
     * <li>Mac OS X should be supplied one 128x128 icon</li>
     * </ul>
     * The implementation will use the supplied ByteBuffers with image data in RGBA (size must be a power of two) and
     * perform any conversions nescesarry for the specific platform.
     * <p/>
     * <b>NOTE:</b> The display will make a deep copy of the supplied byte buffer array, for the purpose
     * of recreating the icons when you go back and forth fullscreen mode. You therefore only need to
     * set the icon once per instance.
     *
     * @param icons Array of icons in RGBA mode. Pass the icons in order of preference.
     *
     * @return number of icons used, or 0 if display hasn't been created
     */
    public static int setIcon(java.nio.ByteBuffer[] icons) {
        if (icons == null || icons.length == 0) {
            return 0;
        }
        if (sdlWindow == NULL) {
            java.util.List<ByteBuffer> copied = new java.util.ArrayList<>(icons.length);
            for (int i = 0; i < icons.length; i++) {
                final ByteBuffer icon = icons[i];
                if (icon == null || icon.remaining() == 0) {
                    continue;
                }
                final ByteBuffer copy = ByteBuffer.allocate(icon.remaining())
                    .order(ByteOrder.nativeOrder());
                final int oldPos = icon.position();
                copy.put(icon.duplicate());
                icon.position(oldPos);
                copy.flip();
                copied.add(copy);
            }
            savedIcons = copied.toArray(new ByteBuffer[0]);
            return savedIcons.length;
        }

        final ByteBuffer[] iconCopies = new ByteBuffer[icons.length];
        int validCount = 0;
        for (ByteBuffer bb : icons) {
            if (bb != null && bb.remaining() > 0) {
                ByteBuffer copy = ByteBuffer.allocate(bb.remaining());
                copy.put(bb.duplicate());
                copy.flip();
                iconCopies[validCount++] = copy;
            }
        }
        if (validCount == 0) {
            return 0;
        }
        final int count = validCount;
        return MainThreadExec.runOnMainThread(() -> {
            final long window = sdlWindow;
            if (window == NULL) {
                return 0;
            }
            SDL_Surface iconSet = null;
            SDL_Surface[] extraSurfaces = new SDL_Surface[count];
            int extraCount = 0;
            try {
                ByteBuffer[] sortedIcons = Arrays.copyOf(iconCopies, count);
                // Make sure to use the largest icon first
                Arrays.sort(sortedIcons, Comparator.comparingInt(bb -> -bb.remaining()));
                for (int icon = 0; icon < sortedIcons.length; icon++) {
                    final ByteBuffer iconRgba = sortedIcons[icon];
                    final int dimension = (int) Math.sqrt(iconRgba.remaining() / 4D);
                    if (dimension <= 0 || dimension * dimension * 4 != iconRgba.remaining()) {
                        throw new IllegalStateException(
                            "Could not determine icon size from a buffer length of " + iconRgba.remaining());
                    }
                    final SDL_Surface iconSurface = Sys
                        .checkSdl(SDL_CreateSurface(dimension, dimension, SDL_PIXELFORMAT_RGBA32));
                    if (iconSet == null) {
                        iconSet = iconSurface;
                    } else {
                        extraSurfaces[extraCount++] = iconSurface;
                    }
                    Sys.checkSdl(SDL_LockSurface(iconSurface));
                    try {
                        final ByteBuffer pixels = Objects.requireNonNull(iconSurface.pixels());
                        final int rowBytes = dimension * 4;
                        final int pitch = iconSurface.pitch();
                        final ByteBuffer dup = iconRgba.duplicate();
                        if (pitch == rowBytes) {
                            pixels.put(dup);
                        } else {
                            for (int y = 0; y < dimension; y++) {
                                dup.limit(dup.position() + rowBytes);
                                pixels.position(y * pitch);
                                pixels.put(dup);
                            }
                        }
                    } finally {
                        SDL_UnlockSurface(iconSurface);
                    }
                }
                for (int i = 0; i < extraCount; i++) {
                    SDL_AddSurfaceAlternateImage(iconSet, extraSurfaces[i]);
                }
                if (sdlWindow != NULL) {
                    SDL_SetWindowIcon(sdlWindow, iconSet);
                }
            } finally {
                for (int i = 0; i < extraCount; i++) {
                    if (extraSurfaces[i] != null) {
                        SDL_DestroySurface(extraSurfaces[i]);
                    }
                }
                if (iconSet != null) {
                    SDL_DestroySurface(iconSet);
                }
            }
            return count;
        });
    }

    public static synchronized void setResizable(boolean resizable) {
        displayResizable = resizable;
        // Ignore the request because why would you make the game window non-resizable
    }

    public static boolean isResizable() {
        return displayResizable;
    }

    public static void setDisplayModeAndFullscreen(DisplayMode mode) {
        setDisplayMode(mode);
        setFullscreen(true);
    }

    public static synchronized void setFullscreen(boolean fullscreen) {
        displayWindowed = fullscreen ? WindowedState.fullscreen() : WindowedState.WINDOWED;
        if (sdlWindow != NULL) {
            DisplayEvents.firePreSwapchainInvalidatingChange(
                new SwapchainInvalidatingChange(SwapchainInvalidatingChange.Kind.FULLSCREEN, fullscreen, null));
            doSetFullscreenLocked(fullscreen);
        }
    }

    private static void doSetFullscreenLocked(boolean fullscreen) {
        MainThreadExec.runOnMainThread(() -> {
            if (sdlWindow == NULL) {
                return;
            }
            if (Config.WINDOW_BORDERLESS_REPLACES_FULLSCREEN && Platform.get() == Platform.WINDOWS) {
                setWindowsBorderless(fullscreen);
            } else {
                if (!SDL_SetWindowFullscreen(sdlWindow, fullscreen)) {
                    Lwjgl3ify.LOG.warn("SDL_SetWindowFullscreen({}) failed: {}", fullscreen, SDL_GetError());
                }
                // restore original window size as dictated by the game
                if (!fullscreen) {
                    SDL_SetWindowSize(sdlWindow, mode.getWidth(), mode.getHeight());
                }
            }
            SDL_SyncWindow(sdlWindow);
            if (fullscreen) {
                lwjgl3ify$fixWindowsFullscreenIme();
            }
            // Window style and size changes can make the OS drop the IME context. Restarting text input
            // re-associates it so the IME keeps working after switching fullscreen/windowed.
            if (SDLKeyboard.SDL_TextInputActive(sdlWindow)) {
                SDLKeyboard.SDL_StopTextInput(sdlWindow);
                SDLKeyboard.SDL_StartTextInput(sdlWindow);
            }
        });
    }

    /**
     * Windows treats a {@code WS_POPUP} window covering the whole monitor as a fullscreen application and IMEs (e.g.
     * Microsoft Pinyin) hide their candidate window above such a window. Clearing the popup style bit keeps the window
     * borderless but makes the IME UI show up in front of the game again.
     */
    private static void lwjgl3ify$fixWindowsFullscreenIme() {
        if (Platform.get() != Platform.WINDOWS) {
            return;
        }
        final int props = SDL_GetWindowProperties(sdlWindow);
        if (props == 0) {
            return;
        }
        final long hwnd = SDL_GetPointerProperty(props, SDL_PROP_WINDOW_WIN32_HWND_POINTER, NULL);
        if (hwnd == NULL) {
            return;
        }
        final long style = User32.GetWindowLongPtr(null, hwnd, User32.GWL_STYLE);
        // WS_POPUP = 0x80000000L
        if ((style & 0x80000000L) == 0) {
            return;
        }
        User32.SetWindowLongPtr(null, hwnd, User32.GWL_STYLE, style & 0x7FFFFFFFL);
        // A stray topmost flag would keep the IME UI behind the game as well
        User32.SetWindowPos(
            null,
            hwnd,
            User32.HWND_NOTOPMOST,
            0,
            0,
            0,
            0,
            User32.SWP_NOMOVE | User32.SWP_NOSIZE | User32.SWP_NOSENDCHANGING);
        if (Config.DEBUG_PRINT_WINDOW_EVENTS) {
            Lwjgl3ify.LOG.info("[DEBUG-WINDOW] cleared WS_POPUP from the fullscreen window so the IME UI is visible");
        }
    }

    // Fix bothered from
    // https: //
    // github.com/Kir-Antipov/cubes-without-borders/blob/b38306bf17d3f0936475a3a28c4ee2be4e881a62/src/main/java/
    // dev/kir/cubeswithoutborders/mixin/WindowMixin.java#L130
    // SDL's fullscreen is a borderless window exactly the size of the monitor, and on Windows some OpenGL drivers
    // (NVIDIA's at least) silently switch such a window to exclusive fullscreen: every monitor flickers when entering
    // it and when the window loses focus. So on Windows the borderless mode is done by hand, and with the compatibility
    // option the window is stretched 1 pixel beyond the monitor so that the driver leaves it alone.
    private static void setWindowsBorderless(boolean borderless) {
        if (borderless) {
            try (MemoryStack stack = stackPush()) {
                if (!windowsBorderlessActive) {
                    // SDL ignores position and size changes on a maximized window
                    windowedMaximized = (SDL_GetWindowFlags(sdlWindow) & SDL_WINDOW_MAXIMIZED) != 0;
                    if (windowedMaximized) {
                        SDL_RestoreWindow(sdlWindow);
                    }
                    IntBuffer x = stack.ints(0);
                    IntBuffer y = stack.ints(0);
                    SDL_GetWindowPosition(sdlWindow, x, y);
                    windowedX = x.get(0);
                    windowedY = y.get(0);
                }
                int display = SDL_GetDisplayForWindow(sdlWindow);
                if (display == 0) {
                    display = Sys.checkSdl(SDL_GetPrimaryDisplay());
                }
                final SDL_Rect bounds = SDL_Rect.malloc(stack);
                Sys.checkSdl(SDL_GetDisplayBounds(display, bounds));
                final int height = bounds.h() + (Config.WINDOW_BORDERLESS_WINDOWS_COMPATIBILITY ? 1 : 0);
                SDL_SetWindowBordered(sdlWindow, false);
                SDL_SetWindowPosition(sdlWindow, bounds.x(), bounds.y());
                SDL_SetWindowSize(sdlWindow, bounds.w(), height);
            }
        } else {
            SDL_SetWindowBordered(sdlWindow, Config.WINDOW_DECORATED);
            // restore original window size as dictated by the game
            SDL_SetWindowSize(sdlWindow, mode.getWidth(), mode.getHeight());
            if (windowsBorderlessActive) {
                SDL_SetWindowPosition(sdlWindow, windowedX, windowedY);
                if (windowedMaximized) {
                    SDL_MaximizeWindow(sdlWindow);
                }
            }
        }
        windowsBorderlessActive = borderless;
    }

    public static boolean isFullscreen() {
        return displayWindowed.isFullscreen;
    }

    public static void setParent(java.awt.Canvas parent) {
        // Do nothing as set parent not supported
    }

    public static void releaseContext() {
        if (!hasGLContext || sdlWindow == NULL) return;
        glContextMutex.lock();
        try {
            SDL_GL_MakeCurrent(sdlWindow, NULL);
        } finally {
            glContextMutex.unlock();
        }
    }

    public static boolean isCurrent() {
        if (!hasGLContext || sdlMainGlContext == NULL) return false;
        return SDL_GL_GetCurrentContext() == sdlMainGlContext;
    }

    public static void makeCurrent() {
        if (!hasGLContext || sdlWindow == NULL || sdlMainGlContext == NULL) return;
        glContextMutex.lock();
        try {
            SDL_GL_MakeCurrent(sdlWindow, sdlMainGlContext);
        } finally {
            glContextMutex.unlock();
        }
    }

    public static java.lang.String getAdapter() {
        if (isCreated()) {
            String vendor = cachedGlVendor;
            if (vendor == null) {
                vendor = GL11.glGetString(GL11.GL_VENDOR);
                if (vendor != null) {
                    cachedGlVendor = vendor;
                }
            }
            return vendor;
        }
        return "Unknown";
    }

    public static java.lang.String getVersion() {
        if (isCreated()) {
            String version = cachedGlVersion;
            if (version == null) {
                version = GL11.glGetString(GL11.GL_VERSION);
                if (version != null) {
                    cachedGlVersion = version;
                }
            }
            return version;
        }
        return "Unknown";
    }

    public static String getTitle() {
        return windowTitle;
    }

    public static Canvas getParent() {
        return null;
    }

    public static float getPixelScaleFactor() {
        if (!isCreated() || sdlWindow == NULL) {
            return 1.0f;
        }
        return cachedPixelScaleFactor;
    }

    public static void setSwapInterval(int value) {
        if (!hasGLContext || sdlWindow == NULL) return;
        SDL_GL_SetSwapInterval(value);
    }

    public static void setDisplayConfiguration(float gamma, float brightness, float contrast) {
        // ignore
    }

    /**
     * An accurate sync method that will attempt to run at a constant frame rate. It should be called once every frame.
     *
     * @param fps - the desired frame rate, in frames per second
     */
    public static void sync(int fps) {
        Sync.sync(fps);
    }

    protected static DrawableGL drawable = null;

    public static Drawable getDrawable() {
        return drawable;
    }

    static DisplayImplementation getImplementation() {
        return null;
    }

    /**
     * @return true if the event was handled here.
     */
    public static boolean lwjgl3ify$handleSdlEvent() {
        final int type = Lwjgl3ifyEventLoop.event.type();
        if (type != SDL_EVENT_QUIT && (type < SDL_EVENT_WINDOW_FIRST || type > SDL_EVENT_WINDOW_LAST)) {
            return false;
        }
        synchronized (Display.class) {
            return switch (type) {
                case SDL_EVENT_QUIT -> {
                    displayCloseRequested.set(true);
                    if (Config.DEBUG_PRINT_WINDOW_EVENTS) {
                        Lwjgl3ify.LOG.info("[DEBUG-WINDOW] window-close-request");
                    }
                    yield true;
                }
                case SDL_EVENT_WINDOW_CLOSE_REQUESTED -> {
                    if (Lwjgl3ifyEventLoop.windowEvent.windowID() != sdlWindowId) {
                        yield true;
                    }
                    displayCloseRequested.set(true);
                    if (Config.DEBUG_PRINT_WINDOW_EVENTS) {
                        Lwjgl3ify.LOG.info("[DEBUG-WINDOW] window-close-requested");
                    }
                    yield true;
                }
                case SDL_EVENT_WINDOW_EXPOSED -> {
                    if (Lwjgl3ifyEventLoop.windowEvent.windowID() != sdlWindowId) {
                        yield true;
                    }
                    updateWindowSizeFromSdl(true);
                    displayDirty.set(true);
                    yield true;
                }
                case SDL_EVENT_WINDOW_FOCUS_GAINED -> {
                    if (Lwjgl3ifyEventLoop.windowEvent.windowID() != sdlWindowId) {
                        yield true;
                    }
                    displayFocused = true;
                    if (Config.DEBUG_PRINT_WINDOW_EVENTS) {
                        Lwjgl3ify.LOG.info("[DEBUG-WINDOW] window-focus");
                    }
                    yield true;
                }
                case SDL_EVENT_WINDOW_FOCUS_LOST -> {
                    if (Lwjgl3ifyEventLoop.windowEvent.windowID() != sdlWindowId) {
                        yield true;
                    }
                    displayFocused = false;
                    Keyboard.resetModifierState();
                    if (Config.DEBUG_PRINT_WINDOW_EVENTS) {
                        Lwjgl3ify.LOG.info("[DEBUG-WINDOW] window-unfocus");
                    }
                    yield true;
                }
                case SDL_EVENT_WINDOW_MINIMIZED -> {
                    if (Lwjgl3ifyEventLoop.windowEvent.windowID() != sdlWindowId) {
                        yield true;
                    }
                    displayVisible = false;
                    if (Config.DEBUG_PRINT_WINDOW_EVENTS) {
                        Lwjgl3ify.LOG.info("[DEBUG-WINDOW] window-minimize");
                    }
                    yield true;
                }
                case SDL_EVENT_WINDOW_RESTORED -> {
                    if (Lwjgl3ifyEventLoop.windowEvent.windowID() != sdlWindowId) {
                        yield true;
                    }
                    updateWindowSizeFromSdl(true);
                    displayVisible = true;
                    if (Config.DEBUG_PRINT_WINDOW_EVENTS) {
                        Lwjgl3ify.LOG.info("[DEBUG-WINDOW] window-restore");
                    }
                    yield true;
                }
                case SDL_EVENT_WINDOW_RESIZED -> {
                    if (Lwjgl3ifyEventLoop.windowEvent.windowID() != sdlWindowId) {
                        yield true;
                    }
                    updateWindowSizeFromSdl(true);
                    if (Config.DEBUG_PRINT_WINDOW_EVENTS) {
                        Lwjgl3ify.LOG.info(
                            "[DEBUG-WINDOW] window-resize window:{} w:{} h:{}",
                            Lwjgl3ifyEventLoop.windowEvent.windowID(),
                            displayWidth,
                            displayHeight);
                    }
                    yield true;
                }
                case SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED -> {
                    if (Lwjgl3ifyEventLoop.windowEvent.windowID() != sdlWindowId) {
                        yield true;
                    }
                    updateFramebufferSize(
                        Lwjgl3ifyEventLoop.windowEvent.data1(),
                        Lwjgl3ifyEventLoop.windowEvent.data2(),
                        true);
                    if (Config.DEBUG_PRINT_WINDOW_EVENTS) {
                        Lwjgl3ify.LOG.info(
                            "[DEBUG-WINDOW] framebuffer-pixel scale change window:{} w:{} h:{}",
                            Lwjgl3ifyEventLoop.windowEvent.windowID(),
                            Lwjgl3ifyEventLoop.windowEvent.data1(),
                            Lwjgl3ifyEventLoop.windowEvent.data2());
                    }
                    yield true;
                }
                case SDL_EVENT_WINDOW_DISPLAY_SCALE_CHANGED -> {
                    if (Lwjgl3ifyEventLoop.windowEvent.windowID() != sdlWindowId) {
                        yield true;
                    }
                    refreshPixelScaleFactorOnMainThread();
                    yield true;
                }
                case SDL_EVENT_WINDOW_MOVED -> {
                    if (Lwjgl3ifyEventLoop.windowEvent.windowID() != sdlWindowId) {
                        yield true;
                    }
                    displayX = Lwjgl3ifyEventLoop.windowEvent.data1();
                    displayY = Lwjgl3ifyEventLoop.windowEvent.data2();
                    refreshPixelScaleFactorOnMainThread();
                    yield true;
                }
                default -> false;
            };
        }
    }
}
