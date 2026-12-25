package me.eigenraven.lwjgl3ify.api;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import me.eigenraven.lwjgl3ify.Lwjgl3ify;

@SuppressWarnings("unused")
public class DisplayEvents {

    private static final List<Consumer<DisplayWindowContext>> preWindowCreateListeners = new CopyOnWriteArrayList<>();
    private static final List<Consumer<DisplayWindowContext>> postWindowCreateListeners = new CopyOnWriteArrayList<>();
    private static final List<Consumer<SwapchainInvalidatingChange>> preSwapchainInvalidatingChangeListeners = new CopyOnWriteArrayList<>();

    private static volatile boolean createGLContext = true;

    /** Set before {@code Display.create}; when false no GL context is made and the caller claims the window. */
    public static void setCreateGLContext(boolean enabled) {
        createGLContext = enabled;
    }

    public static boolean isCreateGLContextEnabled() {
        return createGLContext;
    }

    public static void addPreWindowCreateListener(Consumer<DisplayWindowContext> listener) {
        if (listener != null) {
            preWindowCreateListeners.add(listener);
        }
    }

    public static void addPostWindowCreateListener(Consumer<DisplayWindowContext> listener) {
        if (listener != null) {
            postWindowCreateListeners.add(listener);
        }
    }

    /**
     * Listeners fire synchronously on the thread calling the mutating Display method.
     * Not fired from create/destroy - use the window create listeners for those.
     */
    public static void addPreSwapchainInvalidatingChangeListener(Consumer<SwapchainInvalidatingChange> listener) {
        if (listener != null) {
            preSwapchainInvalidatingChangeListeners.add(listener);
        }
    }

    public static void firePreWindowCreate(DisplayWindowContext ctx) {
        fire(preWindowCreateListeners, ctx);
    }

    public static void firePostWindowCreate(DisplayWindowContext ctx) {
        fire(postWindowCreateListeners, ctx);
    }

    public static void firePreSwapchainInvalidatingChange(SwapchainInvalidatingChange change) {
        fire(preSwapchainInvalidatingChangeListeners, change);
    }

    private static <T> void fire(List<Consumer<T>> listeners, T event) {
        if (event == null) {
            return;
        }
        final List<Consumer<T>> snapshot = new ArrayList<>(listeners);
        for (Consumer<T> listener : snapshot) {
            if (listener == null) {
                continue;
            }
            try {
                listener.accept(event);
            } catch (Throwable t) {
                if (Lwjgl3ify.LOG != null) {
                    Lwjgl3ify.LOG.error("Display event listener error", t);
                } else {
                    t.printStackTrace();
                }
            }
        }
    }
}
