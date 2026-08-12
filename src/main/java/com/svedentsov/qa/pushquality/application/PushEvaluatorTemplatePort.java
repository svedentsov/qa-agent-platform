package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorDefinitionContracts.LifecycleState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.PromptVersionLabel;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptLintContracts.EvaluatorPromptSlotLintIssue;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorTemplateContracts.TemplateContent;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Durable global evaluator-template definitions and immutable versions. */
public interface PushEvaluatorTemplatePort {

    Flux<StoredTemplateDefinition> listDefinitions();

    Mono<StoredTemplateDefinition> findDefinition(String evaluatorCode);

    Flux<StoredTemplateVersion> findHistory(String evaluatorCode);

    Mono<StoredTemplateVersion> findVersion(
            String evaluatorCode,
            UUID versionId
    );

    Mono<StoredTemplateVersion> findProduction(String evaluatorCode);

    Mono<StoredTemplateDefinition> createDefinition(
            CreateTemplateDefinitionCommand command
    );

    Mono<StoredTemplateVersion> appendVersion(
            AppendTemplateVersionCommand command
    );

    Mono<StoredTemplateDefinition> moveLabel(
            MoveTemplateLabelCommand command
    );

    Mono<StoredTemplateDefinition> activate(
            ActivateTemplateDefinitionCommand command
    );

    record StoredTemplateDefinition(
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
        public StoredTemplateDefinition {
            evaluatorCode = com.svedentsov.qa.pushquality.domain
                    .PushEvaluatorTemplateContracts.evaluatorCode(
                            evaluatorCode
                    );
            familyCode = com.svedentsov.qa.pushquality.domain
                    .PushEvaluatorTemplateContracts.familyCode(familyCode);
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

    record StoredTemplateVersion(
            StoredTemplateDefinition definition,
            UUID versionId,
            int version,
            UUID baseVersionId,
            TemplateContent content,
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
        public StoredTemplateVersion {
            definition = Objects.requireNonNull(definition, "definition");
            versionId = Objects.requireNonNull(versionId, "versionId");
            positive(version, "version");
            if ((version == 1) != (baseVersionId == null)) {
                throw new IllegalArgumentException(
                        "Only template version 1 may omit its base"
                );
            }
            content = Objects.requireNonNull(content, "content");
            required(compiledPrompt, "compiledPrompt", 16_384);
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
            required(createdBy, "createdBy", 255);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    record CreateTemplateDefinitionCommand(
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
        public CreateTemplateDefinitionCommand {
            evaluatorCode = com.svedentsov.qa.pushquality.domain
                    .PushEvaluatorTemplateContracts.evaluatorCode(
                            evaluatorCode
                    );
            familyCode = com.svedentsov.qa.pushquality.domain
                    .PushEvaluatorTemplateContracts.familyCode(familyCode);
            required(label, "label", 200);
            required(description, "description", 2_000);
            lifecycleState = Objects.requireNonNull(
                    lifecycleState,
                    "lifecycleState"
            );
            if (lifecycleState != LifecycleState.DRAFT) {
                throw new IllegalArgumentException(
                        "New evaluator template definition must be DRAFT"
                );
            }
            required(actorId, "actorId", 255);
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
            hash(idempotencyKeyHash, "idempotencyKeyHash");
            hash(requestFingerprint, "requestFingerprint");
        }
    }

    record AppendTemplateVersionCommand(
            String evaluatorCode,
            long expectedDefinitionRevision,
            UUID baseVersionId,
            UUID versionId,
            TemplateContent content,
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
        public AppendTemplateVersionCommand {
            evaluatorCode = com.svedentsov.qa.pushquality.domain
                    .PushEvaluatorTemplateContracts.evaluatorCode(
                            evaluatorCode
                    );
            positive(expectedDefinitionRevision, "expectedDefinitionRevision");
            versionId = Objects.requireNonNull(versionId, "versionId");
            content = Objects.requireNonNull(content, "content");
            required(compiledPrompt, "compiledPrompt", 16_384);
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

    record MoveTemplateLabelCommand(
            String evaluatorCode,
            long expectedDefinitionRevision,
            PromptVersionLabel label,
            UUID versionId,
            String actorId,
            Instant occurredAt
    ) {
        public MoveTemplateLabelCommand {
            evaluatorCode = com.svedentsov.qa.pushquality.domain
                    .PushEvaluatorTemplateContracts.evaluatorCode(
                            evaluatorCode
                    );
            positive(expectedDefinitionRevision, "expectedDefinitionRevision");
            label = Objects.requireNonNull(label, "label");
            versionId = Objects.requireNonNull(versionId, "versionId");
            required(actorId, "actorId", 255);
            occurredAt = Objects.requireNonNull(occurredAt, "occurredAt");
        }
    }

    record ActivateTemplateDefinitionCommand(
            String evaluatorCode,
            long expectedDefinitionRevision,
            UUID versionId,
            String actorId,
            Instant occurredAt
    ) {
        public ActivateTemplateDefinitionCommand {
            evaluatorCode = com.svedentsov.qa.pushquality.domain
                    .PushEvaluatorTemplateContracts.evaluatorCode(
                            evaluatorCode
                    );
            positive(expectedDefinitionRevision, "expectedDefinitionRevision");
            versionId = Objects.requireNonNull(versionId, "versionId");
            required(actorId, "actorId", 255);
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

    private static void positive(long value, String field) {
        if (value < 1) {
            throw new IllegalArgumentException(field + " must be positive");
        }
    }
}
