package mini.launcher;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Multi-connection, resumable HTTP downloader.
 *
 * <p>Large files are split into ranges and written to independent .part files.
 * A small .meta file keeps the ETag/Last-Modified value so a later run can
 * resume instead of restarting. Small files use one stream; thousands of
 * assets are downloaded with the file-level worker pool.</p>
 */
public final class DownloadManager implements AutoCloseable {

    private static final int BUFFER = 64 * 1024;
    private static final long MIN_CHUNK_FILE = 2L * 1024 * 1024;
    private static final Pattern CONTENT_RANGE = Pattern.compile("bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)");

    public interface ProgressListener {
        void progress(long done, long total);
    }

    public static final class CancelledException extends IOException {
        CancelledException() {
            super("Download cancelled");
        }
    }

    public static final class Task {
        public final List<URI> mirrors;
        public final Path destination;
        public final long size;
        public final String sha1;
        public final int chunks;

        public Task(List<URI> mirrors, Path destination, long size, String sha1, int chunks) {
            this.mirrors = mirrors;
            this.destination = destination;
            this.size = size;
            this.sha1 = sha1 == null ? "" : sha1;
            this.chunks = Math.max(1, chunks);
        }

        public Task(URI mirror, Path destination, long size, String sha1, int chunks) {
            this(List.of(mirror), destination, size, sha1, chunks);
        }
    }

    private final ExecutorService filePool;
    private volatile boolean closed;

    public DownloadManager(int workers) {
        this.filePool = Executors.newFixedThreadPool(Math.max(1, workers), runnable -> {
            Thread thread = new Thread(runnable, "download-worker");
            thread.setDaemon(true);
            return thread;
        });
    }

    public void downloadAny(List<URI> mirrors, Path destination, long expectedSize, String sha1,
                            int chunks, ProgressListener listener, BooleanSupplier cancelled)
            throws IOException {
        if (mirrors == null || mirrors.isEmpty()) {
            throw new IOException("No download mirror for " + destination);
        }
        if (alreadyValid(destination, expectedSize, sha1)) {
            if (listener != null) listener.progress(expectedSize > 0 ? expectedSize : 1,
                    expectedSize > 0 ? expectedSize : 1);
            return;
        }

        IOException last = null;
        for (URI mirror : mirrors) {
            checkCancelled(cancelled);
            try {
                downloadOne(mirror, destination, expectedSize, sha1, chunks, listener, cancelled);
                return;
            } catch (CancelledException ex) {
                throw ex;
            } catch (IOException ex) {
                last = ex;
                // Keep .part/.meta so a retry of the same mirror resumes. A
                // different mirror will see the URI mismatch and reset safely.
            }
        }
        throw last == null ? new IOException("Download failed: " + destination) : last;
    }

    public void downloadAll(List<Task> tasks, ProgressListener listener, BooleanSupplier cancelled)
            throws IOException {
        if (tasks == null || tasks.isEmpty()) return;
        AtomicBoolean abort = new AtomicBoolean(false);
        AtomicLong total = new AtomicLong();
        AtomicLong done = new AtomicLong();
        for (Task task : tasks) {
            if (task.size > 0) total.addAndGet(task.size);
        }

        List<Future<Void>> futures = new ArrayList<>();
        for (Task task : tasks) {
            futures.add(filePool.submit((Callable<Void>) () -> {
                if (abort.get() || (cancelled != null && cancelled.getAsBoolean())) {
                    throw new CancelledException();
                }
                AtomicLong fileDone = new AtomicLong();
                int chunks = task.size >= 8L * 1024 * 1024 ? Math.max(2, task.chunks) : 1;
                downloadAny(task.mirrors, task.destination, task.size, task.sha1, chunks,
                        (d, t) -> {
                            long previous = fileDone.getAndSet(d);
                            long delta = Math.max(0, d - previous);
                            if (delta > 0) {
                                long current = done.addAndGet(delta);
                                if (listener != null) listener.progress(current, total.get());
                            }
                        },
                        () -> abort.get() || (cancelled != null && cancelled.getAsBoolean()));
                return null;
            }));
        }

        try {
            for (Future<Void> future : futures) {
                try {
                    future.get();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    abort.set(true);
                    throw new IOException("Interrupted while downloading", ex);
                } catch (ExecutionException ex) {
                    abort.set(true);
                    Throwable cause = ex.getCause();
                    if (cause instanceof IOException io) throw io;
                    throw new IOException(cause);
                }
            }
        } finally {
            if (abort.get()) {
                for (Future<Void> future : futures) future.cancel(true);
            }
        }
        if (listener != null) listener.progress(done.get(), total.get() > 0 ? total.get() : done.get());
    }

