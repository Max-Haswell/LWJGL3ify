package me.eigenraven.lwjgl3ify.client;

import java.util.Iterator;
import java.util.concurrent.atomic.AtomicBoolean;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;

import org.lwjgl.sdl.SDLVersion;
import org.lwjgl.sdl.SDLVideo;
import org.lwjglx.opengl.Display;

import cpw.mods.fml.client.event.ConfigChangedEvent;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.ProgressManager;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import me.eigenraven.lwjgl3ify.CommonProxy;
import me.eigenraven.lwjgl3ify.api.InputEvents;
import me.eigenraven.lwjgl3ify.core.Config;

public class ClientProxy extends CommonProxy {

    static final String javaVersion;
    static final String lwjglVersion;

    static {
        String javaVersionRaw = "Java: " + System.getProperty("java.version");
        if (javaVersionRaw.length() > 32) {
            javaVersionRaw = javaVersionRaw.substring(0, 29) + "...";
        }
        javaVersion = javaVersionRaw;
        String lwjglVerStr;
        try {
            final int sdlVer = SDLVersion.SDL_GetVersion();
            final int sdlMajor = SDLVersion.SDL_VERSIONNUM_MAJOR(sdlVer);
            final int sdlMinor = SDLVersion.SDL_VERSIONNUM_MINOR(sdlVer);
            final int sdlMicro = SDLVersion.SDL_VERSIONNUM_MICRO(sdlVer);
            lwjglVerStr = String
                .format("LWJGL: %s  SDL: %d.%d.%d", org.lwjgl.Version.getVersion(), sdlMajor, sdlMinor, sdlMicro);
        } catch (Throwable t) {
            lwjglVerStr = "LWJGL: " + org.lwjgl.Version.getVersion();
        }
        lwjglVersion = lwjglVerStr;
    }

    @Override
    public void runCompatHooks() {
        super.runCompatHooks();
        if (Config.DEBUG_REGISTER_OPENGL_LOGGER) {
            GLDebugLog.setupDebugMessageCallback();
        }
        // Keyboard SDL key-name lookup tables are populated lazily on first non-LWJGL2 getKeyIndex() call
        registerKeybindHandler();
        FMLCommonHandler.instance()
            .bus()
            .register(this);
    }

    private static final class McKeybindHandler implements InputEvents.KeyboardListener {

        @Override
        public void onKeyEvent(InputEvents.KeyEvent event) {}

        @Override
        public void onTextEvent(InputEvents.TextEvent event) {
            TextFieldHandler.onTextInput(event);
        }

        @Override
        public void onTextEditingEvent(InputEvents.TextEditingEvent event) {
            TextFieldHandler.onTextEditingEvent(event);
        }
    }

    private void registerKeybindHandler() {
        InputEvents.addKeyboardListener(new McKeybindHandler());
    }

    @Override
    public void registerEventHandler() {
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    @SuppressWarnings("unused") // event handler
    public void onRenderGameOverlayTextEvent(RenderGameOverlayEvent.Text event) {
        if (Minecraft.getMinecraft().gameSettings.showDebugInfo
            && event.type == RenderGameOverlayEvent.ElementType.TEXT) {
            if (Config.SHOW_LWJGL_VERSION) {
                event.right.add(Math.min(3, event.right.size()), lwjglVersion);
            }
            if (Config.SHOW_JAVA_VERSION) {
                event.right.add(Math.min(3, event.right.size()), javaVersion);
            }
        }
    }

    @SubscribeEvent
    @SuppressWarnings("unused") // event handler
    public void onConfigChange(final ConfigChangedEvent.OnConfigChangedEvent event) {
        if (!"lwjgl3ify".equals(event.modID)) {
            return;
        }
        Config.config.save();
        Config.reloadConfigObject();
        Display.lwjgl3ify$updateRawMouseMode(Config.INPUT_RAW_MOUSE);
        if (!Config.IME_ENABLE_TEXT_INPUT) {
            TextFieldHandler.resetTextInput();
        }
    }

    private static final AtomicBoolean gameIsLoading = new AtomicBoolean(true);

    @SubscribeEvent
    @SuppressWarnings("unused")
    public void onGuiChange(final GuiOpenEvent event) {
        final GuiScreen oldScreen = Minecraft.getMinecraft().currentScreen;
        final GuiScreen newScreen = event.gui;
        if (gameIsLoading.get()) {
            gameIsLoading.set(false);
            MainThreadExec.runOnMainThread(() -> {
                final long window = Display.getWindow();
                if (window != 0L) {
                    SDLVideo.SDL_SetWindowProgressState(window, SDLVideo.SDL_PROGRESS_STATE_NONE);
                    progressStateIsNormal = false;
                }
            });
        }
        if (oldScreen != newScreen) {
            TextFieldHandler.resetTextInput();
        }
    }

    @SubscribeEvent
    @SuppressWarnings("unused")
    public void onRenderTick(final TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            TextFieldHandler.updateTextInputArea();
        }
    }

    static volatile float lastProgress = -1.0f;
    private static volatile long lastProgressUpdateNanos = 0L;
    private static volatile boolean progressStateIsNormal = false;

    @SuppressWarnings("deprecation")
    public static void onProgressUpdate() {
        if (!Config.WINDOW_LOADING_PROGRESS
            || !gameIsLoading.get()
            || !Display.isCreated()
            || Display.getWindow() == 0L) {
            return;
        }
        float newProgress = 0.0f;
        float curUnit = 1.0f;
        for (final Iterator<ProgressManager.ProgressBar> it = ProgressManager.barIterator(); it.hasNext();) {
            final ProgressManager.ProgressBar bar = it.next();
            final int steps = bar.getSteps();
            if (steps < 0) {
                continue;
            }
            final float barUnit = 1.0f / (steps + 1);
            final float barProgress = (bar.getStep() + 1) * barUnit;
            newProgress += curUnit * barProgress;
            curUnit *= barUnit;
        }
        newProgress = Math.max(0.0f, Math.min(newProgress, 1.0f));
        if (Math.abs(newProgress - lastProgress) < 0.01f) {
            return;
        }
        final long now = System.nanoTime();
        if (newProgress < 1.0f && (now - lastProgressUpdateNanos) < 25_000_000L) {
            return;
        }
        final float finalNewProgress = newProgress;
        lastProgress = finalNewProgress;
        lastProgressUpdateNanos = now;
        MainThreadExec.runOnMainThread(() -> {
            final long window = Display.getWindow();
            if (window != 0L) {
                if (!progressStateIsNormal) {
                    SDLVideo.SDL_SetWindowProgressState(window, SDLVideo.SDL_PROGRESS_STATE_NORMAL);
                    progressStateIsNormal = true;
                }
                SDLVideo.SDL_SetWindowProgressValue(window, finalNewProgress);
            }
        });
    }
}
