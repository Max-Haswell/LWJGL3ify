package me.eigenraven.lwjgl3ify.relauncher;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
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

    /** @return List of paths to executable java(w.exe) binaries */
    public static List<Path> detectJavaInstalls(List<String> cache) {
        final ArrayList<Path> out = new ArrayList<>();

        if (cache != null) {
            for (final String cacheEntry : cache) {
                if (cacheEntry == null || cacheEntry.trim()
                    .isEmpty()) {
                    continue;
                }
                try {
                    final Path p = Paths.get(cacheEntry);
                    if (Files.isRegularFile(p)) {
                        out.add(p);
                    }
                } catch (InvalidPathException ignored) {}
            }
        }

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
        }

        Collections.sort(out);
        return Lists.newArrayList(Sets.newLinkedHashSet(out));
    }

    private static final boolean IS_UNIXY = !SystemUtils.IS_OS_WINDOWS;
    private static final Function<Path, Path> BIN_JAVA_RESOLVER = IS_UNIXY ? (p -> p.resolve("bin")
        .resolve("java"))
        : (p -> p.resolve("bin")
            .resolve("javaw.exe"));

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
            final Path simpleChild = BIN_JAVA_RESOLVER.apply(path);
            if (Files.isRegularFile(simpleChild)) {
                out.add(simpleChild);
            } else if (!IS_UNIXY) {
                final Path fallback = path.resolve("bin")
                    .resolve("java.exe");
                if (Files.isRegularFile(fallback)) {
                    out.add(fallback);
                }
            }
            try (final Stream<Path> children = Files.list(path)) {
                children.forEach(child -> {
                    final Path binJava = BIN_JAVA_RESOLVER.apply(child);
                    if (Files.isRegularFile(binJava)) {
                        out.add(binJava);
                    } else if (!IS_UNIXY) {
                        final Path fallback = child.resolve("bin")
                            .resolve("java.exe");
                        if (Files.isRegularFile(fallback)) {
                            out.add(fallback);
                        }
                    }
                });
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
            bases.add(progFiles + "\\Microsoft");
            bases.add(progFiles + "\\Zulu");
            bases.add(progFiles + "\\BellSoft");
            bases.add(progFiles + "\\Amazon Corretto");
        }
        String progFilesX86 = System.getenv("ProgramFiles(x86)");
        if (progFilesX86 != null && !progFilesX86.isEmpty()) {
            bases.add(progFilesX86 + "\\Java");
        }
        searchDirs(out, bases.toArray(new String[0]));
    }

    private static void searchLinuxDirs(List<Path> out) {
        searchDirs(out, "/usr/lib/jvm", "/usr/lib/java", "/usr/java", "/usr/local/java", "/opt/java");
        if (!Files.isSymbolicLink(Paths.get("/usr/lib64"))) {
            searchDirs(out, "/usr/lib64/jvm", "/usr/lib64/java");
        }
    }

    private static final Pattern OSX_INSTALLATION_PATTERN = Pattern.compile(".+\\s+(/.+)");

    private static void searchMacJavaHomes(List<Path> out) {
        final String[] cmdOut = getProcessOutput("/usr/libexec/java_home", "-V").split("\n");
        for (final String outLine : cmdOut) {
            final Matcher matcher = OSX_INSTALLATION_PATTERN.matcher(outLine);
            if (matcher.matches()) {
                final String javaHome = matcher.group(1);
                final Path binJava = BIN_JAVA_RESOLVER.apply(Paths.get(javaHome));
                if (Files.isRegularFile(binJava)) {
                    out.add(binJava);
                }
            }
        }
    }

    private static void searchWindowsRegistry(List<Path> out) {
        // OpenJDK candidates
        final List<String> javaHomes = new ArrayList<>();
        Stream.of(
            "SOFTWARE\\AdoptOpenJDK\\JDK",
            "SOFTWARE\\AdoptOpenJDK\\JRE",
            "SOFTWARE\\Eclipse Adoptium\\JDK",
            "SOFTWARE\\Eclipse Adoptium\\JRE",
            "SOFTWARE\\Eclipse Foundation\\JDK")
            .forEach(p -> javaHomes.addAll(scanRegistryJvms(p, "\\hotspot\\MSI", "Path")));
        Stream.of("SOFTWARE\\Microsoft\\JDK", "SOFTWARE\\BellSoft\\Liberica JDK", "SOFTWARE\\Azul Systems\\Zulu")
            .forEach(p -> javaHomes.addAll(scanRegistryJvms(p, "", "Path")));
        // Other JDKs
        Stream
            .of(
                "SOFTWARE\\JavaSoft\\JDK",
                "SOFTWARE\\JavaSoft\\Java Development Kit",
                "SOFTWARE\\JavaSoft\\Java Runtime Environment",
                "SOFTWARE\\Wow6432Node\\JavaSoft\\Java Development Kit",
                "SOFTWARE\\Wow6432Node\\JavaSoft\\Java Runtime Environment")
            .forEach(p -> javaHomes.addAll(scanRegistryJvms(p, "", "JavaHome")));
        for (final String javaHome : javaHomes) {
            if (javaHome == null || javaHome.trim()
                .isEmpty()) {
                continue;
            }
            try {
                final Path homePath = Paths.get(javaHome);
                final Path binJava = BIN_JAVA_RESOLVER.apply(homePath);
                if (Files.isRegularFile(binJava)) {
                    out.add(binJava);
                } else {
                    final Path fallback = homePath.resolve("bin")
                        .resolve("java.exe");
                    if (Files.isRegularFile(fallback)) {
                        out.add(fallback);
                    }
                }
            } catch (InvalidPathException ignored) {}
        }
    }

    private static List<String> scanRegistryJvms(String sdkSubkey, String path, String value) {
        return getRegistrySubkeys("HKLM\\" + sdkSubkey).stream()
            .map(withVersion -> getRegistryKey(withVersion + path, value))
            .filter(Objects::nonNull)
            .collect(Collectors.toList());
    }

    private static String getRegistryKey(String location, String key) {
        final String out = getProcessOutput("REG.EXE", "QUERY", location, "/v", key);
        if (out.isEmpty()) {
            return null;
        }
        if (!out.contains(key)) {
            return null;
        }
        for (String line : out.split("\n")) {
            // key[spaces]REG_type[spaces]value
            line = line.trim();
            if (line.isEmpty()) {
                continue;
            }
            if (!line.startsWith(key)) {
                continue;
            }
            line = line.substring(key.length())
                .trim();
            final String firstWord = line.split("\\s+")[0];
            line = line.substring(firstWord.length())
                .trim();
            return line;
        }
        return null;
    }

    // HKCU\a -> HKCU\a\b, HKCU\a\c, ...
    private static List<String> getRegistrySubkeys(String location) {
        final String out = getProcessOutput("REG.EXE", "QUERY", location);
        if (out.isEmpty()) {
            return Collections.emptyList();
        }
        final String sublocationPrefix = location + '\\';
        if (!out.contains(sublocationPrefix)) {
            return Collections.emptyList();
        }
        final List<String> ret = new ArrayList<>();
        for (String line : out.split("\n")) {
            // key[spaces]REG_type[spaces]value
            line = line.trim();
            if (line.isEmpty()) {
                continue;
            }
            if (!line.startsWith(sublocationPrefix)) {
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
