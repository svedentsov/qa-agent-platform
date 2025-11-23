package com.example.ragollama.rag.cache;

import com.example.ragollama.rag.domain.model.RagAnswer;
import com.example.ragollama.shared.config.properties.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.List;

/**
 * Сервис-фасад для работы с семантическим кешем.
 * Инкапсулирует логику эмбеддинга запросов и взаимодействия с репозиторием.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SemanticCacheService {

    private final SemanticCacheRepository repository;
    private final EmbeddingModel embeddingModel;
    private final AppProperties appProperties;

    /**
     * Пытается найти ответ в кеше по семантической схожести.
     *
     * @param query Запрос пользователя.
     * @return Mono с {@link RagAnswer}, если найдено совпадение, иначе пустой Mono.
     */
    public Mono<RagAnswer> findCachedAnswer(String query) {
        if (!appProperties.rag().cache().enabled()) {
            return Mono.empty();
        }

        return Mono.fromCallable(() -> embeddingModel.embed(query))
                .subscribeOn(Schedulers.boundedElastic()) // Эмбеддинг - блокирующая операция
                .flatMap(embedding ->
                        repository.findSimilar(embedding, appProperties.rag().cache().similarityThreshold())
                                .flatMap(entry -> {
                                    log.info("Семантический КЕШ: Попадание! (Query: '{}')", query);
                                    return repository.updateHit(entry.getId())
                                            .thenReturn(new RagAnswer(
                                                    entry.getAnswerText(),
                                                    entry.getSourceCitations(),
                                                    List.of(), // История формирования пуста, так как это кеш
                                                    "Cached Response (Similarity check passed)"
                                            ));
                                })
                );
    }

    /**
     * Сохраняет ответ в семантический кеш.
     *
     * @param query  Запрос пользователя.
     * @param answer Сгенерированный ответ.
     * @return Mono<Void>.
     */
    public Mono<Void> cacheResponse(String query, RagAnswer answer) {
        if (!appProperties.rag().cache().enabled()) {
            return Mono.empty();
        }
        // Не кешируем пустые ответы или ошибки
        if (answer.answer() == null || answer.answer().isBlank()) {
            return Mono.empty();
        }

        return Mono.fromCallable(() -> embeddingModel.embed(query))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(embedding ->
                        repository.save(query, embedding, answer.answer(), answer.sourceCitations())
                )
                .doOnSuccess(v -> log.debug("Ответ для запроса '{}' сохранен в семантический кеш.", query))
                .onErrorResume(e -> {
                    log.warn("Не удалось сохранить ответ в семантический кеш", e);
                    return Mono.empty(); // Ошибка кеширования не должна ломать основной поток
                });
    }
}
