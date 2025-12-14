package com.example.ragollama.crawler.confluence;

import com.example.ragollama.crawler.confluence.tool.ConfluenceApiClient;
import com.example.ragollama.crawler.confluence.tool.ConfluenceToMarkdownConverter;
import com.example.ragollama.crawler.confluence.tool.dto.ConfluencePageDto;
import com.example.ragollama.indexing.IndexingPipelineService;
import com.example.ragollama.indexing.IndexingRequest;
import com.example.ragollama.integrations.domain.IntegrationConfig;
import com.example.ragollama.integrations.domain.IntegrationRepository;
import com.example.ragollama.shared.exception.ResourceNotFoundException;
import com.example.ragollama.shared.security.EncryptionService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * Оркестратор процесса краулинга Confluence.
 * Управляет инкрементальной синхронизацией, блокировками пространств,
 * обработкой контента и очисткой удаленных страниц.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConfluenceCrawlerService {

    private final ConfluenceApiClient confluenceApiClient;
    private final IndexingPipelineService indexingPipelineService;
    private final IntegrationRepository integrationRepository;
    private final EncryptionService encryptionService;
    private final ConfluenceToMarkdownConverter markdownConverter;
    private final ObjectMapper objectMapper;

    // Формат даты, который понимает CQL (без T и таймзоны)
    private static final DateTimeFormatter CQL_DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    // Блокировка по ключу пространства, чтобы избежать двойного запуска
    private final Map<String, AtomicBoolean> spaceLocks = new ConcurrentHashMap<>();

    /**
     * Запускает асинхронный процесс синхронизации для указанного пространства.
     *
     * @param spaceKey      Ключ пространства (например, "DS").
     * @param category      Категория документа (например, "docs").
     * @param integrationId ID интеграции в БД. Если null, ищется первая активная.
     * @return Mono<Boolean>: true, если задача запущена; false, если уже выполняется.
     */
    public Mono<Boolean> crawlSpaceAsync(String spaceKey, String category, UUID integrationId) {
        return Mono.fromCallable(() -> {
            AtomicBoolean lock = spaceLocks.computeIfAbsent(spaceKey, k -> new AtomicBoolean(false));
            return lock.compareAndSet(false, true);
        }).flatMap(acquired -> {
            if (!acquired) {
                log.warn("Краулинг для пространства '{}' уже выполняется. Запрос проигнорирован.", spaceKey);
                return Mono.just(false);
            }

            // Ищем конфиг интеграции
            Mono<IntegrationConfig> configMono;
            if (integrationId != null) {
                configMono = integrationRepository.findById(integrationId);
            } else {
                configMono = integrationRepository.findByType(IntegrationConfig.IntegrationType.CONFLUENCE)
                        .filter(IntegrationConfig::isActive)
                        .next();
            }

            configMono
                    .switchIfEmpty(Mono.error(new ResourceNotFoundException("Активная интеграция Confluence не найдена")))
                    .flatMap(config -> executeSmartCrawling(config, spaceKey, category))
                    .subscribeOn(Schedulers.boundedElastic()) // Выносим долгий процесс в отдельный пул
                    .doFinally(sig -> {
                        spaceLocks.get(spaceKey).set(false);
                        log.info("Блокировка для пространства '{}' снята.", spaceKey);
                    })
                    .subscribe(
                            null, // Успешное завершение логируется внутри методов
                            err -> log.error("Критическая ошибка при краулинге Confluence (Space: {}): {}", spaceKey, err.getMessage(), err)
                    );

            return Mono.just(true); // Сообщаем контроллеру, что процесс запущен
        });
    }

    /**
     * Основная логика: определение типа синка (Full/Delta), загрузка, обработка и очистка.
     */
    private Mono<Void> executeSmartCrawling(IntegrationConfig config, String spaceKey, String category) {
        String decryptedToken = encryptionService.decrypt(config.getEncryptedToken());
        String baseUrl = config.getBaseUrl();
        String username = config.getUsername();

        // 1. Определение CQL запроса (Инкрементальность)
        String lastSyncDateStr = extractLastSyncDate(config);
        String cql;

        if (lastSyncDateStr != null && !lastSyncDateStr.isBlank()) {
            try {
                // Парсим ISO дату из БД
                OffsetDateTime lastSyncDate = OffsetDateTime.parse(lastSyncDateStr, DateTimeFormatter.ISO_OFFSET_DATE_TIME);
                // Форматируем в простой вид для CQL
                String cqlDate = lastSyncDate.format(CQL_DATE_FORMATTER);

                log.info("Инкрементальная синхронизация Confluence Space '{}' с даты {} (CQL date: {})", spaceKey, lastSyncDateStr, cqlDate);

                // ВАЖНО: Дату берем в кавычки. Ищем страницы ИЗМЕНЕННЫЕ после последнего синка.
                cql = String.format("space = \"%s\" AND type = \"page\" AND lastModified > \"%s\"", spaceKey, cqlDate);
            } catch (Exception e) {
                log.warn("Ошибка парсинга даты последней синхронизации '{}'. Будет выполнена полная синхронизация.", lastSyncDateStr);
                cql = String.format("space = \"%s\" AND type = \"page\"", spaceKey);
            }
        } else {
            log.info("Полная синхронизация Confluence Space '{}'", spaceKey);
            cql = String.format("space = \"%s\" AND type = \"page\"", spaceKey);
        }

        // Запоминаем время начала процесса (в ISO для БД)
        String newSyncTime = OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);

        // 2. Загрузка и индексация страниц
        return confluenceApiClient.searchPages(baseUrl, username, decryptedToken, cql)
                .flatMap(page ->
                        // ИЗОЛЯЦИЯ ОШИБОК: Если одна страница падает (например, слишком большая), процесс не останавливается
                        ingestPage(page, baseUrl, category, spaceKey)
                                .onErrorResume(e -> {
                                    log.error("Ошибка при обработке страницы '{}' (ID: {}). Страница пропущена.", page.title(), page.id(), e);
                                    return Mono.empty();
                                })
                )
                // 3. Запуск Garbage Collection (очистка удаленных страниц)
                .then(Mono.defer(() -> cleanupDeletedPages(config, spaceKey, decryptedToken)))
                // 4. Обновление даты синхронизации в БД
                .then(updateLastSyncDate(config, newSyncTime))
                .doOnSuccess(v -> log.info("Синхронизация пространства {} полностью завершена.", spaceKey));
    }

    /**
     * Обработка одной страницы: конвертация, обогащение контекстом и отправка в пайплайн.
     */
    private Mono<Void> ingestPage(ConfluencePageDto page, String baseUrl, String category, String spaceKey) {
        if (page.body() == null || page.body().storage() == null || page.body().storage().value() == null) {
            return Mono.empty();
        }

        // 1. Конвертация XHTML в Markdown
        String markdownContent = markdownConverter.convert(page.body().storage().value());

        // 2. Построение хлебных крошек (Иерархия)
        String breadcrumbs = "";
        if (page.ancestors() != null) {
            breadcrumbs = page.ancestors().stream()
                    .map(ConfluencePageDto.Ancestor::title)
                    .collect(Collectors.joining(" > "));
        }

        // 3. Обогащение текста для LLM (добавляем контекст в начало)
        String enrichedText = String.format(
                "Source: Confluence | Space: %s\nPath: %s\nTitle: %s\n\n%s",
                spaceKey, breadcrumbs, page.title(), markdownContent
        );

        String fullWebUrl = baseUrl + (page.links() != null ? page.links().webui() : "");
        // Формат ID документа в векторной базе: "confluence::<pageId>"
        String docId = "confluence::" + page.id();

        // 4. Сборка метаданных
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("doc_type", "confluence_page");
        metadata.put("doc_category", category);
        metadata.put("source_id", page.id());
        metadata.put("space_key", spaceKey);
        metadata.put("url", fullWebUrl);
        metadata.put("title", page.title());
        metadata.put("breadcrumbs", breadcrumbs);

        if (page.version() != null) {
            metadata.put("last_modified", page.version().when());
            metadata.put("version", page.version().number());
        }

        IndexingRequest request = new IndexingRequest(
                docId,
                "Confluence: " + page.title(),
                enrichedText,
                metadata
        );

        return indexingPipelineService.process(request);
    }

    /**
     * Garbage Collection: Удаление страниц из индекса, которые были удалены в Confluence.
     */
    private Mono<Void> cleanupDeletedPages(IntegrationConfig config, String spaceKey, String decryptedToken) {
        log.info("Запуск очистки удаленных страниц (Garbage Collection) для пространства '{}'", spaceKey);

        // 1. Получаем все актуальные ID страниц из Confluence (легковесный запрос, только ID)
        Mono<Set<String>> remoteIdsMono = confluenceApiClient
                .getAllPageIds(config.getBaseUrl(), config.getUsername(), decryptedToken, spaceKey)
                .map(id -> "confluence::" + id) // Приводим к формату ID в БД
                .collect(Collectors.toSet());

        // 2. Получаем все ID, хранящиеся у нас в базе для этого space_key
        Mono<List<String>> storedIdsMono = indexingPipelineService.findDocumentIdsByMetadata("space_key", spaceKey);

        return Mono.zip(remoteIdsMono, storedIdsMono)
                .flatMap(tuple -> {
                    var remoteIds = tuple.getT1();
                    var storedIds = tuple.getT2();

                    // 3. Вычисляем разницу: Stored - Remote = Deleted
                    List<String> toDelete = storedIds.stream()
                            .filter(id -> !remoteIds.contains(id))
                            .collect(Collectors.toList());

                    if (toDelete.isEmpty()) {
                        log.info("Удаленных страниц не найдено.");
                        return Mono.empty();
                    }

                    log.warn("Обнаружено {} удаленных страниц в Confluence. Удаление из индекса...", toDelete.size());

                    // 4. Удаляем из Vector Store и БД
                    return indexingPipelineService.delete(toDelete)
                            .doOnSuccess(count -> log.info("Успешно удалено {} чанков устаревших страниц.", count))
                            .then();
                })
                .onErrorResume(e -> {
                    log.error("Ошибка при очистке удаленных страниц. Этот шаг пропущен.", e);
                    return Mono.empty();
                });
    }

    // --- Утилиты для работы с JSON-параметрами ---

    private String extractLastSyncDate(IntegrationConfig config) {
        if (config.getCustomParams() == null) return null;
        try {
            String jsonStr = config.getCustomParams().asString();
            Map<String, Object> params = objectMapper.readValue(jsonStr, new TypeReference<>() {});
            return (String) params.get("lastSyncDate");
        } catch (Exception e) {
            log.warn("Не удалось извлечь lastSyncDate из customParams: {}", e.getMessage());
            return null;
        }
    }

    private Mono<Void> updateLastSyncDate(IntegrationConfig config, String newDate) {
        return Mono.fromCallable(() -> {
            String jsonStr = config.getCustomParams() != null ? config.getCustomParams().asString() : "{}";
            Map<String, Object> params = objectMapper.readValue(jsonStr, new TypeReference<>() {});
            params.put("lastSyncDate", newDate);

            // Обновляем JSON и дату обновления записи
            config.setCustomParams(Json.of(objectMapper.writeValueAsString(params)));
            config.setUpdatedAt(OffsetDateTime.now());
            return config;
        }).flatMap(integrationRepository::save).then();
    }
}
