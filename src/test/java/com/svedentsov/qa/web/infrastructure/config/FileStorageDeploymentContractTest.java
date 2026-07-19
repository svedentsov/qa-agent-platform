package com.svedentsov.qa.web.infrastructure.config;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class FileStorageDeploymentContractTest {

    @Test
    void imageCreatesAndOwnsPersistentUploadDirectoryBeforeDroppingPrivileges() throws IOException {
        String dockerfile = Files.readString(Path.of("Dockerfile"));

        assertThat(dockerfile).contains(
                "mkdir -p /app/uploads",
                "chown -R appuser:appgroup /app/uploads",
                "USER appuser"
        );
        assertThat(dockerfile.indexOf("mkdir -p /app/uploads"))
                .isLessThan(dockerfile.indexOf("USER appuser"));
        assertThat(dockerfile.indexOf("chown -R appuser:appgroup /app/uploads"))
                .isLessThan(dockerfile.indexOf("USER appuser"));
    }

    @Test
    void composeMountsNamedVolumeAtAbsoluteConfiguredUploadDirectory() throws IOException {
        String compose = Files.readString(Path.of("docker-compose.yml"));
        String application = Files.readString(Path.of("src/main/resources/application.yml"));

        assertThat(compose).contains(
                "APP_FILE_STORAGE_UPLOAD_DIR=/app/uploads",
                "APP_FILE_STORAGE_MAX_FILE_SIZE_MB=${APP_FILE_STORAGE_MAX_FILE_SIZE_MB:-10}",
                "upload-data:/app/uploads",
                "upload-data:"
        );
        assertThat(application).contains(
                "upload-dir: \"${APP_FILE_STORAGE_UPLOAD_DIR:uploads}\"",
                "max-file-size-mb: ${APP_FILE_STORAGE_MAX_FILE_SIZE_MB:10}"
        );
    }
}
