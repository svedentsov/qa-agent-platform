package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.AssistantScope;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.ContextClaim;

import java.time.Instant;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.JourneySource;

/** Server-owned contracts used to prepare the two exact J7 context artifacts. */
public final class J7ReleaseContextContracts {

    public static final String CANDIDATE_ARTIFACT_TYPE = "qa.context.release-candidate";
    public static final String CANDIDATE_SCHEMA = "qa-context-release-candidate-v1";
    public static final String QUALITY_ARTIFACT_TYPE = "qa.context.quality-evidence";
    public static final String QUALITY_SCHEMA = "qa-context-quality-evidence-v1";

    private static final Pattern SHA_256 = Pattern.compile("^[0-9a-f]{64}$");
    private static final Pattern REVISION = Pattern.compile("^(?:[0-9a-f]{40}|[0-9a-f]{64})$");
    private static final Pattern TOKEN = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._:/-]*$");

    private J7ReleaseContextContracts() {
    }

    public record SourceRunOption(
            JourneySource source,
            String sourceLabel,
            UUID runId,
            Instant startedAt,
            Instant completedAt
    ) {
        public SourceRunOption {
            source = Objects.requireNonNull(source, "source");
            sourceLabel = text(sourceLabel, "sourceLabel", 160);
            runId = id(runId, "runId");
            startedAt = Objects.requireNonNull(startedAt, "startedAt");
            completedAt = Objects.requireNonNull(completedAt, "completedAt");
            if (completedAt.isBefore(startedAt)) {
                throw new IllegalArgumentException("completedAt precedes startedAt");
            }
        }
    }

    public record SelectedSourceRun(
            JourneySource source,
            UUID runId,
            Instant completedAt
    ) {
        public SelectedSourceRun {
            source = Objects.requireNonNull(source, "source");
            runId = id(runId, "runId");
            completedAt = Objects.requireNonNull(completedAt, "completedAt");
        }
    }

    public record CreateCommand(
            UUID captureId,
            UUID runId,
            UUID candidateStepId,
            UUID candidateTaskId,
            UUID candidateArtifactId,
            UUID candidateReceiptId,
            UUID candidateEvidenceId,
            UUID qualityStepId,
            UUID qualityTaskId,
            UUID qualityArtifactId,
            UUID qualityReceiptId,
            UUID qualityEvidenceId,
            AssistantScope scope,
            String releaseId,
            String releaseVersion,
            String candidateId,
            String environment,
            Map<JourneySource, UUID> sourceRuns,
            String requestedBy,
            String idempotencyKey
    ) {
        public CreateCommand {
            captureId = id(captureId, "captureId");
            runId = id(runId, "runId");
            candidateStepId = id(candidateStepId, "candidateStepId");
            candidateTaskId = id(candidateTaskId, "candidateTaskId");
            candidateArtifactId = id(candidateArtifactId, "candidateArtifactId");
            candidateReceiptId = id(candidateReceiptId, "candidateReceiptId");
            candidateEvidenceId = id(candidateEvidenceId, "candidateEvidenceId");
            qualityStepId = id(qualityStepId, "qualityStepId");
            qualityTaskId = id(qualityTaskId, "qualityTaskId");
            qualityArtifactId = id(qualityArtifactId, "qualityArtifactId");
            qualityReceiptId = id(qualityReceiptId, "qualityReceiptId");
            qualityEvidenceId = id(qualityEvidenceId, "qualityEvidenceId");
            scope = Objects.requireNonNull(scope, "scope");
            releaseId = token(releaseId, "releaseId", 160);
            releaseVersion = token(releaseVersion, "releaseVersion", 120);
            candidateId = token(candidateId, "candidateId", 160);
            environment = token(environment, "environment", 80);
            sourceRuns = exactRuns(sourceRuns);
            requestedBy = text(requestedBy, "requestedBy", 160);
            idempotencyKey = idempotency(idempotencyKey);
        }
    }

    public record CaptureView(
            UUID captureId,
            UUID workspaceId,
            String releaseId,
            String releaseVersion,
            String candidateId,
            String environment,
            String sourceRevision,
            Instant asOf,
            List<SelectedSourceRun> sourceRuns,
            String sourceReceiptSetHash,
            String requestedBy,
            List<ContextClaim> contextClaims,
            Instant createdAt,
            Instant completedAt
    ) {
        public CaptureView {
            captureId = id(captureId, "captureId");
            workspaceId = id(workspaceId, "workspaceId");
            releaseId = token(releaseId, "releaseId", 160);
            releaseVersion = token(releaseVersion, "releaseVersion", 120);
            candidateId = token(candidateId, "candidateId", 160);
            environment = token(environment, "environment", 80);
            sourceRevision = revision(sourceRevision);
            asOf = Objects.requireNonNull(asOf, "asOf");
            sourceRuns = List.copyOf(sourceRuns == null ? List.of() : sourceRuns);
            if (sourceRuns.size() != JourneySource.values().length
                    || sourceRuns.stream().map(SelectedSourceRun::source).collect(
                    java.util.stream.Collectors.toSet()).size() != JourneySource.values().length
                    || sourceRuns.stream().map(SelectedSourceRun::runId).distinct().count()
                    != JourneySource.values().length) {
                throw new IllegalArgumentException("J7 capture must expose six unique source runs");
            }
            sourceReceiptSetHash = hash(sourceReceiptSetHash, "sourceReceiptSetHash");
            requestedBy = text(requestedBy, "requestedBy", 160);
            contextClaims = List.copyOf(contextClaims == null ? List.of() : contextClaims);
            if (contextClaims.size() != 2) {
                throw new IllegalArgumentException("J7 capture must expose two context claims");
            }
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
            completedAt = Objects.requireNonNull(completedAt, "completedAt");
            if (!asOf.equals(createdAt) || completedAt.isBefore(createdAt)) {
                throw new IllegalArgumentException("J7 capture time is inconsistent");
            }
        }
    }

    static String sourceLabel(JourneySource source) {
        return switch (Objects.requireNonNull(source, "source")) {
            case J1_REQUIREMENTS -> "J1 — требования и тесты";
            case J2_REGRESSION -> "J2 — влияние изменений и регрессия";
            case J3_DEFECT_RETEST -> "J3 — разбор дефекта и повторная проверка";
            case J4_EXPLORATORY_UI -> "J4 — исследовательская проверка интерфейса";
            case J5_SECURITY -> "J5 — проверка безопасности";
            case J6_TEST_DATA -> "J6 — безопасные тестовые данные";
        };
    }

    private static Map<JourneySource, UUID> exactRuns(Map<JourneySource, UUID> values) {
        EnumMap<JourneySource, UUID> result = new EnumMap<>(JourneySource.class);
        if (values != null) result.putAll(values);
        Set<JourneySource> expected = Set.of(JourneySource.values());
        if (!result.keySet().equals(expected) || result.values().stream().anyMatch(Objects::isNull)
                || new HashSet<>(result.values()).size() != expected.size()) {
            throw new IllegalArgumentException("exactly six unique J1-J6 source runs are required");
        }
        return Map.copyOf(result);
    }

    private static UUID id(UUID value, String field) {
        if (value == null || value.equals(new UUID(0, 0))) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value;
    }

    private static String token(String value, String field, int maximum) {
        String result = text(value, field, maximum);
        if (!TOKEN.matcher(result).matches()) {
            throw new IllegalArgumentException(field + " has an invalid format");
        }
        return result;
    }

    private static String idempotency(String value) {
        String result = text(value, "idempotencyKey", 160);
        if (!result.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,159}")) {
            throw new IllegalArgumentException("idempotencyKey has an invalid format");
        }
        return result;
    }

    private static String revision(String value) {
        String result = text(value, "sourceRevision", 64).toLowerCase(java.util.Locale.ROOT);
        if (!REVISION.matcher(result).matches()) {
            throw new IllegalArgumentException("sourceRevision is not exact");
        }
        return result;
    }

    private static String hash(String value, String field) {
        String result = text(value, field, 64).toLowerCase(java.util.Locale.ROOT);
        if (!SHA_256.matcher(result).matches()) {
            throw new IllegalArgumentException(field + " is not SHA-256");
        }
        return result;
    }

    private static String text(String value, String field, int maximum) {
        String result = Objects.requireNonNull(value, field).strip();
        if (result.isEmpty() || result.length() > maximum || result.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(field + " is empty or too long");
        }
        return result;
    }
}
