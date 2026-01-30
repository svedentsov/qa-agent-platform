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

    private static final DateTimeFormatter CQL_DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private final Map<String, AtomicBoolean> spaceLocks = new ConcurrentHashMap<>();

    public Mono<Boolean> crawlSpaceAsync(String spaceKey, String category, UUID integrationId) {
        return Mono.fromCallable(() -> {
            AtomicBoolean lock = spaceLocks.computeIfAbsent(spaceKey, k -> new AtomicBoolean(false));
            return lock.compareAndSet(false, true);
        }).flatMap(acquired -> {
            if (!acquired) {
                log.warn("Crawling for space '{}' is already in progress.", spaceKey);
                return Mono.just(false);
            }

            Mono<IntegrationConfig> configMono = (integrationId != null)
                    ? integrationRepository.findById(integrationId)
                    : integrationRepository.findByType(IntegrationConfig.IntegrationType.CONFLUENCE)
                    .filter(IntegrationConfig::isActive)
                    .next();

            configMono
                    .switchIfEmpty(Mono.error(new ResourceNotFoundException("Active Confluence integration not found")))
                    .flatMap(config -> executeSmartCrawling(config, spaceKey, category))
                    .subscribeOn(Schedulers.boundedElastic())
                    .doFinally(sig -> spaceLocks.get(spaceKey).set(false))
                    .subscribe(null, err -> log.error("Error crawling space {}: {}", spaceKey, err.getMessage()));

            return Mono.just(true);
        });
    }

    private Mono<Void> executeSmartCrawling(IntegrationConfig config, String spaceKey, String category) {
        String decryptedToken = encryptionService.decrypt(config.getEncryptedToken());
        String baseUrl = config.getBaseUrl();
        String lastSyncDateStr = extractLastSyncDate(config);
        String cql = buildCql(spaceKey, lastSyncDateStr);
        String newSyncTime = OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);

        return confluenceApiClient.searchPages(baseUrl, config.getUsername(), decryptedToken, cql)
                .flatMap(page -> ingestPage(page, baseUrl, category, spaceKey)
                        .onErrorResume(e -> Mono.empty()))
                .then(Mono.defer(() -> cleanupDeletedPages(config, spaceKey, decryptedToken)))
                .then(updateLastSyncDate(config, newSyncTime));
    }

    private String buildCql(String spaceKey, String lastSyncDateStr) {
        if (lastSyncDateStr != null && !lastSyncDateStr.isBlank()) {
            try {
                String cqlDate = OffsetDateTime.parse(lastSyncDateStr, DateTimeFormatter.ISO_OFFSET_DATE_TIME)
                        .format(CQL_DATE_FORMATTER);
                return String.format("space = \"%s\" AND type = \"page\" AND lastModified > \"%s\"", spaceKey, cqlDate);
            } catch (Exception e) {
                log.warn("Invalid sync date: {}", lastSyncDateStr);
            }
        }
        return String.format("space = \"%s\" AND type = \"page\"", spaceKey);
    }

    private Mono<Void> ingestPage(ConfluencePageDto page, String baseUrl, String category, String spaceKey) {
        if (page.body() == null || page.body().storage() == null) return Mono.empty();

        String markdownContent = markdownConverter.convert(page.body().storage().value());
        String breadcrumbs = page.ancestors() == null ? "" : page.ancestors().stream()
                .map(ConfluencePageDto.Ancestor::title)
                .collect(Collectors.joining(" > "));

        String enrichedText = String.format("Source: Confluence | Space: %s\nPath: %s\nTitle: %s\n\n%s",
                spaceKey, breadcrumbs, page.title(), markdownContent);

        Map<String, Object> metadata = new HashMap<>();
        metadata.put("doc_type", "confluence_page");
        metadata.put("doc_category", category);
        metadata.put("space_key", spaceKey);
        metadata.put("url", baseUrl + (page.links() != null ? page.links().webui() : ""));
        metadata.put("title", page.title());

        return indexingPipelineService.process(new IndexingRequest("confluence::" + page.id(), page.title(), enrichedText, metadata));
    }

    private Mono<Void> cleanupDeletedPages(IntegrationConfig config, String spaceKey, String decryptedToken) {
        Mono<Set<String>> remoteIdsMono = confluenceApiClient
                .getAllPageIds(config.getBaseUrl(), config.getUsername(), decryptedToken, spaceKey)
                .map(id -> "confluence::" + id)
                .collect(Collectors.toSet());

        Mono<List<String>> storedIdsMono = indexingPipelineService.findDocumentIdsByMetadata("space_key", spaceKey);

        return Mono.zip(remoteIdsMono, storedIdsMono)
                .flatMap(tuple -> {
                    List<String> toDelete = tuple.getT2().stream()
                            .filter(id -> !tuple.getT1().contains(id))
                            .collect(Collectors.toList());
                    return toDelete.isEmpty() ? Mono.empty() : indexingPipelineService.delete(toDelete).then();
                });
    }

    private String extractLastSyncDate(IntegrationConfig config) {
        if (config.getCustomParams() == null) return null;
        try {
            Map<String, Object> params = objectMapper.readValue(config.getCustomParams().asString(), new TypeReference<>() {});
            return (String) params.get("lastSyncDate");
        } catch (Exception e) {
            return null;
        }
    }

    private Mono<Void> updateLastSyncDate(IntegrationConfig config, String newDate) {
        return Mono.fromCallable(() -> {
            Map<String, Object> params = objectMapper.readValue(config.getCustomParams() != null ? config.getCustomParams().asString() : "{}", new TypeReference<>() {});
            params.put("lastSyncDate", newDate);
            config.setCustomParams(Json.of(objectMapper.writeValueAsString(params)));
            config.setUpdatedAt(OffsetDateTime.now());
            return config;
        }).flatMap(integrationRepository::save).then();
    }
}
