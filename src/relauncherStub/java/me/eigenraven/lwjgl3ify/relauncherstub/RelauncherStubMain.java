package me.eigenraven.lwjgl3ify.relauncherstub;

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Paths;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/**
 * Run with arguments of [parentPid, show console [true/false], java binary, java arguments].
 * Needs modern Java to access the ProcessHandle API.
 */
public class RelauncherStubMain {

    public RelauncherStubMain() {}

    public void run(String[] args) throws Throwable {
        if (args.length < 4) {
            System.err.println("Missing arguments");
            System.exit(1);
            return;
        }
        final long parentPid = Long.parseLong(args[0]);
        final boolean showConsole = Boolean.parseBoolean(args[1]);
        final String javaBinary = args[2];
        final String javaArgFile = args[3];
        final String[] javaCmdline = new String[] { javaBinary, "@" + javaArgFile };
        final ProcessHandle myProcess = ProcessHandle.current();
        final ProcessHandle parentProcess = ProcessHandle.of(parentPid)
            .orElse(
                myProcess.parent()
                    .orElse(null));

        System.out.println("quit"); // notify the parent that we're ok to wait on them
        if (parentProcess != null) {
            // Wait for parent to fully exit
            parentProcess.onExit()
                .get();
        } else {
            // Wait a little bit, hopefully the parent exits in this time (not finding the parent shouldn't happen)
            Thread.sleep(1000);
        }

        final ProcessBuilder childBuilder = new ProcessBuilder(javaCmdline);
        final String osName = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
        if (osName.contains("linux") || osName.contains("bsd")) {
            final String waylandDisplay = System.getenv("WAYLAND_DISPLAY");
            final String sessionType = System.getenv("XDG_SESSION_TYPE");
            if ((waylandDisplay != null && !waylandDisplay.isEmpty()) || "wayland".equalsIgnoreCase(sessionType)) {
                childBuilder.environment()
                    .putIfAbsent("_JAVA_AWT_WM_NONREPARENTING", "1");
            }
        }

        if (showConsole) {
            childBuilder.redirectOutput(ProcessBuilder.Redirect.PIPE);
            childBuilder.redirectError(ProcessBuilder.Redirect.PIPE);
            final Process child = childBuilder.start();
            new GraphicalConsole(child.getInputStream(), child.getErrorStream(), child);
        } else {
            childBuilder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            childBuilder.redirectError(ProcessBuilder.Redirect.DISCARD);
            childBuilder.start();
        }

    }

    public static void main(String[] args) throws Throwable {
        try {
            new RelauncherStubMain().run(args);
        } catch (Throwable e) {
            e.printStackTrace(System.err);
            final StringWriter traceWriter = new StringWriter();
            e.printStackTrace(new PrintWriter(traceWriter));
            if (args.length >= 4 && args[3] != null && !args[3].isEmpty()) {
                try {
                    Files.deleteIfExists(Paths.get(args[3]));
                } catch (IOException | RuntimeException ignored) {}
            }
            if (!GraphicsEnvironment.isHeadless()) {
                try {
                    SwingUtilities.invokeAndWait(() -> {
                        JOptionPane.showMessageDialog(
                            null,
                            e.toString() + "\n" + traceWriter.toString(),
                            "Relauncher crash",
                            JOptionPane.ERROR_MESSAGE);
                    });
                } catch (Throwable ignored) {
                    // already printed to stderr
                }
            }
            System.exit(1);
        }
    }
}
