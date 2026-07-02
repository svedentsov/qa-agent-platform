package com.svedentsov.qa.integrations.service;

import com.svedentsov.qa.integrations.api.dto.IntegrationDto;
import com.svedentsov.qa.integrations.domain.IntegrationConfig;
import com.svedentsov.qa.integrations.domain.IntegrationRepository;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogService;
import com.svedentsov.qa.shared.security.EncryptionService;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class IntegrationService {

    private final IntegrationRepository repository;
    private final EncryptionService encryptionService;
    private final WebClient.Builder webClientBuilder;
    private final AgentCapabilityCatalogService catalogService;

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
                    return repository.save(entity);
                })
                .doOnNext(saved -> catalogService.invalidateIntegration(saved.getType().name()))
                .map(this::toDto);
    }

    public Mono<Void> delete(UUID id) {
        return repository.findById(id)
                .map(entity -> entity.getType() == null ? "" : entity.getType().name())
                .defaultIfEmpty("")
                .flatMap(type -> repository.deleteById(id)
                        .doOnSuccess(ignored -> catalogService.invalidateIntegration(type)));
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
}
