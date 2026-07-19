package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.workspace.WorkspaceJourneyTestDataContexts.FieldType;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J6TestDataContextContracts.CaptureView;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J6TestDataContextContracts.CreateCommand;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J6TestDataContextContracts.PolicyView;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.J6TestDataContextContracts.StrategyView;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.TestDataStrategy;
import com.svedentsov.qa.orchestration.runtime.workspace.testdata.local.J6LocalTestDataControl;
import com.svedentsov.qa.orchestration.runtime.workspace.testdata.local.LocalJ6TestDataProperties;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Сервер выбирает политику J6 и атомарно формирует все три контекста. */
@Service
public final class J6TestDataContextService {

    private static final int SAFE_FALLBACK_MAXIMUM_ROWS = 10_000;
    private static final long SAFE_FALLBACK_RETENTION_SECONDS = 7 * 24 * 3_600L;
    private static final String ENVIRONMENT_CLASS = "LOCAL_SYNTHETIC_ISOLATED";
    private static final String STORAGE_DESCRIPTION =
            "Синтетические строки шифруются внешним ключом, выдаются только выбранному тесту и удаляются с проверкой остатков.";

    private final J6TestDataContextRepository repository;
    private final SecurityContextAccessor securityContext;
    private final OrchestrationIdSource ids;
    private final ObjectProvider<LocalJ6TestDataProperties> properties;
    private final ObjectProvider<J6LocalTestDataControl> controls;
    private final DatabaseClient database;

