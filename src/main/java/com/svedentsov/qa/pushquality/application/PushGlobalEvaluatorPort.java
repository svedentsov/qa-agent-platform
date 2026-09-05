package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.GlobalEvaluatorVersionLabel;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptLintContracts.EvaluatorPromptSlotLintIssue;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorContent;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.MAX_PROMPT_UTF8_BYTES;

/**
 * Durable global evaluator definitions and immutable versions.
 */
public interface PushGlobalEvaluatorPort {

    Flux<StoredGlobalEvaluatorDefinition> listDefinitions();

    Mono<StoredGlobalEvaluatorDefinition> findDefinition(String evaluatorCode);

    Flux<StoredGlobalEvaluatorVersion> findHistory(String evaluatorCode);

    Mono<StoredGlobalEvaluatorVersion> findVersion(
        String evaluatorCode,
        UUID versionId
    );

    Mono<StoredGlobalEvaluatorVersion> findProduction(String evaluatorCode);

    Mono<StoredGlobalEvaluatorDefinition> createDefinition(
        CreateGlobalEvaluatorDefinitionCommand command
    );

    Mono<StoredGlobalEvaluatorDefinition> updateDefinition(
        UpdateGlobalEvaluatorDefinitionCommand command
    );

    Mono<StoredGlobalEvaluatorVersion> appendVersion(
        AppendGlobalEvaluatorVersionCommand command
    );

    Mono<StoredGlobalEvaluatorDefinition> moveLabel(
        MoveGlobalEvaluatorLabelCommand command
    );

    Mono<StoredGlobalEvaluatorDefinition> activate(
        ActivateGlobalEvaluatorDefinitionCommand command
    );

    Mono<StoredGlobalEvaluatorDefinition> archive(
        ArchiveGlobalEvaluatorDefinitionCommand command
    );

    Mono<StoredGlobalEvaluatorDefinition> deleteDefinition(
        DeleteGlobalEvaluatorDefinitionCommand command
    );

    record StoredGlobalEvaluatorDefinition(
        String evaluatorCode,
        String familyCode,
        String label,
        String description,
        LifecycleState lifecycleState,
        long definitionRevision,
        UUID currentVersionId,
        UUID productionVersionId,
        String createdBy,
        Instant createdAt,
        String updatedBy,
        Instant updatedAt,
        ExecutionMechanism executionMechanism
    ) {
        public StoredGlobalEvaluatorDefinition(
            String evaluatorCode,
            String familyCode,
            String label,
            String description,
            LifecycleState lifecycleState,
            long definitionRevision,
            UUID currentVersionId,
            UUID productionVersionId,
            String createdBy,
            Instant createdAt,
            String updatedBy,
            Instant updatedAt
        ) {
            this(
                evaluatorCode,
                familyCode,
                label,
                description,
                lifecycleState,
                definitionRevision,
                currentVersionId,
                productionVersionId,
                createdBy,
                createdAt,
                updatedBy,
                updatedAt,
                null
            );
        }

        public StoredGlobalEvaluatorDefinition {
            evaluatorCode = com.svedentsov.qa.pushquality.domain
                .PushGlobalEvaluatorContracts.evaluatorCode(
                    evaluatorCode
                );
            familyCode = com.svedentsov.qa.pushquality.domain
                .PushGlobalEvaluatorContracts.familyCode(familyCode);
            required(label, "label", 200);
            required(description, "description", 2_000);
            lifecycleState = Objects.requireNonNull(
                lifecycleState,
                "lifecycleState"
            );
            positive(definitionRevision, "definitionRevision");
            required(createdBy, "createdBy", 255);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            required(updatedBy, "updatedBy", 255);
            updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        }
    }

