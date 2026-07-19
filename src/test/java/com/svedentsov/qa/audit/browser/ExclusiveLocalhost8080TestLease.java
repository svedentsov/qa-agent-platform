package com.svedentsov.qa.audit.browser;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Cross-process lease for the one canonical Audit browser acceptance endpoint.
 *
 * <p>The file lock serializes cooperating Gradle/JVM processes. The port probe rejects an
 * already-running non-cooperating process before the Spring context performs expensive setup.
 * Reactor Netty remains the authoritative bind and therefore also fails closed if another
 * process takes the port between the probe and server startup.</p>
 */
final class ExclusiveLocalhost8080TestLease implements AutoCloseable {

    static final String TARGET_BASE_URL = "http://localhost:8080";
    static final URI TARGET_BASE_URI = URI.create(TARGET_BASE_URL);

    private static final Path PROCESS_LOCK_PATH = Path.of(
            System.getProperty("java.io.tmpdir"),
            "qa-agent-platform",
            "audit-browser-localhost-8080.lock"
    ).toAbsolutePath().normalize();

    private final FileChannel channel;
    private final FileLock lock;
    private final AtomicBoolean closed = new AtomicBoolean();

    private ExclusiveLocalhost8080TestLease(FileChannel channel, FileLock lock) {
        this.channel = channel;
        this.lock = lock;
    }

    static ExclusiveLocalhost8080TestLease acquire() {
        return acquire(TARGET_BASE_URI, PROCESS_LOCK_PATH, ExclusiveLocalhost8080TestLease::requirePortAvailable);
    }

    static ExclusiveLocalhost8080TestLease acquire(
            URI targetBaseUri,
            Path processLockPath,
            PortPreflight portPreflight
    ) {
        requireExactTargetBaseUri(targetBaseUri);
        Objects.requireNonNull(processLockPath, "processLockPath");
        Objects.requireNonNull(portPreflight, "portPreflight");

        Path normalizedLockPath = processLockPath.toAbsolutePath().normalize();
        FileChannel channel = null;
        FileLock lock = null;
        try {
            Files.createDirectories(normalizedLockPath.getParent());
            channel = FileChannel.open(
                    normalizedLockPath,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE
            );
            try {
                lock = channel.tryLock();
            } catch (OverlappingFileLockException exception) {
                throw unavailableLease(normalizedLockPath, exception);
            }
            if (lock == null) {
                throw unavailableLease(normalizedLockPath, null);
            }
            portPreflight.verify(targetBaseUri);
            return new ExclusiveLocalhost8080TestLease(channel, lock);
        } catch (RuntimeException | Error exception) {
            releaseQuietly(lock);
            closeQuietly(channel);
            throw exception;
        } catch (IOException exception) {
            releaseQuietly(lock);
            closeQuietly(channel);
            throw new IllegalStateException(
                    "Cannot acquire the exclusive Audit browser lease for " + TARGET_BASE_URL,
                    exception
            );
        }
    }

    static URI requireExactTargetBaseUri(URI candidate) {
        Objects.requireNonNull(candidate, "candidate");
        if (!TARGET_BASE_URL.equals(candidate.toString())) {
            throw new IllegalArgumentException(
                    "Audit browser evidence must use exactly " + TARGET_BASE_URL
            );
        }
        return candidate;
    }

    static void requirePortAvailable(URI targetBaseUri) {
        requireExactTargetBaseUri(targetBaseUri);
        try {
            InetAddress[] addresses = InetAddress.getAllByName(targetBaseUri.getHost());
            if (addresses.length == 0) {
                throw new IllegalStateException("localhost did not resolve for " + TARGET_BASE_URL);
            }
            for (InetAddress address : addresses) {
                if (!address.isLoopbackAddress()) {
                    throw new IllegalStateException(
                            "localhost resolved outside loopback for " + TARGET_BASE_URL
                    );
                }
                requirePortAvailable(
                        new InetSocketAddress(address, targetBaseUri.getPort()),
                        TARGET_BASE_URL
                );
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot resolve localhost for " + TARGET_BASE_URL, exception);
        }
    }

    static void requirePortAvailable(InetSocketAddress address, String displayTarget) {
        Objects.requireNonNull(address, "address");
        Objects.requireNonNull(displayTarget, "displayTarget");
        try (ServerSocket socket = new ServerSocket()) {
            socket.setReuseAddress(false);
            socket.bind(address, 1);
        } catch (IOException exception) {
            throw new IllegalStateException(
                    "Cannot start Audit browser evidence at " + displayTarget
                            + ": the required port is occupied or unavailable",
                    exception
            );
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        try {
            lock.release();
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot release the Audit browser process lock", exception);
        } finally {
            closeQuietly(channel);
        }
    }

    private static IllegalStateException unavailableLease(Path lockPath, Exception cause) {
        return new IllegalStateException(
                "Another Audit browser evidence process owns " + TARGET_BASE_URL
                        + " (lock " + lockPath + ")",
                cause
        );
    }

    private static void releaseQuietly(FileLock lock) {
        if (lock == null) {
            return;
        }
        try {
            lock.release();
        } catch (IOException ignored) {
            // Preserve the original acquisition/preflight failure.
        }
    }

    private static void closeQuietly(FileChannel channel) {
        if (channel == null) {
            return;
        }
        try {
            channel.close();
        } catch (IOException ignored) {
            // Preserve the original acquisition/preflight failure.
        }
    }

    @FunctionalInterface
    interface PortPreflight {
        void verify(URI targetBaseUri);
    }
}
