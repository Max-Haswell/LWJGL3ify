package me.eigenraven.lwjgl3ify.relauncher;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.minecraft.launchwrapper.Launch;

import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.SystemUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.fakelwjgl3ify.SafeRuntimeExit;
import me.eigenraven.lwjgl3ify.Tags;

public class Relauncher {

    static final Logger logger = LogManager.getLogger("Lwjgl3ify/Relauncher");
    static final String[] SYSTEM_PROPERTY_PREFIXES = new String[] { "java.", "os.", "path.", "file.", "line.", "user.",
        "native.", "com.sun.", "sun.", "awt.", "lwjgl3ify.", };
    static final String[] RECOMMENDED_JAVA_ARGS = Tags.RECOMMENDED_JAVA_ARGS.split("\t");
    final Path osCache;
    Path mavenDownloadPath;
    final String[] args;
    final String gameVersion;
    final Downloader downloader;
    final RelauncherUserInterface gui;
    Path forgePatchesJarPath;

    public void runtimeExit(int exitCode) {
        SafeRuntimeExit.exitRuntime(exitCode);
    }

    public Relauncher(String[] args, String gameVersion) {
        this.args = args;
        this.gameVersion = gameVersion;

        final String rawUserHome = System.getProperty("user.home");
        final String userHome = (rawUserHome == null || rawUserHome.isEmpty()) ? "." : rawUserHome;
        final String system = System.getProperty("os.name", "")
            .toLowerCase(Locale.ROOT);
        Path cacheDir;
        try {
            if (system.contains("win")) {
                String localAppData = System.getenv("LOCALAPPDATA");
                if (localAppData != null) {
                    cacheDir = Paths.get(localAppData, "lwjgl3ify");
                } else {
                    cacheDir = Paths.get(userHome, "AppData", "Local", "lwjgl3ify");
                }
            } else if (system.contains("mac")) {
                cacheDir = Paths.get(userHome, "Library", "Caches", "lwjgl3ify");
            } else {
                String xdgCacheHome = System.getenv("XDG_CACHE_HOME");
                if (xdgCacheHome == null) {
                    cacheDir = Paths.get(userHome, ".cache", "lwjgl3ify");
                } else {
                    cacheDir = Paths.get(xdgCacheHome, "lwjgl3ify");
                }
            }
        } catch (InvalidPathException e) {
            if (system.contains("win")) {
                cacheDir = Paths.get(userHome, "AppData", "Local", "lwjgl3ify");
            } else {
                cacheDir = Paths.get(userHome, ".cache", "lwjgl3ify");
            }
            logger.warn(
                "An error occurred while the lwjgl3ify relauncher cache path was created. The environment variable TEMP or LOCALAPPDATA could be set incorrectly. Using the default cache location: {}",
                cacheDir,
                e);
        }
        osCache = cacheDir;

        // Load relauncher config BEFORE resolving mavenDownloadPath so a user-configured path takes effect (#185)
        RelauncherConfig.load();

        final Path mavenDownloadPath = resolveMavenDownloadPath();
        if (!Files.isDirectory(mavenDownloadPath)) {
            try {
                Files.createDirectories(mavenDownloadPath);
            } catch (IOException e) {
                logger.fatal("Could not create Maven download cache at {}", mavenDownloadPath, e);
                FMLCommonHandler.instance()
                    .exitJava(1, false);
            }
        }
        this.mavenDownloadPath = mavenDownloadPath;

        this.gui = new RelauncherUserInterface(this);

        downloader = new Downloader(mavenDownloadPath);
        downloader.loadTasks();
        final int dlTasks = downloader.remainingTasks();
        if (dlTasks > 0) {
            logger.info("We need to download {} libraries into the cache at {}", dlTasks, mavenDownloadPath);
            gui.downloadWithGui(downloader);
        } else {
            logger.info("All libraries found in the cache at {}", mavenDownloadPath);
        }
    }

