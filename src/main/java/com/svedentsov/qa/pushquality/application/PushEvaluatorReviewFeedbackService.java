package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorReviewFeedbackContracts.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;

import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.ANNOTATE;
import static com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes.PROFILE_READ;

/**
 * Application boundary for evaluator-linked reviewer feedback.
 */
@Service
public final class PushEvaluatorReviewFeedbackService {

    private static final Pattern EVALUATOR_CODE = Pattern.compile(
        "^[A-Z][A-Z0-9_]{1,119}$"
    );
    private static final Pattern SHA_256 = Pattern.compile(
        "^[0-9a-f]{64}$"
    );
    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 50;

    private final PushProjectScopeAuthorizer projectAuthorizer;
    private final PushPermissionPort permissions;
    private final PushGlobalEvaluatorPort evaluators;
    private final PushEvaluatorReviewFeedbackPort feedback;
    private final PushEvaluatorReviewFeedbackAuditPort audit;
    private final Clock clock;
    private final ObjectMapper canonicalMapper;
    private final TransactionalOperator transactions;

    @Autowired
    public PushEvaluatorReviewFeedbackService(
        PushProjectScopeAuthorizer projectAuthorizer,
        PushPermissionPort permissions,
        PushGlobalEvaluatorPort evaluators,
        PushEvaluatorReviewFeedbackPort feedback,
        PushEvaluatorReviewFeedbackAuditPort audit,
        Clock clock,
        ObjectMapper objectMapper,
        ReactiveTransactionManager transactionManager
    ) {
        this(
            projectAuthorizer,
            permissions,
            evaluators,
            feedback,
            audit,
            clock,
            objectMapper,
            TransactionalOperator.create(Objects.requireNonNull(
                transactionManager,
                "transactionManager"
            ))
        );
    }

    PushEvaluatorReviewFeedbackService(
        PushProjectScopeAuthorizer projectAuthorizer,
        PushPermissionPort permissions,
        PushGlobalEvaluatorPort evaluators,
        PushEvaluatorReviewFeedbackPort feedback,
        PushEvaluatorReviewFeedbackAuditPort audit,
        Clock clock,
        ObjectMapper objectMapper,
        TransactionalOperator transactions
    ) {
        this.projectAuthorizer = Objects.requireNonNull(
            projectAuthorizer,
            "projectAuthorizer"
        );
        this.permissions = Objects.requireNonNull(
            permissions,
            "permissions"
        );
        this.evaluators = Objects.requireNonNull(evaluators, "evaluators");
        this.feedback = Objects.requireNonNull(feedback, "feedback");
        this.audit = Objects.requireNonNull(audit, "audit");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.transactions = transactions;
        this.canonicalMapper = Objects.requireNonNull(
                objectMapper,
                "objectMapper"
            ).copy()
            .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
    }

    public Mono<ReviewFeedbackPage> list(
        UUID projectId,
        String evaluatorCode,
        String cursor,
        Integer requestedLimit
    ) {
        String code = evaluatorCode(evaluatorCode);
        int limit = requestedLimit == null ? DEFAULT_LIMIT : requestedLimit;
        if (limit < 1 || limit > MAX_LIMIT) {
            throw failure(
                FailureKind.BAD_REQUEST,
                "PUSH_EVALUATOR_FEEDBACK_LIMIT_INVALID"
            );
        }
        Cursor decoded = cursor(cursor);
        return authorize(projectId, PROFILE_READ)
            .then(requireEvaluator(code))
            .then(feedback.listActive(
                    projectId,
                    code,
                    decoded == null ? null : decoded.createdAt(),
                    decoded == null ? null : decoded.id(),
                    limit + 1
                )
                .collectList())
            .map(values -> page(values, limit));
    }

    public Mono<ReviewFeedback> create(
        UUID projectId,
        String evaluatorCode,
        ReviewerSentiment sentiment,
        String pushTitle,
        String pushDescription,
        String reviewerComment,
        String proposedTitle,
        String proposedDescription,
        UUID observedEvaluatorVersionId,
        List<String> additionalEvaluatorCodes,
        String sourceName,
        LocalDate sourceObservedOn,
        Integer sourceRowNumber,
        String sourceSha256,
        BigDecimal sourceOriginalScore,
        String idempotencyKey
    ) {
        return mutate(
            projectId,
            evaluatorCode,
            sentiment,
            pushTitle,
            pushDescription,
            reviewerComment,
            proposedTitle,
            proposedDescription,
            observedEvaluatorVersionId,
            additionalEvaluatorCodes,
            sourceName,
            sourceObservedOn,
            sourceRowNumber,
            sourceSha256,
            sourceOriginalScore,
            null,
            idempotencyKey
        );
    }

