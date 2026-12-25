package me.eigenraven.lwjgl3ify.relauncher;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import net.minecraft.launchwrapper.Launch;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

public class RelauncherConfig {

    public enum GCOption {

        G1GC(new String[] { "-XX:+UseG1GC" }),
        ZGC(new String[] { "-XX:+UseZGC" }),
        Shenandoah(new String[] { "-XX:+UseShenandoahGC" }),
        GenerationalZGC(new String[] { "-XX:+UseZGC", "-XX:+ZGenerational" }),
        Custom(new String[] {});

        public final String[] FLAGS;

        GCOption(String[] flags) {
            FLAGS = flags;
        }
    }

    public static class ConfigObject {

        public ConfigObject() {}

        // Basic
        public String[] javaInstallationsCache = new String[0];
        public int javaInstallation = 0;
        public String mavenDownloadPath = "";
        public int minMemoryMB = 512;
        public int maxMemoryMB = 4096;
        public GCOption garbageCollector = GCOption.G1GC;
        public String[] customOptions = new String[0];
        public boolean hideSettingsOnLaunch = false;
        // Advanced
        public boolean forwardLogs = false;
        public boolean showConsole = true;
        public boolean allowDebugger = false;
        public boolean waitForDebugger = false;
        public boolean mixinDebug = false;
        public boolean mixinDebugExport = false;
        public boolean mixinDebugCount = false;
        public boolean fmlDebugAts = false;
        public boolean rfbDumpClasses = false;
        public boolean rfbDumpPerTransformer = false;

        public void setCustomOptionsFromQuotedString(final String input) {
            if (input == null) {
                this.customOptions = new String[0];
                return;
            }
            final List<String> tokens = new ArrayList<>();
            final StringBuilder tokenBuilder = new StringBuilder();
            boolean inQuotes = false;
            for (int i = 0; i < input.length(); i++) {
                final char c = input.charAt(i);
                final char peek = (i == input.length() - 1) ? '\0' : input.charAt(i + 1);
                if (!inQuotes && Character.isWhitespace(c)) {
                    if (tokenBuilder.length() != 0) {
                        tokens.add(tokenBuilder.toString());
                        tokenBuilder.delete(0, tokenBuilder.length());
                    }
                } else if (c == '\\' && peek != '\0') {
                    tokenBuilder.append(peek);
                    i++;
                } else if (c == '"') {
                    inQuotes = !inQuotes;
                } else {
                    tokenBuilder.append(c);
                }
            }
            if (tokenBuilder.length() != 0) {
                tokens.add(tokenBuilder.toString());
                tokenBuilder.delete(0, tokenBuilder.length());
            }
            this.customOptions = tokens.toArray(new String[0]);
        }

        public String customOptionsToQuotedString() {
            final StringBuilder out = new StringBuilder();
            if (this.customOptions == null) {
                return "";
            }
            for (final String arg : this.customOptions) {
                if (arg == null) {
                    continue;
                }
                final String escaped = arg.replace("\\", "\\\\")
                    .replace("\"", "\\\"");
                if (escaped.chars()
                    .anyMatch(Character::isWhitespace)) {
                    out.append('"');
                    out.append(escaped);
                    out.append('"');
                } else {
                    out.append(escaped);
                }
                out.append('\n');
            }
            return out.toString();
        }

        public List<String> toJvmArgs() {
            return toJvmArgs(-1);
        }

        public List<String> toJvmArgs(int javaMajorVersion) {
            final List<String> out = new ArrayList<>();
            final int effMin = Math.max(0, minMemoryMB);
            final int effMax = Math.max(effMin, maxMemoryMB);
            if (effMin > 0) {
                out.add("-Xms" + effMin + "M");
            }
            if (effMax > 0) {
                out.add("-Xmx" + effMax + "M");
            }
            final GCOption gc = garbageCollector != null ? garbageCollector : GCOption.G1GC;
            if (gc == GCOption.GenerationalZGC && javaMajorVersion >= 24) {
                // JDK 24 removed -XX:+ZGenerational; ZGC is generational by default
                out.add("-XX:+UseZGC");
            } else {
                out.addAll(Arrays.asList(gc.FLAGS));
            }
            if (allowDebugger) {
                out.add(
                    "-agentlib:jdwp=transport=dt_socket,server=y,suspend=" + (waitForDebugger ? 'y' : 'n')
                        + ",address=5005");
            }
            if (mixinDebug) {
                out.add("-Dmixin.debug=true");
            }
            if (mixinDebugExport) {
                out.add("-Dmixin.debug.export=true");
            }
            if (mixinDebugCount) {
                out.add("-Dmixin.debug.countInjections=true");
            }
            if (fmlDebugAts) {
                out.add("-Dfml.debugAccessTransformer=true");
            }
            if (rfbDumpClasses) {
                out.add("-Drfb.dumpLoadedClasses=true");
            }
            if (rfbDumpPerTransformer) {
                out.add("-Drfb.dumpLoadedClassesPerTransformer=true");
            }
            if (customOptions != null) {
                for (final String arg : customOptions) {
                    if (arg == null || arg.trim()
                        .isEmpty()) {
                        continue;
                    }
                    out.add(arg.trim());
                }
            }
            return out;
        }
    }

