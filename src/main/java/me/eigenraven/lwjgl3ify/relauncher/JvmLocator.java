package me.eigenraven.lwjgl3ify.relauncher;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.SystemUtils;

import com.google.common.collect.Lists;
import com.google.common.collect.Sets;

/**
 * Locates JVM installations in standard OS paths.
 * Standard paths collected from <a href=
 * "https://github.com/gradle/gradle/blob/6437c60bbbfdc98f65f7d55dcf971e01db3fb543/platforms/jvm/jvm-services/src/main/java/org/gradle/jvm/toolchain/internal/LinuxInstallationSupplier.java">Gradle's
 * installation suppliers</a>
 */
public final class JvmLocator {

    private JvmLocator() {}

    /** Fast path: returns only valid existing java binaries from the cached list without scanning the OS or registry. */
    public static List<Path> filterCachedJavaInstalls(List<String> cache) {
        if (cache == null || cache.length == 0) {
            return Collections.emptyList();
        }
        final Set<Path> out = new LinkedHashSet<>();
        for (final String cacheEntry : cache) {
            if (cacheEntry == null || cacheEntry.trim()
                .isEmpty()) {
                continue;
            }
            try {
                final Path p = Paths.get(cacheEntry.trim());
                if (Files.isRegularFile(p)) {
                    out.add(p);
                }
            } catch (InvalidPathException ignored) {}
        }
        return new ArrayList<>(out);
    }

    /** @return List of paths to executable java(w.exe) binaries */
    public static List<Path> detectJavaInstalls(List<String> cache) {
        final ArrayList<Path> out = new ArrayList<>(filterCachedJavaInstalls(cache));

        // Check JAVA_HOME environment variable (#250)
        try {
            final String javaHomeEnv = System.getenv("JAVA_HOME");
            if (javaHomeEnv != null && !javaHomeEnv.trim()
                .isEmpty()) {
                searchDirs(out, javaHomeEnv.trim());
            }
        } catch (Throwable ignored) {}

        // Check current running JVM executable (#250)
        try {
            final Path currentJava = ProcessHandle.current()
                .info()
                .command()
                .map(Paths::get)
                .orElse(null);
            if (currentJava != null && Files.isRegularFile(currentJava)) {
                out.add(currentJava);
            }
        } catch (Throwable ignored) {}

        // Check java/javaw binaries on PATH (#250)
        try {
            searchPathEnv(out);
        } catch (Throwable ignored) {}

        if (SystemUtils.IS_OS_LINUX || SystemUtils.IS_OS_FREE_BSD) {
            try {
                searchLinuxDirs(out);
            } catch (Throwable t) {
                Relauncher.logger.warn("Could not scan JVM homes", t);
            }
        }

        if (SystemUtils.IS_OS_MAC) {
            try {
                searchMacJavaHomes(out);
            } catch (Throwable t) {
                Relauncher.logger.warn("Could not scan JVM homes", t);
            }
        }

        if (SystemUtils.IS_OS_WINDOWS) {
            try {
                searchWindowsRegistry(out);
            } catch (Throwable t) {
                Relauncher.logger.warn("Could not scan Windows registry for JVM homes", t);
            }
            try {
                searchWindowsDirs(out);
            } catch (Throwable t) {
                Relauncher.logger.warn("Could not scan Windows JVM directories", t);
            }
        }

        String userHome = System.getProperty("user.home");
        if (userHome != null && !userHome.isEmpty()) {
            searchDirs(out, Paths.get(userHome, ".jdks").toString());
            if (SystemUtils.IS_OS_WINDOWS) {
                searchDirs(
                    out,
                    Paths.get(userHome, "scoop", "apps").toString(),
                    Paths.get(userHome, "scoop", "persist").toString());
            }
        }

        Collections.sort(out);
        return Lists.newArrayList(Sets.newLinkedHashSet(out));
    }

