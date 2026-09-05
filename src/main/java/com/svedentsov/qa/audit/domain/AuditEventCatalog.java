package com.svedentsov.qa.audit.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Code-first source of truth for canonical Audit event types. */
public final class AuditEventCatalog {

    private static final Set<String> AUTH_METADATA = Set.of(
            "authMethod", "failureCode", "throttleBucket", "reauthenticationAgeSeconds"
    );
    private static final Set<String> ACCESS_METADATA = Set.of(
            "changedFields", "permissionCodes", "roleCodes", "sessionCount",
            "recoveryMethod", "authorizationDecisionId", "policyCode", "toolName",
            "projectId", "userId"
    );
    private static final Set<String> AGENT_METADATA = Set.of(
            "agentVersion", "agentLevel", "modelProvider", "modelName", "toolName",
            "toolType", "approvalId", "authorizationDecisionId", "retryCount",
            "parentExecutionId"
    );
    private static final Set<String> ASSISTANT_FAILURE_METADATA = Set.of(
            "component", "errorCode", "failureCode", "safeMessage", "journalSequence", "sourceProvenance",
            "diagnosticAvailable", "captureStatus", "retryable", "interactionMode",
            "failureType", "rootCauseType", "failureMessage", "rootCauseMessage",
            "failureOrigin", "sourceReference", "stackFrames", "causeChain"
    );
    private static final Set<String> SYSTEM_METADATA = Set.of(
            "jobType", "configurationKeys", "failureCode"
    );
    private static final Set<String> INTEGRATION_METADATA = Set.of(
            "integrationType", "deliveryAttempt", "failureCode"
    );
    private static final Set<String> AUDIT_METADATA = Set.of(
            "exportFormat", "eventCount", "retentionClass", "affectedSources", "failureCode",
            "policyVersion", "cutoffAt", "manifestId", "manifestDigest"
    );
    private static final Set<String> PUSH_UPLOAD_METADATA = Set.of(
            "evaluationStarted", "sourceSha256", "sourceBytes"
    );
    private static final Set<String> PUSH_PREFLIGHT_COMPLETED_METADATA = Set.of(
            "preflightStatus", "startAllowed", "rowCount", "columnCount", "evaluationStarted"
    );
    private static final Set<String> PUSH_PREFLIGHT_FAILED_METADATA = Set.of(
            "failureCode", "draftCreated", "evaluationStarted"
    );
    private static final Set<String> PUSH_EVALUATION_STARTED_METADATA = Set.of(
            "evaluationStarted", "runType", "profileVersion", "configFingerprint",
            "inputSnapshotHash", "approvalId"
    );
    private static final Set<String> PUSH_CORRECTED_RUN_ADMITTED_METADATA =
            Set.of(
                    "parentRunId",
                    "sourceRowId",
                    "rowEvaluationId",
                    "runType"
            );
    private static final Set<String> PUSH_ROW_EVALUATION_STARTED_METADATA = Set.of(
            "evaluationMode", "semanticCachePolicy", "revisionNumber",
            "parentRowEvaluationId", "attemptId", "contentHash",
            "reasonReference", "previousStatus", "newStatus",
            "contributesToBatchVerdict"
    );
    private static final Set<String> PUSH_ROW_EVALUATION_RETRY_METADATA = Set.of(
            "retryType", "attemptNumber", "attemptId", "previousStatus",
            "newStatus", "contributesToBatchVerdict"
    );
    private static final Set<String> PUSH_ROW_EVALUATION_CANCELLED_METADATA = Set.of(
            "attemptNumber", "previousStatus", "newStatus",
            "contributesToBatchVerdict"
    );
    private static final Set<String> PUSH_ROW_EVALUATION_COMPLETED_METADATA = Set.of(
            "evaluationMode", "revisionNumber", "attemptNumber",
            "previousStatus", "newStatus", "semanticCachePolicy",
            "cacheStatus", "contentHash", "evaluationFingerprint",
            "semanticState", "systemVerdict", "qualityScore",
            "requiresHumanReview", "contributesToBatchVerdict"
    );
    private static final Set<String> PUSH_ROW_EVALUATION_FAILED_METADATA = Set.of(
            "evaluationMode", "revisionNumber", "attemptNumber",
            "previousStatus", "newStatus", "semanticCachePolicy",
            "cacheStatus", "contentHash", "failureCode",
            "contributesToBatchVerdict"
    );
    private static final Set<String> PUSH_EXPORT_REQUESTED_METADATA = Set.of(
            "exportType", "selectionCount", "selectionFingerprint", "snapshotIdentity",
            "filterIdentity"
    );
    private static final Set<String> PUSH_EXPORT_COMPLETED_METADATA = Set.of(
            "exportType", "reportFingerprint", "rowCount", "manifestSchemaVersion",
            "csvSchemaVersion", "formulaEscapeVersion"
    );
    private static final Set<String> PUSH_EVALUATOR_FEEDBACK_METADATA = Set.of(
            "evaluatorCode", "sentiment", "linkedEvaluatorCount",
            "supersedesFeedbackId"
    );
    private static final Set<String> PUSH_DATASET_MUTATION_METADATA = Set.of(
            "operation", "purpose", "status", "revision"
    );
    private static final Set<String> PUSH_DATASET_ITEM_MUTATION_METADATA = Set.of(
            "operation", "datasetId", "labelStatus", "lifecycle", "revision"
    );
    private static final Set<String> PUSH_DATASET_REVISION_METADATA = Set.of(
            "datasetId", "revisionNumber", "datasetRevision", "purpose", "itemCount"
    );
    private static final Set<String> PUSH_DATASET_READY_MANIFEST_METADATA = Set.of(
            "datasetId", "revision", "purpose", "manifestSha256", "itemCount"
    );
    private static final Set<String> ACCESS_CHANGES = Set.of(
            "status", "displayName", "accountType", "identitySource", "roles", "permissions",
            "sessionCount", "recoveryState", "projectMembership"
    );
    private static final Set<String> AGENT_CHANGES = Set.of(
            "runStatus", "delegationStatus", "approvalStatus", "sideEffectStatus"
    );
    private static final Set<String> SYSTEM_CHANGES = Set.of("enabled", "policyState");
    private static final Set<String> INTEGRATION_CHANGES = Set.of("enabled", "deliveryStatus");

