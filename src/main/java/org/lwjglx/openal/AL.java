package org.lwjglx.openal;

import static org.lwjgl.system.MemoryStack.stackPush;

import java.nio.IntBuffer;

import org.lwjgl.openal.ALCCapabilities;
import org.lwjgl.system.MemoryStack;
import org.lwjglx.LWJGLException;
import org.lwjglx.Sys;

import me.eigenraven.lwjgl3ify.core.Config;

public class AL {

    private static final Object AL_LOCK = new Object();

    static ALCdevice alcDevice;
    static ALCcontext alcContext;

    private static volatile boolean created = false;

    static {
        Sys.initialize(); // init using dummy sys method
    }

    public static void create() throws LWJGLException {
        create(null, 44100, 60, false);
    }

    public static void create(String deviceArguments, int contextFrequency, int contextRefresh,
        boolean contextSynchronized) throws LWJGLException {
        create(deviceArguments, contextFrequency, contextRefresh, contextSynchronized, true);
    }

    public static void create(String deviceArguments, int contextFrequency, int contextRefresh,
        boolean contextSynchronized, boolean openDevice) throws LWJGLException {
        synchronized (AL_LOCK) {
            if (created) {
                destroy();
            }

            long deviceHandle = org.lwjgl.openal.ALC10.alcOpenDevice(deviceArguments);
            if (deviceHandle == 0L) {
                throw new LWJGLException(
                    "Could not open ALC device: " + (deviceArguments == null ? "default" : deviceArguments));
            }

            boolean deviceOwned = true;
            long createdContextHandle = 0L;
            try {
                final ALCCapabilities deviceCaps = org.lwjgl.openal.ALC.createCapabilities(deviceHandle);
                org.lwjgl.openal.ALC.setCapabilities(deviceCaps);

                try (MemoryStack stack = stackPush()) {
                    IntBuffer attribs = stack.mallocInt(16);

                    attribs.put(org.lwjgl.openal.ALC10.ALC_FREQUENCY);
                    attribs.put(contextFrequency);

                    attribs.put(org.lwjgl.openal.ALC10.ALC_REFRESH);
                    attribs.put(contextRefresh);

                    attribs.put(org.lwjgl.openal.ALC10.ALC_SYNC);
                    attribs.put(
                        contextSynchronized ? org.lwjgl.openal.ALC10.ALC_TRUE : org.lwjgl.openal.ALC10.ALC_FALSE);

                    // HRTF (only request if supported by the device)
                    if (deviceCaps.ALC_SOFT_HRTF && !Config.OPENAL_ENABLE_HRTF) {
                        attribs.put(org.lwjgl.openal.SOFTHRTF.ALC_HRTF_SOFT);
                        attribs.put(org.lwjgl.openal.ALC10.ALC_FALSE);

                        attribs.put(org.lwjgl.openal.SOFTHRTF.ALC_HRTF_ID_SOFT);
                        attribs.put(0);
                    }

                    // EFX auxiliary sends (only if device supports ALC_EXT_EFX)
                    if (deviceCaps.ALC_EXT_EFX) {
                        attribs.put(org.lwjgl.openal.EXTEfx.ALC_MAX_AUXILIARY_SENDS);
                        attribs.put(4);
                    }

                    attribs.put(0);
                    attribs.flip();

                    long contextHandle = org.lwjgl.openal.ALC10.alcCreateContext(deviceHandle, attribs);
                    if (contextHandle == 0L) {
                        throw new LWJGLException("Could not create OpenAL context for device: "
                            + (deviceArguments == null ? "default" : deviceArguments));
                    }
                    createdContextHandle = contextHandle;

                    if (!org.lwjgl.openal.ALC10.alcMakeContextCurrent(contextHandle)) {
                        throw new LWJGLException("Could not make OpenAL context current");
                    }

                    org.lwjgl.openal.AL.createCapabilities(deviceCaps);
                    alcDevice = new ALCdevice(deviceHandle);
                    alcContext = new ALCcontext(contextHandle);
                    alcDevice.addContext(alcContext);
                    created = true;
                    deviceOwned = false;
                }
            } catch (LWJGLException e) {
                if (deviceOwned) {
                    if (createdContextHandle != 0L) {
                        org.lwjgl.openal.ALC10.alcMakeContextCurrent(0L);
                        org.lwjgl.openal.ALC10.alcDestroyContext(createdContextHandle);
                    }
                    org.lwjgl.openal.ALC.setCapabilities(null);
                    org.lwjgl.openal.ALC10.alcCloseDevice(deviceHandle);
                }
                throw e;
            } catch (Throwable t) {
                if (deviceOwned) {
                    if (createdContextHandle != 0L) {
                        org.lwjgl.openal.ALC10.alcMakeContextCurrent(0L);
                        org.lwjgl.openal.ALC10.alcDestroyContext(createdContextHandle);
                    }
                    org.lwjgl.openal.ALC.setCapabilities(null);
                    org.lwjgl.openal.ALC10.alcCloseDevice(deviceHandle);
                }
                throw new LWJGLException("Failed to initialize OpenAL", t);
            }
        }
    }

    public static boolean isCreated() {
        return created;
    }

    public static void destroy() {
        synchronized (AL_LOCK) {
            org.lwjgl.openal.ALC10.alcMakeContextCurrent(0L);
            org.lwjgl.openal.AL.setCurrentThread(null);
            org.lwjgl.openal.AL.setCurrentProcess(null);
            org.lwjgl.openal.ALC.setCapabilities(null);
            if (alcContext != null) {
                org.lwjgl.openal.ALC10.alcDestroyContext(alcContext.context);
                alcContext.setInvalid();
            }
            if (alcDevice != null) {
                org.lwjgl.openal.ALC10.alcCloseDevice(alcDevice.device);
                alcDevice.setInvalid();
            }
            alcContext = null;
            alcDevice = null;
            created = false;
        }
    }

    public static org.lwjglx.openal.ALCcontext getContext() {
        return alcContext;
    }

    public static ALCdevice getDevice() {
        return alcDevice;
    }
}
