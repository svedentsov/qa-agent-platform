package com.svedentsov.qa.integrations.scheduler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceipt;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceiptWriter;
import com.svedentsov.qa.crawler.confluence.ConfluenceCrawlerService;
import com.svedentsov.qa.integrations.domain.IntegrationConfig;
import com.svedentsov.qa.integrations.domain.IntegrationRepository;
import com.svedentsov.qa.integrations.service.IntegrationCanonicalAuditProducer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.integrations.scheduler.enabled", havingValue = "true", matchIfMissing = false)
public class IntegrationSyncScheduler {

    private final IntegrationRepository integrationRepository;
    private final ConfluenceCrawlerService confluenceCrawlerService;
    private final ObjectMapper objectMapper;
    private IntegrationCanonicalAuditProducer canonicalAuditProducer =
            IntegrationCanonicalAuditProducer.noop();
    private AuditRuntimeSourceReceiptWriter runtimeReceipts =
            AuditRuntimeSourceReceiptWriter.failClosedUnconfigured();

    @Autowired(required = false)
    void configureCanonicalAuditProducer(IntegrationCanonicalAuditProducer canonicalAuditProducer) {
        this.canonicalAuditProducer = canonicalAuditProducer == null
                ? IntegrationCanonicalAuditProducer.noop()
                : canonicalAuditProducer;
    }

    @Autowired(required = false)
    void configureRuntimeSourceReceipts(AuditRuntimeSourceReceiptWriter runtimeReceipts) {
        this.runtimeReceipts = runtimeReceipts == null
                ? AuditRuntimeSourceReceiptWriter.failClosedUnconfigured()
                : runtimeReceipts;
    }

    @Scheduled(fixedDelay = 60000)
    public Mono<Void> scheduleIntegrations() {
        return integrationRepository.findAll()
                .filter(IntegrationConfig::isActive)
                .filter(this::isDueForExecution)
                .flatMap(this::triggerIntegration)
                .doOnError(error -> log.error("Ошибка в планировщике интеграций", error))
                .then();
    }

    private boolean isDueForExecution(IntegrationConfig config) {
        if (config.getSyncFrequency() == null || "Вручную".equalsIgnoreCase(config.getSyncFrequency())) {
            return false;
        }
        OffsetDateTime lastRun = config.getUpdatedAt();
        try {
            CronExpression cron = CronExpression.parse(config.getSyncFrequency());
            OffsetDateTime nextRun = cron.next(lastRun);
            return nextRun != null && nextRun.isBefore(OffsetDateTime.now());
        } catch (IllegalArgumentException e) {
            return checkAliasFrequency(config.getSyncFrequency(), lastRun);
        }
    }

    private boolean checkAliasFrequency(String frequency, OffsetDateTime lastRun) {
        OffsetDateTime now = OffsetDateTime.now();
        return switch (frequency) {
            case "Ежечасно" -> lastRun.plusHours(1).isBefore(now);
            case "Ежедневно" -> lastRun.plusDays(1).isBefore(now);
            case "Еженедельно" -> lastRun.plusWeeks(1).isBefore(now);
            default -> false;
        };
    }

    private Mono<Boolean> triggerIntegration(IntegrationConfig config) {
        log.info("Планировщик: запуск интеграции '{}' ({})", config.getName(), config.getType());
        if (config.getType() == IntegrationConfig.IntegrationType.CONFLUENCE) {
            UUID attemptId = UUID.randomUUID();
            return triggerConfluence(config)
                    .onErrorResume(error -> deliveryFailed(
                                    attemptId, config, error.getClass().getSimpleName())
                            .then(Mono.error(error)))
                    .flatMap(success -> (success
                                    ? deliveryCompleted(attemptId, config)
                                    : deliveryFailed(attemptId, config, "DELIVERY_NOT_STARTED"))
                            .thenReturn(success));
        }
        return Mono.just(false);
    }

    private Mono<Boolean> triggerConfluence(IntegrationConfig config) {
        try {
            String json = config.getCustomParams() != null ? config.getCustomParams().asString() : "{}";
            Map params = objectMapper.readValue(json, Map.class);
            String spaceKey = (String) params.get("spaceKey");
            String category = "docs";
            if (spaceKey == null || spaceKey.isBlank()) {
                log.warn("Интеграция {} пропущена: не задан Space Key", config.getName());
                return Mono.just(false);
            }
            return confluenceCrawlerService.crawlSpaceAsync(spaceKey, category, config.getId());
        } catch (Exception e) {
            log.error("Ошибка парсинга параметров для интеграции {}", config.getId(), e);
            return Mono.just(false);
        }
    }

    private Mono<Void> deliveryCompleted(UUID attemptId, IntegrationConfig config) {
        Instant occurredAt = Instant.now();
        return deliveryReceipt(attemptId, occurredAt, "integration.delivery.completed")
                .then(canonicalAuditProducer.deliveryCompleted(
                        attemptId, occurredAt, config.getId(), config.getType().name()
                ));
    }

    private Mono<Void> deliveryFailed(
            UUID attemptId,
            IntegrationConfig config,
            String failureCode
    ) {
        Instant occurredAt = Instant.now();
        return deliveryReceipt(attemptId, occurredAt, "integration.delivery.failed")
                .then(canonicalAuditProducer.deliveryFailed(
                        attemptId,
                        occurredAt,
                        config.getId(),
                        config.getType().name(),
                        failureCode
                ));
    }

    private Mono<Void> deliveryReceipt(UUID attemptId, Instant occurredAt, String eventType) {
        return runtimeReceipts.register(new AuditRuntimeSourceReceipt(
                "integration-boundary",
                eventType,
                occurredAt,
                "integration",
                "integration_delivery_attempt",
                attemptId.toString(),
                0
        ));
    }
}
