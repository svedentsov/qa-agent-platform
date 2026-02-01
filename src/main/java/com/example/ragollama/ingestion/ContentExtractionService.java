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

@Slf4j
@Service
public class ContentExtractionService {

    private final Tika tika = new Tika();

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
            tika.setMaxStringLength(10 * 1024 * 1024);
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

    private String normalizeText(String text) {
        if (text == null) return "";
        return text.replaceAll("[ \\t\\u00A0]+", " ")
                .replaceAll("(\\r?\\n){3,}", "\n\n")
                .trim();
    }
}
