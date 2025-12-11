package com.example.ragollama.integrations.service;

import com.example.ragollama.agent.config.CiProperties;
import com.example.ragollama.agent.config.GitProperties;
import com.example.ragollama.agent.config.JiraProperties;
import com.example.ragollama.crawler.confluence.ConfluenceProperties;
import com.example.ragollama.integrations.domain.IntegrationConfig;
import com.example.ragollama.integrations.domain.IntegrationRepository;
import com.example.ragollama.shared.config.properties.AccessibilityScannerProperties;
import com.example.ragollama.shared.security.EncryptionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * Сервис, который при старте приложения проверяет наличие интеграций в БД.
 * Если база пуста, он мигрирует настройки из application.yml в базу данных,
 * чтобы их можно было редактировать через UI.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IntegrationMigrationService {

    private final IntegrationRepository repository;
    private final EncryptionService encryptionService;

    // Иньектим существующие properties бины
    private final JiraProperties jiraProperties;
    private final ConfluenceProperties confluenceProperties;
    private final GitProperties gitProperties;
    private final CiProperties ciProperties;
    private final AccessibilityScannerProperties accessibilityProperties;

    @EventListener(ApplicationReadyEvent.class)
    public void migrateConfigsToDatabase() {
        repository.count()
                .filter(count -> count == 0) // Запускаем только если таблица пуста
                .doOnNext(c -> log.info("Таблица интеграций пуста. Начинаю миграцию настроек из application.yml..."))
                .flatMapMany(c -> Flux.concat(
                        migrateJira(),
                        migrateConfluence(),
                        migrateGit(),
                        migrateCi(),
                        migrateAccessibility()
                ))
                .flatMap(repository::save)
                .doOnComplete(() -> log.info("Миграция интеграций завершена."))
                .subscribe();
    }

    private Flux<IntegrationConfig> migrateJira() {
        if (isEmpty(jiraProperties.baseUrl())) return Flux.empty();

        return Flux.just(IntegrationConfig.builder()
                .name("Jira (from config)")
                .type(IntegrationConfig.IntegrationType.JIRA)
                .baseUrl(jiraProperties.baseUrl())
                .description("Импортировано из application.yml")
                .authMethod(IntegrationConfig.AuthMethod.BASIC)
                .username(jiraProperties.apiUser())
                .encryptedToken(encryptionService.encrypt(jiraProperties.apiToken()))
                .syncFrequency("0 0 * * * *")
                .maxArtifacts(100)
                .syncStartDate(LocalDate.now().minusMonths(1))
                .isActive(true)
                .accessRoles("ROLE_ADMIN")
                .createdAt(OffsetDateTime.now())
                .updatedAt(OffsetDateTime.now())
                .build());
    }

    private Flux<IntegrationConfig> migrateConfluence() {
        if (isEmpty(confluenceProperties.baseUrl())) return Flux.empty();

        return Flux.just(IntegrationConfig.builder()
                .name("Confluence (from config)")
                .type(IntegrationConfig.IntegrationType.CONFLUENCE)
                .baseUrl(confluenceProperties.baseUrl())
                .description("Импортировано из application.yml")
                .authMethod(IntegrationConfig.AuthMethod.BASIC)
                .username(confluenceProperties.apiUser())
                .encryptedToken(encryptionService.encrypt(confluenceProperties.apiToken()))
                .syncFrequency("0 0 2 * * *") // Раз в день
                .maxArtifacts(500)
                .isActive(true)
                .accessRoles("ROLE_ADMIN,ROLE_USER")
                .createdAt(OffsetDateTime.now())
                .updatedAt(OffsetDateTime.now())
                .build());
    }

    private Flux<IntegrationConfig> migrateGit() {
        if (isEmpty(gitProperties.repositoryUrl())) return Flux.empty();

        return Flux.just(IntegrationConfig.builder()
                .name("Git Repo (from config)")
                .type(IntegrationConfig.IntegrationType.GITHUB)
                .baseUrl(gitProperties.repositoryUrl())
                .description("Импортировано из application.yml")
                .authMethod(IntegrationConfig.AuthMethod.API_KEY)
                .encryptedToken(encryptionService.encrypt(gitProperties.personalAccessToken()))
                .syncFrequency("0 */15 * * * *")
                .isActive(true)
                .createdAt(OffsetDateTime.now())
                .updatedAt(OffsetDateTime.now())
                .build());
    }

    private Flux<IntegrationConfig> migrateCi() {
        if (isEmpty(ciProperties.baseUrl())) return Flux.empty();

        return Flux.just(IntegrationConfig.builder()
                .name("Jenkins CI (from config)")
                .type(IntegrationConfig.IntegrationType.JENKINS)
                .baseUrl(ciProperties.baseUrl())
                .username(ciProperties.username())
                .encryptedToken(encryptionService.encrypt(ciProperties.apiToken()))
                .authMethod(IntegrationConfig.AuthMethod.BASIC)
                .description("Импортировано из application.yml")
                .isActive(true)
                .createdAt(OffsetDateTime.now())
                .updatedAt(OffsetDateTime.now())
                .build());
    }

    private Flux<IntegrationConfig> migrateAccessibility() {
        if (isEmpty(accessibilityProperties.baseUrl())) return Flux.empty();

        return Flux.just(IntegrationConfig.builder()
                .name("A11y Scanner (from config)")
                .type(IntegrationConfig.IntegrationType.CUSTOM)
                .baseUrl(accessibilityProperties.baseUrl())
                .authMethod(IntegrationConfig.AuthMethod.NONE)
                .description("Импортировано из application.yml")
                .isActive(true)
                .createdAt(OffsetDateTime.now())
                .updatedAt(OffsetDateTime.now())
                .build());
    }

    private boolean isEmpty(String str) {
        // ИСПРАВЛЕНО: Убрана проверка str.contains("your-"), чтобы тестовые данные тоже сохранялись
        return str == null || str.isBlank();
    }
}
