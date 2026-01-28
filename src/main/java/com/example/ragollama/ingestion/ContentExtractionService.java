package com.example.ragollama.ingestion;

import com.example.ragollama.shared.exception.ProcessingException;
import lombok.extern.slf4j.Slf4j;
import org.apache.tika.Tika;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Сервис для извлечения текстового содержимого из файлов различных форматов.
 * Использует Apache Tika для обработки бинарных форматов (PDF, DOCX).
 */
@Slf4j
@Service
public class ContentExtractionService {

    private final Tika tika = new Tika();

    /**
     * Извлекает текст из файла по указанному пути.
     */
    public String extractContent(Path path, String mimeType) {
        log.debug("Извлечение контента из файла: {}, тип: {}", path, mimeType);

        String content;
        if (isPlainText(mimeType)) {
            try {
                content = Files.readString(path, StandardCharsets.UTF_8);
            } catch (IOException e) {
                log.warn("Не удалось прочитать {} как простой текст, пробую Tika...", path);
                content = parseWithTika(path);
            }
        } else {
            content = parseWithTika(path);
        }

        return normalizeText(content);
    }

    private String parseWithTika(Path path) {
        try (InputStream stream = Files.newInputStream(path)) {
            // Увеличиваем лимит символов (по умолчанию Tika может обрезать большие файлы)
            tika.setMaxStringLength(10 * 1024 * 1024); // 10 MB
            return tika.parseToString(stream);
        } catch (Exception e) {
            log.error("Ошибка при извлечении текста из файла: {}", path, e);
            throw new ProcessingException("Не удалось извлечь текст из файла " + path.getFileName(), e);
        }
    }

    private boolean isPlainText(String mimeType) {
        if (mimeType == null) return false;
        return mimeType.startsWith("text/") ||
                mimeType.contains("json") ||
                mimeType.contains("xml") ||
                mimeType.contains("javascript") ||
                mimeType.contains("x-java-source") ||
                mimeType.contains("yaml");
    }

    /**
     * Нормализует текст: убирает множественные пробелы и пустые строки,
     * которые часто возникают при парсинге PDF.
     */
    private String normalizeText(String text) {
        if (text == null) return "";
        // Заменяем множественные пробелы на один
        // Заменяем множественные переносы строк (более 2) на два (абзац)
        return text.replaceAll("[ \\t\\u00A0]+", " ")
                .replaceAll("(\\r?\\n){3,}", "\n\n")
                .trim();
    }
}