    public void download(URI uri, Path destination, long expectedSize, String sha1,
                         int chunks, ProgressListener listener) throws IOException {
        downloadAny(List.of(uri), destination, expectedSize, sha1, chunks, listener, () -> false);
    }

    private void downloadOne(URI uri, Path destination, long expectedSize, String sha1,
                             int chunks, ProgressListener listener, BooleanSupplier cancelled)
            throws IOException {
        checkCancelled(cancelled);
        Path parent = destination.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);

        if (expectedSize > 0) {
            deleteIfWrongSize(destination, expectedSize);
        }

        long total = expectedSize;
        boolean rangeSupported = false;
        String etag = "";
        String lastModified = "";

        if (total <= 0 || chunks > 1) {
            try {
                Probe probe = probe(uri);
                if (total <= 0 && probe.total > 0) total = probe.total;
                rangeSupported = probe.rangeSupported;
                etag = probe.etag;
                lastModified = probe.lastModified;
                if (listener != null && total > 0) listener.progress(0, total);
            } catch (IOException ex) {
                // Some CDNs reject Range probes. A normal GET is still valid.
                rangeSupported = false;
            }
        }

        if (total > 0 && chunks > 1 && total >= MIN_CHUNK_FILE && rangeSupported) {
            if (downloadChunked(uri, destination, total, sha1, chunks, etag, lastModified,
                    listener, cancelled)) {
                return;
            }
            // The server lied about range support, or one range failed. Reset
            // and use the single-stream path.
            deleteParts(destination);
        }

