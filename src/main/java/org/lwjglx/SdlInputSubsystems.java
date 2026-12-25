package org.lwjglx;

import static org.lwjgl.sdl.SDLInit.*;

import me.eigenraven.lwjgl3ify.client.MainThreadExec;

/**
 * On-demand initializer for optional SDL3 joystick, gamepad, haptic, and sensor subsystems.
 * <p>
 * These subsystems are skipped during default client startup for faster boot, since LWJGL2's
 * {@code Controllers} API is a no-op stub and vanilla/Forge 1.7.10 does not use gamepads.
 * Mods that directly use SDL3 gamepad/joystick/haptic/sensor APIs can call {@link #request()}
 * or {@link #request(int)}.
 */
public final class SdlInputSubsystems {

    public static final int JOYSTICK = SDL_INIT_JOYSTICK;
    public static final int GAMEPAD = SDL_INIT_GAMEPAD;
    public static final int HAPTIC = SDL_INIT_HAPTIC;
    public static final int SENSOR = SDL_INIT_SENSOR;
    public static final int ALL_OPTIONAL = JOYSTICK | GAMEPAD | HAPTIC | SENSOR;

    private static volatile int initializedMask = 0;

    private SdlInputSubsystems() {}

    /**
     * Initializes all optional SDL input subsystems (joystick, gamepad, haptic, sensor) if not already active.
     */
    public static void request() {
        request(ALL_OPTIONAL);
    }

    /**
     * Initializes the requested subset of optional SDL input subsystems (bitwise OR of {@link #JOYSTICK},
     * {@link #GAMEPAD}, {@link #HAPTIC}, {@link #SENSOR}).
     */
    public static void request(int subsystemMask) {
        final int needed = (subsystemMask & ALL_OPTIONAL) & ~initializedMask;
        if (needed == 0) {
            return;
        }
        Sys.initialize();
        MainThreadExec.runOnMainThread(() -> {
            final int missing = (needed & ~initializedMask);
            if (missing == 0) {
                return;
            }
            if ((SDL_WasInit(missing) & missing) != missing) {
                Sys.checkSdl(SDL_InitSubSystem(missing));
            }
            initializedMask |= missing;
        });
    }
}
