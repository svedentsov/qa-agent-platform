package com.svedentsov.qa.web.infrastructure.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

@ConfigurationProperties(prefix = "app.file-storage")
@Validated
@Getter
@Setter
public class FileManagerProperties {

    private static final long BYTES_PER_MEBIBYTE = 1024L * 1024L;

    @NotBlank
    private String uploadDir;

    @NotBlank
    private String projectRootDir = ".";

    @Min(1)
    @Max(100)
    private int maxFileSizeMb = 10;

    @NotEmpty
    private List<String> allowedMimeTypes;

    public long getMaxFileSizeBytes() {
        return Math.multiplyExact(maxFileSizeMb, BYTES_PER_MEBIBYTE);
    }
}
