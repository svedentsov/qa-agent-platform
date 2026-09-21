package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditEventCatalog;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class AuditEventCatalogTest {

    private static final Pattern STABLE_TYPE = Pattern.compile("[a-z][a-z0-9_]*(?:\\.[a-z][a-z0-9_]*){2,}");

    @Test
    void catalogContainsTheCompleteP0EventSetWithoutDuplicates() {
        assertThat(AuditEventCatalog.definitions()).hasSize(75);
        assertThat(AuditEventCatalog.eventTypes()).hasSize(75).contains(
                "auth.login.succeeded",
                "authorization.request.denied",
                "access.role.permissions_replaced",
                "access.project.membership_granted",
                "access.project.membership_revoked",
                "access.bootstrap.completed",
                "access.user.password_changed",
                "agent.delegation.started",
                "agent.approval.approved",
                "agent.side_effect.failed",
                "assistant.turn.failed",
                "system.settings.updated",
                "integration.delivery.failed",
                "audit.event.sensitive_viewed",
                "audit.export.downloaded",
                "audit.retention.completed",
                "pushquality.upload.completed",
                "pushquality.preflight.completed",
                "pushquality.preflight.failed",
                "pushquality.evaluation.started",
                "pushquality.corrected_run.admitted",
                "pushquality.row_evaluation.started",
                "pushquality.row_evaluation.retry_requested",
                "pushquality.row_evaluation.cancelled",
                "pushquality.row_evaluation.completed",
                "pushquality.row_evaluation.failed",
                "pushquality.export.requested",
                "pushquality.export.completed",
                "pushquality.dataset.created",
                "pushquality.dataset.updated",
                "pushquality.dataset.archived",
                "pushquality.dataset.restored",
                "pushquality.dataset.deleted",
                "pushquality.dataset.item.created",
                "pushquality.dataset.item.updated",
                "pushquality.dataset.item.archived",
                "pushquality.dataset.item.restored",
                "pushquality.dataset.item.deleted",
                "pushquality.dataset.item.labeled",
                "pushquality.dataset.item.reviewed",
                "pushquality.dataset.item.adjudicated",
                "pushquality.dataset.ready.published",
                "pushquality.dataset.revision.created"
        );
    }

    @Test
    void pushQualityEventsUseRedactedBoundedMetadataAndDedicatedRetention() {
        assertThat(AuditEventCatalog.require("pushquality.upload.completed"))
                .satisfies(definition -> {
                    assertThat(definition.category()).isEqualTo(
                            com.svedentsov.qa.audit.domain.AuditCategory.USER_ACTIVITY
                    );
                    assertThat(definition.severity()).isEqualTo(
                            com.svedentsov.qa.audit.domain.AuditSeverity.INFO
                    );
                    assertThat(definition.dataClassification()).isEqualTo(
                            com.svedentsov.qa.audit.domain.AuditDataClassification.SENSITIVE
                    );
                    assertThat(definition.retentionClass()).isEqualTo("PUSH_QUALITY_AUDIT");
                    assertThat(definition.allowedMetadataKeys()).containsExactlyInAnyOrder(
                            "evaluationStarted", "sourceSha256", "sourceBytes"
                    );
                });
        assertThat(AuditEventCatalog.require("pushquality.preflight.completed").allowedMetadataKeys())
                .containsExactlyInAnyOrder(
                        "preflightStatus", "startAllowed", "rowCount", "columnCount",
                        "evaluationStarted"
                );
        assertThat(AuditEventCatalog.require("pushquality.preflight.failed"))
                .satisfies(definition -> {
                    assertThat(definition.severity()).isEqualTo(
                            com.svedentsov.qa.audit.domain.AuditSeverity.WARNING
                    );
                    assertThat(definition.allowedMetadataKeys()).containsExactlyInAnyOrder(
                            "failureCode", "draftCreated", "evaluationStarted"
                    );
                });
        assertThat(AuditEventCatalog.require("pushquality.evaluation.started").allowedMetadataKeys())
                .containsExactlyInAnyOrder(
                        "evaluationStarted", "runType", "profileVersion", "configFingerprint",
                        "inputSnapshotHash", "approvalId"
                );
        assertThat(AuditEventCatalog.require(
                "pushquality.corrected_run.admitted"
        ).allowedMetadataKeys()).containsExactlyInAnyOrder(
                "parentRunId", "sourceRowId", "rowEvaluationId", "runType"
        );
        assertThat(AuditEventCatalog.require(
                "pushquality.row_evaluation.started"
        ).allowedMetadataKeys()).containsExactlyInAnyOrder(
                "evaluationMode", "semanticCachePolicy", "revisionNumber",
                "parentRowEvaluationId", "attemptId", "contentHash",
                "reasonReference", "previousStatus", "newStatus",
                "contributesToBatchVerdict"
        );
        assertThat(AuditEventCatalog.require(
                "pushquality.row_evaluation.retry_requested"
        ).allowedMetadataKeys()).containsExactlyInAnyOrder(
                "retryType", "attemptNumber", "attemptId",
                "previousStatus", "newStatus",
                "contributesToBatchVerdict"
        );
        assertThat(AuditEventCatalog.require(
                "pushquality.row_evaluation.cancelled"
        ).allowedMetadataKeys()).containsExactlyInAnyOrder(
                "attemptNumber", "previousStatus", "newStatus",
                "contributesToBatchVerdict"
        );
        assertThat(AuditEventCatalog.require(
                "pushquality.row_evaluation.completed"
        ).allowedMetadataKeys()).containsExactlyInAnyOrder(
                "evaluationMode", "revisionNumber", "attemptNumber",
                "previousStatus", "newStatus", "semanticCachePolicy",
                "cacheStatus", "contentHash", "evaluationFingerprint",
                "semanticState", "systemVerdict", "qualityScore",
                "requiresHumanReview", "contributesToBatchVerdict"
        );
        assertThat(AuditEventCatalog.require(
                "pushquality.row_evaluation.failed"
        )).satisfies(definition -> {
            assertThat(definition.severity()).isEqualTo(
                    com.svedentsov.qa.audit.domain.AuditSeverity.ERROR
            );
            assertThat(definition.allowedMetadataKeys())
                    .containsExactlyInAnyOrder(
                            "evaluationMode", "revisionNumber",
                            "attemptNumber", "previousStatus",
                            "newStatus", "semanticCachePolicy",
                            "cacheStatus", "contentHash",
                            "failureCode", "contributesToBatchVerdict"
                    );
        });
        assertThat(AuditEventCatalog.require("pushquality.export.requested").allowedMetadataKeys())
                .containsExactlyInAnyOrder(
                        "exportType", "selectionCount", "selectionFingerprint",
                        "snapshotIdentity", "filterIdentity"
                );
        assertThat(AuditEventCatalog.require("pushquality.export.completed").allowedMetadataKeys())
                .containsExactlyInAnyOrder(
                        "exportType", "reportFingerprint", "rowCount", "manifestSchemaVersion",
                        "csvSchemaVersion", "formulaEscapeVersion"
                );
        assertThat(AuditEventCatalog.require("pushquality.dataset.created").allowedMetadataKeys())
                .containsExactlyInAnyOrder("operation", "purpose", "status", "revision");
        assertThat(AuditEventCatalog.require("pushquality.dataset.deleted").allowedMetadataKeys())
                .containsExactlyInAnyOrder("operation", "purpose", "status", "revision");
        assertThat(AuditEventCatalog.require("pushquality.dataset.item.updated").allowedMetadataKeys())
                .containsExactlyInAnyOrder(
                        "operation", "datasetId", "labelStatus", "lifecycle", "revision"
                );
        assertThat(AuditEventCatalog.require(
                "pushquality.dataset.item.restored"
        ).allowedMetadataKeys()).containsExactlyInAnyOrder(
                "operation", "datasetId", "labelStatus", "lifecycle", "revision"
        );
        assertThat(AuditEventCatalog.require(
                "pushquality.dataset.item.adjudicated"
        ).allowedMetadataKeys()).containsExactlyInAnyOrder(
                "operation", "datasetId", "labelStatus", "lifecycle", "revision"
        );
        assertThat(AuditEventCatalog.require("pushquality.dataset.revision.created").allowedMetadataKeys())
                .containsExactlyInAnyOrder(
                        "datasetId", "revisionNumber", "datasetRevision", "purpose", "itemCount"
                );
        assertThat(AuditEventCatalog.require("pushquality.dataset.ready.published").allowedMetadataKeys())
                .containsExactlyInAnyOrder(
                        "datasetId", "revision", "purpose", "manifestSha256", "itemCount"
                );
        assertThat(AuditEventCatalog.definitions().stream()
                .filter(definition -> definition.eventType().startsWith("pushquality.")))
                .allSatisfy(definition -> {
                    assertThat(definition.category()).isEqualTo(
                            com.svedentsov.qa.audit.domain.AuditCategory.USER_ACTIVITY
                    );
                    assertThat(definition.dataClassification()).isEqualTo(
                            com.svedentsov.qa.audit.domain.AuditDataClassification.SENSITIVE
                    );
                    assertThat(definition.retentionClass()).isEqualTo("PUSH_QUALITY_AUDIT");
                    assertThat(definition.allowedMetadataKeys()).doesNotContain(
                            "artifactSha", "artifactBytes", "artifactLocator", "downloadToken",
                            "filename", "userId", "title", "description", "content"
                    );
                });
    }

    @Test
    void everyDefinitionHasStableIdentityAndBoundedMetadataPolicy() {
        AuditEventCatalog.definitions().forEach(definition -> {
            assertThat(definition.eventType()).matches(STABLE_TYPE);
            assertThat(definition.schemaVersion()).isPositive();
            assertThat(definition.action()).isEqualTo(
                    definition.eventType().substring(definition.eventType().lastIndexOf('.') + 1)
            );
            assertThat(definition.summaryCode()).isEqualTo("audit." + definition.eventType());
            assertThat(definition.retentionClass()).isNotBlank();
            assertThat(definition.requiredMetadataKeys())
                    .isSubsetOf(definition.allowedMetadataKeys());
        });
    }

    @Test
    void noDynamicIdentifierIsEmbeddedInEventType() {
        assertThat(AuditEventCatalog.eventTypes())
                .allSatisfy(type -> assertThat(type)
                        .doesNotContain("{", "}", "/")
                        .doesNotMatch(".*[0-9a-f]{8}-[0-9a-f-]{27}.*"));
        assertThat(Set.copyOf(AuditEventCatalog.eventTypes()))
                .containsExactlyInAnyOrderElementsOf(AuditEventCatalog.eventTypes());
    }
}