    record StoredGlobalEvaluatorVersion(
        StoredGlobalEvaluatorDefinition definition,
        UUID versionId,
        int version,
        UUID baseVersionId,
        GlobalEvaluatorContent content,
        String compiledPrompt,
        String contentDigest,
        String promptDigest,
        ModelConfiguration modelConfiguration,
        RuntimeConfiguration runtimeConfiguration,
        List<EvaluatorPromptSlotLintIssue> lintIssues,
        boolean current,
        boolean production,
        String createdBy,
        Instant createdAt
    ) {
        public StoredGlobalEvaluatorVersion {
            definition = Objects.requireNonNull(definition, "definition");
            versionId = Objects.requireNonNull(versionId, "versionId");
            positive(version, "version");
            runtimeConfiguration = Objects.requireNonNull(
                runtimeConfiguration,
                "runtimeConfiguration"
            );
            if (version == 1 && baseVersionId != null
                || version > 1 && baseVersionId == null
                    && !runtimeConfiguration.output().numeric()) {
                throw new IllegalArgumentException(
                    "Only a numeric retained lineage root may omit its base"
                );
            }
            content = Objects.requireNonNull(content, "content");
            requiredUtf8(
                compiledPrompt,
                "compiledPrompt",
                MAX_PROMPT_UTF8_BYTES
            );
            hash(contentDigest, "contentDigest");
            hash(promptDigest, "promptDigest");
            modelConfiguration = Objects.requireNonNull(
                modelConfiguration,
                "modelConfiguration"
            );
            lintIssues = List.copyOf(Objects.requireNonNull(
                lintIssues,
                "lintIssues"
            ));
            required(createdBy, "createdBy", 255);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    record CreateGlobalEvaluatorDefinitionCommand(
        String evaluatorCode,
        String familyCode,
        String label,
        String description,
        LifecycleState lifecycleState,
        String actorId,
        Instant occurredAt,
        String idempotencyKeyHash,
        String requestFingerprint
    ) {
        public CreateGlobalEvaluatorDefinitionCommand {
            evaluatorCode = com.svedentsov.qa.pushquality.domain
                .PushGlobalEvaluatorContracts.evaluatorCode(
                    evaluatorCode
                );
            familyCode = com.svedentsov.qa.pushquality.domain
                .PushGlobalEvaluatorContracts.familyCode(familyCode);
            required(label, "label", 200);
            required(description, "description", 2_000);
            lifecycleState = Objects.requireNonNull(
                lifecycleState,
                "lifecycleState"
            );
            if (lifecycleState != LifecycleState.DRAFT) {
                throw new IllegalArgumentException(
                    "New global evaluator definition must be DRAFT"
                );
            }
            required(actorId, "actorId", 255);
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
            hash(idempotencyKeyHash, "idempotencyKeyHash");
            hash(requestFingerprint, "requestFingerprint");
        }
    }

    record AppendGlobalEvaluatorVersionCommand(
        String evaluatorCode,
        long expectedDefinitionRevision,
        UUID baseVersionId,
        UUID versionId,
        GlobalEvaluatorContent content,
        String compiledPrompt,
        String contentDigest,
        String promptDigest,
        ModelConfiguration modelConfiguration,
        RuntimeConfiguration runtimeConfiguration,
        List<EvaluatorPromptSlotLintIssue> lintIssues,
        String actorId,
        Instant occurredAt,
        String idempotencyKeyHash,
        String requestFingerprint
    ) {
        public AppendGlobalEvaluatorVersionCommand {
            evaluatorCode = com.svedentsov.qa.pushquality.domain
                .PushGlobalEvaluatorContracts.evaluatorCode(
                    evaluatorCode
                );
            positive(expectedDefinitionRevision, "expectedDefinitionRevision");
            versionId = Objects.requireNonNull(versionId, "versionId");
            content = Objects.requireNonNull(content, "content");
            requiredUtf8(
                compiledPrompt,
                "compiledPrompt",
                MAX_PROMPT_UTF8_BYTES
            );
            hash(contentDigest, "contentDigest");
            hash(promptDigest, "promptDigest");
            modelConfiguration = Objects.requireNonNull(
                modelConfiguration,
                "modelConfiguration"
            );
            runtimeConfiguration = Objects.requireNonNull(
                runtimeConfiguration,
                "runtimeConfiguration"
            );
            lintIssues = List.copyOf(Objects.requireNonNull(
                lintIssues,
                "lintIssues"
            ));
            required(actorId, "actorId", 255);
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
            hash(idempotencyKeyHash, "idempotencyKeyHash");
            hash(requestFingerprint, "requestFingerprint");
        }
    }

    record UpdateGlobalEvaluatorDefinitionCommand(
        String evaluatorCode,
        long expectedDefinitionRevision,
        String label,
        String description,
        String actorId,
        Instant occurredAt
    ) {
        public UpdateGlobalEvaluatorDefinitionCommand {
            evaluatorCode = com.svedentsov.qa.pushquality.domain
                .PushGlobalEvaluatorContracts.evaluatorCode(
                    evaluatorCode
                );
            positive(expectedDefinitionRevision, "expectedDefinitionRevision");
            label = required(label, "label", 200);
            description = required(description, "description", 2_000);
            actorId = required(actorId, "actorId", 255);
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    record MoveGlobalEvaluatorLabelCommand(
        String evaluatorCode,
        long expectedDefinitionRevision,
        GlobalEvaluatorVersionLabel label,
        UUID versionId,
        String actorId,
        Instant occurredAt
    ) {
        public MoveGlobalEvaluatorLabelCommand {
            evaluatorCode = com.svedentsov.qa.pushquality.domain
                .PushGlobalEvaluatorContracts.evaluatorCode(
                    evaluatorCode
                );
            positive(expectedDefinitionRevision, "expectedDefinitionRevision");
            label = Objects.requireNonNull(label, "label");
            versionId = Objects.requireNonNull(versionId, "versionId");
            required(actorId, "actorId", 255);
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    record ActivateGlobalEvaluatorDefinitionCommand(
        String evaluatorCode,
        long expectedDefinitionRevision,
        UUID versionId,
        String actorId,
        Instant occurredAt
    ) {
        public ActivateGlobalEvaluatorDefinitionCommand {
            evaluatorCode = com.svedentsov.qa.pushquality.domain
                .PushGlobalEvaluatorContracts.evaluatorCode(
                    evaluatorCode
                );
            positive(expectedDefinitionRevision, "expectedDefinitionRevision");
            versionId = Objects.requireNonNull(versionId, "versionId");
            required(actorId, "actorId", 255);
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    record DeleteGlobalEvaluatorDefinitionCommand(
        String evaluatorCode,
        long expectedDefinitionRevision
    ) {
        public DeleteGlobalEvaluatorDefinitionCommand {
            evaluatorCode = com.svedentsov.qa.pushquality.domain
                .PushGlobalEvaluatorContracts.evaluatorCode(
                    evaluatorCode
                );
            positive(expectedDefinitionRevision, "expectedDefinitionRevision");
        }
    }

    record ArchiveGlobalEvaluatorDefinitionCommand(
        String evaluatorCode,
        long expectedDefinitionRevision,
        String actorId,
        Instant occurredAt
    ) {
        public ArchiveGlobalEvaluatorDefinitionCommand {
            evaluatorCode = com.svedentsov.qa.pushquality.domain
                .PushGlobalEvaluatorContracts.evaluatorCode(evaluatorCode);
            positive(expectedDefinitionRevision, "expectedDefinitionRevision");
            actorId = required(actorId, "actorId", 255);
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    private static String hash(String value, String field) {
        String result = required(value, field, 64);
        if (!result.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " must be SHA-256");
        }
        return result;
    }

    private static String required(
        String value,
        String field,
        int maximum
    ) {
        if (value == null || value.isBlank() || value.length() > maximum) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value.strip();
    }

    private static String requiredUtf8(
        String value,
        String field,
        int maximumBytes
    ) {
        if (value == null || value.isBlank()
            || value.getBytes(StandardCharsets.UTF_8).length > maximumBytes) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return value.strip();
    }

    private static void positive(long value, String field) {
        if (value < 1) {
            throw new IllegalArgumentException(field + " must be positive");
        }
    }
}
