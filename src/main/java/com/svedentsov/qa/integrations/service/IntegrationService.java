package com.svedentsov.qa.integrations.service;

import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceipt;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceiptWriter;
import com.svedentsov.qa.integrations.api.dto.IntegrationDto;
import com.svedentsov.qa.integrations.domain.IntegrationConfig;
import com.svedentsov.qa.integrations.domain.IntegrationRepository;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogService;
import com.svedentsov.qa.shared.security.EncryptionService;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class IntegrationService {

    private final IntegrationRepository repository;
    private final EncryptionService encryptionService;
    private final WebClient.Builder webClientBuilder;
    private final ObjectProvider<AgentCapabilityCatalogService> catalogServiceProvider;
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

    @Transactional(readOnly = true)
    public Flux<IntegrationDto> getAll() {
        return repository.findAll()
                .map(this::toDto);
    }

    @Transactional(readOnly = true)
    public Mono<IntegrationDto> getById(UUID id) {
        return repository.findById(id)
                .map(this::toDto);
    }

    @Transactional
    public Mono<IntegrationDto> createOrUpdate(IntegrationDto dto) {
        return Mono.justOrEmpty(dto.id())
                .flatMap(repository::findById)
                .defaultIfEmpty(new IntegrationConfig())
                .flatMap(entity -> {
                    boolean existedBefore = entity.getId() != null;
                    boolean enabledBefore = existedBefore && entity.isActive();
                    entity.setName(dto.name());
                    entity.setType(IntegrationConfig.IntegrationType.valueOf(dto.type().toUpperCase()));
                    entity.setBaseUrl(dto.baseUrl());
                    entity.setDescription(dto.description());
                    entity.setAuthMethod(IntegrationConfig.AuthMethod.valueOf(dto.authMethod()));
                    entity.setUsername(dto.username());
                    entity.setSyncFrequency(dto.syncFrequency());
                    entity.setMaxArtifacts(dto.maxArtifacts());
                    entity.setSyncStartDate(dto.syncStartDate());
                    entity.setAccessRoles(dto.accessRoles());
                    entity.setActive(true);
                    if (dto.token() != null && !dto.token().contains("****") && !dto.token().isBlank()) {
                        entity.setEncryptedToken(encryptionService.encrypt(dto.token()));
                    }
                    if (dto.customParams() != null) {
                        entity.setCustomParams(Json.of(dto.customParams()));
                    }
                    return repository.save(entity)
                            .flatMap(saved -> configurationAudit(
                                            saved.getId(), saved.getType().name(), enabledBefore, true
                                    )
                                    .thenReturn(saved));
                })
                .doOnNext(saved -> catalogServiceProvider.getObject()
                        .invalidateIntegration(saved.getType().name()))
                .map(this::toDto);
    }

    @Transactional
    public Mono<Void> delete(UUID id) {
        return repository.findById(id)
                .flatMap(entity -> {
                    String type = entity.getType() == null ? "CUSTOM" : entity.getType().name();
                    return repository.deleteById(id)
                            .then(configurationAudit(id, type, true, false))
                            .doOnSuccess(ignored -> catalogServiceProvider.getObject()
                                    .invalidateIntegration(type));
                });
    }

    public Mono<Boolean> checkConnection(IntegrationDto dto) {
        if (dto.baseUrl() == null || dto.baseUrl().isBlank()) {
            return Mono.just(false);
        }

        return webClientBuilder.build()
                .get()
                .uri(dto.baseUrl())
                .retrieve()
                .toBodilessEntity()
                .map(response -> !response.getStatusCode().isError())
                .onErrorResume(e -> {
                    log.warn("Connection check failed for {}: {}", dto.baseUrl(), e.getMessage());
                    return Mono.just(false);
                });
    }

    private IntegrationDto toDto(IntegrationConfig entity) {
        return new IntegrationDto(
                entity.getId(),
                entity.getName(),
                entity.getType().name(),
                entity.getBaseUrl(),
                entity.getDescription(),
                entity.getAuthMethod().name(),
                entity.getUsername(),
                entity.getEncryptedToken() != null ? "********" : "", // Маскируем токен
                entity.getSyncFrequency(),
                entity.getMaxArtifacts(),
                entity.getSyncStartDate(),
                entity.getCustomParams() != null ? entity.getCustomParams().asString() : "{}",
                entity.getAccessRoles(),
                entity.isActive()
        );
    }

    private Mono<Void> configurationAudit(
            UUID integrationId,
            String integrationType,
            boolean before,
            boolean after
    ) {
        UUID mutationId = UUID.randomUUID();
        Instant occurredAt = Instant.now();
        return runtimeReceipts.register(new AuditRuntimeSourceReceipt(
                        "integration-boundary",
                        "integration.configuration.updated",
                        occurredAt,
                        "integration",
                        "integration_configuration_mutation",
                        mutationId.toString(),
                        0
                ))
                .then(canonicalAuditProducer.configurationUpdated(
                        mutationId,
                        occurredAt,
                        integrationId,
                        integrationType,
                        before,
                        after
                ));
    }
}