    public Mono<ReviewFeedback> supersede(
        UUID projectId,
        String evaluatorCode,
        UUID feedbackId,
        ReviewerSentiment sentiment,
        String pushTitle,
        String pushDescription,
        String reviewerComment,
        String proposedTitle,
        String proposedDescription,
        UUID observedEvaluatorVersionId,
        List<String> additionalEvaluatorCodes,
        String sourceName,
        LocalDate sourceObservedOn,
        Integer sourceRowNumber,
        String sourceSha256,
        BigDecimal sourceOriginalScore,
        String idempotencyKey
    ) {
        Objects.requireNonNull(feedbackId, "feedbackId");
        return mutate(
            projectId,
            evaluatorCode,
            sentiment,
            pushTitle,
            pushDescription,
            reviewerComment,
            proposedTitle,
            proposedDescription,
            observedEvaluatorVersionId,
            additionalEvaluatorCodes,
            sourceName,
            sourceObservedOn,
            sourceRowNumber,
            sourceSha256,
            sourceOriginalScore,
            feedbackId,
            idempotencyKey
        );
    }

    private Mono<ReviewFeedback> mutate(
        UUID projectId,
        String primaryEvaluatorCode,
        ReviewerSentiment sentiment,
        String pushTitle,
        String pushDescription,
        String reviewerComment,
        String proposedTitle,
        String proposedDescription,
        UUID observedEvaluatorVersionId,
        List<String> additionalEvaluatorCodes,
        String sourceName,
        LocalDate sourceObservedOn,
        Integer sourceRowNumber,
        String sourceSha256,
        BigDecimal sourceOriginalScore,
        UUID supersedesFeedbackId,
        String idempotencyKey
    ) {
        String code = evaluatorCode(primaryEvaluatorCode);
        ReviewerSentiment checkedSentiment = Objects.requireNonNull(
            sentiment,
            "sentiment"
        );
        String title = text(pushTitle, "pushTitle", 5_000, false);
        String description = text(
            pushDescription,
            "pushDescription",
            10_000,
            false
        );
        String comment = text(
            reviewerComment,
            "reviewerComment",
            20_000,
            true
        );
        String suggestedTitle = text(
            proposedTitle,
            "proposedTitle",
            5_000,
            true
        );
        String suggestedDescription = text(
            proposedDescription,
            "proposedDescription",
            10_000,
            true
        );
        Source source = source(
            sourceName,
            sourceObservedOn,
            sourceRowNumber,
            sourceSha256,
            sourceOriginalScore
        );
        List<EvaluatorLink> links = links(
            code,
            observedEvaluatorVersionId,
            additionalEvaluatorCodes
        );
        String keyHash = keyHash(idempotencyKey);

        return authorize(projectId, ANNOTATE)
            .flatMap(identity -> validateEvaluators(links)
                .then(supersedesFeedbackId == null
                    ? Mono.empty()
                    : feedback.findActive(
                        projectId,
                        code,
                        supersedesFeedbackId
                    )
                    .switchIfEmpty(Mono.error(failure(
                        FailureKind.NOT_FOUND,
                        "PUSH_EVALUATOR_FEEDBACK_NOT_FOUND"
                    )))
                    .then())
                .then(Mono.defer(() -> {
                    Instant occurredAt = clock.instant();
                    String actorId = actorId(identity);
                    CreateReviewFeedbackCommand command =
                        new CreateReviewFeedbackCommand(
                            UUID.randomUUID(),
                            projectId,
                            checkedSentiment,
                            title,
                            description,
                            comment,
                            suggestedTitle,
                            suggestedDescription,
                            actorId,
                            actorName(identity),
                            source.name(),
                            source.observedOn(),
                            source.rowNumber(),
                            source.sha256(),
                            source.originalScore(),
                            supersedesFeedbackId,
                            links,
                            keyHash,
                            fingerprint(
                                projectId,
                                checkedSentiment,
                                title,
                                description,
                                comment,
                                suggestedTitle,
                                suggestedDescription,
                                source,
                                supersedesFeedbackId,
                                links
                            ),
                            occurredAt
                        );
                    return feedback.create(command)
                        .flatMap(result -> auditIfCreated(
                            result,
                            code,
                            occurredAt
                        ));
                })))
            .transform(this::transactional);
    }

