package com.example.ragollama.integrations.scheduler;

import com.example.ragollama.crawler.confluence.ConfluenceCrawlerService;
import com.example.ragollama.integrations.domain.IntegrationConfig;
import com.example.ragollama.integrations.domain.IntegrationRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.integrations.scheduler.enabled", havingValue = "true", matchIfMissing = true)
public class IntegrationSyncScheduler {

    private final IntegrationRepository integrationRepository;
    private final ConfluenceCrawlerService confluenceCrawlerService;
    private final ObjectMapper objectMapper;

    /**
     * Запускается каждую минуту для проверки интеграций, готовых к запуску.
     */
    @Scheduled(fixedDelay = 60000)
    public void scheduleIntegrations() {
        integrationRepository.findAll()
                .filter(IntegrationConfig::isActive)
                .filter(this::isDueForExecution)
                .flatMap(this::triggerIntegration)
                .subscribe(
                        success -> {}, // Успешный запуск логируется внутри сервисов
                        error -> log.error("Ошибка в планировщике интеграций", error)
                );
    }

    private boolean isDueForExecution(IntegrationConfig config) {
        if (config.getSyncFrequency() == null || "Вручную".equalsIgnoreCase(config.getSyncFrequency())) {
            return false;
        }

        OffsetDateTime lastRun = config.getUpdatedAt(); // Или добавить поле last_sync_at
        // Для простоты используем updatedAt как маркер последнего запуска. 
        // В продакшене лучше иметь отдельное поле lastSyncAttemptAt.

        try {
            // Если cron, парсим и проверяем
            CronExpression cron = CronExpression.parse(config.getSyncFrequency());
            OffsetDateTime nextRun = cron.next(lastRun);
            return nextRun != null && nextRun.isBefore(OffsetDateTime.now());
        } catch (IllegalArgumentException e) {
            // Если это не крон, а алиас (как в нашем UI "Ежедневно")
            return checkAliasFrequency(config.getSyncFrequency(), lastRun);
        }
    }

    private boolean checkAliasFrequency(String frequency, OffsetDateTime lastRun) {
        OffsetDateTime now = OffsetDateTime.now();
        return switch (frequency) {
            case "Ежечасно" -> lastRun.plusHours(1).isBefore(now);
            case "Ежедневно" -> lastRun.plusDays(1).isBefore(now);
            case "Еженедельно" -> lastRun.plusWeeks(1).isBefore(now);
            default -> false; // Неизвестный формат
        };
    }

    private Mono<Boolean> triggerIntegration(IntegrationConfig config) {
        log.info("Планировщик: запуск интеграции '{}' ({})", config.getName(), config.getType());

        if (config.getType() == IntegrationConfig.IntegrationType.CONFLUENCE) {
            return triggerConfluence(config);
        }

        // Тут можно добавить GITHUB, JIRA и т.д.
        return Mono.just(false);
    }

    private Mono<Boolean> triggerConfluence(IntegrationConfig config) {
        try {
            // Извлекаем spaceKey из customParams JSON
            String json = config.getCustomParams() != null ? config.getCustomParams().asString() : "{}";
            Map params = objectMapper.readValue(json, Map.class);
            String spaceKey = (String) params.get("spaceKey");
            String category = "docs"; // Можно также вынести в настройки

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
}
