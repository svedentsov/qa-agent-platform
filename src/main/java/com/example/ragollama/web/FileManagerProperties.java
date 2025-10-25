package com.example.ragollama.web;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

/**
 * Типобезопасная конфигурация для файлового менеджера и связанных с файлами операций.
 * Этот класс является "чистым" DTO. Его регистрация как Spring-бина
 * управляется централизованно через @EnableConfigurationProperties.
 */
@ConfigurationProperties(prefix = "app.file-storage")
@Validated
@Getter
@Setter
public class FileManagerProperties {

    /**
     * Корневая директория для загрузки пользовательских файлов.
     */
    @NotBlank
    private String uploadDir;

    /**
     * Корневая директория, в рамках которой разрешены операции
     * агента FileSystemAgent. По умолчанию - корень проекта.
     */
    @NotBlank
    private String projectRootDir = ".";

    /**
     * Максимальный размер загружаемого файла в мегабайтах.
     */
    @Min(1)
    @Max(100)
    private int maxFileSizeMb = 10;

    /**
     * Список разрешенных MIME-типов для загрузки.
     */
    @NotEmpty
    private List<String> allowedMimeTypes;
}
