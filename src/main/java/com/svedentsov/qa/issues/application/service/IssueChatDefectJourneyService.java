package com.svedentsov.qa.issues.application.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Persists the chat-native, two-turn journey that previews a reproducible defect and creates
 * exactly one Issue only after a confirmation bound to the same conversation and actor.
 */
@Service
public final class IssueChatDefectJourneyService {

    private static final Duration PREVIEW_TTL = Duration.ofMinutes(60);
    private static final int PROJECT_CANDIDATE_LIMIT = 3;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;
    private final OrchestrationTimeSource timeSource;

    public IssueChatDefectJourneyService(
            DatabaseClient database,
            ObjectMapper objectMapper,
            OrchestrationTimeSource timeSource
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
    }

    public Mono<PreviewReceipt> prepare(PrepareRequest request) {
        PrepareRequest exact = requirePrepareRequest(request);
        DefectDraft draft = draft(exact);
        Instant requestedAt = timeSource.now();
        Instant expiresAt = requestedAt.plus(PREVIEW_TTL);
        UUID previewId = stablePreviewId(exact);
        return resolveProject(exact)
                .flatMap(projectId -> preparePreview(
                        exact,
                        draft,
                        projectId,
                        previewId,
                        requestedAt,
                        expiresAt
                ));
    }

    public Mono<ConfirmationReceipt> confirm(ConfirmRequest request) {
        ConfirmRequest exact = requireConfirmRequest(request);
        Instant requestedAt = timeSource.now();
        return database.sql("""
                        SELECT *
                          FROM confirm_agent_chat_issue_defect_preview(
                              :sessionId,
                              :branchId,
                              :turnId,
                              :actorId,
                              :requestedAt
                          )
                        """)
                .bind("sessionId", exact.sessionId())
                .bind("branchId", exact.branchId())
                .bind("turnId", exact.turnId())
                .bind("actorId", exact.actorId())
                .bind("requestedAt", requestedAt)
                .map((row, metadata) -> confirmation(row))
                .one()
                .switchIfEmpty(Mono.error(new JourneyException(
                        JourneyError.STORAGE_FAILURE,
                        "Confirmation function returned no outcome"
                )));
    }

    private Mono<PreviewReceipt> preparePreview(
            PrepareRequest request,
            DefectDraft draft,
            UUID projectId,
            UUID previewId,
            Instant requestedAt,
            Instant expiresAt
    ) {
        return database.sql("""
                        SELECT *
                          FROM prepare_agent_chat_issue_defect_preview(
                              :previewId,
                              :sessionId,
                              :branchId,
                              :turnId,
                              :actorId,
                              :projectId,
                              :requirementCode,
                              :title,
                              :description,
                              CAST(:steps AS JSONB),
                              :expectedResult,
                              :actualResult,
                              :requestedAt,
                              :expiresAt
                          )
                        """)
                .bind("previewId", previewId)
                .bind("sessionId", request.sessionId())
                .bind("branchId", request.branchId())
                .bind("turnId", request.turnId())
                .bind("actorId", request.actorId())
                .bind("projectId", projectId)
                .bind("requirementCode", request.requirementCode())
                .bind("title", draft.title())
                .bind("description", draft.description())
                .bind("steps", json(draft.steps()))
                .bind("expectedResult", draft.expectedResult())
                .bind("actualResult", draft.actualResult())
                .bind("requestedAt", requestedAt)
                .bind("expiresAt", expiresAt)
                .map((row, metadata) -> new PreviewReceipt(
                        required(row, "stored_preview_id", UUID.class),
                        required(row, "stored_project_id", UUID.class),
                        required(row, "stored_preview_hash", String.class).trim(),
                        required(row, "stored_status", String.class),
                        instant(row, "stored_expires_at"),
                        Boolean.TRUE.equals(row.get("created_new", Boolean.class)),
                        request.requirementCode(),
                        request.maximumAllowed(),
                        request.actuallyAccepted(),
                        draft.steps(),
                        draft.expectedResult(),
                        draft.actualResult(),
                        draft.title(),
                        draft.description()
                ))
                .one()
                .switchIfEmpty(Mono.error(new JourneyException(
                        JourneyError.STORAGE_FAILURE,
                        "Preview function returned no receipt"
                )));
    }