    Path resolveMavenDownloadPath() {
        final String propRoot = System.getProperty("lwjgl3ify.relauncher.mavenDownloadRoot", "")
            .trim();
        if (!propRoot.isEmpty()) {
            try {
                return Paths.get(propRoot);
            } catch (InvalidPathException e) {
                logger.warn("Invalid lwjgl3ify.relauncher.mavenDownloadRoot '{}', falling back to configured path", propRoot, e);
            }
        }
        final String cfgRoot = RelauncherConfig.config != null && RelauncherConfig.config.mavenDownloadPath != null
            ? RelauncherConfig.config.mavenDownloadPath.trim()
            : "";
        if (!cfgRoot.isEmpty()) {
            try {
                return Paths.get(cfgRoot);
            } catch (InvalidPathException e) {
                logger.warn("Invalid configured mavenDownloadPath '{}', falling back to default cache", cfgRoot, e);
            }
        }
        return osCache.resolve("maven");
    }

    Path defaultMavenDownloadPath() {
        return osCache.resolve("maven");
    }

    private static final Pattern SHA256_HEX_PATTERN = Pattern.compile("[0-9a-f]{64}");

    private static String computeForgePatchesFastStamp() {
        try {
            final URL resUrl = Relauncher.class.getResource("forgePatches.zip");
            if (resUrl != null && "jar".equalsIgnoreCase(resUrl.getProtocol())) {
                final JarURLConnection conn = (JarURLConnection) resUrl.openConnection();
                conn.setUseCaches(false);
                final URL jarFileUrl = conn.getJarFileURL();
                long jarLen = -1L;
                long jarMtime = -1L;
                if (jarFileUrl != null && "file".equalsIgnoreCase(jarFileUrl.getProtocol())) {
                    final Path jarPath = Paths.get(jarFileUrl.toURI());
                    final BasicFileAttributes attrs = Files.readAttributes(jarPath, BasicFileAttributes.class);
                    jarLen = attrs.size();
                    jarMtime = attrs.lastModifiedTime()
                        .toMillis();
                }
                final long entrySize = conn.getJarEntry() != null ? conn.getJarEntry()
                    .getSize() : -1L;
                final long entryTime = conn.getJarEntry() != null ? conn.getJarEntry()
                    .getTime() : -1L;
                if (jarLen > 0L && entrySize > 0L) {
                    return jarFileUrl.toString() + "|" + jarLen + "|" + jarMtime + "|" + entrySize + "|" + entryTime;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static void writeForgePatchesStamp(Path jarsDir, String fastStamp, String digest) {
        if (fastStamp == null || digest == null) {
            return;
        }
        final Path stampFile = jarsDir.resolve("forgePatches-stamp.properties");
        final Path tmpStamp = jarsDir.resolve("forgePatches-stamp-" + System.nanoTime() + ".tmp");
        try {
            final Properties props = new Properties();
            props.setProperty("stamp", fastStamp);
            props.setProperty("digest", digest);
            try (java.io.OutputStream out = Files.newOutputStream(tmpStamp)) {
                props.store(out, "lwjgl3ify forgePatches fast extraction cache");
            }
            try {
                Files.move(tmpStamp, stampFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmpStamp, stampFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ignored) {
            try {
                Files.deleteIfExists(tmpStamp);
            } catch (IOException ignoredDelete) {}
        }
    }

    public List<String> createClasspath() {
        final List<String> classpath = new ArrayList<>();
        try {
            final Path mavenParent = mavenDownloadPath.getParent();
            final Path jarsDir = (mavenParent != null ? mavenParent : mavenDownloadPath).resolve("jars");
            Files.createDirectories(jarsDir);

            // Fast path: skip reading & SHA-256 hashing ~20 MB of forgePatches.zip when source JAR stamp & cached JAR match
            final String fastStamp = computeForgePatchesFastStamp();
            Path jarFile = null;
            if (fastStamp != null) {
                final Path stampFile = jarsDir.resolve("forgePatches-stamp.properties");
                if (Files.isRegularFile(stampFile)) {
                    try (InputStream in = Files.newInputStream(stampFile)) {
                        final Properties props = new Properties();
                        props.load(in);
                        final String cachedStamp = props.getProperty("stamp");
                        final String cachedDigest = props.getProperty("digest");
                        if (fastStamp.equals(cachedStamp) && cachedDigest != null
                            && SHA256_HEX_PATTERN.matcher(cachedDigest)
                                .matches()) {
                            final Path candidate = jarsDir.resolve("forgePatches-" + cachedDigest + ".jar");
                            try {
                                final BasicFileAttributes candidateAttrs = Files
                                    .readAttributes(candidate, BasicFileAttributes.class);
                                if (candidateAttrs.isRegularFile() && candidateAttrs.size() > 0L) {
                                    jarFile = candidate;
                                    logger.info(
                                        "Using previously extracted bundled early classpath libraries from {}",
                                        jarFile);
                                }
                            } catch (IOException ignored) {}
                        }
                    } catch (IOException ignored) {}
                }
            }

            if (jarFile == null) {
                // Extract RFB&libraries jar
                final byte[] forgePatchesData;
                try (InputStream fpStream = Objects.requireNonNull(
                    Relauncher.class.getResourceAsStream("forgePatches.zip"),
                    "missing bundled forgePatches jar")) {
                    forgePatchesData = IOUtils.toByteArray(fpStream);
                }
                final String forgePatchesDigest = DigestUtils.sha256Hex(forgePatchesData);
                jarFile = jarsDir.resolve("forgePatches-" + forgePatchesDigest + ".jar");
                if (!Files.exists(jarFile)) {
                    logger.info("Extracting bundled early classpath libraries to {}", jarFile);
                    final Path tmpJar = jarsDir
                        .resolve("forgePatches-" + forgePatchesDigest + "-" + System.nanoTime() + ".tmp");
                    try {
                        Files.write(
                            tmpJar,
                            forgePatchesData,
                            StandardOpenOption.CREATE,
                            StandardOpenOption.TRUNCATE_EXISTING,
                            StandardOpenOption.WRITE);
                        try {
                            Files.move(tmpJar, jarFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                        } catch (AtomicMoveNotSupportedException e) {
                            Files.move(tmpJar, jarFile, StandardCopyOption.REPLACE_EXISTING);
                        }
                    } finally {
                        try {
                            Files.deleteIfExists(tmpJar);
                        } catch (IOException ignored) {}
                    }
                } else {
                    logger.info("Using previously extracted bundled early classpath libraries from {}", jarFile);
                }
                writeForgePatchesStamp(jarsDir, fastStamp, forgePatchesDigest);
            }
            classpath.add(jarFile.toString());
            this.forgePatchesJarPath = jarFile;
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        for (final Path cpFile : downloader.jarPaths()) {
            if (!Files.exists(cpFile)) {
                continue;
            }
            classpath.add(
                cpFile.toAbsolutePath()
                    .toString());
        }
        return classpath;
    }

    /**
     * Quotes one entry for a java @argfile. The launcher only understands backslash escapes for the backslash and the
     * double quote, so anything else (including non-ASCII characters) must be written as-is.
     */
    static String quoteArgFileEntry(String arg) {
        return '"' + arg.replace("\\", "\\\\")
            .replace("\"", "\\\"") + '"';
    }

    /**
     * The java launcher reads @argfiles as raw bytes in the platform encoding, so the file must be written in the same
     * encoding (sun.jnu.encoding) for paths with non-ASCII characters to survive.
     */
    static Charset argFileCharset() {
        final String jnuEncoding = System.getProperty("sun.jnu.encoding");
        if (jnuEncoding != null) {
            try {
                return Charset.forName(jnuEncoding);
            } catch (IllegalArgumentException e) {
                logger.warn(
                    "Unknown sun.jnu.encoding {}, using the default charset for the relaunch arg file",
                    jnuEncoding);
            }
        }
        return Charset.defaultCharset();
    }

    private static long getCurrentPid() {
        try {
            final RuntimeMXBean runtime = ManagementFactory.getRuntimeMXBean();
            // getName is implemented to return getPid() + "@" + hostname
            final String combinedPidHostname = runtime.getName();
            final String[] parts = combinedPidHostname.split("@", 2);
            return Long.parseLong(parts[0]);
        } catch (Exception e) {
            return 0L;
        }
    }

    private static final Pattern JAVA_VERSION_PATTERN = Pattern.compile("version \"(\\d+)(?:\\.(\\d+))?");

    static int parseJavaMajorVersion(String versionOutput) {
        if (versionOutput == null || versionOutput.isEmpty()) {
            return -1;
        }
        Matcher m = JAVA_VERSION_PATTERN.matcher(versionOutput);
        if (!m.find()) {
            return -1;
        }
        try {
            int first = Integer.parseInt(m.group(1));
            if (first == 1 && m.group(2) != null) {
                return Integer.parseInt(m.group(2));
            }
            return first;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static String normalizeJavaProbeBinary(String javaPath) {
        String probePath = javaPath;
        if (probePath == null || probePath.isEmpty()) {
            return "java";
        }
        if (SystemUtils.IS_OS_WINDOWS) {
            String lower = probePath.toLowerCase(Locale.ROOT);
            if (lower.endsWith("javaw.exe")) {
                return probePath.substring(0, probePath.length() - "javaw.exe".length()) + "java.exe";
            } else if (lower.endsWith("javaw")) {
                return probePath.substring(0, probePath.length() - "javaw".length()) + "java";
            }
        }
        return probePath;
    }

    private static final Map<String, String> PROBE_OUTPUT_CACHE = new ConcurrentHashMap<>();

    private static Path tryRealPath(String pathStr) {
        if (pathStr == null || pathStr.isEmpty()) {
            return null;
        }
        try {
            return Paths.get(pathStr)
                .toRealPath();
        } catch (Throwable t) {
            return null;
        }
    }

    private static String currentJvmVersionOutputIfSame(String probePath) {
        final String runningVersion = System.getProperty("java.version");
        if (runningVersion == null || runningVersion.isEmpty()) {
            return null;
        }
        final Path targetReal = tryRealPath(probePath);
        if (targetReal == null) {
            return null;
        }
        try {
            final Path cmdReal = ProcessHandle.current()
                .info()
                .command()
                .map(Relauncher::tryRealPath)
                .orElse(null);
            if (targetReal.equals(cmdReal)) {
                return "java version \"" + runningVersion + "\"\n";
            }
            final String javaHome = System.getProperty("java.home");
            if (javaHome != null && !javaHome.isEmpty()) {
                final Path binDir = Paths.get(javaHome, "bin");
                final Path javaExe = tryRealPath(binDir.resolve(SystemUtils.IS_OS_WINDOWS ? "java.exe" : "java").toString());
                if (targetReal.equals(javaExe)) {
                    return "java version \"" + runningVersion + "\"\n";
                }
                if (SystemUtils.IS_OS_WINDOWS) {
                    final Path javawExe = tryRealPath(binDir.resolve("javaw.exe").toString());
                    if (targetReal.equals(javawExe)) {
                        return "java version \"" + runningVersion + "\"\n";
                    }
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static String probeCacheKey(String probePath) {
        try {
            final Path p = Paths.get(probePath);
            final BasicFileAttributes attrs = Files.readAttributes(p, BasicFileAttributes.class);
            if (attrs.isRegularFile()) {
                return probePath + "|" + attrs.size() + "|" + attrs.lastModifiedTime()
                    .toMillis();
            }
        } catch (Throwable ignored) {}
        return null;
    }

    static String probeJavaVersionOutput(String javaPath) {
        final String probePath = normalizeJavaProbeBinary(javaPath);
        final String selfOutput = currentJvmVersionOutputIfSame(probePath);
        if (selfOutput != null) {
            return selfOutput;
        }
        final String cacheKey = probeCacheKey(probePath);
        if (cacheKey != null) {
            final String cached = PROBE_OUTPUT_CACHE.get(cacheKey);
            if (cached != null) {
                return cached;
            }
        }
        try {
            Process p = new ProcessBuilder(probePath, "-version")
                .redirectErrorStream(true)
                .start();
            try {
                p.getOutputStream()
                    .close();
            } catch (IOException ignored) {}
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            try (InputStream is = p.getInputStream()) {
                int n;
                int total = 0;
                while (total < 16384 && (n = is.read(buf)) != -1) {
                    baos.write(buf, 0, n);
                    total += n;
                }
            }
            if (!p.waitFor(5, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return "";
            }
            final String output = baos.toString(StandardCharsets.UTF_8.name());
            if (cacheKey != null && !output.isEmpty()) {
                PROBE_OUTPUT_CACHE.put(cacheKey, output);
            }
            return output;
        } catch (Throwable t) {
            return "";
        }
    }

    static int probeTargetJavaMajorVersion(String javaPath) {
        return parseJavaMajorVersion(probeJavaVersionOutput(javaPath));
    }

    static String parseJavaVersionDisplay(String versionOutput) {
        if (versionOutput == null || versionOutput.trim()
            .isEmpty()) {
            return null;
        }
        Matcher m = JAVA_VERSION_PATTERN.matcher(versionOutput);
        if (m.find()) {
            final String ver = m.group(0);
            final int major = parseJavaMajorVersion(versionOutput);
            if (major > 0) {
                return "Java " + major + " (" + ver + ")";
            }
            return ver;
        }
        for (String line : versionOutput.split("\\r?\\n")) {
            final String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                return trimmed;
            }
        }
        return null;
    }

    public static String probeJavaVersionString(String javaPath) {
        return parseJavaVersionDisplay(probeJavaVersionOutput(javaPath));
    }

    static void addRecommendedJavaArgsForVersion(List<String> cmd, int javaMajorVersion) {
        // Filter JDK-version-specific flags so launching on an older/custom JVM does not fail with unrecognized option,
        // while Java 27 (and unknown probes defaulting to modern) gets all required flags.
        for (String arg : RECOMMENDED_JAVA_ARGS) {
            if (arg == null || arg.isEmpty()) {
                continue;
            }
            if (javaMajorVersion > 0) {
                if (arg.equals("--sun-misc-unsafe-memory-access=allow") && javaMajorVersion < 23) {
                    continue;
                }
                if (arg.equals("--enable-final-field-mutation=ALL-UNNAMED") && javaMajorVersion < 26) {
                    continue;
                }
                if (arg.equals("-XX:+ZGenerational") && javaMajorVersion >= 24) {
                    continue;
                }
            }
            cmd.add(arg);
        }
    }

    @SuppressWarnings("deprecation")
    public void run() throws IOException {
        gui.startSettingsIfNeeded();
        if (!gui.runClicked) {
            runtimeExit(0);
            return;
        }

        // If the user changed the Maven download path in Settings, prepare it and download any missing libraries (#185)
        final Path updatedMavenPath = resolveMavenDownloadPath();
        if (!updatedMavenPath.equals(this.mavenDownloadPath)) {
            if (!Files.isDirectory(updatedMavenPath)) {
                Files.createDirectories(updatedMavenPath);
            }
            this.mavenDownloadPath = updatedMavenPath;
            final Downloader updatedDownloader = new Downloader(updatedMavenPath);
            updatedDownloader.loadTasks();
            final int dlTasks = updatedDownloader.remainingTasks();
            if (dlTasks > 0) {
                logger.info("Downloading {} libraries into updated cache at {}", dlTasks, updatedMavenPath);
                gui.downloadWithGui(updatedDownloader);
            }
            downloader.jarPaths()
                .clear();
            downloader.jarPaths()
                .addAll(updatedDownloader.jarPaths());
            downloader.nativePaths()
                .clear();
            downloader.nativePaths()
                .addAll(updatedDownloader.nativePaths());
        }

        URL myJarUrl = Relauncher.class.getProtectionDomain()
            .getCodeSource()
            .getLocation();
        // In case of broken LW-like classloaders that pass in jar: urls as the code source
        while ("jar".equalsIgnoreCase(myJarUrl.getProtocol())) {
            final String str = myJarUrl.toString();
            final int bangIdx = str.lastIndexOf('!');
            if (bangIdx <= 4) {
                break;
            }
            myJarUrl = new URL(str.substring(4, bangIdx));
        }
        final Path myJarPath;
        try {
            myJarPath = Paths.get(myJarUrl.toURI());
        } catch (URISyntaxException e) {
            throw new RuntimeException(e);
        }

        final String[] javas = RelauncherConfig.config.javaInstallationsCache;
        final int javaIdx = RelauncherConfig.config.javaInstallation;
        final String javaPath;
        if (javas == null || javaIdx < 0 || javaIdx >= javas.length || javas[javaIdx] == null
            || javas[javaIdx].isEmpty()) {
            javaPath = ProcessHandle.current()
                .info()
                .command()
                .orElse(SystemUtils.IS_OS_WINDOWS ? "javaw" : "java");
        } else {
            javaPath = javas[javaIdx];
        }

        final int targetJavaMajor = probeTargetJavaMajorVersion(javaPath);
        if (targetJavaMajor > 0) {
            logger.info("Detected target JVM at {} (Java {})", javaPath, targetJavaMajor);
        }

        final List<String> cmd = new ArrayList<>();
        addRecommendedJavaArgsForVersion(cmd, targetJavaMajor);
        if (SystemUtils.IS_OS_MAC) {
            cmd.add("-XstartOnFirstThread");
        }
        cmd.addAll(RelauncherConfig.config.toJvmArgs(targetJavaMajor));
        cmd.add("-cp");
        cmd.add(StringUtils.join(createClasspath(), File.pathSeparatorChar));
        // Forward any custom system properties
        outer: for (final Map.Entry<Object, Object> prop : System.getProperties()
            .entrySet()) {
            if (prop.getKey() == null || prop.getValue() == null) {
                continue;
            }
            final String key = prop.getKey()
                .toString();
            for (final String systemPrefix : SYSTEM_PROPERTY_PREFIXES) {
                if (key.startsWith(systemPrefix)) {
                    continue outer;
                }
            }
            final String value = prop.getValue()
                .toString();
            cmd.add("-D" + key + "=" + value);
        }

        cmd.add("com.gtnewhorizons.retrofuturabootstrap.MainStartOnFirstThread");

        final String gameDirStr = Launch.minecraftHome != null ? Launch.minecraftHome.toString()
            : Paths.get(".")
                .toAbsolutePath()
                .normalize()
                .toString();
        final String assetsDirStr = Launch.assetsDir != null ? Launch.assetsDir.toString()
            : (Launch.minecraftHome != null ? Launch.minecraftHome.toPath()
                .resolve("assets")
                .toString()
                : Paths.get("assets")
                    .toAbsolutePath()
                    .normalize()
                    .toString());

        cmd.addAll(
            Arrays.asList(
                "--version",
                gameVersion,
                "--gameDir",
                gameDirStr,
                "--assetsDir",
                assetsDirStr,
                "--tweakClass",
                "cpw.mods.fml.common.launcher.FMLTweaker"));
        cmd.addAll(Arrays.asList(args));

        final Path argFile = Files.createTempFile("lwjgl3ify-relaunch-", ".arg");
        try {
            if (!RelauncherConfig.config.forwardLogs) {
                cmd.add("-D" + RelauncherConfig.RELAUNCH_ARG_FILE_PROPERTY + "=" + argFile.toAbsolutePath());
            }
            final List<String> quotedArgs = new ArrayList<>(cmd.size());
            for (int i = 0; i < cmd.size(); i++) {
                quotedArgs.add(quoteArgFileEntry(cmd.get(i)));
            }
            Files.write(argFile, quotedArgs, argFileCharset());

            final List<String> bootstrapCmd = new ArrayList<>();
            bootstrapCmd.add(javaPath);
            if (RelauncherConfig.config.forwardLogs) {
                bootstrapCmd.add("@" + argFile);
            } else {
                bootstrapCmd.add("-Xms16M");
                bootstrapCmd.add("-Xmx256M");
                bootstrapCmd.add("-cp");
                bootstrapCmd.add(forgePatchesJarPath + File.pathSeparator + myJarPath);
                bootstrapCmd.add("me.eigenraven.lwjgl3ify.relauncherstub.RelauncherStubMain");
                bootstrapCmd.add(Long.toString(getCurrentPid()));
                bootstrapCmd.add(Boolean.toString(RelauncherConfig.config.showConsole));
                bootstrapCmd.add(javaPath);
                bootstrapCmd.add(argFile.toString());
            }

            final ProcessBuilder pb = new ProcessBuilder(bootstrapCmd);
            pb.inheritIO();
            if (SystemUtils.IS_OS_LINUX || SystemUtils.IS_OS_FREE_BSD) {
                final String waylandDisplay = System.getenv("WAYLAND_DISPLAY");
                final String sessionType = System.getenv("XDG_SESSION_TYPE");
                if ((waylandDisplay != null && !waylandDisplay.isEmpty()) || "wayland".equalsIgnoreCase(sessionType)) {
                    pb.environment()
                        .putIfAbsent("_JAVA_AWT_WM_NONREPARENTING", "1");
                }
            }
            if (!RelauncherConfig.config.forwardLogs) {
                pb.redirectOutput(ProcessBuilder.Redirect.PIPE);
            }
            logger.info("Starting relaunched process using args {}", bootstrapCmd);
            final Process p = pb.start();
            if (RelauncherConfig.config.forwardLogs) {
                int exitCode = 1;
                try {
                    while (true) {
                        try {
                            exitCode = p.waitFor();
                            break;
                        } catch (InterruptedException e) {
                            Thread.currentThread()
                                .interrupt();
                            break;
                        }
                    }
                } finally {
                    try {
                        Files.deleteIfExists(argFile);
                    } catch (IOException ignored) {}
                }
                runtimeExit(exitCode);
            } else {
                // Wait for the "quit" message from the child process
                boolean gotQuit = false;
                try (InputStream is = p.getInputStream()) {
                    byte[] buf = new byte[64];
                    int totalRead = 0;
                    while (totalRead < buf.length) {
                        int n = is.read(buf, totalRead, buf.length - totalRead);
                        if (n < 0) {
                            break;
                        }
                        totalRead += n;
                        String chunk = new String(buf, 0, totalRead, StandardCharsets.UTF_8);
                        if (chunk.contains("quit")) {
                            gotQuit = true;
                            break;
                        }
                    }
                } catch (IOException e) {
                    // ignored
                }
                if (!gotQuit) {
                    int exitCode = 1;
                    try {
                        if (p.waitFor(5, TimeUnit.SECONDS)) {
                            exitCode = p.exitValue();
                        } else {
                            exitCode = 1;
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread()
                            .interrupt();
                    }
                    try {
                        Files.deleteIfExists(argFile);
                    } catch (IOException ignored) {}
                    runtimeExit(exitCode != 0 ? exitCode : 1);
                    return;
                }
                runtimeExit(0);
            }
        } catch (Throwable t) {
            try {
                Files.deleteIfExists(argFile);
            } catch (IOException ignored) {}
            if (t instanceof IOException) {
                throw (IOException) t;
            }
            if (t instanceof RuntimeException) {
                throw (RuntimeException) t;
            }
            if (t instanceof Error) {
                throw (Error) t;
            }
            throw new RuntimeException(t);
        }
    }
}