    private static void searchPathEnv(List<Path> out) {
        final String pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isEmpty()) {
            return;
        }
        final String[] names = IS_UNIXY ? new String[] { "java" } : new String[] { "javaw.exe", "java.exe" };
        for (String dir : pathEnv.split(Pattern.quote(File.pathSeparator))) {
            if (dir == null) {
                continue;
            }
            final String trimmed = dir.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                final Path base = Paths.get(trimmed);
                for (String name : names) {
                    final Path candidate = base.resolve(name);
                    if (Files.isRegularFile(candidate)) {
                        out.add(candidate);
                        break;
                    }
                }
            } catch (InvalidPathException ignored) {}
        }
    }

    private static final boolean IS_UNIXY = !SystemUtils.IS_OS_WINDOWS;
    private static final Function<Path, Path> BIN_JAVA_RESOLVER = IS_UNIXY ? (p -> p.resolve("bin")
        .resolve("java"))
        : (p -> p.resolve("bin")
            .resolve("javaw.exe"));

    private static void addJavaFromHomeDir(List<Path> out, Path dir) {
        final Path binJava = BIN_JAVA_RESOLVER.apply(dir);
        if (Files.isRegularFile(binJava)) {
            out.add(binJava);
        } else if (!IS_UNIXY) {
            final Path fallback = dir.resolve("bin")
                .resolve("java.exe");
            if (Files.isRegularFile(fallback)) {
                out.add(fallback);
            }
        }
    }

    // Finds subdirectories with bin/java executables
    private static void searchDirs(List<Path> out, String... dirs) {
        for (final String dir : dirs) {
            if (dir == null || dir.isEmpty()) {
                continue;
            }
            final Path path;
            try {
                path = Paths.get(dir);
            } catch (InvalidPathException e) {
                continue;
            }
            if (!Files.isDirectory(path)) {
                continue;
            }
            addJavaFromHomeDir(out, path);
            try (final Stream<Path> children = Files.list(path)) {
                children.forEach(child -> addJavaFromHomeDir(out, child));
            } catch (IOException e) {
                // ignored
            }
        }
    }

    private static void searchWindowsDirs(List<Path> out) {
        final List<String> bases = new ArrayList<>();
        String progFiles = System.getenv("ProgramFiles");
        if (progFiles != null && !progFiles.isEmpty()) {
            bases.add(progFiles + "\\Java");
            bases.add(progFiles + "\\Eclipse Adoptium");
            bases.add(progFiles + "\\Eclipse Foundation");
            bases.add(progFiles + "\\AdoptOpenJDK");
            bases.add(progFiles + "\\Microsoft");
            bases.add(progFiles + "\\Zulu");
            bases.add(progFiles + "\\BellSoft");
            bases.add(progFiles + "\\Amazon Corretto");
            bases.add(progFiles + "\\Semeru");
            bases.add(progFiles + "\\GraalVM");
        }
        String progFilesX86 = System.getenv("ProgramFiles(x86)");
        if (progFilesX86 != null && !progFilesX86.isEmpty()) {
            bases.add(progFilesX86 + "\\Java");
            bases.add(progFilesX86 + "\\Eclipse Adoptium");
            bases.add(progFilesX86 + "\\AdoptOpenJDK");
            bases.add(progFilesX86 + "\\Microsoft");
            bases.add(progFilesX86 + "\\Zulu");
            bases.add(progFilesX86 + "\\BellSoft");
        }
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.isEmpty()) {
            bases.add(localAppData + "\\Programs\\Eclipse Adoptium");
            bases.add(localAppData + "\\Programs\\AdoptOpenJDK");
            bases.add(localAppData + "\\Programs\\Microsoft");
            bases.add(localAppData + "\\Programs\\Zulu");
            bases.add(localAppData + "\\Programs\\BellSoft");
            bases.add(localAppData + "\\Programs\\Amazon Corretto");
            bases.add(localAppData + "\\Programs\\Java");
            bases.add(localAppData + "\\Programs\\Temurin");
        }
        searchDirs(out, bases.toArray(new String[0]));
    }

    private static void searchLinuxDirs(List<Path> out) {
        final List<String> bases = new ArrayList<>();
        Collections.addAll(
            bases,
            "/usr/lib/jvm",
            "/usr/lib/java",
            "/usr/java",
            "/usr/local/java",
            "/usr/local/lib/jvm",
            "/opt/java",
            "/opt/jdk",
            "/opt/jre",
            "/opt/jdks");
        if (!Files.isSymbolicLink(Paths.get("/usr/lib64"))) {
            bases.add("/usr/lib64/jvm");
            bases.add("/usr/lib64/java");
        }
        String sdkmanDir = System.getProperty("user.home");
        if (sdkmanDir != null && !sdkmanDir.isEmpty()) {
            bases.add(Paths.get(sdkmanDir, ".sdkman", "candidates", "java").toString());
            bases.add(Paths.get(sdkmanDir, ".asdf", "installs", "java").toString());
            bases.add(Paths.get(sdkmanDir, ".local", "share", "mise", "installs", "java").toString());
        }
        searchDirs(out, bases.toArray(new String[0]));
    }

    private static final Pattern OSX_INSTALLATION_PATTERN = Pattern.compile(".+\\s+(/.+)");

    private static void searchMacJavaHomes(List<Path> out) {
        final String[] cmdOut = getProcessOutput("/usr/libexec/java_home", "-V").split("\n");
        for (final String outLine : cmdOut) {
            final Matcher matcher = OSX_INSTALLATION_PATTERN.matcher(outLine);
            if (matcher.matches()) {
                final String javaHome = matcher.group(1);
                try {
                    addJavaFromHomeDir(out, Paths.get(javaHome));
                } catch (InvalidPathException ignored) {}
            }
        }
        searchDirs(
            out,
            "/Library/Java/JavaVirtualMachines",
            "/System/Library/Java/JavaVirtualMachines",
            "/opt/homebrew/opt/openjdk",
            "/usr/local/opt/openjdk");
    }

    private static final String[] WINDOWS_REG_ROOTS = new String[] { "HKEY_LOCAL_MACHINE\\", "HKEY_CURRENT_USER\\" };

    private static void searchWindowsRegistry(List<Path> out) {
        final List<Callable<List<String>>> tasks = new ArrayList<>();
        for (String regRoot : WINDOWS_REG_ROOTS) {
            // OpenJDK candidates
            for (String p : new String[] { "SOFTWARE\\AdoptOpenJDK\\JDK", "SOFTWARE\\AdoptOpenJDK\\JRE",
                "SOFTWARE\\Eclipse Adoptium\\JDK", "SOFTWARE\\Eclipse Adoptium\\JRE",
                "SOFTWARE\\Eclipse Foundation\\JDK", "SOFTWARE\\Eclipse Foundation\\JRE" }) {
                final String keyPath = regRoot + p;
                tasks.add(() -> scanRegistryJvms(keyPath, "\\hotspot\\MSI", "Path"));
            }
            for (String p : new String[] { "SOFTWARE\\Microsoft\\JDK", "SOFTWARE\\BellSoft\\Liberica JDK",
                "SOFTWARE\\BellSoft\\Liberica JRE", "SOFTWARE\\Azul Systems\\Zulu",
                "SOFTWARE\\Amazon Corretto\\JDK", "SOFTWARE\\IBM\\Semeru", "SOFTWARE\\GraalVM" }) {
                final String keyPath = regRoot + p;
                tasks.add(() -> scanRegistryJvms(keyPath, "", "Path"));
            }
            // Other JDKs
            for (String p : new String[] { "SOFTWARE\\JavaSoft\\JDK", "SOFTWARE\\JavaSoft\\Java Development Kit",
                "SOFTWARE\\JavaSoft\\Java Runtime Environment", "SOFTWARE\\Wow6432Node\\JavaSoft\\Java Development Kit",
                "SOFTWARE\\Wow6432Node\\JavaSoft\\Java Runtime Environment" }) {
                final String keyPath = regRoot + p;
                tasks.add(() -> scanRegistryJvms(keyPath, "", "JavaHome"));
            }
        }

        final List<String> javaHomes = new ArrayList<>();
        final int threads = Math.min(4, tasks.size());
        final ExecutorService pool = Executors.newFixedThreadPool(threads, r -> {
            final Thread t = new Thread(r, "Lwjgl3ify-RegistryScan");
            t.setDaemon(true);
            return t;
        });
        try {
            final List<Future<List<String>>> futures = pool.invokeAll(tasks);
            for (final Future<List<String>> f : futures) {
                try {
                    javaHomes.addAll(f.get());
                } catch (ExecutionException ignored) {}
            }
        } catch (InterruptedException e) {
            Thread.currentThread()
                .interrupt();
        } finally {
            pool.shutdownNow();
        }
        for (final String javaHome : javaHomes) {
            if (javaHome == null || javaHome.trim()
                .isEmpty()) {
                continue;
            }
            try {
                addJavaFromHomeDir(out, Paths.get(javaHome.trim()));
            } catch (InvalidPathException ignored) {}
        }
    }

    private static List<String> scanRegistryJvms(String fullKeyPath, String path, String value) {
        return getRegistrySubkeys(fullKeyPath).stream()
            .map(withVersion -> getRegistryKey(withVersion + path, value))
            .filter(Objects::nonNull)
            .collect(java.util.stream.Collectors.toList());
    }

    private static String getRegistryKey(String location, String key) {
        final String out = getProcessOutput("REG.EXE", "QUERY", location, "/v", key);
        if (out.isEmpty()) {
            return null;
        }
        for (String line : out.split("\n")) {
            // key[spaces]REG_type[spaces]value
            line = line.trim();
            if (line.isEmpty() || line.length() <= key.length()) {
                continue;
            }
            if (!line.regionMatches(true, 0, key, 0, key.length())) {
                continue;
            }
            String rest = line.substring(key.length());
            if (!rest.isEmpty() && !Character.isWhitespace(rest.charAt(0))) {
                continue;
            }
            rest = rest.trim();
            final int wsIdx = firstWhitespaceIndex(rest);
            if (wsIdx < 0) {
                return null;
            }
            String valuePart = rest.substring(wsIdx)
                .trim();
            // Unwrap quoted paths returned by REG.EXE
            if (valuePart.length() >= 2 && valuePart.startsWith("\"") && valuePart.endsWith("\"")) {
                valuePart = valuePart.substring(1, valuePart.length() - 1)
                    .trim();
            }
            return valuePart;
        }
        return null;
    }

    private static int firstWhitespaceIndex(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i))) {
                return i;
            }
        }
        return -1;
    }

    // HKEY_LOCAL_MACHINE\a -> HKEY_LOCAL_MACHINE\a\b, HKEY_LOCAL_MACHINE\a\c, ... (case-insensitive)
    private static List<String> getRegistrySubkeys(String location) {
        final String out = getProcessOutput("REG.EXE", "QUERY", location);
        if (out.isEmpty()) {
            return Collections.emptyList();
        }
        final String sublocationPrefix = location.endsWith("\\") ? location : location + '\\';
        final List<String> ret = new ArrayList<>();
        for (String line : out.split("\n")) {
            line = line.trim();
            if (line.isEmpty()) {
                continue;
            }
            if (!line.regionMatches(true, 0, sublocationPrefix, 0, sublocationPrefix.length())) {
                continue;
            }
            ret.add(line);
        }
        return ret;
    }

    private static String getProcessOutput(String... cmd) {
        try {
            final ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
            pb.environment()
                .remove("JAVA_VERSION");
            final Process p = pb.start();
            final String jnuEncoding = System.getProperty("sun.jnu.encoding");
            final Charset charset;
            try {
                charset = jnuEncoding != null ? Charset.forName(jnuEncoding) : Charset.defaultCharset();
            } catch (Exception e) {
                return readProcessWithCharset(p, Charset.defaultCharset());
            }
            return readProcessWithCharset(p, charset);
        } catch (IOException e) {
            return "";
        }
    }

    private static String readProcessWithCharset(Process p, Charset charset) {
        try {
            String stdout;
            try (java.io.InputStream is = p.getInputStream()) {
                stdout = IOUtils.toString(is, charset);
            }
            final int ec = p.waitFor();
            if (ec != 0) {
                return "";
            }
            return stdout.trim();
        } catch (IOException e) {
            return "";
        } catch (InterruptedException e) {
            Thread.currentThread()
                .interrupt();
            return "";
        }
    }

}
