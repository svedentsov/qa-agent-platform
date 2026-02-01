package com.example.ragollama.rag.strategy;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

@Slf4j
@Component
@ConditionalOnProperty(name = "app.rag.arrangement-strategy", havingValue = "recency")
public class RecencyBiasArrangementStrategy implements ContextArrangementStrategy {

    public static final String TIMESTAMP_METADATA_KEY = "timestamp";

    public RecencyBiasArrangementStrategy() {
        log.info("Активирована стратегия компоновки контекста: RecencyBiasArrangementStrategy");
    }

    @Override
    public List<Document> arrange(List<Document> documents) {
        if (documents == null || documents.isEmpty()) {
            return List.of();
        }

        List<Document> sortedDocs = documents.stream()
                .sorted(Comparator.comparing(this::extractTimestamp, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        log.debug("Документы пересортированы с учетом новизны. Исходный размер: {}, итоговый: {}.",
                documents.size(), sortedDocs.size());
        return sortedDocs;
    }

    private OffsetDateTime extractTimestamp(Document doc) {
        try {
            return Objects.toString(doc.getMetadata().get(TIMESTAMP_METADATA_KEY), null)
                    .transform(timestampStr -> timestampStr != null ? OffsetDateTime.parse(timestampStr) : null);
        } catch (DateTimeParseException e) {
            log.warn("Не удалось распарсить timestamp для документа ID '{}'. Документ будет иметь низкий приоритет.", doc.getId());
            return null;
        }
    }
}
