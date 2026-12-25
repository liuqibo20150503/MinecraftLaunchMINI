package mini.launcher;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Single-instance guard implemented with a file lock plus a loopback control
 * socket. The first process owns the lock and publishes its port into the lock
 * file. A second launch connects and asks the first window to come forward.
 */
public final class SingleInstance implements AutoCloseable {

    private static final String LOCK_FILE = "launcher.lock";
    private static final String PORT_FILE = "launcher.port";

    private final Path lockFile;
    private final Path portFile;
    private final FileChannel channel;
    private final FileLock lock;
    private final ServerSocket server;
    private final Thread listener;
    private volatile Runnable activationHandler;
    private volatile boolean pendingActivation;
    private volatile boolean closed;

    private SingleInstance(Path lockFile, Path portFile, FileChannel channel, FileLock lock,
                           ServerSocket server) {
        this.lockFile = lockFile;
        this.portFile = portFile;
        this.channel = channel;
        this.lock = lock;
        this.server = server;
        this.listener = new Thread(this::listen, "launcher-single-instance");
        this.listener.setDaemon(true);
    }

    /**
     * @return the owner instance, or {@code null} when another instance already
     * owns the lock.
     */
    public static SingleInstance acquire(Path configDir) throws IOException {
        Files.createDirectories(configDir);
        Path lockFile = configDir.resolve(LOCK_FILE);
        Path portFile = configDir.resolve(PORT_FILE);

        FileChannel channel = FileChannel.open(lockFile,
                StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE);
        FileLock lock;
        try {
            lock = channel.tryLock();
        } catch (java.nio.channels.OverlappingFileLockException ex) {
            // Same JVM (tests / IDE hot reload): behave like a second process.
            channel.close();
            return null;
        } catch (IOException ex) {
            channel.close();
            throw ex;
        }
        if (lock == null) {
            channel.close();
            return null;
        }

        ServerSocket server;
        try {
            server = new ServerSocket(0, 4, InetAddress.getLoopbackAddress());
        } catch (IOException ex) {
            lock.release();
            channel.close();
            throw ex;
        }

        // Keep the port in a separate file. Windows file locks deny reads of the
        // locked file, so storing the port inside launcher.lock breaks IPC there.
        Files.writeString(portFile, server.getLocalPort() + "\n", StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);

        SingleInstance instance = new SingleInstance(lockFile, portFile, channel, lock, server);
        instance.listener.start();
        return instance;
    }

    /**
     * Ask a running instance to show its window.
     *
     * @return true when the message was delivered.
     */
    public static boolean notifyExisting(Path configDir) {
        Path portFile = configDir.resolve(PORT_FILE);

        for (int attempt = 0; attempt < 20; attempt++) {
            int port = readPort(portFile);
            if (port > 0) {
                try (Socket socket = new Socket()) {
                    socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 700);
                    socket.setSoTimeout(700);
                    BufferedWriter out = new BufferedWriter(
                            new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
                    out.write("SHOW\n");
                    out.flush();
                    return true;
                } catch (IOException ignored) {
                    // The first process may still be constructing its UI.
                }
            }
            try {
                Thread.sleep(120);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    public void setActivationHandler(Runnable handler) {
        this.activationHandler = handler;
        if (pendingActivation) {
            pendingActivation = false;
            runHandler(handler);
        }
    }

    private void listen() {
        while (!closed) {
            try (Socket socket = server.accept()) {
                socket.setSoTimeout(1500);
                BufferedReader in = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                String command = in.readLine();
                if ("SHOW".equalsIgnoreCase(command)) {
                    Runnable handler = activationHandler;
                    if (handler == null) {
                        pendingActivation = true;
                    } else {
                        runHandler(handler);
                    }
                }
            } catch (IOException ex) {
                if (!closed) {
                    // A failed client connection is not fatal; keep listening.
                }
            }
        }
    }

    private void runHandler(Runnable handler) {
        try {
            handler.run();
        } catch (Exception ignored) {
        }
    }

    private static int readPort(Path lockFile) {
        try {
            if (!Files.exists(lockFile)) return -1;
            String text = Files.readString(lockFile, StandardCharsets.UTF_8).trim();
            if (text.isEmpty()) return -1;
            String first = text.lines().findFirst().orElse("").trim();
            return Integer.parseInt(first);
        } catch (Exception ex) {
            return -1;
        }
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        try {
            server.close();
        } catch (IOException ignored) {
        }
        try {
            lock.release();
        } catch (Exception ignored) {
        }
        try {
            channel.close();
        } catch (IOException ignored) {
        }
        try {
            Files.deleteIfExists(portFile);
        } catch (IOException ignored) {
        }
        // Intentionally keep launcher.lock on disk; the next owner reuses it.
    }
}
