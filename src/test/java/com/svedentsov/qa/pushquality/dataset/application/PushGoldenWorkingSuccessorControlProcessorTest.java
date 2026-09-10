package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.PushInput;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.QualityMetrics;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.DatasetRevision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.RunMetrics;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.RunTarget;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.RunStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.TestRun;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.TestRunEvaluatorVersion;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityCanonicalizer;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenDatasetCorpusService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static com.svedentsov.qa.pushquality.dataset.application.PushGoldenWorkingSuccessorControlPort.Claimed;
import static com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose.HELD_OUT;
import static com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus.REVIEWED;
import static com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ContaminationStatus.CLEAN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PushGoldenWorkingSuccessorControlProcessorTest {
    private static final Instant NOW = Instant.parse("2026-09-14T06:00:00Z");
    private final PushGoldenWorkingSuccessorControlPort controls =
        mock(PushGoldenWorkingSuccessorControlPort.class);
    private final PushDatasetTestRunPort runs = mock(PushDatasetTestRunPort.class);
    private final PushDatasetTestRunService launches = mock(PushDatasetTestRunService.class);
    private final PushGoldenDatasetCorpusService corpus = mock(PushGoldenDatasetCorpusService.class);
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final PushGoldenWorkingSuccessorControlProcessor processor =
        new PushGoldenWorkingSuccessorControlProcessor(
            controls, runs, launches, corpus, mapper,
            Clock.fixed(NOW, ZoneOffset.UTC), "worker-a"
        );

    @BeforeEach
    void defaults() {
        when(controls.sealIsolation(any(), anyString(), any())).thenReturn(Mono.empty());
        when(controls.attachRun(any(), anyString(), any(), any())).thenReturn(Mono.empty());
        when(controls.finish(any(), anyString(), anyBoolean(), any(), any()))
            .thenReturn(Mono.empty());
        when(controls.release(any(), anyString(), any())).thenReturn(Mono.empty());
    }

    @Test
    void reportsNoWorkWhenQueueIsEmpty() {
        when(controls.claimNext(eq("worker-a"), any())).thenReturn(Mono.empty());

        StepVerifier.create(processor.processNext()).expectNext(false).verifyComplete();

        verifyNoInteractions(runs, launches, corpus);
        verify(controls, never()).release(any(), anyString(), any());
    }

    @Test
    void reAuditsReusableRevisionThenLaunchesExactlyOnce() {
        Claimed claimed = claimed("CONTROL_PREPARING", null, null);
        when(controls.claimNext(eq("worker-a"), any())).thenReturn(Mono.just(claimed));
        when(runs.findRevision(claimed.projectId(), claimed.controlDatasetId(),
            claimed.controlRevisionId())).thenReturn(Mono.just(new DatasetRevision(
                claimed.controlRevisionId(), claimed.projectId(), claimed.controlDatasetId(),
                1, 1, HELD_OUT, 120, claimed.controlContentSha256(), null, null, CLEAN,
                null, "server", NOW.minusSeconds(60)
            )));
        when(runs.loadRevisionItems(claimed.controlRevisionId())).thenReturn(Flux.fromIterable(
            IntStream.rangeClosed(1, 120).mapToObj(ordinal ->
                new PushDatasetTestRunPort.RevisionItemSnapshot(
                    UUID.randomUUID(), ordinal, 1, "Контрольный пример " + ordinal,
                    new PushInput("title-" + ordinal, "body-" + ordinal,
                        "ru-RU", "PUSH", "CONTROL", null, null, null, null),
                    null, REVIEWED
                )).toList()
        ));
        var canonical = new PushEvaluatorQualityCanonicalizer(mapper);
        ObjectNode evidence = mapper.createObjectNode();
        evidence.put("schemaVersion", "ai-operated-golden-control-isolation-evidence-v1");
        evidence.put("projectId", claimed.projectId().toString());
        evidence.put("goldenDatasetId", claimed.goldenDatasetId().toString());
        evidence.put("controlDatasetId", claimed.controlDatasetId().toString());
        evidence.put("controlRevisionId", claimed.controlRevisionId().toString());
        evidence.put("sourceCount", 120);
        evidence.put("bindingHash", canonical.sha256(claimed.profileBinding()));
        evidence.put("referenceScopeHash", "e".repeat(64));
        evidence.put("status", "PASSED");
        evidence.put("containsSourceContent", false);
        when(corpus.auditIndependentControl(eq(claimed.projectId()),
            eq(claimed.goldenDatasetId()), eq(claimed.controlDatasetId()),
            eq(claimed.controlRevisionId()), anyList(), eq(NOW)))
            .thenReturn(Mono.just(evidence));
        TestRun launched = mock(TestRun.class);
        UUID runId = UUID.randomUUID();
        when(launched.id()).thenReturn(runId);
        when(launches.launchIndependentControlForGoldenWorker(
            eq(claimed.projectId()), eq(claimed.controlDatasetId()),
            eq("golden-working-control:" + claimed.successorId()), any(),
            eq(claimed.actorId()))).thenReturn(Mono.just(launched));

        StepVerifier.create(processor.processNext()).expectNext(true).verifyComplete();

        verify(corpus, times(1)).auditIndependentControl(any(), any(), any(), any(), anyList(), any());
        verify(controls, times(1)).sealIsolation(eq(claimed), eq("worker-a"), any());
        verify(launches, times(1)).launchIndependentControlForGoldenWorker(
            any(), any(), anyString(), any(), any());
        verify(controls).attachRun(claimed, "worker-a", runId, NOW);
    }

    @Test
    void acceptsOnlyCompleteExactIndependentControl() {
        UUID runId = UUID.randomUUID();
        Claimed claimed = claimed("CONTROL_RUNNING", runId, "f".repeat(64));
        when(controls.claimNext(eq("worker-a"), any())).thenReturn(Mono.just(claimed));
        when(runs.findRun(claimed.projectId(), runId)).thenReturn(Mono.just(
            completedRun(claimed, 120, 120, 1.0)
        ));

        StepVerifier.create(processor.processNext()).expectNext(true).verifyComplete();

        verify(controls).finish(claimed, "worker-a", true, null, NOW);
    }

    @Test
    void preservesNegativeControlAsTerminalRejection() {
        UUID runId = UUID.randomUUID();
        Claimed claimed = claimed("CONTROL_RUNNING", runId, "f".repeat(64));
        when(controls.claimNext(eq("worker-a"), any())).thenReturn(Mono.just(claimed));
        when(runs.findRun(claimed.projectId(), runId)).thenReturn(Mono.just(
            completedRun(claimed, 119, 120, 119d / 120d)
        ));

        StepVerifier.create(processor.processNext()).expectNext(true).verifyComplete();

        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(controls).finish(eq(claimed), eq("worker-a"), eq(false),
            code.capture(), eq(NOW));
        assertThat(code.getValue()).isEqualTo("GOLDEN_WORKING_INDEPENDENT_CONTROL_FAILED");
    }

    @Test
    void publishesPassedControlWithOneDeterministicReceipt() {
        Claimed claimed = claimed("CONTROL_PASSED", UUID.randomUUID(), "f".repeat(64));
        when(controls.claimNext(eq("worker-a"), any())).thenReturn(Mono.just(claimed));

        StepVerifier.create(processor.processNext()).expectNext(true).verifyComplete();

        ArgumentCaptor<PushGoldenWorkingSuccessorControlPort.ReleaseReceipt> receipt =
            ArgumentCaptor.forClass(PushGoldenWorkingSuccessorControlPort.ReleaseReceipt.class);
        verify(controls).release(eq(claimed), eq("worker-a"), receipt.capture());
        assertThat(receipt.getValue().releaseHash()).hasSize(64);
        assertThat(receipt.getValue().releaseCanonicalJson())
            .contains("golden-working-release-v1", claimed.candidateContentSha256());
        assertThat(receipt.getValue().releasedAt()).isEqualTo(NOW);
    }

    private Claimed claimed(String state, UUID runId, String isolationHash) {
        ObjectNode binding = mapper.createObjectNode();
        binding.put("evaluatorCode", "TOV_LETTER_YO");
        binding.put("evaluatorVersionId", "10000000-0000-0000-0000-000000000007");
        return new Claimed(
            UUID.fromString("10000000-0000-0000-0000-000000000001"),
            UUID.fromString("10000000-0000-0000-0000-000000000002"),
            UUID.fromString("10000000-0000-0000-0000-000000000003"),
            UUID.fromString("10000000-0000-0000-0000-000000000004"),
            UUID.fromString("10000000-0000-0000-0000-000000000005"),
            "c".repeat(64), "a".repeat(64), "TOV_LETTER_YO",
            UUID.fromString("10000000-0000-0000-0000-000000000007"),
            UUID.fromString("10000000-0000-0000-0000-000000000008"),
            UUID.fromString("10000000-0000-0000-0000-000000000009"),
            binding,
            UUID.fromString("10000000-0000-0000-0000-000000000010"),
            UUID.fromString("10000000-0000-0000-0000-000000000011"),
            "b".repeat(64), 120, runId, isolationHash, state, 2
        );
    }

    private TestRun completedRun(
        Claimed claimed,
        int matches,
        int evaluated,
        double exactAccuracy
    ) {
        QualityMetrics quality = new QualityMetrics(
            evaluated, 0, 0, 0, 0, 0, matches, exactAccuracy,
            exactAccuracy, 1, 1, 1, null, 1, 1
        );
        return new TestRun(
            claimed.controlRunId(), claimed.projectId(), claimed.controlDatasetId(),
            claimed.controlRevisionId(), null, null, UUID.randomUUID(),
            claimed.profilePublicationId(), UUID.randomUUID(), 1,
            "c".repeat(64), List.of(new TestRunEvaluatorVersion(
                claimed.evaluatorCode(), claimed.evaluatorVersionId(), 1
            )), HELD_OUT, RunStatus.COMPLETED, 3, 1, 120, 120, 0,
            new RunMetrics(120, 0, Map.of(claimed.evaluatorCode(), quality)),
            null, NOW.minusSeconds(120), NOW.minusSeconds(100), NOW, NOW,
            RunTarget.EVALUATOR_VERSION
        );
    }
}
