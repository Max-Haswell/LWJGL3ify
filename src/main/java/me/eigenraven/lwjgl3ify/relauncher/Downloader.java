package me.eigenraven.lwjgl3ify.relauncher;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.commons.codec.DecoderException;
import org.apache.commons.codec.binary.Hex;
import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.SystemUtils;
import org.jetbrains.annotations.NotNull;

import com.google.common.base.Throwables;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

public class Downloader {

    public final @NotNull Path mavenCachePath;
    private final AtomicInteger remainingTasks = new AtomicInteger(0);
    private final List<Path> jarPaths = new ArrayList<>();
    private final List<Path> nativePaths = new ArrayList<>();
    private final List<DownloadTask> tasks = new ArrayList<>();
    private final ConcurrentLinkedDeque<Throwable> taskExceptions = new ConcurrentLinkedDeque<>();
    public final Set<String> busyDownloads = Collections.newSetFromMap(new ConcurrentHashMap<>(8));

    public Downloader(@NotNull Path mavenCachePath) {
        this.mavenCachePath = Objects.requireNonNull(mavenCachePath);
    }

    public int remainingTasks() {
        return remainingTasks.get() + tasks.size();
    }

    public List<Path> jarPaths() {
        return jarPaths;
    }

    public List<Path> nativePaths() {
        return nativePaths;
    }