    private Mono<ReviewFeedback> auditIfCreated(
        CreateReviewFeedbackResult result,
        String primaryEvaluatorCode,
        Instant occurredAt
    ) {
        if (!result.created()) return Mono.just(result.feedback());
        ReviewFeedback created = result.feedback();
        var event = new PushEvaluatorReviewFeedbackAuditPort.FeedbackMutation(
            created.projectId(),
            created.id(),
            primaryEvaluatorCode,
            created.sentiment(),
            created.evaluatorLinks().size(),
            created.supersedesFeedbackId(),
            occurredAt
        );
        Mono<Void> auditWrite = created.supersedesFeedbackId() == null
            ? audit.created(event)
            : audit.superseded(event);
        return auditWrite.thenReturn(created);
    }

    private Mono<Void> validateEvaluators(List<EvaluatorLink> links) {
        return reactor.core.publisher.Flux.fromIterable(links)
            .concatMap(link -> evaluators.findDefinition(link.evaluatorCode())
                .switchIfEmpty(Mono.error(failure(
                    FailureKind.NOT_FOUND,
                    "PUSH_EVALUATOR_FEEDBACK_EVALUATOR_NOT_FOUND"
                )))
                .then(link.evaluatorVersionId() == null
                    ? Mono.empty()
                    : evaluators.findVersion(
                        link.evaluatorCode(),
                        link.evaluatorVersionId()
                    )
                    .switchIfEmpty(Mono.error(failure(
                        FailureKind.NOT_FOUND,
                        "PUSH_EVALUATOR_FEEDBACK_VERSION_NOT_FOUND"
                    )))
                    .then()))
            .then();
    }

    private Mono<Void> requireEvaluator(String evaluatorCode) {
        return evaluators.findDefinition(evaluatorCode)
            .switchIfEmpty(Mono.error(failure(
                FailureKind.NOT_FOUND,
                "PUSH_EVALUATOR_FEEDBACK_EVALUATOR_NOT_FOUND"
            )))
            .then();
    }

