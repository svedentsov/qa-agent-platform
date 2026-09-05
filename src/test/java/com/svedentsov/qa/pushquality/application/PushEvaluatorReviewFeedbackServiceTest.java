package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushGlobalEvaluatorPort
    .StoredGlobalEvaluatorDefinition;
import com.svedentsov.qa.pushquality.application.port.identity.PushPermissionPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorReviewFeedbackContracts
    .CreateReviewFeedbackCommand;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorReviewFeedbackContracts
    .CreateReviewFeedbackResult;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorReviewFeedbackContracts
    .ReviewFeedback;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorReviewFeedbackContracts
    .ReviewerSentiment;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
    .LifecycleState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class PushEvaluatorReviewFeedbackServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "92a32e7d-7dee-4da3-8607-db7f4279a28a"
    );
    private static final Instant NOW = Instant.parse(
        "2026-09-03T10:53:27Z"
    );
    private static final String CODE = "TOV_PRODUCT_SCENARIO_FIT";

    private PushProjectScopeAuthorizer authorizer;
    private PushPermissionPort permissions;
    private PushGlobalEvaluatorPort evaluators;
    private PushEvaluatorReviewFeedbackPort feedback;
    private PushEvaluatorReviewFeedbackAuditPort audit;
    private PushEvaluatorReviewFeedbackService service;

    @BeforeEach
    void setUp() {
        authorizer = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PushPermissionPort.class);
        evaluators = mock(PushGlobalEvaluatorPort.class);
        feedback = mock(PushEvaluatorReviewFeedbackPort.class);
        audit = mock(PushEvaluatorReviewFeedbackAuditPort.class);
        when(authorizer.requireProjectAccess(PROJECT_ID)).thenReturn(
            Mono.just(new com.svedentsov.qa.pushquality.application.port.identity.PushActor("reviewer-id", java.util.Optional.ofNullable("reviewer"), com.svedentsov.qa.pushquality.application.port.identity.PushActor.TrustLevel.AUTHENTICATED))
        );
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(evaluators.findDefinition(anyString())).thenReturn(Mono.just(
            definition()
        ));
        when(audit.created(any())).thenReturn(Mono.empty());
        when(audit.superseded(any())).thenReturn(Mono.empty());
        service = new PushEvaluatorReviewFeedbackService(
            authorizer,
            permissions,
            evaluators,
            feedback,
            audit,
            Clock.fixed(NOW, ZoneOffset.UTC),
            new ObjectMapper().findAndRegisterModules(),
            (org.springframework.transaction.reactive.TransactionalOperator)
                null
        );
    }

    @Test
    void createsProjectScopedImmutableFeedbackWithServerActorAndProvenance() {
        when(feedback.create(any())).thenAnswer(invocation -> {
            CreateReviewFeedbackCommand command = invocation.getArgument(0);
            return Mono.just(new CreateReviewFeedbackResult(
                stored(command),
                true
            ));
        });

        ReviewFeedback result = service.create(
            PROJECT_ID,
            CODE,
            ReviewerSentiment.DISLIKE,
            " Лёгкий перекус 🍔 ",
            "Бургеры и хот-доги к вечеру.",
            "Название обещает лёгкий перекус, но содержание тяжёлое.",
            "Бургеры к вечеру",
            null,
            null,
            List.of("TOV_MESSAGE_SPECIFICITY"),
            "pushes_for_review_28_08.xlsx",
            LocalDate.parse("2026-08-28"),
            2,
            "A".repeat(64),
            BigDecimal.ZERO,
            "review-feedback-row-2"
        ).block();

        assertThat(result).isNotNull();
        ArgumentCaptor<CreateReviewFeedbackCommand> command =
            ArgumentCaptor.forClass(CreateReviewFeedbackCommand.class);
        verify(feedback).create(command.capture());
        assertThat(command.getValue().pushTitle())
            .isEqualTo("Лёгкий перекус 🍔");
        assertThat(command.getValue().reviewerId()).isEqualTo("reviewer-id");
        assertThat(command.getValue().reviewerName()).isEqualTo("reviewer");
        assertThat(command.getValue().sourceSha256()).isEqualTo("a".repeat(64));
        assertThat(command.getValue().evaluatorLinks())
            .extracting(value -> value.evaluatorCode())
            .containsExactly(CODE, "TOV_MESSAGE_SPECIFICITY");
        assertThat(command.getValue().idempotencyKeyHash())
            .matches("[0-9a-f]{64}")
            .doesNotContain("review-feedback-row-2");
        verify(audit).created(any());
        verify(audit, never()).superseded(any());
    }

    @Test
    void doesNotDuplicateAuditWhenRepositoryReplaysTheSameRequest() {
        when(feedback.create(any())).thenAnswer(invocation -> {
            CreateReviewFeedbackCommand command = invocation.getArgument(0);
            return Mono.just(new CreateReviewFeedbackResult(
                stored(command),
                false
            ));
        });

        service.create(
            PROJECT_ID,
            CODE,
            ReviewerSentiment.LIKE,
            "Хороший заголовок",
            "Хороший текст",
            "Комментарий ревьювера",
            null,
            null,
            null,
            List.of(),
            null,
            null,
            null,
            null,
            null,
            "review-feedback-replay"
        ).block();

        verify(audit, never()).created(any());
        verify(audit, never()).superseded(any());
    }

    @Test
    void rejectsPartialSourceProvenanceBeforePersistence() {
        assertThatThrownBy(() -> service.create(
            PROJECT_ID,
            CODE,
            ReviewerSentiment.DISLIKE,
            "Заголовок",
            "Текст",
            "Комментарий",
            null,
            null,
            null,
            List.of(),
            "pushes_for_review_28_08.xlsx",
            null,
            null,
            null,
            null,
            "review-feedback-invalid"
        )).isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_EVALUATOR_FEEDBACK_SOURCE_INVALID");
        verify(feedback, never()).create(any());
    }

    private static ReviewFeedback stored(
        CreateReviewFeedbackCommand command
    ) {
        return new ReviewFeedback(
            command.id(),
            command.projectId(),
            command.sentiment(),
            command.pushTitle(),
            command.pushDescription(),
            command.reviewerComment(),
            command.proposedTitle(),
            command.proposedDescription(),
            command.reviewerId(),
            command.reviewerName(),
            command.sourceName(),
            command.sourceObservedOn(),
            command.sourceRowNumber(),
            command.sourceSha256(),
            command.sourceOriginalScore(),
            command.supersedesFeedbackId(),
            command.evaluatorLinks(),
            command.occurredAt()
        );
    }

    private static StoredGlobalEvaluatorDefinition definition() {
        return new StoredGlobalEvaluatorDefinition(
            CODE,
            "CONTENT_QUALITY",
            "Сценарий продукта",
            "Проверяет соответствие обещания содержанию.",
            LifecycleState.ACTIVE,
            1,
            null,
            null,
            "admin",
            NOW,
            "admin",
            NOW
        );
    }
}