    @SuppressWarnings("deprecated") // Need to use deprecated Gson methods for compatibility
    public void loadTasks() {
        try {
            String osFull = "";
            String os = "";
            String archBits = SystemUtils.OS_ARCH.contains("64") ? "64" : "32";
            final boolean isArm = SystemUtils.OS_ARCH.equalsIgnoreCase("aarch64")
                || SystemUtils.OS_ARCH.toLowerCase(Locale.ROOT)
                    .startsWith("arm");
            if (SystemUtils.IS_OS_WINDOWS) {
                osFull = isArm ? "windows-arm64" : "windows";
                os = "windows";
            } else if (SystemUtils.IS_OS_MAC) {
                osFull = isArm ? "osx-arm64" : "osx";
                os = "osx";
            } else if (SystemUtils.IS_OS_LINUX) {
                // There is also linux-arm32, but does anyone care?
                osFull = isArm ? "linux-arm64" : "linux";
                os = "linux";
            } else {
                throw new UnsupportedOperationException(
                    "Unknown operating system " + SystemUtils.OS_NAME + ":" + SystemUtils.OS_ARCH);
            }
            final JsonElement versionRoot;
            try (final InputStream is = Downloader.class.getResourceAsStream("version.json")) {
                if (is == null) {
                    throw new IllegalStateException("Missing bundled relauncher metadata version.json");
                }
                try (final BufferedInputStream bis = new BufferedInputStream(is);
                    final InputStreamReader rdr = new InputStreamReader(bis, StandardCharsets.UTF_8)) {
                    versionRoot = new JsonParser().parse(rdr);
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            if (versionRoot == null || !versionRoot.isJsonObject()) {
                throw new IllegalStateException("Invalid relauncher metadata version.json");
            }
            final JsonArray libraries = versionRoot.getAsJsonObject()
                .getAsJsonArray("libraries");
            if (libraries != null) {
                for (final JsonElement libraryR : libraries) {
                    final JsonObject elLibrary = libraryR.getAsJsonObject();
                    if (!passesRules(elLibrary, osFull)) {
                        continue;
                    }
                    final String elGav = elLibrary.getAsJsonPrimitive("name")
                        .getAsString();
                    if (isBundledLwjgl3ifyArtifact(elGav)) {
                        continue;
                    }
                    if (elLibrary.has("downloads")) {
                        final JsonObject elDownloads = elLibrary.getAsJsonObject("downloads");
                        // URL artifact
                        if (elDownloads.has("artifact")) {
                            // No classifiers
                            final JsonObject elArtifact = elDownloads.getAsJsonObject("artifact");
                            addArtifactDownload(elGav, elArtifact, tasks);
                        } else {
                            // Classifiers
                            final JsonObject elNatives = elLibrary.getAsJsonObject("natives");
                            if (elNatives == null || !elNatives.has(os)) {
                                continue;
                            }
                            final String classifier = elNatives.getAsJsonPrimitive(os)
                                .getAsString()
                                .replace("${arch}", archBits);
                            final JsonObject elClassifiers = elDownloads.getAsJsonObject("classifiers");
                            if (elClassifiers == null || !elClassifiers.has(classifier)) {
                                throw new IllegalStateException(
                                    "Missing download for " + elGav + " classifier " + classifier);
                            }
                            final JsonObject elArtifact = elClassifiers.getAsJsonObject(classifier);
                            final DownloadTask task = addArtifactDownload(elGav + ":" + classifier, elArtifact, tasks);
                            nativePaths.add(task.targetLocation());
                        }
                    } else if (elLibrary.has("url")) {
                        // Maven artifact
                        final String rawMavenUrl = elLibrary.getAsJsonPrimitive("url")
                            .getAsString();
                        final String elMavenUrl = rawMavenUrl.endsWith("/") ? rawMavenUrl : rawMavenUrl + "/";
                        final GavCoords gav = new GavCoords(elGav);
                        if (gav.mArtifact.equals("lwjgl3ify")) {
                            continue;
                        }

                        final String mURL = elMavenUrl + gav.mPath;
                        final Path path = mavenCachePath.resolve(gav.mPath);
                        final URL url = new URL(mURL);
                        jarPaths.add(path);
                        tasks.add(new DownloadTask(url, null, path));
                    }
                }
            }

            // Add the minecraft client download
            final JsonObject elDownloadsObj = versionRoot.getAsJsonObject()
                .getAsJsonObject("downloads");
            if (elDownloadsObj != null && elDownloadsObj.has("client")) {
                final JsonObject elClientDownload = elDownloadsObj.getAsJsonObject("client");
                addArtifactDownload("net.minecraft:client:1.7.10", elClientDownload, tasks);
            }

            for (Iterator<DownloadTask> it = tasks.iterator(); it.hasNext();) {
                final DownloadTask task = it.next();
                if (isValidExistingFile(task.targetLocation)) {
                    // already downloaded, skip
                    it.remove();
                }
            }
        } catch (Exception e) {
            throw Throwables.propagate(e);
        }
    }

    public void runDownloads() {
        final Path cacheLockPath = mavenCachePath.resolve("cache.lock");
        if (!Files.exists(cacheLockPath)) {
            try {
                Files.createFile(cacheLockPath);
            } catch (FileAlreadyExistsException e) {
                // ignored
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }
        try (final FileChannel cacheChannel = FileChannel.open(cacheLockPath, StandardOpenOption.WRITE)) {
            FileLock cacheLock = cacheChannel.tryLock(); // released by closing the channel
            if (cacheLock == null) {
                Relauncher.logger.warn("Another process is already holding a lock on {}, waiting", cacheLockPath);
                cacheLock = cacheChannel.lock();
            }

            final List<DownloadTask> pendingTasks = new ArrayList<>(tasks.size());
            for (DownloadTask task : tasks) {
                if (!isValidExistingFile(task.targetLocation())) {
                    pendingTasks.add(task);
                }
            }
            tasks.clear();

            if (!pendingTasks.isEmpty()) {
                LetsEncryptAdder.addLetsEncryptCertificates();
            }

            final ExecutorService executor = Executors.newFixedThreadPool(4, r -> {
                final Thread t = new Thread(r);
                t.setName("Lwjgl3ify downloader");
                t.setDaemon(true);
                return t;
            });
            try {
                remainingTasks.addAndGet(pendingTasks.size());
                for (final DownloadTask task : pendingTasks) {
                    executor.submit(() -> {
                        final Path fileNamePath = task.targetLocation()
                            .getFileName();
                        final String name = fileNamePath != null ? fileNamePath.toString() : task.targetLocation()
                            .toString();
                        busyDownloads.add(name);
                        try {
                            task.download();
                        } catch (Throwable e) {
                            taskExceptions.add(e);
                        } finally {
                            busyDownloads.remove(name);
                            remainingTasks.decrementAndGet();
                        }
                    });
                }
                executor.shutdown();
                try {
                    if (!executor.awaitTermination(1, TimeUnit.DAYS)) {
                        throw new IllegalStateException("executor won't terminate");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread()
                        .interrupt();
                    throw Throwables.propagate(e);
                }
                if (!taskExceptions.isEmpty()) {
                    Relauncher.logger.error("Exceptions happened during download task execution:");
                    Throwable last = null;
                    while (!taskExceptions.isEmpty()) {
                        last = taskExceptions.removeFirst();
                        Relauncher.logger.error("Download exception", last);
                    }
                    if (last != null) {
                        throw Throwables.propagate(last);
                    }
                }
            } finally {
                executor.shutdownNow();
            }

        } catch (Exception e) {
            throw Throwables.propagate(e);
        }
    }

    private static boolean isValidExistingFile(Path path) {
        try {
            final BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
            return attrs.isRegularFile() && attrs.size() > 0L;
        } catch (IOException e) {
            return false;
        }
    }

    private DownloadTask addArtifactDownload(String name, JsonObject elArtifact, List<DownloadTask> tasks)
        throws MalformedURLException, DecoderException {
        final String elPath;
        if (elArtifact.has("path")) {
            elPath = elArtifact.getAsJsonPrimitive("path")
                .getAsString();
        } else {
            final GavCoords gav = new GavCoords(name);
            elPath = gav.mPath;
        }
        final String elUrl = elArtifact.getAsJsonPrimitive("url")
            .getAsString();
        final URL url = new URL(elUrl);
        final Path path = mavenCachePath.resolve(elPath);
        byte[] sha1 = null;
        if (elArtifact.has("sha1") && elArtifact.get("sha1")
            .isJsonPrimitive()) {
            final String elSha1 = elArtifact.getAsJsonPrimitive("sha1")
                .getAsString();
            if (elSha1 != null && !elSha1.isEmpty()) {
                sha1 = Hex.decodeHex(elSha1.toCharArray());
            }
        }
        jarPaths.add(path);
        final DownloadTask task = new DownloadTask(url, sha1, path);
        tasks.add(task);
        return task;
    }

    private static boolean isBundledLwjgl3ifyArtifact(String elGav) {
        if (elGav == null || elGav.isEmpty()) {
            return false;
        }
        final int firstColon = elGav.indexOf(':');
        if (firstColon < 0) {
            return "lwjgl3ify".equals(elGav);
        }
        final int secondColon = elGav.indexOf(':', firstColon + 1);
        if (secondColon < 0) {
            return "lwjgl3ify".equals(elGav.substring(0, firstColon));
        }
        return "lwjgl3ify".equals(elGav.substring(firstColon + 1, secondColon));
    }

    private static boolean passesRules(final JsonObject library, final String os) {
        if (library.has("rules")) {
            final JsonArray elRules = library.getAsJsonArray("rules");
            boolean allowed = false;
            for (final JsonElement ruleR : elRules) {
                final JsonObject elRule = ruleR.getAsJsonObject();
                if (elRule.has("os")) {
                    final JsonObject elOs = elRule.getAsJsonObject("os");
                    if (elOs.has("name")) {
                        final String elOsName = elOs.get("name")
                            .getAsString();
                        if (!os.equals(elOsName)) {
                            continue;
                        }
                    }
                }
                if (elRule.has("action")) {
                    final String elAction = elRule.get("action")
                        .getAsString();
                    switch (elAction) {
                        case "allow" -> allowed = true;
                        case "disallow" -> allowed = false;
                        default -> throw new IllegalStateException("Illegal rule action: " + elAction);
                    }
                }
            }
            return allowed;
        } else {
            return true;
        }
    }

    public static final class GavCoords {

        public final String[] gav;
        final String mGroup;
        final String mArtifact;
        final String mVersion;
        final String mClassifier;
        final String mGroupPath;
        final String mFilename;

        final String mPath;

        public GavCoords(final String elGav) {
            if (elGav == null || elGav.trim()
                .isEmpty()) {
                throw new IllegalArgumentException("Empty Maven coordinate");
            }
            gav = elGav.split(":");
            if (gav.length < 2) {
                throw new IllegalArgumentException("Invalid Maven coordinate (expected group:artifact:version): " + elGav);
            }
            mGroup = (gav.length > 2) ? gav[0] : "";
            mArtifact = (gav.length > 2) ? gav[1] : gav[0];
            mVersion = (gav.length > 2) ? gav[2] : gav[1];
            mClassifier = (gav.length > 3) ? gav[3] : "";
            mGroupPath = mGroup.replace('.', '/');

            String mFilename = mArtifact;
            if (!mVersion.isEmpty()) {
                mFilename += '-' + mVersion;
            }
            if (!mClassifier.isEmpty()) {
                mFilename += '-' + mClassifier;
            }
            mFilename += ".jar";
            this.mFilename = mFilename;

            mPath = mGroupPath + '/' + mArtifact + '/' + mVersion + '/' + mFilename;
        }
    }

    public static final class DownloadTask {

        private final URL sourceUrl;
        private final byte[] checksum;
        private final Path targetLocation;

        public DownloadTask(URL sourceUrl, byte[] checksum, Path targetLocation) {
            this.sourceUrl = sourceUrl;
            this.checksum = checksum;
            this.targetLocation = targetLocation;
        }

        public URL sourceUrl() {
            return sourceUrl;
        }

        public byte[] checksum() {
            return checksum;
        }

        public Path targetLocation() {
            return targetLocation;
        }

        public void download() throws IOException {
            final Path targetDir = targetLocation.getParent();
            final Path tempLocation = targetDir.resolve(
                targetLocation.getFileName()
                    .toString() + "." + Thread.currentThread()
                        .getId() + ".tmp");

            Files.createDirectories(targetDir);
            Files.deleteIfExists(tempLocation);

            byte[] data = null;
            Relauncher.logger.info("Downloading {} from {}", targetLocation, sourceUrl);
            for (int retries = 0; retries < 5; retries++) {
                HttpURLConnection conn = null;
                try {
                    URL currentUrl = sourceUrl;
                    for (int redirects = 0; redirects < 10; redirects++) {
                        conn = (HttpURLConnection) currentUrl.openConnection();
                        conn.setConnectTimeout(15000);
                        conn.setReadTimeout(60000);
                        conn.setInstanceFollowRedirects(true);
                        conn.setRequestProperty("http.agent", "curl/8.18.0");
                        conn.setRequestProperty("User-Agent", "curl/8.18.0");
                        conn.setRequestMethod("GET");
                        conn.setRequestProperty("Accept", "*/*");
                        conn.connect();
                        final int status = conn.getResponseCode();
                        if (status == HttpURLConnection.HTTP_MOVED_PERM || status == HttpURLConnection.HTTP_MOVED_TEMP
                            || status == HttpURLConnection.HTTP_SEE_OTHER
                            || status == 307
                            || status == 308) {
                            final String location = conn.getHeaderField("Location");
                            if (location == null || location.isEmpty()) {
                                throw new IOException("Redirect without Location header for " + currentUrl);
                            }
                            conn.disconnect();
                            conn = null;
                            currentUrl = new URL(currentUrl, location);
                            continue;
                        }
                        if (status < 200 || status >= 300) {
                            throw new IOException("Unexpected HTTP status " + status + " " + conn.getResponseMessage());
                        }
                        try (InputStream in = conn.getInputStream()) {
                            data = IOUtils.toByteArray(in);
                        }
                        break;
                    }
                    if (data == null) {
                        throw new IOException("Too many redirects while downloading " + sourceUrl);
                    }
                    if (checksum != null) {
                        final byte[] dataSum = DigestUtils.sha1(data);
                        if (!Arrays.equals(dataSum, checksum)) {
                            throw new RuntimeException("Checksum mismatch for " + targetLocation);
                        }
                    }
                    break;
                } catch (Exception e) {
                    if (conn != null) {
                        String httpErr = "<could not read error response>";
                        try (InputStream errorStream = conn.getErrorStream()) {
                            if (errorStream != null) {
                                httpErr = IOUtils.toString(errorStream, StandardCharsets.UTF_8);
                            }
                        } catch (Exception e2) {
                            e.addSuppressed(e2);
                        } finally {
                            try {
                                System.err.printf(
                                    "Received HTTP error code when reading %s: %d: %s \n%s\n",
                                    sourceUrl,
                                    conn.getResponseCode(),
                                    conn.getResponseMessage(),
                                    httpErr);
                            } catch (IOException ignored) {}
                        }
                    }
                    if (retries != 4) {
                        try {
                            Thread.sleep(500L * (retries + 1));
                        } catch (InterruptedException ie) {
                            Thread.currentThread()
                                .interrupt();
                            throw new IOException("Download interrupted for " + targetLocation, ie);
                        }
                        continue;
                    } else {
                        if (e instanceof IOException) {
                            throw (IOException) e;
                        }
                        if (e instanceof RuntimeException) {
                            throw (RuntimeException) e;
                        }
                        throw new IOException(e);
                    }
                } finally {
                    if (conn != null) {
                        conn.disconnect();
                    }
                }
            }
            Objects.requireNonNull(data);
            try {
                Files.write(tempLocation, data);
                try {
                    Files.move(tempLocation, targetLocation, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tempLocation, targetLocation, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                try {
                    Files.deleteIfExists(tempLocation);
                } catch (IOException ignored) {}
            }
        }

        @Override
        public boolean equals(Object obj) {
            if (obj == this) return true;
            if (obj == null || obj.getClass() != this.getClass()) return false;
            var that = (DownloadTask) obj;
            return Objects.equals(this.sourceUrl, that.sourceUrl) && Arrays.equals(this.checksum, that.checksum)
                && Objects.equals(this.targetLocation, that.targetLocation);
        }

        @Override
        public int hashCode() {
            return Objects.hash(sourceUrl, Arrays.hashCode(checksum), targetLocation);
        }

        @Override
        public String toString() {
            return "DownloadTask[" + "sourceUrl="
                + sourceUrl
                + ", "
                + "checksum="
                + checksum
                + ", "
                + "targetLocation="
                + targetLocation
                + ']';
        }
    }
}
