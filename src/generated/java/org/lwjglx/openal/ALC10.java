package org.lwjglx.openal;

public class ALC10 {

    public static final int ALC_ALL_ATTRIBUTES = (int) 4099;
    public static final int ALC_ATTRIBUTES_SIZE = (int) 4098;
    public static final int ALC_DEFAULT_DEVICE_SPECIFIER = (int) 4100;
    public static final int ALC_DEVICE_SPECIFIER = (int) 4101;
    public static final int ALC_EXTENSIONS = (int) 4102;
    public static final int ALC_FALSE = (int) 0;
    public static final int ALC_FREQUENCY = (int) 4103;
    public static final int ALC_INVALID = (int) 0;
    public static final int ALC_INVALID_CONTEXT = (int) 40962;
    public static final int ALC_INVALID_DEVICE = (int) 40961;
    public static final int ALC_INVALID_ENUM = (int) 40963;
    public static final int ALC_INVALID_VALUE = (int) 40964;
    public static final int ALC_MAJOR_VERSION = (int) 4096;
    public static final int ALC_MINOR_VERSION = (int) 4097;
    public static final int ALC_NO_ERROR = (int) 0;
    public static final int ALC_OUT_OF_MEMORY = (int) 40965;
    public static final int ALC_REFRESH = (int) 4104;
    public static final int ALC_SYNC = (int) 4105;
    public static final int ALC_TRUE = (int) 1;

    public static boolean alcCloseDevice(org.lwjglx.openal.ALCdevice device) {
        if (device == null) {
            return false;
        }
        boolean returnValue = org.lwjgl.openal.ALC10.alcCloseDevice(getDevice(device));
        if (returnValue) {
            device.setInvalid();
        }
        return returnValue;
    }

    public static org.lwjglx.openal.ALCcontext alcCreateContext(org.lwjglx.openal.ALCdevice arg0,
        java.nio.IntBuffer arg1) {
        if (arg0 == null) {
            return null;
        }
        final long ctxHandle = org.lwjgl.openal.ALC10.alcCreateContext(arg0.device, arg1);
        if (ctxHandle == 0L) {
            return null;
        }
        final ALCcontext returnValue = new ALCcontext(ctxHandle);
        arg0.addContext(returnValue);
        return returnValue;
    }

    public static org.lwjglx.openal.ALCcontext alcGetCurrentContext() {
        final long ctxHandle = org.lwjgl.openal.ALC10.alcGetCurrentContext();
        if (ctxHandle == 0L) {
            return null;
        }
        return new ALCcontext(ctxHandle);
    }

    public static void alcDestroyContext(org.lwjglx.openal.ALCcontext ctx) {
        if (ctx == null) {
            return;
        }
        final long handle = getContext(ctx);
        if (handle != 0L) {
            org.lwjgl.openal.ALC10.alcDestroyContext(handle);
            ctx.setInvalid();
        }
    }

    public static org.lwjglx.openal.ALCdevice alcGetContextsDevice(org.lwjglx.openal.ALCcontext ctx) {
        final long ctxHandle = getContext(ctx);
        if (ctxHandle == 0L) {
            return null;
        }
        final long devId = org.lwjgl.openal.ALC10.alcGetContextsDevice(ctxHandle);
        if (devId == 0L) {
            return null;
        }
        return new ALCdevice(devId);
    }

    public static int alcMakeContextCurrent(org.lwjglx.openal.ALCcontext ctx) {
        return org.lwjgl.openal.ALC10.alcMakeContextCurrent(getContext(ctx)) ? ALC_TRUE : ALC_FALSE;
    }

    public static void alcProcessContext(org.lwjglx.openal.ALCcontext ctx) {
        org.lwjgl.openal.ALC10.alcProcessContext(getContext(ctx));
    }

    public static void alcSuspendContext(org.lwjglx.openal.ALCcontext ctx) {
        org.lwjgl.openal.ALC10.alcSuspendContext(getContext(ctx));
    }

    public static int alcGetEnumValue(org.lwjglx.openal.ALCdevice device, java.lang.String enumName) {

        int returnValue = org.lwjgl.openal.ALC10.alcGetEnumValue(getDevice(device), enumName);

        return returnValue;
    }

    public static int alcGetError(org.lwjglx.openal.ALCdevice device) {

        int returnValue = org.lwjgl.openal.ALC10.alcGetError(getDevice(device));

        return returnValue;
    }

    public static void alcGetInteger(org.lwjglx.openal.ALCdevice device, int pname, java.nio.IntBuffer integerdata) {

        org.lwjgl.openal.ALC10.alcGetIntegerv(getDevice(device), pname, integerdata);

    }

    public static java.lang.String alcGetString(org.lwjglx.openal.ALCdevice device, int pname) {

        java.lang.String returnValue = org.lwjgl.openal.ALC10.alcGetString(getDevice(device), pname);

        return returnValue;
    }

    public static boolean alcIsExtensionPresent(org.lwjglx.openal.ALCdevice device, java.lang.String extName) {

        boolean returnValue = org.lwjgl.openal.ALC10.alcIsExtensionPresent(getDevice(device), extName);

        return returnValue;
    }

    public static org.lwjglx.openal.ALCdevice alcOpenDevice(java.lang.String arg0) {
        final long devHandle = org.lwjgl.openal.ALC10.alcOpenDevice(arg0);
        if (devHandle == 0L) {
            return null;
        }
        return new org.lwjglx.openal.ALCdevice(devHandle);
    }

    private static long getDevice(org.lwjglx.openal.ALCdevice dev) {
        if (dev == null) {
            return 0;
        }
        return dev.device;
    }

    private static long getContext(org.lwjglx.openal.ALCcontext context) {
        if (context == null) {
            return 0;
        }
        return context.context;
    }

}