        downloadStream(uri, destination, total, sha1, etag, lastModified, listener, cancelled);
    }

    private boolean downloadChunked(URI uri, Path destination, long total, String sha1, int chunks,
                                    String etag, String lastModified, ProgressListener listener,
                                    BooleanSupplier cancelled) throws IOException {
        int count = (int) Math.min(chunks, Math.max(1, (total + MIN_CHUNK_FILE - 1) / MIN_CHUNK_FILE));
        long chunkSize = (total + count - 1) / count;
        Meta meta = readMeta(destination);
        if (meta == null || !meta.uri.equals(uri.toString()) || meta.size != total
                || (!etag.isBlank() && !etag.equals(meta.etag))
                || (!lastModified.isBlank() && !lastModified.equals(meta.lastModified))) {
            deleteParts(destination);
            writeMeta(destination, new Meta(uri.toString(), total, etag, lastModified));
        }

        AtomicLong done = new AtomicLong();
        ProgressPump pump = new ProgressPump(listener, total);
        for (int i = 0; i < count; i++) {
            long start = i * chunkSize;
            long end = Math.min(total, start + chunkSize) - 1;
            long partLength = partPath(destination, i).toFile().length();
            long expectedPart = end - start + 1;
            if (partLength > expectedPart) {
                Files.deleteIfExists(partPath(destination, i));
                partLength = 0;
            }
            done.addAndGet(Math.min(partLength, expectedPart));
        }
        pump.set(done.get());

        ExecutorService chunkPool = Executors.newFixedThreadPool(count, runnable -> {
            Thread thread = new Thread(runnable, "download-chunk");
            thread.setDaemon(true);
            return thread;
        });
        List<Future<Void>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < count; i++) {
                final int index = i;
                final long start = i * chunkSize;
                final long end = Math.min(total, start + chunkSize) - 1;
                futures.add(chunkPool.submit(() -> {
                    long existing = partPath(destination, index).toFile().length();
                    long expectedPart = end - start + 1;
                    if (existing >= expectedPart) return null;
                    checkCancelled(cancelled);
                    HttpURLConnection connection = open(uri, "bytes=" + (start + existing) + "-" + end);
                    try {
                        int code = connection.getResponseCode();
                        if (code == 200) {
                            throw new RangeNotSupportedException();
                        }
                        if (code != 206) {
                            throw new IOException("HTTP " + code + " for range " + index);
                        }
                        long progress = existing;
                        try (InputStream in = new BufferedInputStream(connection.getInputStream());
                             OutputStream out = Files.newOutputStream(partPath(destination, index),
                                     StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                            byte[] buffer = new byte[BUFFER];
                            int read;
                            while ((read = in.read(buffer)) != -1) {
                                checkCancelled(cancelled);
                                out.write(buffer, 0, read);
                                progress += read;
                                done.addAndGet(read);
                                pump.emit(done.get());
                            }
                        }
                        if (progress < expectedPart) {
                            throw new IOException("Short range " + index + ": " + progress + "/" + expectedPart);
                        }
                        return null;
                    } finally {
                        connection.disconnect();
                    }
                }));
            }

            for (Future<Void> future : futures) {
                try {
                    future.get();
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    if (cause instanceof RangeNotSupportedException) {
                        return false;
                    }
                    if (cause instanceof IOException io) throw io;
                    throw new IOException(cause);
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while downloading", ex);
        } finally {
            chunkPool.shutdownNow();
            try {
                chunkPool.awaitTermination(3, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }

        Path temp = destination.resolveSibling(destination.getFileName() + ".merged");
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(temp,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING))) {
            for (int i = 0; i < count; i++) {
                Files.copy(partPath(destination, i), out);
            }
        }
        if (total > 0 && Files.size(temp) != total) {
            Files.deleteIfExists(temp);
            throw new IOException("Merged file size mismatch: " + Files.size(temp) + "/" + total);
        }
        verifyAndMove(temp, destination, sha1);
        deleteParts(destination);
        pump.finish(total);
        return true;
    }

    private void downloadStream(URI uri, Path destination, long total, String sha1,
                                String etag, String lastModified, ProgressListener listener,
                                BooleanSupplier cancelled) throws IOException {
        Path part = partPath(destination, -1);
        Meta meta = readMeta(destination);
        boolean resume = meta != null && meta.uri.equals(uri.toString())
                && (total <= 0 || meta.size == total)
                && Files.isRegularFile(part);
        long existing = resume ? Files.size(part) : 0;
        if (!resume) {
            Files.deleteIfExists(part);
            existing = 0;
        }

        HttpURLConnection connection = open(uri, existing > 0 ? "bytes=" + existing + "-" : null);
        try {
            int code = connection.getResponseCode();
            if (existing > 0 && code == 200) {
                // Server ignored Range: restart.
                existing = 0;
                Files.deleteIfExists(part);
                connection.disconnect();
                connection = open(uri, null);
                code = connection.getResponseCode();
            }
            if (code != 200 && code != 206) {
                throw new IOException("HTTP " + code + " for " + uri);
            }
            if (total <= 0) {
                long length = parseContentLength(connection);
                if (length > 0) total = length + existing;
            }
            writeMeta(destination, new Meta(uri.toString(), total,
                    header(connection, "ETag"), header(connection, "Last-Modified")));

            ProgressPump pump = new ProgressPump(listener, total);
            pump.set(existing);
            try (InputStream in = new BufferedInputStream(connection.getInputStream());
                 OutputStream out = Files.newOutputStream(part, StandardOpenOption.CREATE,
                         StandardOpenOption.APPEND)) {
                byte[] buffer = new byte[BUFFER];
                long done = existing;
                int read;
                while ((read = in.read(buffer)) != -1) {
                    checkCancelled(cancelled);
                    out.write(buffer, 0, read);
                    done += read;
                    pump.emit(done);
                }
            }
            if (total > 0 && Files.size(part) != total) {
                throw new IOException("Downloaded size mismatch: " + Files.size(part) + "/" + total);
            }
            verifyAndMove(part, destination, sha1);
            deleteMeta(destination);
            pump.finish(total > 0 ? total : Files.size(destination));
        } finally {
            connection.disconnect();
        }
    }

    private Probe probe(URI uri) throws IOException {
        HttpURLConnection connection = open(uri, "bytes=0-0");
        try {
            int code = connection.getResponseCode();
            if (code == 206) {
                String contentRange = header(connection, "Content-Range");
                Matcher matcher = CONTENT_RANGE.matcher(contentRange);
                long total = -1;
                if (matcher.find() && !"*".equals(matcher.group(3))) {
                    total = Long.parseLong(matcher.group(3));
                }
                return new Probe(true, total, header(connection, "ETag"),
                        header(connection, "Last-Modified"));
            }
            if (code == 200) {
                return new Probe(false, parseContentLength(connection),
                        header(connection, "ETag"), header(connection, "Last-Modified"));
            }
            throw new IOException("HTTP " + code + " while probing " + uri);
        } finally {
            connection.disconnect();
        }
    }

    private HttpURLConnection open(URI uri, String range) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
        connection.setConnectTimeout(15_000);
        connection.setReadTimeout(45_000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "MinecraftLaunchMINI/2.5");
        connection.setRequestProperty("Accept-Encoding", "identity");
        if (range != null) connection.setRequestProperty("Range", range);
        return connection;
    }

    private static long parseContentLength(HttpURLConnection connection) {
        try {
            String value = connection.getHeaderField("Content-Length");
            return value == null ? -1 : Long.parseLong(value);
        } catch (Exception ex) {
            return -1;
        }
    }

    private static String header(HttpURLConnection connection, String name) {
        String value = connection.getHeaderField(name);
        return value == null ? "" : value;
    }

    private static void verifyAndMove(Path source, Path destination, String sha1) throws IOException {
        if (sha1 != null && !sha1.isBlank()) {
            String actual = sha1(source);
            if (!actual.equalsIgnoreCase(sha1)) {
                Files.deleteIfExists(source);
                throw new IOException("SHA-1 mismatch for " + destination
                        + " (expected " + sha1 + ", got " + actual + ")");
            }
        }
        try {
            Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ex) {
            Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public static String sha1(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            try (InputStream in = Files.newInputStream(file)) {
                byte[] buffer = new byte[BUFFER];
                int read;
                while ((read = in.read(buffer)) != -1) digest.update(buffer, 0, read);
            }
            return bytesToHex(digest.digest());
        } catch (Exception ex) {
            throw new IOException("Unable to hash " + file, ex);
        }
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) out.append(String.format("%02x", b));
        return out.toString();
    }

    private static boolean alreadyValid(Path destination, long expectedSize, String sha1) {
        try {
            if (!Files.isRegularFile(destination)) return false;
            if (expectedSize > 0 && Files.size(destination) != expectedSize) return false;
            return sha1 == null || sha1.isBlank() || sha1(destination).equalsIgnoreCase(sha1);
        } catch (Exception ex) {
            return false;
        }
    }

    private static void deleteIfWrongSize(Path destination, long expectedSize) throws IOException {
        if (Files.isRegularFile(destination) && Files.size(destination) != expectedSize) {
            Files.deleteIfExists(destination);
        }
    }

    private static Path partPath(Path destination, int index) {
        return destination.resolveSibling(destination.getFileName() + (index < 0 ? ".part" : ".part" + index));
    }

    private static void deleteParts(Path destination) {
        try (var stream = Files.list(destination.toAbsolutePath().getParent())) {
            String prefix = destination.getFileName() + ".part";
            stream.filter(path -> path.getFileName().toString().startsWith(prefix))
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException ignored) {
                        }
                    });
        } catch (Exception ignored) {
        }
        deleteMeta(destination);
    }

    private static void deleteMeta(Path destination) {
        try {
            Files.deleteIfExists(destination.resolveSibling(destination.getFileName() + ".meta"));
        } catch (IOException ignored) {
        }
    }

    private static Meta readMeta(Path destination) {
        Path path = destination.resolveSibling(destination.getFileName() + ".meta");
        if (!Files.isRegularFile(path)) return null;
        try (InputStream in = Files.newInputStream(path)) {
            Properties properties = new Properties();
            properties.load(in);
            return new Meta(properties.getProperty("uri", ""),
                    Long.parseLong(properties.getProperty("size", "-1")),
                    properties.getProperty("etag", ""),
                    properties.getProperty("lastModified", ""));
        } catch (Exception ex) {
            return null;
        }
    }

    private static void writeMeta(Path destination, Meta meta) throws IOException {
        Path path = destination.resolveSibling(destination.getFileName() + ".meta");
        Properties properties = new Properties();
        properties.setProperty("uri", meta.uri);
        properties.setProperty("size", Long.toString(meta.size));
        properties.setProperty("etag", meta.etag == null ? "" : meta.etag);
        properties.setProperty("lastModified", meta.lastModified == null ? "" : meta.lastModified);
        try (OutputStream out = Files.newOutputStream(path, StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING)) {
            properties.store(out, "Minecraft Launch MINI download state");
        }
    }

    private static void checkCancelled(BooleanSupplier cancelled) throws CancelledException {
        if (cancelled != null && cancelled.getAsBoolean()) throw new CancelledException();
    }

    @Override
    public void close() {
        closed = true;
        filePool.shutdownNow();
    }

    private record Probe(boolean rangeSupported, long total, String etag, String lastModified) {
    }

    private record Meta(String uri, long size, String etag, String lastModified) {
    }

    private static final class RangeNotSupportedException extends IOException {
        RangeNotSupportedException() {
            super("Server does not support byte ranges");
        }
    }

    private static final class ProgressPump {
        private final ProgressListener listener;
        private final long total;
        private final AtomicLong lastEmit = new AtomicLong();
        private final AtomicLong lastValue = new AtomicLong();

        ProgressPump(ProgressListener listener, long total) {
            this.listener = listener;
            this.total = total;
        }

        void set(long value) {
            lastValue.set(value);
            emit(value, true);
        }

        void emit(long value) {
            emit(value, false);
        }

        private void emit(long value, boolean force) {
            if (listener == null) return;
            long now = System.currentTimeMillis();
            long previous = lastEmit.get();
            if (!force && now - previous < 90) return;
            if (lastEmit.compareAndSet(previous, now) || force) {
                lastValue.set(value);
                listener.progress(value, total);
            }
        }

        void finish(long value) {
            if (listener != null) {
                lastValue.set(value);
                listener.progress(value, total > 0 ? total : value);
            }
        }
    }
}
