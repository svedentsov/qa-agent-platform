package com.svedentsov.qa.orchestration.runtime.workspace.exploratory.local;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.time.Duration;

/** Настройки явно включаемого локального браузера J4. */
@ConfigurationProperties("qa.orchestration.j4.local-browser")
public record LocalExploratoryBrowserProperties(
        boolean enabled,
        Path storageRoot,
        Duration launchTimeout,
        Duration actionTimeout,
        Duration settleDelay,
        long maximumArtifactBytes,
        Boolean headless,
        String startUri,
        Duration journeyTimebox
) {
    public LocalExploratoryBrowserProperties {
        storageRoot = storageRoot == null
                ? Path.of("data", "j4-local-browser") : storageRoot.normalize();
        launchTimeout = bounded(launchTimeout, Duration.ofSeconds(20),
                Duration.ofSeconds(1), Duration.ofMinutes(2), "launchTimeout");
        actionTimeout = bounded(actionTimeout, Duration.ofSeconds(10),
                Duration.ofMillis(250), Duration.ofMinutes(1), "actionTimeout");
        settleDelay = bounded(settleDelay, Duration.ofMillis(100),
                Duration.ZERO, Duration.ofSeconds(2), "settleDelay");
        if (maximumArtifactBytes == 0) {
            maximumArtifactBytes = 16L * 1024L * 1024L;
        }
        if (maximumArtifactBytes < 1_024 || maximumArtifactBytes > 64L * 1024L * 1024L) {
            throw new IllegalArgumentException("maximumArtifactBytes must be between 1024 and 67108864");
        }
        headless = headless == null || headless;
        startUri = startUri == null || startUri.isBlank()
                ? "http://127.0.0.1:8080/" : startUri.strip();
        journeyTimebox = bounded(journeyTimebox, Duration.ofMinutes(15),
                Duration.ofMinutes(1), Duration.ofHours(4), "journeyTimebox");
        if (journeyTimebox.getNano() != 0) {
            throw new IllegalArgumentException("journeyTimebox must use whole seconds");
        }
    }

    private static Duration bounded(
            Duration value,
            Duration fallback,
            Duration minimum,
            Duration maximum,
            String field
    ) {
        Duration result = value == null ? fallback : value;
        if (result.isNegative() || result.compareTo(minimum) < 0 || result.compareTo(maximum) > 0) {
            throw new IllegalArgumentException(field + " is outside the safe range");
        }
        return result;
    }
}
