package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ApplicabilityOperator;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.EvaluationApplicability;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Bounded authorized display contract, never a provider request or release evidence. */
public final class PushEvaluatorMappingPreviewContracts {
    public static final String VERSION = "push-evaluator-input-mapping-preview-v1";
    public static final int MAX_ITEMS = 10;
    public static final int MAX_VALUE_CODE_POINTS = 2048;

    private PushEvaluatorMappingPreviewContracts() { }

    public record PreviewRequest(
        UUID profileId,
        long profileVersion,
        UUID datasetId,
        UUID datasetRevisionId,
        List<UUID> itemIds
    ) {
        public PreviewRequest {
            // HTTP constraints belong to the API adapter; application entry revalidates.
            itemIds = itemIds == null ? null : java.util.Collections.unmodifiableList(new java.util.ArrayList<>(itemIds));
        }
    }

    public enum PreparationState { READY, INVALID_SOURCE, UNAVAILABLE }
    public enum SourceValueState { MISSING, NULL, EMPTY, VALUE, UNAVAILABLE, UNKNOWN }
    public enum MappingState { RESOLVED, OMITTED_OPTIONAL, BLOCKED_REQUIRED, INVALID_INPUT, UNAVAILABLE_SOURCE }
    public enum InputInvocationState {
        CALLABLE, BLOCKED_REQUIRED, NOT_APPLICABLE, NO_EVIDENCE_WINDOWS,
        INVALID_INPUT, UNAVAILABLE_SOURCE, NOT_EVALUATED
    }
    public enum ValueVisibility { AVAILABLE, TRUNCATED, OMITTED, UNAVAILABLE, REFERENCE_METADATA_ONLY }
    public enum ReferenceState { AVAILABLE, UNAVAILABLE, NOT_EVALUATED }

    public record PreviewContext(UUID profileId, UUID profileFamilyId, long profileVersion,
                                 String profileFingerprint, UUID publicationId,
                                 String executionPlanDigest, String evaluatorDefinitionDigest) { }

    public record DatasetSelection(UUID datasetId, UUID revisionId, long revisionNumber, String purpose) { }

    public record SourceItem(UUID itemId, int ordinal, long itemRevision) { }

    public record SourceItemsPage(UUID projectId, DatasetSelection dataset, int afterOrdinal, int limit,
                                  Integer nextAfterOrdinal, List<SourceItem> items) {
        public SourceItemsPage { items = List.copyOf(items); }
    }

    public record ReferenceSelection(ReferenceType type, UUID versionId, List<UUID> selectedEntryIds,
                                     ReferenceState state, String contentDigest,
                                     Integer sourceEntryCount, Integer selectedEntryCount) {
        public ReferenceSelection { selectedEntryIds = List.copyOf(selectedEntryIds); }
    }

    public record InputMapping(String name, InputSource source, boolean required,
                               SourceValueState sourceState, String sourceStateReason,
                               MappingState resolutionState, String reason,
                               ValueVisibility valueVisibility, String valuePreview,
                               ReferenceSelection reference) {
        @Override public String toString() {
            return "InputMapping[name=" + name + ", source=" + source + ", resolutionState=" + resolutionState
                + ", value=[REDACTED]]";
        }
    }

    public record ConditionMapping(String inputName, ApplicabilityOperator operator, Boolean matched) { }

    public record PreviewRow(UUID itemId, Integer ordinal, Long itemRevision,
                             PreparationState sourceState, String sourceReasonCode,
                             InputInvocationState inputInvocationState, EvaluationApplicability applicability,
                             List<InputMapping> inputs, List<ConditionMapping> conditions) {
        public PreviewRow { inputs = List.copyOf(inputs); conditions = List.copyOf(conditions); }
    }

    public record Preview(String schemaVersion, UUID projectId, String evaluatorCode, UUID evaluatorVersionId,
                          long evaluatorVersion, PreviewContext context, DatasetSelection dataset,
                          String inputResolutionVersion, String sourceMaterializationVersion,
                          int maxValueCodePoints, List<PreviewRow> rows, Instant observedAt,
                          boolean providerCallMade, boolean readinessEvidenceCreated) {
        public Preview { rows = List.copyOf(rows); }
    }
}