    private Mono<UUID> resolveProject(PrepareRequest request) {
        UUID explicitProjectId = parseUuid(request.explicitProjectId());
        if (hasText(request.explicitProjectId()) && explicitProjectId == null) {
            return Mono.error(new JourneyException(
                    JourneyError.PROJECT_NOT_FOUND,
                    "Explicit project id is not a UUID"
            ));
        }
        if (explicitProjectId != null) {
            return database.sql("""
                            SELECT project.id
                              FROM test_case_projects project
                             WHERE project.id = :projectId
                               AND project.status = 'ACTIVE'
                               AND project.created_by = :actorId
                            """)
                    .bind("projectId", explicitProjectId)
                    .bind("actorId", request.actorId().toString())
                    .map((row, metadata) -> required(row, "id", UUID.class))
                    .one()
                    .switchIfEmpty(Mono.error(new JourneyException(
                            JourneyError.PROJECT_NOT_FOUND,
                            "Explicit project is outside the actor scope"
                    )));
        }

        String requirementNeedle = "%" + request.requirementCode() + "%";
        String runMarker = request.requirementCode().replaceFirst("(?i)^REQ-", "");
        String markerNeedle = "%" + runMarker + "%";
        return database.sql("""
                        SELECT DISTINCT project.id
                          FROM test_case_projects project
                         WHERE project.status = 'ACTIVE'
                           AND project.created_by = :actorId
                           AND (
                                UPPER(COALESCE(project.name, '')) LIKE UPPER(:markerNeedle)
                                OR UPPER(COALESCE(project.description, '')) LIKE UPPER(:requirementNeedle)
                                OR EXISTS (
                                    SELECT 1
                                      FROM test_cases test_case
                                     WHERE test_case.project_id = project.id
                                       AND UPPER(CONCAT_WS(
                                           ' ',
                                           test_case.title,
                                           test_case.description,
                                           test_case.preconditions,
                                           test_case.steps::TEXT,
                                           test_case.expected_result,
                                           test_case.test_data::TEXT,
                                           test_case.custom_fields::TEXT
                                       )) LIKE UPPER(:requirementNeedle)
                                )
                                OR EXISTS (
                                    SELECT 1
                                      FROM test_case_sources source
                                     WHERE source.project_id = project.id
                                       AND UPPER(CONCAT_WS(
                                           ' ',
                                           source.title,
                                           source.content
                                       )) LIKE UPPER(:requirementNeedle)
                                )
                                OR EXISTS (
                                    SELECT 1
                                      FROM issues issue
                                     WHERE issue.project_id = project.id
                                       AND UPPER(CONCAT_WS(
                                           ' ',
                                           issue.title,
                                           issue.description
                                       )) LIKE UPPER(:requirementNeedle)
                                )
                           )
                         ORDER BY project.id
                         LIMIT 3
                        """)
                .bind("actorId", request.actorId().toString())
                .bind("markerNeedle", markerNeedle)
                .bind("requirementNeedle", requirementNeedle)
                .map((row, metadata) -> required(row, "id", UUID.class))
                .all()
                .collectList()
                .flatMap(candidates -> {
                    if (candidates.isEmpty()) {
                        return Mono.error(new JourneyException(
                                JourneyError.PROJECT_NOT_FOUND,
                                "No actor-owned active project contains the requirement evidence"
                        ));
                    }
                    if (candidates.size() > 1) {
                        return Mono.error(new JourneyException(
                                JourneyError.PROJECT_AMBIGUOUS,
                                "More than one actor-owned project contains the requirement evidence"
                        ));
                    }
                    return Mono.just(candidates.getFirst());
                });
    }

    private DefectDraft draft(PrepareRequest request) {
        String code = request.requirementCode();
        int maximum = request.maximumAllowed();
        int actual = request.actuallyAccepted();
        List<String> steps = List.of(
                "Открыть форму оформления заказа.",
                "Ввести количество " + actual + " единиц.",
                "Нажать кнопку «Подтвердить»."
        );
        String expected = "Форма отклоняет количество " + actual
                + ", поскольку требование " + code + " разрешает не более "
                + maximum + " единиц, и показывает сообщение об ошибке.";
        String actualResult = "Форма принимает " + actual
                + " единиц и продолжает оформление заказа.";
        String title = "Нарушение ограничения количества заказа — "
                + code + " (" + maximum + "/" + actual + ")";
        String description = String.join("\n",
                "Требование: " + code,
                "",
                "Шаги воспроизведения:",
                "1. " + steps.get(0),
                "2. " + steps.get(1),
                "3. " + steps.get(2),
                "",
                "Ожидаемый результат: " + expected,
                "Фактический результат: " + actualResult
        );
        return new DefectDraft(title, description, steps, expected, actualResult);
    }

    private ConfirmationReceipt confirmation(Row row) {
        return new ConfirmationReceipt(
                ConfirmationOutcome.valueOf(required(row, "outcome", String.class)),
                row.get("stored_preview_id", UUID.class),
                row.get("stored_project_id", UUID.class),
                row.get("stored_issue_id", UUID.class),
                row.get("stored_receipt_id", UUID.class),
                trimmed(row.get("stored_preview_hash", String.class)),
                trimmed(row.get("stored_receipt_digest", String.class)),
                Objects.requireNonNullElse(row.get("stored_requirement_code", String.class), ""),
                Objects.requireNonNullElse(row.get("stored_title", String.class), ""),
                Objects.requireNonNullElse(row.get("stored_actual_result", String.class), ""),
                Objects.requireNonNullElse(row.get("stored_expected_result", String.class), ""),
                Boolean.TRUE.equals(row.get("created_new", Boolean.class)),
                nullableInstant(row, "stored_approved_at")
        );
    }