    private Mono<PushActor> authorize(
        UUID projectId,
        String permission
    ) {
        Objects.requireNonNull(projectId, "projectId");
        return projectAuthorizer.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(permission)
                .thenReturn(identity));
    }

    private ReviewFeedbackPage page(List<ReviewFeedback> values, int limit) {
        boolean hasNext = values.size() > limit;
        List<ReviewFeedback> items = List.copyOf(
            hasNext ? values.subList(0, limit) : values
        );
        String next = hasNext
            ? encodeCursor(items.get(items.size() - 1))
            : null;
        return new ReviewFeedbackPage(items, next);
    }

    private static List<EvaluatorLink> links(
        String primaryCode,
        UUID primaryVersionId,
        List<String> additionalCodes
    ) {
        LinkedHashMap<String, UUID> values = new LinkedHashMap<>();
        values.put(primaryCode, primaryVersionId);
        if (additionalCodes != null) {
            additionalCodes.forEach(value -> values.putIfAbsent(
                evaluatorCode(value),
                null
            ));
        }
        if (values.size() > 20) {
            throw failure(
                FailureKind.BAD_REQUEST,
                "PUSH_EVALUATOR_FEEDBACK_LINK_LIMIT_EXCEEDED"
            );
        }
        return values.entrySet().stream()
            .map(entry -> new EvaluatorLink(entry.getKey(), entry.getValue()))
            .toList();
    }

    private static Source source(
        String sourceName,
        LocalDate sourceObservedOn,
        Integer sourceRowNumber,
        String sourceSha256,
        BigDecimal sourceOriginalScore
    ) {
        boolean absent = sourceName == null
            && sourceObservedOn == null
            && sourceRowNumber == null
            && sourceSha256 == null
            && sourceOriginalScore == null;
        if (absent) return new Source(null, null, null, null, null);
        String name = text(sourceName, "sourceName", 512, false);
        if (sourceObservedOn == null
            || sourceRowNumber == null
            || sourceRowNumber < 1
            || sourceSha256 == null
            || !SHA_256.matcher(sourceSha256.trim().toLowerCase()).matches()
            || sourceOriginalScore != null
            && (sourceOriginalScore.compareTo(BigDecimal.ZERO) < 0
            || sourceOriginalScore.compareTo(BigDecimal.ONE) > 0)) {
            throw failure(
                FailureKind.BAD_REQUEST,
                "PUSH_EVALUATOR_FEEDBACK_SOURCE_INVALID"
            );
        }
        return new Source(
            name,
            sourceObservedOn,
            sourceRowNumber,
            sourceSha256.trim().toLowerCase(),
            sourceOriginalScore
        );
    }

    private static String evaluatorCode(String value) {
        String code = text(value, "evaluatorCode", 120, false);
        if (!EVALUATOR_CODE.matcher(code).matches()) {
            throw failure(
                FailureKind.BAD_REQUEST,
                "PUSH_EVALUATOR_FEEDBACK_EVALUATOR_CODE_INVALID"
            );
        }
        return code;
    }

    private static String text(
        String value,
        String field,
        int maxLength,
        boolean nullable
    ) {
        if (value == null || value.isBlank()) {
            if (nullable) return null;
            throw failure(
                FailureKind.BAD_REQUEST,
                "PUSH_EVALUATOR_FEEDBACK_" + field.toUpperCase()
                    + "_REQUIRED"
            );
        }
        String normalized = value.trim();
        if (normalized.length() > maxLength
            || normalized.codePoints().anyMatch(character ->
            Character.isISOControl(character)
                && character != '\n'
                && character != '\r'
                && character != '\t')) {
            throw failure(
                FailureKind.BAD_REQUEST,
                "PUSH_EVALUATOR_FEEDBACK_" + field.toUpperCase()
                    + "_INVALID"
            );
        }
        return normalized;
    }

    private String fingerprint(Object... values) {
        try {
            return sha256(canonicalMapper.writeValueAsBytes(
                Arrays.asList(values)
            ));
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not fingerprint evaluator feedback",
                error
            );
        }
    }

    private static String keyHash(String key) {
        if (key == null || key.isBlank()) {
            throw failure(
                FailureKind.PRECONDITION_REQUIRED,
                "IDEMPOTENCY_KEY_REQUIRED"
            );
        }
        String normalized = key.trim();
        if (normalized.length() < 8 || normalized.length() > 200) {
            throw failure(
                FailureKind.BAD_REQUEST,
                "IDEMPOTENCY_KEY_INVALID"
            );
        }
        return sha256(normalized.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(value)
            );
        } catch (Exception error) {
            throw new IllegalStateException("Could not compute SHA-256", error);
        }
    }

    private static String actorId(PushActor identity) {
        if (identity.userId() != null && !identity.userId().isBlank()) {
            return identity.userId().trim();
        }
        if (identity.username().orElse(null) != null && !identity.username().orElse(null).isBlank()) {
            return identity.username().orElse(null).trim();
        }
        throw failure(
            FailureKind.UNAUTHORIZED,
            "AUTHENTICATED_ACTOR_REQUIRED"
        );
    }

    private static String actorName(PushActor identity) {
        return identity.username().orElse(null) == null || identity.username().orElse(null).isBlank()
            ? actorId(identity)
            : identity.username().orElse(null).trim();
    }

    private static Cursor cursor(String encoded) {
        if (encoded == null || encoded.isBlank()) return null;
        try {
            String value = new String(
                Base64.getUrlDecoder().decode(encoded),
                StandardCharsets.UTF_8
            );
            int separator = value.lastIndexOf('|');
            if (separator < 1) throw new IllegalArgumentException();
            return new Cursor(
                Instant.parse(value.substring(0, separator)),
                UUID.fromString(value.substring(separator + 1))
            );
        } catch (RuntimeException error) {
            throw failure(
                FailureKind.BAD_REQUEST,
                "PUSH_EVALUATOR_FEEDBACK_CURSOR_INVALID"
            );
        }
    }

    private static String encodeCursor(ReviewFeedback value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(
            (value.createdAt() + "|" + value.id()).getBytes(
                StandardCharsets.UTF_8
            )
        );
    }

    private <T> Mono<T> transactional(Mono<T> work) {
        return transactions == null ? work : transactions.transactional(work);
    }

    private static PushQualityFailure failure(
        FailureKind kind,
        String code
    ) {
        return new PushQualityFailure(kind, code);
    }

    private record Cursor(Instant createdAt, UUID id) {
    }

    private record Source(
        String name,
        LocalDate observedOn,
        Integer rowNumber,
        String sha256,
        BigDecimal originalScore
    ) {
    }
}
