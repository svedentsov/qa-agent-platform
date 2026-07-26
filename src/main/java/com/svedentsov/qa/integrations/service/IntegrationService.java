package com.svedentsov.qa.integrations.service;

import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceipt;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceiptWriter;
import com.svedentsov.qa.integrations.api.dto.IntegrationDto;
import com.svedentsov.qa.integrations.domain.IntegrationConfig;
import com.svedentsov.qa.integrations.domain.IntegrationRepository;
import com.svedentsov.qa.integrations.security.IntegrationAccessPolicy;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogService;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.shared.security.EncryptionService;
import com.svedentsov.qa.shared.security.outbound.OutboundUriPolicy;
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
    private final PermissionDecisionService permissionDecisionService;
    private final SecurityContextAccessor securityContextAccessor;
    private final IntegrationAccessPolicy accessPolicy;
    private final OutboundUriPolicy outboundUriPolicy;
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
        return requireIdentity(IamPermissionCatalog.INTEGRATION_VIEW)
                .flatMapMany(identity -> repository.findAll()
                        .filter(config -> accessPolicy.canAccess(config, identity))
                        .map(this::toDto));
    }

    @Transactional(readOnly = true)
    public Mono<IntegrationDto> getById(UUID id) {
        return requireIdentity(IamPermissionCatalog.INTEGRATION_VIEW)
                .flatMap(identity -> repository.findById(id)
                        .filter(config -> accessPolicy.canAccess(config, identity))
                        .map(this::toDto));
    }

    @Transactional
    public Mono<IntegrationDto> createOrUpdate(IntegrationDto dto) {
        return permissionDecisionService.require(IamPermissionCatalog.INTEGRATION_MANAGE)
                .then(Mono.defer(() -> outboundUriPolicy.requireAllowed(
                        dto.baseUrl(),
                        "integration base URL"
                )))
                .flatMap(validatedUri -> entityForMutation(dto)
                .flatMap(entity -> {
                    boolean existedBefore = entity.getId() != null;
                    boolean enabledBefore = existedBefore && entity.isActive();
                    entity.setName(dto.name());
                    entity.setType(IntegrationConfig.IntegrationType.valueOf(dto.type().toUpperCase()));
                    entity.setBaseUrl(validatedUri.toString());
                    entity.setDescription(dto.description());
                    entity.setAuthMethod(IntegrationConfig.AuthMethod.valueOf(dto.authMethod()));
                    entity.setUsername(dto.username());
                    entity.setSyncFrequency(dto.syncFrequency());
                    entity.setMaxArtifacts(dto.maxArtifacts());
                    entity.setSyncStartDate(dto.syncStartDate());
                    entity.setAccessRoles(dto.accessRoles());
                    entity.setActive(dto.isActive());
                    if (dto.preserveToken()) {
                        if (!existedBefore || entity.getEncryptedToken() == null || entity.getEncryptedToken().isBlank()) {
                            return Mono.error(new IllegalArgumentException(
                                    "Cannot preserve a token that does not exist"
                            ));
                        }
                    } else if (dto.token() != null && !dto.token().isBlank()) {
                        entity.setEncryptedToken(encryptionService.encrypt(dto.token()));
                    } else {
                        entity.setEncryptedToken(null);
                    }
                    if (dto.customParams() != null) {
                        entity.setCustomParams(Json.of(dto.customParams()));
                    }
                    return repository.save(entity)
                            .flatMap(saved -> configurationAudit(
                                            saved.getId(), saved.getType().name(), enabledBefore, saved.isActive()
                                    )
                                    .thenReturn(saved));
                }))
                .doOnNext(saved -> catalogServiceProvider.getObject()
                        .invalidateIntegration(saved.getType().name()))
                .map(this::toDto);
    }

    @Transactional
    public Mono<Void> delete(UUID id) {
        return permissionDecisionService.require(IamPermissionCatalog.INTEGRATION_MANAGE)
                .then(Mono.defer(() -> repository.findById(id)))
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

        return permissionDecisionService.require(IamPermissionCatalog.INTEGRATION_MANAGE)
                .then(Mono.defer(() -> outboundUriPolicy.requireAllowed(
                                dto.baseUrl(),
                                "integration connection check"
                        )
                        .flatMap(uri -> webClientBuilder.build()
                                .get()
                                .uri(uri)
                                .retrieve()
                                .toBodilessEntity())
                        .map(response -> !response.getStatusCode().isError())
                        .onErrorResume(e -> {
                            log.warn("Integration connection check failed; type={}", dto.type());
                            return Mono.just(false);
                        })));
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
                "",
                entity.getSyncFrequency(),
                entity.getMaxArtifacts(),
                entity.getSyncStartDate(),
                entity.getCustomParams() != null ? entity.getCustomParams().asString() : "{}",
                entity.getAccessRoles(),
                entity.getEncryptedToken() != null,
                entity.isActive()
        );
    }

    private Mono<RequestIdentity> requireIdentity(String permission) {
        return permissionDecisionService.require(permission)
                .then(Mono.defer(securityContextAccessor::getCurrentTrustedIdentity))
                .switchIfEmpty(Mono.error(new AccessDeniedException(
                        "Trusted identity is required for integration access"
                )));
    }

    private Mono<IntegrationConfig> entityForMutation(IntegrationDto dto) {
        if (dto.id() == null) {
            return Mono.just(new IntegrationConfig());
        }
        return repository.findById(dto.id())
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Integration not found")));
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
