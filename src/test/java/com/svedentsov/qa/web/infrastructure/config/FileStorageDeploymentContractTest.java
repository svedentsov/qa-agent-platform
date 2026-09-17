package com.svedentsov.qa.web.infrastructure.config;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class FileStorageDeploymentContractTest {

    @Test
    void imageCreatesAndOwnsConsolidatedPersistentStateBeforeDroppingPrivileges() throws IOException {
        String dockerfile = Files.readString(Path.of("Dockerfile"));

        assertThat(dockerfile).contains(
                "mkdir -p /app/state/uploads",
                "/app/state/audit-exports",
                "/app/state/logs",
                "ln -s /app/state/uploads /app/uploads",
                "ln -s /app/state/audit-exports /app/audit-exports",
                "ln -s /app/state/logs /app/logs",
                "chown -R appuser:appgroup /app/state",
                "USER appuser"
        ).doesNotContain(
                "/app/state/runtime-artifacts",
                "ln -s /app/state/runtime-artifacts /app/runtime-artifacts"
        );
        assertThat(dockerfile.indexOf("mkdir -p /app/state/uploads"))
                .isLessThan(dockerfile.indexOf("USER appuser"));
        assertThat(dockerfile.indexOf("chown -R appuser:appgroup /app/state"))
                .isLessThan(dockerfile.indexOf("USER appuser"));
    }

    @Test
    void composeMountsNamedVolumeAtAbsoluteConfiguredUploadDirectory() throws IOException {
        String compose = Files.readString(Path.of("docker-compose.yml"));
        String application = Files.readString(Path.of("src/main/resources/application.yml"));

        assertThat(compose).contains(
                "APP_FILE_STORAGE_UPLOAD_DIR=/app/uploads",
                "APP_FILE_STORAGE_MAX_FILE_SIZE_MB=${APP_FILE_STORAGE_MAX_FILE_SIZE_MB:-25}",
                "app-data:/app/state",
                "app-data:"
        ).doesNotContain(
                "upload-data:",
                "runtime-artifact-data:",
                "/app/runtime-artifacts",
                "audit-export-data:",
                "log-data:"
        );
        assertThat(application).contains(
                "upload-dir: \"${APP_FILE_STORAGE_UPLOAD_DIR:uploads}\"",
                "max-file-size-mb: ${APP_FILE_STORAGE_MAX_FILE_SIZE_MB:10}"
        );
    }

    @Test
    void composeMountsAnIndependentLoginThrottleSecretWithoutExportingIt() throws IOException {
        String compose = Files.readString(Path.of("docker-compose.yml"));

        assertThat(compose).contains(
                "source: login_throttle_hmac_secret",
                "target: app.security.auth.login-throttle.hmac-secret",
                "file: ${APP_SECURITY_LOGIN_THROTTLE_HMAC_SECRET_FILE:-./.secrets/login-throttle-hmac-secret}"
        ).doesNotContain(
                "APP_SECURITY_LOGIN_THROTTLE_HMAC_SECRET=${APP_SECURITY_LOGIN_THROTTLE_HMAC_SECRET:?",
                "export APP_SECURITY_LOGIN_THROTTLE_HMAC_SECRET"
        );
    }

    @Test
    void pushQualityIntegritySecretSurvivesBuildDirectoryCleanup() throws IOException {
        String compose = Files.readString(Path.of("docker-compose.yml"));
        String initializer = Files.readString(Path.of(
                "scripts/security/Initialize-PushQualityLocalSecret.ps1"
        ));

        assertThat(compose).contains(
                "file: ${APP_PUSHQUALITY_INTEGRITY_HMAC_SECRET_FILE:-./.secrets/pushquality-integrity-hmac-secret}"
        ).doesNotContain(
                "APP_PUSHQUALITY_INTEGRITY_HMAC_SECRET_FILE:-./build/"
        );
        assertThat(initializer).contains(
                "'.secrets\\pushquality-integrity-hmac-secret'"
        ).doesNotContain(
                "'build\\local-secrets\\pushquality-integrity-hmac-secret'"
        );
    }
}
