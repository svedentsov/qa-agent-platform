package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Locale;
import java.util.regex.Pattern;

/** Fail-closed settings for the J2 Docker sandbox. */
@ConfigurationProperties("qa.orchestration.j2.docker-sandbox")
public record LocalCiDockerSandboxProperties(
        boolean enabled,
        String dockerExecutable,
        String image,
        String expectedImageId,
        String expectedGradleVersion,
        String expectedJavaVersion,
        String readOnlyCachePath,
        String readOnlyCacheManifestSha256,
        String user,
        int pidsLimit,
        long memoryBytes,
        double cpus,
        long tmpfsBytes,
        Duration controlTimeout,
        Duration executionTimeout,
        Duration outputDrainTimeout
) {
    private static final Pattern IMAGE_BY_DIGEST = Pattern.compile(
            "[a-z0-9][a-z0-9._/-]*(?::[a-z0-9][a-z0-9._-]*)?@sha256:[0-9a-f]{64}");
    private static final Pattern SHA_256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern IMAGE_ID = Pattern.compile("sha256:[0-9a-f]{64}");
    private static final Pattern NUMERIC_USER = Pattern.compile("[1-9][0-9]*:[1-9][0-9]*");
    private static final Pattern VERSION = Pattern.compile("[A-Za-z0-9][A-Za-z0-9.+_-]{0,79}");

    public LocalCiDockerSandboxProperties {
        dockerExecutable = token(dockerExecutable);
        image = token(image);
        expectedImageId = token(expectedImageId);
        expectedGradleVersion = token(expectedGradleVersion);
        expectedJavaVersion = token(expectedJavaVersion);
        readOnlyCachePath = token(readOnlyCachePath);
        readOnlyCacheManifestSha256 = token(readOnlyCacheManifestSha256).toLowerCase(Locale.ROOT);
        user = token(user);
        if (enabled) {
            require(IMAGE_BY_DIGEST.matcher(image).matches(),
                    "J2 Docker image must use an exact sha256 digest");
            require(IMAGE_ID.matcher(expectedImageId).matches(),
                    "J2 expected image id must be sha256:<64 hex>");
            require(VERSION.matcher(expectedGradleVersion).matches(),
                    "J2 expected Gradle version is required");
            require(VERSION.matcher(expectedJavaVersion).matches(),
                    "J2 expected Java version is required");
            require(readOnlyCachePath.equals("/opt/j2-read-only-cache"),
                    "J2 read-only dependency cache path is fixed");
            require(SHA_256.matcher(readOnlyCacheManifestSha256).matches(),
                    "J2 read-only dependency cache manifest sha256 is required");
            require(NUMERIC_USER.matcher(user).matches(),
                    "J2 sandbox user must be a non-root numeric uid:gid");
            require(!dockerExecutable.isBlank(), "J2 Docker executable is required");
            require(pidsLimit >= 32 && pidsLimit <= 512,
                    "J2 pidsLimit must be between 32 and 512");
            require(memoryBytes >= 512L * 1024 * 1024
                            && memoryBytes <= 16L * 1024 * 1024 * 1024,
                    "J2 memoryBytes must be between 512 MiB and 16 GiB");
            require(Double.isFinite(cpus) && cpus >= 0.25d && cpus <= 8.0d,
                    "J2 cpus must be between 0.25 and 8");
            require(tmpfsBytes >= 256L * 1024 * 1024 && tmpfsBytes <= memoryBytes,
                    "J2 tmpfsBytes must be between 256 MiB and memoryBytes");
            controlTimeout = bounded(controlTimeout, Duration.ofSeconds(5), Duration.ofMinutes(5),
                    "controlTimeout");
            executionTimeout = bounded(executionTimeout, Duration.ofSeconds(30), Duration.ofHours(1),
                    "executionTimeout");
            outputDrainTimeout = bounded(outputDrainTimeout, Duration.ofSeconds(1),
                    Duration.ofSeconds(30), "outputDrainTimeout");
        }
    }

    private static String token(String value) {
        return value == null ? "" : value.trim();
    }

    private static Duration bounded(
            Duration value,
            Duration minimum,
            Duration maximum,
            String name
    ) {
        require(value != null && value.compareTo(minimum) >= 0 && value.compareTo(maximum) <= 0,
                "J2 " + name + " is outside the safe range");
        return value;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }
}