    private static final Map<String, AuditEventDefinition> DEFINITIONS = buildDefinitions();

    private AuditEventCatalog() {
    }

    public static List<AuditEventDefinition> definitions() {
        return List.copyOf(DEFINITIONS.values());
    }

    public static Set<String> eventTypes() {
        return DEFINITIONS.keySet();
    }

    public static AuditEventDefinition require(String eventType) {
        AuditEventDefinition definition = DEFINITIONS.get(eventType);
        if (definition == null) {
            throw new AuditValidationException("AUDIT_EVENT_TYPE_UNKNOWN",
                    "Unknown Audit event type: " + eventType);
        }
        return definition;
    }

    private static Map<String, AuditEventDefinition> buildDefinitions() {
        List<AuditEventDefinition> definitions = new ArrayList<>();

        add(definitions, AuditCategory.SECURITY_ACCESS, AuditSeverity.INFO,
                AuditDataClassification.SENSITIVE, "SECURITY_ACCESS", AUTH_METADATA, Set.of(),
                "auth.login.succeeded", "auth.reauthentication.succeeded", "auth.logout.completed");
        add(definitions, AuditCategory.SECURITY_ACCESS, AuditSeverity.WARNING,
                AuditDataClassification.SENSITIVE, "SECURITY_ACCESS", AUTH_METADATA, Set.of(),
                "auth.login.failed", "auth.login.throttled");
        add(definitions, AuditCategory.SECURITY_ACCESS, AuditSeverity.WARNING,
                AuditDataClassification.SENSITIVE, "SECURITY_ACCESS", ACCESS_METADATA, Set.of(),
                "authorization.request.denied");

        add(definitions, AuditCategory.SECURITY_ACCESS, AuditSeverity.INFO,
                AuditDataClassification.SENSITIVE, "CONTROL_PLANE", ACCESS_METADATA, ACCESS_CHANGES,
                "access.bootstrap.completed", "access.user.created", "access.user.profile_updated", "access.user.status_changed",
                "access.user.permissions_replaced", "access.user.temporary_password_reset",
                "access.user.password_changed", "access.user.sessions_revoked", "access.role.permissions_replaced",
                "access.project.membership_granted", "access.project.membership_revoked",
                "access.recovery.completed");

        add(definitions, AuditCategory.AGENT_LIFECYCLE, AuditSeverity.INFO,
                AuditDataClassification.INTERNAL, "AGENT_LIFECYCLE", AGENT_METADATA, AGENT_CHANGES,
                "agent.run.requested", "agent.run.started", "agent.run.completed",
                "agent.run.cancelled", "agent.delegation.started", "agent.delegation.completed",
                "agent.approval.requested", "agent.approval.approved",
                "agent.side_effect.completed");
        add(definitions, AuditCategory.AGENT_LIFECYCLE, AuditSeverity.WARNING,
                AuditDataClassification.SENSITIVE, "AGENT_LIFECYCLE", AGENT_METADATA, AGENT_CHANGES,
                "agent.approval.rejected");
        add(definitions, AuditCategory.AGENT_LIFECYCLE, AuditSeverity.ERROR,
                AuditDataClassification.INTERNAL, "AGENT_LIFECYCLE", AGENT_METADATA, AGENT_CHANGES,
                "agent.run.failed", "agent.run.timed_out", "agent.delegation.failed",
                "agent.side_effect.failed");
        add(definitions, AuditCategory.AGENT_LIFECYCLE, AuditSeverity.ERROR,
                AuditDataClassification.RESTRICTED, "AGENT_LIFECYCLE", ASSISTANT_FAILURE_METADATA, Set.of(),
                "assistant.turn.failed");

        add(definitions, AuditCategory.CONTROL_PLANE, AuditSeverity.INFO,
                AuditDataClassification.SENSITIVE, "CONTROL_PLANE", SYSTEM_METADATA, SYSTEM_CHANGES,
                "system.settings.updated");
        add(definitions, AuditCategory.SYSTEM_OPERATION, AuditSeverity.INFO,
                AuditDataClassification.INTERNAL, "SYSTEM_OPERATION", SYSTEM_METADATA, Set.of(),
                "system.scheduler.job_started", "system.scheduler.job_completed");
        add(definitions, AuditCategory.SYSTEM_OPERATION, AuditSeverity.ERROR,
                AuditDataClassification.INTERNAL, "SYSTEM_OPERATION", SYSTEM_METADATA, Set.of(),
                "system.scheduler.job_failed");

        add(definitions, AuditCategory.INTEGRATION, AuditSeverity.INFO,
                AuditDataClassification.SENSITIVE, "CONTROL_PLANE", INTEGRATION_METADATA, INTEGRATION_CHANGES,
                "integration.configuration.updated", "integration.delivery.completed");
        add(definitions, AuditCategory.INTEGRATION, AuditSeverity.ERROR,
                AuditDataClassification.SENSITIVE, "CONTROL_PLANE", INTEGRATION_METADATA, INTEGRATION_CHANGES,
                "integration.delivery.failed");

        add(definitions, AuditCategory.CONTROL_PLANE, AuditSeverity.INFO,
                AuditDataClassification.SENSITIVE, "CONTROL_PLANE", AUDIT_METADATA, Set.of(),
                "audit.export.requested", "audit.export.completed", "audit.export.downloaded",
                "audit.retention.completed");
        add(definitions, AuditCategory.CONTROL_PLANE, AuditSeverity.WARNING,
                AuditDataClassification.RESTRICTED, "SECURITY_ACCESS", AUDIT_METADATA, Set.of(),
                "audit.event.sensitive_viewed");
        add(definitions, AuditCategory.CONTROL_PLANE, AuditSeverity.ERROR,
                AuditDataClassification.SENSITIVE, "CONTROL_PLANE", AUDIT_METADATA, Set.of(),
                "audit.export.failed");

        add(definitions, AuditCategory.USER_ACTIVITY, AuditSeverity.INFO,
                AuditDataClassification.SENSITIVE, "PUSH_QUALITY_AUDIT",
                PUSH_UPLOAD_METADATA, Set.of(), "pushquality.upload.completed");
        add(definitions, AuditCategory.USER_ACTIVITY, AuditSeverity.INFO,
                AuditDataClassification.SENSITIVE, "PUSH_QUALITY_AUDIT",
                PUSH_PREFLIGHT_COMPLETED_METADATA, Set.of(), "pushquality.preflight.completed");
        add(definitions, AuditCategory.USER_ACTIVITY, AuditSeverity.WARNING,
                AuditDataClassification.SENSITIVE, "PUSH_QUALITY_AUDIT",
                PUSH_PREFLIGHT_FAILED_METADATA, Set.of(), "pushquality.preflight.failed");
        add(definitions, AuditCategory.USER_ACTIVITY, AuditSeverity.INFO,
                AuditDataClassification.SENSITIVE, "PUSH_QUALITY_AUDIT",
                PUSH_EVALUATION_STARTED_METADATA, Set.of(), "pushquality.evaluation.started");
        add(definitions, AuditCategory.USER_ACTIVITY, AuditSeverity.INFO,
                AuditDataClassification.SENSITIVE, "PUSH_QUALITY_AUDIT",
                PUSH_CORRECTED_RUN_ADMITTED_METADATA, Set.of(),
                "pushquality.corrected_run.admitted");
        add(definitions, AuditCategory.USER_ACTIVITY, AuditSeverity.INFO,
                AuditDataClassification.SENSITIVE, "PUSH_QUALITY_AUDIT",
                PUSH_ROW_EVALUATION_STARTED_METADATA, Set.of(),
                "pushquality.row_evaluation.started");
        add(definitions, AuditCategory.USER_ACTIVITY, AuditSeverity.INFO,
                AuditDataClassification.SENSITIVE, "PUSH_QUALITY_AUDIT",
                PUSH_ROW_EVALUATION_RETRY_METADATA, Set.of(),
                "pushquality.row_evaluation.retry_requested");
        add(definitions, AuditCategory.USER_ACTIVITY, AuditSeverity.INFO,
                AuditDataClassification.SENSITIVE, "PUSH_QUALITY_AUDIT",
                PUSH_ROW_EVALUATION_CANCELLED_METADATA, Set.of(),
                "pushquality.row_evaluation.cancelled");
        add(definitions, AuditCategory.USER_ACTIVITY, AuditSeverity.INFO,
                AuditDataClassification.SENSITIVE, "PUSH_QUALITY_AUDIT",
                PUSH_ROW_EVALUATION_COMPLETED_METADATA, Set.of(),
                "pushquality.row_evaluation.completed");
        add(definitions, AuditCategory.USER_ACTIVITY, AuditSeverity.ERROR,
                AuditDataClassification.SENSITIVE, "PUSH_QUALITY_AUDIT",
                PUSH_ROW_EVALUATION_FAILED_METADATA, Set.of(),
                "pushquality.row_evaluation.failed");
        add(definitions, AuditCategory.USER_ACTIVITY, AuditSeverity.INFO,
                AuditDataClassification.SENSITIVE, "PUSH_QUALITY_AUDIT",
                PUSH_EXPORT_REQUESTED_METADATA, Set.of(), "pushquality.export.requested");
        add(definitions, AuditCategory.USER_ACTIVITY, AuditSeverity.INFO,
                AuditDataClassification.SENSITIVE, "PUSH_QUALITY_AUDIT",
                PUSH_EXPORT_COMPLETED_METADATA, Set.of(), "pushquality.export.completed");
        add(definitions, AuditCategory.USER_ACTIVITY, AuditSeverity.INFO,
                AuditDataClassification.SENSITIVE, "PUSH_QUALITY_AUDIT",
                PUSH_EVALUATOR_FEEDBACK_METADATA, Set.of(),
                "pushquality.evaluator_feedback.created",
                "pushquality.evaluator_feedback.superseded");
        add(definitions, AuditCategory.USER_ACTIVITY, AuditSeverity.INFO,
                AuditDataClassification.SENSITIVE, "PUSH_QUALITY_AUDIT",
                PUSH_DATASET_MUTATION_METADATA, Set.of(),
                "pushquality.dataset.created",
                "pushquality.dataset.updated",
                "pushquality.dataset.archived",
                "pushquality.dataset.restored",
                "pushquality.dataset.deleted");
        add(definitions, AuditCategory.USER_ACTIVITY, AuditSeverity.INFO,
                AuditDataClassification.SENSITIVE, "PUSH_QUALITY_AUDIT",
                PUSH_DATASET_ITEM_MUTATION_METADATA, Set.of(),
                "pushquality.dataset.item.created",
                "pushquality.dataset.item.updated",
                "pushquality.dataset.item.archived",
                "pushquality.dataset.item.restored",
                "pushquality.dataset.item.deleted",
                "pushquality.dataset.item.labeled",
                "pushquality.dataset.item.reviewed",
                "pushquality.dataset.item.adjudicated");
        add(definitions, AuditCategory.USER_ACTIVITY, AuditSeverity.INFO,
                AuditDataClassification.SENSITIVE, "PUSH_QUALITY_AUDIT",
                PUSH_DATASET_REVISION_METADATA, Set.of(),
                "pushquality.dataset.revision.created");
        add(definitions, AuditCategory.USER_ACTIVITY, AuditSeverity.INFO,
                AuditDataClassification.SENSITIVE, "PUSH_QUALITY_AUDIT",
                PUSH_DATASET_READY_MANIFEST_METADATA, Set.of(),
                "pushquality.dataset.ready.published");

        LinkedHashMap<String, AuditEventDefinition> result = new LinkedHashMap<>();
        for (AuditEventDefinition definition : definitions) {
            AuditEventDefinition duplicate = result.putIfAbsent(definition.eventType(), definition);
            if (duplicate != null) {
                throw new IllegalStateException("Duplicate Audit event type: " + definition.eventType());
            }
        }
        return Collections.unmodifiableMap(result);
    }

    private static void add(
            List<AuditEventDefinition> target,
            AuditCategory category,
            AuditSeverity severity,
            AuditDataClassification classification,
            String retentionClass,
            Set<String> allowedMetadata,
            Set<String> allowedChangeFields,
            String... eventTypes
    ) {
        for (String eventType : eventTypes) {
            String action = eventType.substring(eventType.lastIndexOf('.') + 1);
            target.add(new AuditEventDefinition(
                    eventType,
                    (short) 1,
                    category,
                    action,
                    severity,
                    "audit." + eventType,
                    classification,
                    retentionClass,
                    Set.of(),
                    allowedMetadata,
                    allowedChangeFields
            ));
        }
    }
}
