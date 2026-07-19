package com.svedentsov.qa.audit.browser;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExclusiveLocalhost8080TestLeaseTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void rejectsEveryNonCanonicalBrowserEvidenceUrl() {
        List<String> invalidUrls = List.of(
                "http://127.0.0.1:8080",
                "http://LOCALHOST:8080",
                "HTTP://localhost:8080",
                "https://localhost:8080",
                "http://localhost:18080",
                "http://localhost:8080/",
                "http://localhost:8080/audit",
                "http://localhost:8080?mode=test"
        );

        invalidUrls.forEach(invalidUrl -> assertThatThrownBy(() ->
                ExclusiveLocalhost8080TestLease.requireExactTargetBaseUri(URI.create(invalidUrl)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exactly http://localhost:8080"));
    }

    @Test
    void concurrentProcessLeaseFailsClosedBeforePortProbe() {
        Path lockPath = temporaryDirectory.resolve("localhost-8080.lock");
        try (ExclusiveLocalhost8080TestLease ignored = ExclusiveLocalhost8080TestLease.acquire(
                ExclusiveLocalhost8080TestLease.TARGET_BASE_URI,
                lockPath,
                target -> { }
        )) {
            assertThatThrownBy(() -> ExclusiveLocalhost8080TestLease.acquire(
                    ExclusiveLocalhost8080TestLease.TARGET_BASE_URI,
                    lockPath,
                    target -> { }
            ))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Another Audit browser evidence process owns http://localhost:8080");
        }
    }

    @Test
    void failedPortPreflightReleasesProcessLock() {
        Path lockPath = temporaryDirectory.resolve("preflight-failure.lock");
        assertThatThrownBy(() -> ExclusiveLocalhost8080TestLease.acquire(
                ExclusiveLocalhost8080TestLease.TARGET_BASE_URI,
                lockPath,
                target -> {
                    throw new IllegalStateException("occupied");
                }
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("occupied");

        try (ExclusiveLocalhost8080TestLease ignored = ExclusiveLocalhost8080TestLease.acquire(
                ExclusiveLocalhost8080TestLease.TARGET_BASE_URI,
                lockPath,
                target -> { }
        )) {
            // A leaked file lock would make this second acquisition fail.
        }
    }

    @Test
    void occupiedPortProbeFailsClosed() throws Exception {
        try (ServerSocket occupied = new ServerSocket()) {
            occupied.setReuseAddress(false);
            occupied.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            InetSocketAddress occupiedAddress = new InetSocketAddress(
                    occupied.getInetAddress(),
                    occupied.getLocalPort()
            );

            assertThatThrownBy(() -> ExclusiveLocalhost8080TestLease.requirePortAvailable(
                    occupiedAddress,
                    "http://localhost:" + occupied.getLocalPort()
            ))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("required port is occupied or unavailable");
        }
    }
}