    public J6TestDataContextService(
            J6TestDataContextRepository repository,
            SecurityContextAccessor securityContext,
            OrchestrationIdSource ids,
            ObjectProvider<LocalJ6TestDataProperties> properties,
            ObjectProvider<J6LocalTestDataControl> controls,
            DatabaseClient database
    ) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.securityContext = Objects.requireNonNull(securityContext, "securityContext");
        this.ids = Objects.requireNonNull(ids, "ids");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.controls = Objects.requireNonNull(controls, "controls");
        this.database = Objects.requireNonNull(database, "database");
    }

    public Mono<PolicyView> policy(AssistantScope scope) {
        AssistantScope exactScope = Objects.requireNonNull(scope, "scope");
        LocalJ6TestDataProperties configured = properties.getIfAvailable();
        J6LocalTestDataControl control = controls.getIfAvailable();
        if (configured == null || control == null) {
            return Mono.just(unavailablePolicy(exactScope.workspaceId(), configured,
                    "Для локального J6 задайте SPRING_PROFILES_ACTIVE=local, "
                            + "QA_ORCHESTRATION_J6_LOCAL_ENABLED=true и секрет "
                            + "QA_ORCHESTRATION_J6_LOCAL_ENCRYPTION_KEY."));
        }
        return database.sql("""
                        SELECT EXISTS (
                            SELECT 1 FROM agent_j6_local_encryption_keys
                            WHERE key_version = :keyVersion AND key_id = :keyId AND active
                        ) AND EXISTS (
                            SELECT 1 FROM pg_extension WHERE extname = 'pgcrypto'
                        ) AS ready
                        """)
                .bind("keyVersion", configured.encryptionKeyVersion())
                .bind("keyId", configured.encryptionKeyId())
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("ready", Boolean.class)))
                .one()
                .defaultIfEmpty(false)
                .map(ready -> ready
                        ? availablePolicy(exactScope.workspaceId(), configured)
                        : unavailablePolicy(exactScope.workspaceId(), configured,
                        "Версия внешнего ключа J6 не зарегистрирована в базе или недоступно шифрование."))
                .onErrorReturn(unavailablePolicy(exactScope.workspaceId(), configured,
                        "Хранилище J6 не прошло проверку готовности."));
    }

    public Mono<CaptureView> create(
            AssistantScope scope,
            J6TestDataContextApiDtos.CreateRequest request
    ) {
        AssistantScope exactScope = Objects.requireNonNull(scope, "scope");
        J6TestDataContextApiDtos.CreateRequest value = Objects.requireNonNull(request, "request");
        return policy(exactScope).flatMap(policy -> {
            if (!policy.available()) {
                return Mono.error(new IllegalStateException("J6_CONTEXT_POLICY_UNAVAILABLE"));
            }
            if (value.strategy() != TestDataStrategy.SYNTHETIC) {
                return Mono.error(new IllegalArgumentException(
                        "J6_REAL_DATA_STRATEGY_UNAVAILABLE"));
            }
            if (value.requestedRows() < 1 || value.requestedRows() > policy.maximumRows()) {
                return Mono.error(new IllegalArgumentException("J6_REQUESTED_ROWS_OUTSIDE_POLICY"));
            }
            long retentionSeconds;
            try {
                retentionSeconds = Math.multiplyExact((long) value.retentionHours(), 3_600L);
            } catch (ArithmeticException error) {
                return Mono.error(new IllegalArgumentException(
                        "J6_RETENTION_OUTSIDE_POLICY", error));
            }
            if (retentionSeconds < 3_600L
                    || retentionSeconds > policy.maximumRetentionSeconds()) {
                return Mono.error(new IllegalArgumentException("J6_RETENTION_OUTSIDE_POLICY"));
            }
            LocalJ6TestDataProperties configured = properties.getIfAvailable();
            if (configured == null || controls.getIfAvailable() == null) {
                return Mono.error(new IllegalStateException("J6_CONTEXT_POLICY_UNAVAILABLE"));
            }
            long exactRetentionSeconds = retentionSeconds;
            return trustedActor().flatMap(actor -> repository.create(command(
                    exactScope, value, configured, actor, exactRetentionSeconds)));
        });
    }

    public Mono<CaptureView> find(AssistantScope scope, UUID captureId) {
        return repository.find(
                Objects.requireNonNull(scope, "scope"),
                Objects.requireNonNull(captureId, "captureId"));
    }

    private CreateCommand command(
            AssistantScope scope,
            J6TestDataContextApiDtos.CreateRequest request,
            LocalJ6TestDataProperties configured,
            String actor,
            long retentionSeconds
    ) {
        return new CreateCommand(
                ids.next("j6-context-capture"),
                ids.next("j6-context-run"),
                ids.next("j6-context-schema-step"),
                ids.next("j6-context-schema-task"),
                ids.next("j6-context-schema-artifact"),
                ids.next("j6-context-schema-receipt"),
                ids.next("j6-context-schema-evidence"),
                ids.next("j6-context-policy-step"),
                ids.next("j6-context-policy-task"),
                ids.next("j6-context-policy-artifact"),
                ids.next("j6-context-policy-receipt"),
                ids.next("j6-context-policy-evidence"),
                ids.next("j6-context-environment-step"),
                ids.next("j6-context-environment-task"),
                ids.next("j6-context-environment-artifact"),
                ids.next("j6-context-environment-receipt"),
                ids.next("j6-context-environment-evidence"),
                scope, request.purpose(), request.strategy(), request.requestedRows(),
                retentionSeconds, request.fields(), request.testId(),
                configured.environmentId(), configured.environmentLabel(),
                configured.maximumRows(), configured.maximumRetentionSeconds(),
                configured.policyValidity().getSeconds(), actor, request.idempotencyKey());
    }

    private PolicyView availablePolicy(UUID workspaceId, LocalJ6TestDataProperties configured) {
        return policyView(workspaceId, true, configured, "");
    }

    private PolicyView unavailablePolicy(
            UUID workspaceId,
            LocalJ6TestDataProperties configured,
            String reason
    ) {
        return policyView(workspaceId, false, configured, reason);
    }

    private PolicyView policyView(
            UUID workspaceId,
            boolean available,
            LocalJ6TestDataProperties configured,
            String reason
    ) {
        int maximumRows = configured == null
                ? SAFE_FALLBACK_MAXIMUM_ROWS : configured.maximumRows();
        long maximumRetention = configured == null
                ? SAFE_FALLBACK_RETENTION_SECONDS : configured.maximumRetentionSeconds();
        String environmentId = configured == null ? "" : configured.environmentId();
        String environmentLabel = configured == null
                ? "Локальное хранилище синтетических данных"
                : configured.environmentLabel();
        return new PolicyView(
                workspaceId, available, environmentId, environmentLabel,
                available ? ENVIRONMENT_CLASS : "", maximumRows, maximumRetention,
                Arrays.asList(FieldType.values()),
                List.of(
                        new StrategyView(TestDataStrategy.SYNTHETIC,
                                "Синтетические данные", available,
                                available ? "" : "Безопасный генератор сейчас недоступен"),
                        new StrategyView(TestDataStrategy.MASKED,
                                "Маскированные данные", false,
                                "Проверенный источник и маскирование не подключены"),
                        new StrategyView(TestDataStrategy.SUBSET,
                                "Подмножество данных", false,
                                "Проверенный непроизводственный источник не подключён")),
                STORAGE_DESCRIPTION, reason);
    }

    private Mono<String> trustedActor() {
        return securityContext.getCurrentTrustedIdentity()
                .flatMap(identity -> {
                    String actor = hasText(identity.userId()) ? identity.userId() : identity.username();
                    return hasText(actor) ? Mono.just(actor.strip()) : Mono.empty();
                })
                .switchIfEmpty(Mono.error(new AccessDeniedException(
                        "QA_ASSISTANT_TRUSTED_J6_CONTEXT_ACTOR_REQUIRED")));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
