package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PushDatasetTestRunProcessorTest {

    private static final Instant NOW = Instant.parse("2026-08-16T10:00:00Z");

    @Mock
    private PushDatasetTestRunPort port;

    @Test
    void completesNumericResultsWithoutFabricatingCategoricalDecision() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID operationalId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        TestRun run = run(projectId, datasetId, revisionId, runId, operationalId);
        RevisionItemSnapshot item = new RevisionItemSnapshot(
            itemId, 1, 1, "Push",
            new PushInput("Title", "Body", "ru-RU", "ANDROID", "PROMO"),
            new Oracle(Decision.PASS, Map.of(
                "READABILITY", new EvaluatorExpectation(
                    Decision.PASS, 0.7, 1.0, List.of()
                )
            )),
            LabelStatus.REVIEWED
        );
        OperationalItemResult result = new OperationalItemResult(
            1, itemId, "PASS", "COMPLETED",
            List.of(new EvaluatorOutput(
                "READABILITY", UUID.randomUUID(), 4, "COMPLETED",
                null, 0.8, null, List.of()
            )), null, NOW
        );
        when(port.loadOperationalRun(operationalId)).thenReturn(Mono.just(
            new OperationalRunSnapshot(
                operationalId, "COMPLETED", null, 1, 1, NOW
            )
        ));
        when(port.loadRevisionItems(revisionId)).thenReturn(Flux.just(item));
        when(port.loadOperationalItems(operationalId)).thenReturn(Flux.just(result));
        when(port.completeRun(any())).thenReturn(Mono.just(run));
        when(port.failRun(any(), any(), anyLong(), any(), any()))
            .thenReturn(Mono.empty());

        PushDatasetTestRunProcessor processor = new PushDatasetTestRunProcessor(
            port, new PushDatasetQualityCalculator(),
            Clock.fixed(NOW, ZoneOffset.UTC)
        );

        StepVerifier.create(processor.process(run))
            .expectNext(true)
            .verifyComplete();

        ArgumentCaptor<CompleteRunCommand> command = ArgumentCaptor.forClass(
            CompleteRunCommand.class
        );
        verify(port).completeRun(command.capture());
        assertThat(command.getValue().status()).isEqualTo(RunStatus.COMPLETED);
        assertThat(command.getValue().items()).singleElement().satisfies(completed -> {
            assertThat(completed.status()).isEqualTo(ItemStatus.COMPLETED);
            assertThat(completed.predictions().get("READABILITY").decision())
                .isEqualTo(Decision.ABSTAIN);
            assertThat(completed.predictions().get("READABILITY").score())
                .isEqualTo(0.8);
        });
        assertThat(command.getValue().metrics().evaluators().get("READABILITY")
            .scoreMeanAbsoluteError()).isZero();
    }

    @Test
    void exactRunFailsClosedWhenOperationalOutputVersionDoesNotMatchBinding() {
        UUID projectId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID revisionId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        UUID operationalId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID expectedVersion = UUID.randomUUID();
        TestRun run = run(projectId, datasetId, revisionId, runId, operationalId);
        RevisionItemSnapshot item = new RevisionItemSnapshot(
            itemId, 1, 1, "Push",
            new PushInput("Title", "Body", "ru-RU", "ANDROID", "PROMO"),
            new Oracle(Decision.PASS, Map.of(
                "READABILITY", new EvaluatorExpectation(
                    Decision.PASS, null, null, List.of()
                )
            )),
            LabelStatus.ADJUDICATED
        );
        OperationalItemResult result = new OperationalItemResult(
            1, itemId, "PASS", "COMPLETED",
            List.of(new EvaluatorOutput(
                "READABILITY", UUID.randomUUID(), 7, "COMPLETED",
                "COMPLIANT", null, null, List.of()
            )), null, NOW
        );
        ExactEvaluatorBinding binding = new ExactEvaluatorBinding(
            runId, projectId, datasetId, revisionId, "READABILITY",
            expectedVersion, 7, "b".repeat(64), "c".repeat(64),
            "d".repeat(64), NOW.minusSeconds(30)
        );
        when(port.loadOperationalRun(operationalId)).thenReturn(Mono.just(
            new OperationalRunSnapshot(
                operationalId, "COMPLETED", null, 1, 1, NOW
            )
        ));
        when(port.loadRevisionItems(revisionId)).thenReturn(Flux.just(item));
        when(port.loadOperationalItems(operationalId)).thenReturn(Flux.just(result));
        when(port.findExactBinding(projectId, runId)).thenReturn(Mono.just(binding));
        when(port.failRun(any(), any(), anyLong(), any(), any()))
            .thenReturn(Mono.just(run));

        PushDatasetTestRunProcessor processor = new PushDatasetTestRunProcessor(
            port, new PushDatasetQualityCalculator(),
            Clock.fixed(NOW, ZoneOffset.UTC)
        );

        StepVerifier.create(processor.process(run))
            .expectNext(true)
            .verifyComplete();

        verify(port).failRun(
            eq(projectId), eq(runId), eq(run.revision()),
            eq("PUSH_DATASET_EXACT_EVALUATOR_VERSION_MISMATCH"), eq(NOW)
        );
    }

    private static TestRun run(
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        UUID runId,
        UUID operationalId
    ) {
        return new TestRun(
            runId, projectId, datasetId, revisionId, null, null,
            operationalId, UUID.randomUUID(), UUID.randomUUID(), 3,
            "a".repeat(64), DatasetPurpose.REGRESSION, RunStatus.RUNNING,
            2, 1, 1, 0, 0, null, null,
            NOW.minusSeconds(30), NOW.minusSeconds(20),
            NOW.minusSeconds(20), null
        );
    }
}
