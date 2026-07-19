package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.issues.domain.model.IssueStatus;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import io.r2dbc.spi.R2dbcException;
import org.springframework.dao.DataAccessException;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.*;

/**
 * Доверенная локальная граница к настоящим задачам самой платформы.
 *
 * <p>Это не Jira и не имитация Jira. Создание задачи и неизменяемой J3-привязки
 * выполняет одна функция PostgreSQL. Повторное чтение заново сверяет строку
 * {@code issues}, неизменяемую привязку и точный хеш сохранённой записи.</p>
 */
public final class PlatformIssueDefectTrackerGateway implements DefectTrackerGateway {

    static final String PROVIDER = "platform-issues";
    private static final String RECORD_SCHEMA = "j3-platform-defect-record-v1";
    private static final Set<String> RECORD_FIELDS = Set.of(
            "schemaVersion", "requestId", "requestHash", "issueId", "tenantId",
            "projectId", "workspaceId", "scopeHash", "trackerProject",
            "defectDraftHash", "approvalHash", "reproductionReceiptHash",
            "issueType", "severity", "status", "titleHash", "descriptionHash",
            "requestedAt", "createdAt");

    private final DatabaseClient databaseClient;
    private final OrchestrationTimeSource timeSource;
    private final DefectProtectedArtifactContentPort artifactContentPort;
    private final ObjectMapper mapper;