    private PrepareRequest requirePrepareRequest(PrepareRequest request) {
        PrepareRequest exact = Objects.requireNonNull(request, "request");
        requireCoordinates(
                exact.sessionId(),
                exact.branchId(),
                exact.turnId(),
                exact.actorId()
        );
        if (!hasText(exact.requirementCode())
                || !exact.requirementCode().toUpperCase(Locale.ROOT).startsWith("REQ-")
                || exact.requirementCode().length() > 160) {
            throw new JourneyException(
                    JourneyError.INVALID_REQUEST,
                    "A bounded requirement code is required"
            );
        }
        if (exact.maximumAllowed() < 0
                || exact.actuallyAccepted() <= exact.maximumAllowed()) {
            throw new JourneyException(
                    JourneyError.INVALID_REQUEST,
                    "Actually accepted quantity must exceed the requirement maximum"
            );
        }
        return new PrepareRequest(
                exact.sessionId(),
                exact.branchId(),
                exact.turnId(),
                exact.actorId(),
                trimmed(exact.explicitProjectId()),
                exact.requirementCode().trim().toUpperCase(Locale.ROOT),
                exact.maximumAllowed(),
                exact.actuallyAccepted()
        );
    }

    private ConfirmRequest requireConfirmRequest(ConfirmRequest request) {
        ConfirmRequest exact = Objects.requireNonNull(request, "request");
        requireCoordinates(
                exact.sessionId(),
                exact.branchId(),
                exact.turnId(),
                exact.actorId()
        );
        return exact;
    }

    private void requireCoordinates(UUID... coordinates) {
        for (UUID coordinate : coordinates) {
            if (coordinate == null
                    || coordinate.getMostSignificantBits() == 0L
                    && coordinate.getLeastSignificantBits() == 0L) {
                throw new JourneyException(
                        JourneyError.INVALID_REQUEST,
                        "Non-empty conversation coordinates are required"
                );
            }
        }
    }

    private UUID stablePreviewId(PrepareRequest request) {
        String material = String.join(
                ":",
                "agent-chat-issue-defect-preview-v1",
                request.sessionId().toString(),
                request.branchId().toString(),
                request.turnId().toString()
        );
        return UUID.nameUUIDFromBytes(material.getBytes(StandardCharsets.UTF_8));
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new JourneyException(
                    JourneyError.INVALID_REQUEST,
                    "Preview steps cannot be serialized",
                    error
            );
        }
    }

    private static <T> T required(Row row, String field, Class<T> type) {
        T value = row.get(field, type);
        if (value == null) {
            throw new JourneyException(
                    JourneyError.STORAGE_FAILURE,
                    "Required journey field is absent: " + field
            );
        }
        return value;
    }

    private static Instant instant(Row row, String field) {
        Instant value = nullableInstant(row, field);
        if (value == null) {
            throw new JourneyException(
                    JourneyError.STORAGE_FAILURE,
                    "Required journey timestamp is absent: " + field
            );
        }
        return value;
    }

    private static Instant nullableInstant(Row row, String field) {
        OffsetDateTime value = row.get(field, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static UUID parseUuid(String value) {
        if (!hasText(value)) {
            return null;
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String trimmed(String value) {
        return value == null ? "" : value.trim();
    }

    public record PrepareRequest(
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            UUID actorId,
            String explicitProjectId,
            String requirementCode,
            int maximumAllowed,
            int actuallyAccepted
    ) {
    }

    public record PreviewReceipt(
            UUID previewId,
            UUID projectId,
            String previewHash,
            String status,
            Instant expiresAt,
            boolean createdNew,
            String requirementCode,
            int maximumAllowed,
            int actuallyAccepted,
            List<String> steps,
            String expectedResult,
            String actualResult,
            String title,
            String description
    ) {
        public PreviewReceipt {
            steps = List.copyOf(steps == null ? List.of() : steps);
        }
    }

    public record ConfirmRequest(
            UUID sessionId,
            UUID branchId,
            UUID turnId,
            UUID actorId
    ) {
    }

    public record ConfirmationReceipt(
            ConfirmationOutcome outcome,
            UUID previewId,
            UUID projectId,
            UUID issueId,
            UUID receiptId,
            String previewHash,
            String receiptDigest,
            String requirementCode,
            String title,
            String actualResult,
            String expectedResult,
            boolean createdNew,
            Instant approvedAt
    ) {
    }

    public enum ConfirmationOutcome {
        CREATED,
        COMPLETED_REPLAY,
        NOT_FOUND,
        EXPIRED,
        SCOPE_DENIED
    }

    public enum JourneyError {
        INVALID_REQUEST,
        PROJECT_NOT_FOUND,
        PROJECT_AMBIGUOUS,
        STORAGE_FAILURE
    }

    public static final class JourneyException extends RuntimeException {

        private final JourneyError error;

        public JourneyException(JourneyError error, String message) {
            super(message);
            this.error = Objects.requireNonNull(error, "error");
        }

        public JourneyException(JourneyError error, String message, Throwable cause) {
            super(message, cause);
            this.error = Objects.requireNonNull(error, "error");
        }

        public JourneyError error() {
            return error;
        }
    }

    private record DefectDraft(
            String title,
            String description,
            List<String> steps,
            String expectedResult,
            String actualResult
    ) {
    }
}