    public static final String RELAUNCH_ARG_FILE_PROPERTY = "lwjgl3ify.relaunchArgFile";
    public static ConfigObject config = new ConfigObject();
    private static final Gson gson = new GsonBuilder().setPrettyPrinting()
        .create();

    public static void deletePendingRelaunchArgFile() {
        final String argFilePath = System.getProperty(RELAUNCH_ARG_FILE_PROPERTY);
        if (argFilePath == null || argFilePath.isEmpty()) {
            return;
        }
        System.clearProperty(RELAUNCH_ARG_FILE_PROPERTY);
        try {
            Files.deleteIfExists(Paths.get(argFilePath));
        } catch (IOException | RuntimeException ignored) {}
    }

    private static void sanitize(ConfigObject cfg) {
        if (cfg == null) {
            config = new ConfigObject();
            cfg = config;
        } else {
            config = cfg;
        }
        if (cfg.javaInstallationsCache == null) {
            cfg.javaInstallationsCache = new String[0];
        }
        if (cfg.customOptions == null) {
            cfg.customOptions = new String[0];
        }
        if (cfg.mavenDownloadPath == null) {
            cfg.mavenDownloadPath = "";
        } else {
            cfg.mavenDownloadPath = cfg.mavenDownloadPath.trim();
        }
        if (cfg.garbageCollector == null) {
            cfg.garbageCollector = GCOption.G1GC;
        }
        if (cfg.minMemoryMB < 0) {
            cfg.minMemoryMB = 512;
        }
        if (cfg.maxMemoryMB < 0) {
            cfg.maxMemoryMB = 4096;
        }
        if (cfg.maxMemoryMB > 0 && cfg.minMemoryMB > 0 && cfg.maxMemoryMB < cfg.minMemoryMB) {
            cfg.maxMemoryMB = cfg.minMemoryMB;
        }
        if (cfg.javaInstallationsCache.length > 0) {
            cfg.javaInstallation = Math.max(0, Math.min(cfg.javaInstallation, cfg.javaInstallationsCache.length - 1));
        } else {
            cfg.javaInstallation = 0;
        }
    }

    public static synchronized void load() {
        deletePendingRelaunchArgFile();
        final Path gamePath = (Launch.minecraftHome == null) ? Paths.get(".") : Launch.minecraftHome.toPath();
        final Path earlyConfigPath = gamePath.resolve("config")
            .resolve("lwjgl3ify-relauncher.json");

        ConfigObject loaded = null;
        boolean existed = false;
        String originalContents = null;
        if (Files.exists(earlyConfigPath)) {
            existed = true;
            try {
                originalContents = new String(Files.readAllBytes(earlyConfigPath), StandardCharsets.UTF_8);
                loaded = gson.fromJson(originalContents, ConfigObject.class);
            } catch (IOException | JsonParseException e) {
                Relauncher.logger.warn("Failed to load {}, using default relauncher config", earlyConfigPath, e);
                loaded = null;
                originalContents = null;
            }
        }

        sanitize(loaded);
        // Avoid rewriting lwjgl3ify-relauncher.json on every startup when nothing changed
        final String serialized = gson.toJson(config);
        if (!existed || originalContents == null || !originalContents.equals(serialized)) {
            save();
        }
    }

    public static synchronized void save() {
        sanitize(config);
        final Path gamePath = (Launch.minecraftHome == null) ? Paths.get(".") : Launch.minecraftHome.toPath();
        final Path earlyConfigPath = gamePath.resolve("config")
            .resolve("lwjgl3ify-relauncher.json");

        final String jsonCfg = gson.toJson(config);
        try {
            // Allow symlinks
            if (!Files.isDirectory(earlyConfigPath.getParent())) {
                Files.createDirectories(earlyConfigPath.getParent());
            }
            final Path tmpPath = earlyConfigPath.getParent()
                .resolve("lwjgl3ify-relauncher.json.tmp");
            Files.write(tmpPath, jsonCfg.getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(tmpPath, earlyConfigPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmpPath, earlyConfigPath, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            Relauncher.logger.warn("Failed to save relauncher config to {}", earlyConfigPath, e);
        }
    }
}
