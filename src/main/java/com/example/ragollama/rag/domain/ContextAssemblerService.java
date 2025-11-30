package com.example.ragollama.rag.domain;

import com.example.ragollama.rag.strategy.ContextArrangementStrategy;
import com.example.ragollama.shared.config.properties.AppProperties;
import com.example.ragollama.shared.tokenization.TokenizationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.ArrayList;
import java.util.List;

/**
 * Сервис для интеллектуальной сборки контекста для RAG-промпта.
 * <p>Этот сервис решает две ключевые задачи:
 * <ol>
 *   <li>Применяет выбранную {@link ContextArrangementStrategy} для оптимального
 *   расположения документов.</li>
 *   <li>Управляет контекстным окном, отбирая столько документов из
 *   упорядоченного списка, сколько помещается в заданный лимит токенов.</li>
 * </ol>
 */
@Service
@Slf4j
public class ContextAssemblerService {

    private final TokenizationService tokenizationService;
    private final ContextArrangementStrategy arrangementStrategy;
    private final int maxContextTokens;

    /**
     * Минимальное количество токенов, которое имеет смысл добавлять при отсечении.
     */
    private static final int MIN_TRUNCATION_TOKENS = 20;

    /**
     * Приблизительная оценка токенов на "обвязку" XML-подобного формата в промпте (например, <doc id="...">...</doc>).
     */
    private static final int PER_DOCUMENT_OVERHEAD_TOKENS = 20;

    /**
     * Конструктор для внедрения зависимостей.
     *
     * @param tokenizationService Сервис для работы с токенами.
     * @param arrangementStrategy Активная стратегия для упорядочивания документов.
     * @param appProperties       Типобезопасная конфигурация приложения.
     */
    public ContextAssemblerService(
            TokenizationService tokenizationService,
            ContextArrangementStrategy arrangementStrategy,
            AppProperties appProperties) {
        this.tokenizationService = tokenizationService;
        this.arrangementStrategy = arrangementStrategy;
        this.maxContextTokens = appProperties.context().maxTokens();
        log.info("ContextAssemblerService инициализирован с лимитом в {} токенов.", maxContextTokens);
    }

    /**
     * Асинхронно собирает список документов для контекста, не превышая лимит токенов.
     * Операция выполняется на {@link Schedulers#boundedElastic()} во избежание блокировки event loop.
     *
     * @param documents Список документов, извлеченных из векторного хранилища.
     * @return {@link Mono} с отфильтрованным и потенциально усеченным списком документов.
     */
    public Mono<List<Document>> assembleContext(List<Document> documents) {
        return Mono.fromCallable(() -> executeAssembly(documents))
                .subscribeOn(Schedulers.boundedElastic());
    }

    /**
     * Внутренняя логика сборки (CPU-bound).
     */
    private List<Document> executeAssembly(List<Document> documents) {
        if (documents == null || documents.isEmpty()) {
            return List.of();
        }

        List<Document> arrangedDocs = arrangementStrategy.arrange(documents);
        List<Document> contextDocuments = new ArrayList<>();
        int currentTokenCount = 0;

        for (Document doc : arrangedDocs) {
            // Используем полный текст родительского чанка для сборки контекста, если он есть
            String textToUse = (String) doc.getMetadata().getOrDefault("parentChunkText", doc.getText());
            int documentTokens = tokenizationService.countTokens(textToUse);
            int requiredTokens = documentTokens + PER_DOCUMENT_OVERHEAD_TOKENS;

            if (currentTokenCount + requiredTokens <= maxContextTokens) {
                contextDocuments.add(doc);
                currentTokenCount += requiredTokens;
            } else {
                // Пытаемся добавить усеченную версию последнего документа, чтобы максимально заполнить окно
                int remainingTokens = maxContextTokens - currentTokenCount - PER_DOCUMENT_OVERHEAD_TOKENS;
                if (remainingTokens >= MIN_TRUNCATION_TOKENS) {
                    String truncatedText = tokenizationService.truncate(textToUse, remainingTokens);
                    // Создаем новый документ с усеченным текстом, сохраняя метаданные
                    Document truncatedDoc = new Document(truncatedText, doc.getMetadata());
                    contextDocuments.add(truncatedDoc);
                    log.debug("Последний документ (ID: {}) был усечен до {} токенов для экономии места.",
                            doc.getId(), remainingTokens);
                }
                log.info("Достигнут лимит контекста ({} токенов). Включено {} из {} документов.",
                        maxContextTokens, contextDocuments.size(), arrangedDocs.size());
                break;
            }
        }

        if (contextDocuments.size() == arrangedDocs.size()) {
            log.debug("Все {} документов успешно поместились в контекстное окно.", contextDocuments.size());
        }

        return contextDocuments;
    }
}