    public PlatformIssueDefectTrackerGateway(
            DatabaseClient databaseClient,
            OrchestrationTimeSource timeSource,
            ObjectMapper objectMapper,
            DefectProtectedArtifactContentPort artifactContentPort
    ) {
        this.databaseClient = Objects.requireNonNull(databaseClient, "databaseClient");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.artifactContentPort = Objects.requireNonNull(
                artifactContentPort, "artifactContentPort");
        ObjectMapper source = objectMapper == null
                ? new ObjectMapper().findAndRegisterModules() : objectMapper;
        this.mapper = source.copy().findAndRegisterModules()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature());
    }

    @Override
    public Mono<DefectHandle> create(DefectCreateRequest request) {
        DefectCreateRequest value = requireRequest(request);
        UUID projectId = projectId(value.scope().projectId());
        UUID issueId = stableUuid("issue", value.requestId());
        if (!value.draft().attachmentArtifacts().isEmpty()) {
            // A hash-bound reference is not proof that the local tracker may read or
            // expose the attachment. Until a trusted attachment content/ACL boundary
            // and an authoritative immutable issue binding exist, reject the whole
            // request before reading text or creating an issue; never drop attachments.
            return Mono.error(new SecurityException(
                    "J3_LOCAL_DEFECT_ATTACHMENT_TRUST_BOUNDARY_MISSING"));
        }

        return Mono.zip(
                        readText(value, value.draft().titleArtifact(),
                                DefectProtectedArtifactContentPort.ContentRole.TITLE),
                        readText(value, value.draft().descriptionArtifact(),
                                DefectProtectedArtifactContentPort.ContentRole.DESCRIPTION))
                .flatMap(content -> createStored(
                        value, projectId, issueId, content.getT1(), content.getT2()))
                .onErrorMap(R2dbcException.class, this::mapDatabaseError)
                .onErrorMap(DataAccessException.class, this::mapDatabaseError);
    }

    private Mono<String> readText(
            DefectCreateRequest request,
            ProtectedArtifactRef reference,
            DefectProtectedArtifactContentPort.ContentRole role
    ) {
        return Mono.defer(() -> {
            Mono<DefectProtectedArtifactContentPort.ResolvedTextArtifact> read =
                    artifactContentPort.readSanitizedText(request.scope(), reference, role);
            if (read == null) {
                return Mono.error(new SecurityException(
                        "J3_LOCAL_DEFECT_CONTENT_PORT_INVALID"));
            }
            return read.switchIfEmpty(Mono.error(new SecurityException(
                            "J3_LOCAL_DEFECT_PROTECTED_ARTIFACT_MISSING")))
                    .map(resolved -> requireResolvedText(
                            request, reference, role, resolved));
        });
    }

    private Mono<DefectHandle> createStored(
            DefectCreateRequest value,
            UUID projectId,
            UUID issueId,
            String title,
            String description
    ) {
        return databaseClient.sql("""
                SELECT stored_issue_id, stored_request_hash,
                       stored_tracker_project, stored_created_at
                FROM create_local_j3_platform_defect(
                    :requestId, :idempotencyKey, :requestHash, :issueId,
                    :tenantId, :projectId, :workspaceId, :scopeHash,
                    :trackerProject, :draftHash, :approvalHash,
                    :reproductionHash, :issueType, :severity,
                    :title, :description, :requestedAt
                )
                """)
                .bind("requestId", value.requestId())
                .bind("idempotencyKey", value.idempotencyKey())
                .bind("requestHash", value.requestHash())
                .bind("issueId", issueId)
                .bind("tenantId", value.scope().tenantId())
                .bind("projectId", projectId)
                .bind("workspaceId", value.scope().workspaceId())
                .bind("scopeHash", value.scope().scopeHash())
                .bind("trackerProject", value.draft().trackerProject())
                .bind("draftHash", value.draft().draftHash())
                .bind("approvalHash", value.approvalHash())
                .bind("reproductionHash", value.draft().reproductionReceiptHash())
                .bind("issueType", value.draft().issueType())
                .bind("severity", value.draft().severity().name())
                .bind("title", title)
                .bind("description", description)
                .bind("requestedAt", value.requestedAt())
                .map((row, metadata) -> new DefectHandle(
                        PROVIDER,
                        required(row.get("stored_tracker_project", String.class),
                                "trackerProject"),
                        Objects.requireNonNull(
                                row.get("stored_issue_id", UUID.class), "issueId").toString(),
                        hash(row.get("stored_request_hash", String.class), "requestHash"),
                        Objects.requireNonNull(
                                row.get("stored_created_at", Instant.class), "createdAt")))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J3_LOCAL_DEFECT_NOT_CREATED")));
    }

    @Override
    public Mono<AuthoritativeDefect> fetchOfficial(DefectHandle handle) {
        DefectHandle expected = Objects.requireNonNull(handle, "handle");
        if (!PROVIDER.equals(expected.provider())) {
            return Mono.error(new SecurityException(
                    "J3_LOCAL_DEFECT_PROVIDER_MISMATCH"));
        }
        UUID issueId;
        try {
            issueId = UUID.fromString(expected.externalDefectId());
        } catch (IllegalArgumentException error) {
            return Mono.error(new SecurityException(
                    "J3_LOCAL_DEFECT_ID_INVALID", error));
        }

        return databaseClient.sql("""
                SELECT binding.request_id, binding.request_hash, binding.issue_id,
                       binding.tenant_id, binding.project_id, binding.workspace_id,
                       binding.scope_hash, binding.tracker_project,
                       binding.defect_draft_hash, binding.approval_hash,
                       binding.reproduction_receipt_hash, binding.issue_type,
                       binding.severity, binding.title_hash,
                       binding.description_hash, binding.record_json,
                       binding.record_digest, binding.requested_at,
                       binding.created_at,
                       issue.project_id AS issue_project_id,
                       issue.title AS issue_title,
                       issue.description AS issue_description,
                       issue.type AS issue_type_current,
                       issue.status AS issue_status
                FROM agent_workspace_j3_local_defect_bindings binding
                JOIN issues issue ON issue.id = binding.issue_id
                WHERE binding.issue_id = :issueId
                """)
                .bind("issueId", issueId)
                .map((row, metadata) -> new StoredDefect(
                        Objects.requireNonNull(row.get("request_id", UUID.class), "requestId"),
                        hash(row.get("request_hash", String.class), "requestHash"),
                        Objects.requireNonNull(row.get("issue_id", UUID.class), "issueId"),
                        required(row.get("tenant_id", String.class), "tenantId"),
                        Objects.requireNonNull(row.get("project_id", UUID.class), "projectId"),
                        Objects.requireNonNull(row.get("workspace_id", UUID.class), "workspaceId"),
                        hash(row.get("scope_hash", String.class), "scopeHash"),
                        required(row.get("tracker_project", String.class), "trackerProject"),
                        hash(row.get("defect_draft_hash", String.class), "draftHash"),
                        hash(row.get("approval_hash", String.class), "approvalHash"),
                        hash(row.get("reproduction_receipt_hash", String.class),
                                "reproductionHash"),
                        required(row.get("issue_type", String.class), "issueType"),
                        required(row.get("severity", String.class), "severity"),
                        hash(row.get("title_hash", String.class), "titleHash"),
                        hash(row.get("description_hash", String.class), "descriptionHash"),
                        required(row.get("record_json", String.class), "recordJson"),
                        hash(row.get("record_digest", String.class), "recordDigest"),
                        Objects.requireNonNull(row.get("requested_at", Instant.class),
                                "requestedAt"),
                        Objects.requireNonNull(row.get("created_at", Instant.class), "createdAt"),
                        Objects.requireNonNull(row.get("issue_project_id", UUID.class),
                                "issueProjectId"),
                        required(row.get("issue_title", String.class), "issueTitle"),
                        required(row.get("issue_description", String.class), "issueDescription"),
                        required(row.get("issue_type_current", String.class), "issueTypeCurrent"),
                        required(row.get("issue_status", String.class), "issueStatus")))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "J3_LOCAL_DEFECT_OFFICIAL_RECORD_MISSING")))
                .map(stored -> authoritative(expected, stored))
                .onErrorMap(R2dbcException.class, this::mapDatabaseError)
                .onErrorMap(DataAccessException.class, this::mapDatabaseError);
    }

    private DefectCreateRequest requireRequest(DefectCreateRequest request) {
        DefectCreateRequest value = Objects.requireNonNull(request, "request");
        if (!DefectJourneyHashing.defectCreateRequestHash(value)
                .equals(value.requestHash())) {
            throw new SecurityException("J3_LOCAL_DEFECT_REQUEST_HASH_INVALID");
        }
        if (!DefectJourneyHashing.defectDraftHash(value.draft())
                .equals(value.draft().draftHash())) {
            throw new SecurityException("J3_LOCAL_DEFECT_DRAFT_HASH_INVALID");
        }
        if (!value.draft().scopeHash().equals(value.scope().scopeHash())
                || !value.draft().trackerProject().equals(value.scope().projectId())) {
            throw new SecurityException("J3_LOCAL_DEFECT_SCOPE_INVALID");
        }
        if (!"BUG".equals(value.draft().issueType())) {
            throw new IllegalArgumentException("J3_LOCAL_DEFECT_REQUIRES_BUG_TYPE");
        }
        projectId(value.scope().projectId());
        return value;
    }

    private String requireResolvedText(
            DefectCreateRequest request,
            ProtectedArtifactRef expected,
            DefectProtectedArtifactContentPort.ContentRole role,
            DefectProtectedArtifactContentPort.ResolvedTextArtifact resolved
    ) {
        DefectProtectedArtifactContentPort.ResolvedTextArtifact value =
                Objects.requireNonNull(resolved, "resolved");
        EvidenceRef evidence = value.evidence();
        String text = value.sanitizedText();
        int maximum = role == DefectProtectedArtifactContentPort.ContentRole.TITLE
                ? 500 : 262_144;
        boolean invalidText = text.isBlank() || text.length() > maximum
                || hasUnsupportedControlCharacter(text)
                || role == DefectProtectedArtifactContentPort.ContentRole.TITLE
                && (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0);
        boolean invalidBinding = !value.artifactId().equals(expected.artifactId())
                || !value.contentHash().equals(expected.contentHash())
                || !value.mediaType().equals(expected.mediaType())
                || !supportedMediaType(role, value.mediaType())
                || !sha256(text).equals(expected.contentHash())
                || !evidence.verified()
                || evidence.kind() != EvidenceKind.ARTIFACT
                || !evidence.scopeHash().equals(request.scope().scopeHash())
                || !evidence.contentHash().equals(expected.contentHash())
                || !evidence.subjectId().equals(expected.artifactId())
                || evidence.observedAt().isAfter(request.requestedAt().plusSeconds(300));
        if (invalidText || invalidBinding) {
            throw new SecurityException(
                    "J3_LOCAL_DEFECT_PROTECTED_ARTIFACT_INVALID:" + role);
        }
        return text;
    }

    private boolean supportedMediaType(
            DefectProtectedArtifactContentPort.ContentRole role,
            String mediaType
    ) {
        String normalized = mediaType.toLowerCase(Locale.ROOT);
        return role == DefectProtectedArtifactContentPort.ContentRole.TITLE
                ? "text/plain".equals(normalized)
                : Set.of("text/plain", "text/markdown").contains(normalized);
    }

    private boolean hasUnsupportedControlCharacter(String value) {
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (Character.isHighSurrogate(character)) {
                if (index + 1 >= value.length()
                        || !Character.isLowSurrogate(value.charAt(index + 1))) {
                    return true;
                }
                index++;
            } else if (Character.isLowSurrogate(character)
                    || Character.isISOControl(character)
                    && character != '\n' && character != '\r' && character != '\t') {
                return true;
            }
        }
        return false;
    }

    private AuthoritativeDefect authoritative(
            DefectHandle expected,
            StoredDefect stored
    ) {
        ExternalDefectStatus currentStatus = externalStatus(stored.issueStatus());
        if (!stored.issueId().toString().equals(expected.externalDefectId())
                || !stored.requestHash().equals(expected.requestHash())
                || !stored.trackerProject().equals(expected.trackerProject())
                || !stored.createdAt().equals(expected.createdAt())
                || stored.createdAt().isBefore(stored.requestedAt())
                || !stored.projectId().equals(stored.issueProjectId())
                || !stored.issueType().equals(stored.issueTypeCurrent())
                || !sha256(stored.issueTitle()).equals(stored.titleHash())
                || !sha256(stored.issueDescription()).equals(stored.descriptionHash())
                || !sha256(stored.recordJson()).equals(stored.recordDigest())) {
            throw new SecurityException("J3_LOCAL_DEFECT_OFFICIAL_BINDING_INVALID");
        }
        requireRecord(stored);
        Instant observedAt = timeSource.now();
        Instant fetchedAt = observedAt.isBefore(stored.createdAt())
                ? stored.createdAt() : observedAt;
        EvidenceRef evidence = new EvidenceRef(
                stableUuid("evidence", stored.recordDigest()),
                stored.scopeHash(),
                EvidenceKind.DEFECT_TRACKER,
                stored.recordDigest(),
                EvidenceIntegrity.VERIFIED,
                "platform-issues-postgres",
                stored.issueId().toString(),
                fetchedAt);
        return new AuthoritativeDefect(
                expected,
                stored.scopeHash(),
                stored.defectDraftHash(),
                stored.approvalHash(),
                currentStatus,
                stored.recordDigest(),
                List.of(evidence),
                fetchedAt);
    }

    private ExternalDefectStatus externalStatus(String status) {
        final IssueStatus current;
        try {
            current = IssueStatus.valueOf(status);
        } catch (IllegalArgumentException error) {
            throw new SecurityException("J3_LOCAL_DEFECT_STATUS_UNSUPPORTED", error);
        }
        return switch (current) {
            case OPEN -> ExternalDefectStatus.OPEN;
            case IN_PROGRESS -> ExternalDefectStatus.IN_PROGRESS;
            case IN_REVIEW -> ExternalDefectStatus.IN_REVIEW;
            case RESOLVED -> ExternalDefectStatus.RESOLVED;
            case CLOSED -> ExternalDefectStatus.CLOSED;
            case BLOCKED -> ExternalDefectStatus.BLOCKED;
            case REJECTED -> ExternalDefectStatus.REJECTED;
            case DEFERRED -> ExternalDefectStatus.DEFERRED;
            case CANCELLED -> ExternalDefectStatus.CANCELLED;
            case ARCHIVED -> ExternalDefectStatus.ARCHIVED;
        };
    }

    private void requireRecord(StoredDefect stored) {
        try {
            JsonNode record = mapper.readTree(stored.recordJson());
            if (record == null || !record.isObject()
                    || !fields(record).equals(RECORD_FIELDS)
                    || !RECORD_SCHEMA.equals(record.path("schemaVersion").asText())
                    || !stored.requestId().toString().equals(record.path("requestId").asText())
                    || !stored.requestHash().equals(record.path("requestHash").asText())
                    || !stored.issueId().toString().equals(record.path("issueId").asText())
                    || !stored.tenantId().equals(record.path("tenantId").asText())
                    || !stored.projectId().toString().equals(record.path("projectId").asText())
                    || !stored.workspaceId().toString().equals(record.path("workspaceId").asText())
                    || !stored.scopeHash().equals(record.path("scopeHash").asText())
                    || !stored.trackerProject().equals(record.path("trackerProject").asText())
                    || !stored.defectDraftHash().equals(record.path("defectDraftHash").asText())
                    || !stored.approvalHash().equals(record.path("approvalHash").asText())
                    || !stored.reproductionReceiptHash().equals(
                            record.path("reproductionReceiptHash").asText())
                    || !stored.issueType().equals(record.path("issueType").asText())
                    || !stored.severity().equals(record.path("severity").asText())
                    || !"OPEN".equals(record.path("status").asText())
                    || !stored.titleHash().equals(record.path("titleHash").asText())
                    || !stored.descriptionHash().equals(record.path("descriptionHash").asText())
                    || !stored.requestedAt().equals(
                            recordInstant(record.path("requestedAt")))
                    || !stored.createdAt().equals(recordInstant(record.path("createdAt")))) {
                throw new SecurityException("J3_LOCAL_DEFECT_RECORD_INVALID");
            }
        } catch (SecurityException error) {
            throw error;
        } catch (Exception error) {
            SecurityException rejected = new SecurityException(
                    "J3_LOCAL_DEFECT_RECORD_DECODING_FAILED");
            rejected.initCause(error);
            throw rejected;
        }
    }

    private Instant recordInstant(JsonNode value) {
        if (!value.isTextual() || value.asText().isBlank()) {
            throw new SecurityException("J3_LOCAL_DEFECT_RECORD_TIME_INVALID");
        }
        try {
            return OffsetDateTime.parse(value.asText()).toInstant();
        } catch (RuntimeException error) {
            throw new SecurityException("J3_LOCAL_DEFECT_RECORD_TIME_INVALID", error);
        }
    }

    private RuntimeException mapDatabaseError(R2dbcException error) {
        return switch (Objects.toString(error.getSqlState(), "")) {
            case "23505" -> new IllegalStateException(
                    "J3_LOCAL_DEFECT_IDEMPOTENCY_CONFLICT", error);
            case "23503" -> new IllegalStateException(
                    "J3_LOCAL_DEFECT_WORKSPACE_MISSING", error);
            case "42501" -> new SecurityException(
                    "J3_LOCAL_DEFECT_SCOPE_REJECTED", error);
            default -> new IllegalStateException(
                    "J3_LOCAL_DEFECT_STORAGE_REJECTED", error);
        };
    }

    private RuntimeException mapDatabaseError(DataAccessException error) {
        Throwable cause = error;
        while (cause != null) {
            if (cause instanceof R2dbcException databaseError) {
                return mapDatabaseError(databaseError);
            }
            cause = cause.getCause();
        }
        return new IllegalStateException("J3_LOCAL_DEFECT_STORAGE_REJECTED", error);
    }

    private UUID projectId(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException(
                    "J3_LOCAL_DEFECT_PROJECT_ID_INVALID", error);
        }
    }

    private UUID stableUuid(String kind, Object coordinate) {
        return UUID.nameUUIDFromBytes(("j3-platform-defect-" + kind + "-v1\n" + coordinate)
                .getBytes(StandardCharsets.UTF_8));
    }

    private String required(String value, String field) {
        String result = Objects.requireNonNull(value, field).trim();
        if (result.isEmpty()) {
            throw new IllegalStateException(field + " is empty");
        }
        return result;
    }

    private String hash(String value, String field) {
        String result = required(value, field).toLowerCase(java.util.Locale.ROOT);
        if (!result.matches("[0-9a-f]{64}")) {
            throw new IllegalStateException(field + " is not SHA-256");
        }
        return result;
    }

    private Set<String> fields(JsonNode node) {
        Set<String> result = new LinkedHashSet<>();
        Iterator<String> names = node.fieldNames();
        names.forEachRemaining(result::add);
        return result;
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private record StoredDefect(
            UUID requestId,
            String requestHash,
            UUID issueId,
            String tenantId,
            UUID projectId,
            UUID workspaceId,
            String scopeHash,
            String trackerProject,
            String defectDraftHash,
            String approvalHash,
            String reproductionReceiptHash,
            String issueType,
            String severity,
            String titleHash,
            String descriptionHash,
            String recordJson,
            String recordDigest,
            Instant requestedAt,
            Instant createdAt,
            UUID issueProjectId,
            String issueTitle,
            String issueDescription,
            String issueTypeCurrent,
            String issueStatus
    ) {
    }
}
