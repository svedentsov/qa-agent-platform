package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.LabelStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.PushInput;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ContaminationStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.DatasetRevision;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PushGoldenControlIsolationServiceTest {
    private final UUID project = UUID.randomUUID();
    private final UUID golden = UUID.randomUUID();
    private final UUID candidate = UUID.randomUUID();
    private final UUID control = UUID.randomUUID();
    private final UUID revisionId = UUID.randomUUID();
    private final Instant now = Instant.parse("2026-09-06T12:00:00Z");
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final PushEvaluatorQualityCanonicalizer canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
    private final PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
    private final PermissionDecisionService permissions = mock(PermissionDecisionService.class);
    private final PushGoldenDatasetReleasePort releases = mock(PushGoldenDatasetReleasePort.class);
    private final PushGoldenDatasetPort datasets = mock(PushGoldenDatasetPort.class);
    private final PushDatasetTestRunPort runs = mock(PushDatasetTestRunPort.class);
    private final PushGoldenDatasetCorpusService corpus = mock(PushGoldenDatasetCorpusService.class);
    private final PushGoldenControlIsolationPort isolation = mock(PushGoldenControlIsolationPort.class);
    private final PushGoldenDatasetReleasePort.ReleaseContext context = mock(PushGoldenDatasetReleasePort.ReleaseContext.class);
    private final JsonNode binding = mapper.createObjectNode().put("frozen", "exact-input-selection");
    private final List<PushDatasetTestRunPort.RevisionItemSnapshot> items = IntStream.range(0, 120)
        .mapToObj(i -> new PushDatasetTestRunPort.RevisionItemSnapshot(UUID.randomUUID(), i + 1, 1,
            "item", new PushInput("Заголовок " + i, "Самостоятельное сообщение " + i,
            "ru-RU", "PUSH", "CONTROL"), null, LabelStatus.ADJUDICATED)).toList();
    private PushGoldenControlIsolationService service;

    @BeforeEach
    void prepare() {
        service = new PushGoldenControlIsolationService(projects, permissions, releases,
            datasets, runs, corpus, isolation, mapper, Clock.fixed(now, ZoneOffset.UTC));
        when(projects.requireProjectAccess(project)).thenReturn(
            Mono.just(new PushActor(
                UUID.randomUUID().toString(),
                Optional.of("lead"),
                PushActor.TrustLevel.AUTHENTICATED
            ))
        );
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        when(isolation.inProjectIsolationTransaction(eq(project), any())).thenAnswer(call ->
            call.<Supplier<Mono<PushGoldenControlIsolationPort.Receipt>>>getArgument(1).get());
        when(releases.findContext(project, golden)).thenReturn(Mono.just(context));
        when(context.authorityModel()).thenReturn("AI_OPERATED");
        when(context.status()).thenReturn("READY_TO_PUBLISH");
        when(context.candidateId()).thenReturn(candidate);
        when(context.datasetId()).thenReturn(UUID.randomUUID());
        when(context.revisionId()).thenReturn(UUID.randomUUID());
        when(context.evaluatorCode()).thenReturn("EXACT_CHECK");
        when(context.anchorEvaluatorVersionId()).thenReturn(UUID.randomUUID());
        when(runs.findRevision(project, control, revisionId)).thenReturn(Mono.just(revision(ContaminationStatus.UNKNOWN, "a".repeat(64))));
        when(datasets.findFrozenInputBinding(project, golden)).thenReturn(Mono.just(binding));
        when(isolation.find(project, revisionId)).thenReturn(Mono.empty());
        when(runs.loadRevisionItems(revisionId)).thenReturn(Flux.fromIterable(items));
        when(corpus.auditIndependentControl(eq(project), eq(golden), eq(control), eq(revisionId), anyList(), eq(now)))
            .thenReturn(Mono.just(evidence()));
        when(isolation.seal(any())).thenAnswer(call -> {
            var seal = call.<PushGoldenControlIsolationPort.Seal>getArgument(0);
            return Mono.just(new PushGoldenControlIsolationPort.Receipt(seal.id(), project,
                golden, candidate, control, revisionId, seal.controlContentHash(), seal.bindingHash(),
                seal.referenceScopeHash(), seal.evidenceHash(), seal.requestHash(), "CLEAN", seal.auditedAt(), false));
        });
        when(runs.attestContamination(any())).thenReturn(Mono.just(revision(ContaminationStatus.CLEAN, "a".repeat(64))));
    }

    @Test
    void auditsServerSnapshotBeforeSealingAndCleanEvenIfClientPreviouslyClaimedClean() {
        when(runs.findRevision(project, control, revisionId)).thenReturn(Mono.just(revision(ContaminationStatus.CLEAN, "a".repeat(64))));
        StepVerifier.create(attest()).assertNext(receipt -> {
            assertThat(receipt.controlRevisionId()).isEqualTo(revisionId);
            assertThat(receipt.controlContentHash()).isEqualTo("a".repeat(64));
            assertThat(receipt.bindingHash()).isEqualTo(canonicalizer.sha256(binding));
            assertThat(receipt.status()).isEqualTo("CLEAN");
        }).verifyComplete();
        var order = inOrder(corpus, isolation, runs);
        order.verify(corpus).auditIndependentControl(eq(project), eq(golden), eq(control), eq(revisionId), anyList(), eq(now));
        order.verify(isolation).seal(any());
        order.verify(runs).attestContamination(any());
    }

    @Test
    void actualInputOverlapCannotBeOverriddenByCleanAttestation() {
        when(runs.findRevision(project, control, revisionId)).thenReturn(Mono.just(revision(ContaminationStatus.CLEAN, "a".repeat(64))));
        when(corpus.auditIndependentControl(any(), any(), any(), any(), anyList(), any()))
            .thenReturn(Mono.error(new PushQualityFailure(PushQualityFailure.FailureKind.CONFLICT,
                "GOLDEN_DATASET_IMPORT_EXACT_OVERLAP")));
        StepVerifier.create(attest()).expectErrorSatisfies(error ->
            assertThat(((PushQualityFailure) error).code()).isEqualTo("GOLDEN_DATASET_IMPORT_EXACT_OVERLAP")).verify();
        verify(isolation, never()).seal(any());
        verify(runs, never()).attestContamination(any());
    }

    @Test
    void preRunBoundaryUsesAuditCompletionRatherThanReferenceScanStart() {
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenReturn(now, now.plusSeconds(30));
        service = new PushGoldenControlIsolationService(projects, permissions, releases,
            datasets, runs, corpus, isolation, mapper, clock);
        StepVerifier.create(attest()).assertNext(receipt ->
            assertThat(receipt.auditedAt()).isEqualTo(now.plusSeconds(30))).verifyComplete();
        verify(runs).attestContamination(argThat(command -> command.now().equals(now.plusSeconds(30))));
    }

    @Test
    void rejectsEvidenceForOtherInputsBindingTargetOrIncompleteAnalysis() {
        for (String property : List.of("inputHash", "bindingHash", "controlRevisionId", "status")) {
            ObjectNode invalid = evidence().deepCopy();
            invalid.put(property, "wrong");
            when(corpus.auditIndependentControl(any(), any(), any(), any(), anyList(), any())).thenReturn(Mono.just(invalid));
            StepVerifier.create(attest()).expectErrorSatisfies(error ->
                assertThat(((PushQualityFailure) error).code()).isEqualTo("GOLDEN_CONTROL_ISOLATION_EVIDENCE_INVALID")).verify();
        }
        verify(isolation, never()).seal(any());
        verify(runs, never()).attestContamination(any());
    }

    @Test
    void exactReplayIsStableAfterRunCopiesAppearButContentDriftIsRejected() {
        var receipt = attest().block();
        when(isolation.find(project, revisionId)).thenReturn(Mono.just(receipt));
        when(runs.findRevision(project, control, revisionId)).thenReturn(Mono.just(revision(ContaminationStatus.CLEAN, "a".repeat(64))));
        clearInvocations(corpus, isolation, runs);
        StepVerifier.create(attest()).assertNext(value -> assertThat(value.idempotentReplay()).isTrue()).verifyComplete();
        verify(corpus, never()).auditIndependentControl(any(), any(), any(), any(), anyList(), any());
        verify(isolation, never()).seal(any());
        when(runs.findRevision(project, control, revisionId)).thenReturn(Mono.just(revision(ContaminationStatus.CLEAN, "b".repeat(64))));
        StepVerifier.create(attest()).expectErrorSatisfies(error ->
            assertThat(((PushQualityFailure) error).code()).isEqualTo("GOLDEN_CONTROL_ISOLATION_REPLAY_CONFLICT")).verify();
    }

    @Test
    void rejectsDifferentCandidateBeforeReadingPrivateControlContent() {
        StepVerifier.create(service.attest(project, golden, UUID.randomUUID(), control,
            revisionId, "audit-control")).expectErrorSatisfies(error ->
            assertThat(((PushQualityFailure) error).code()).isEqualTo("GOLDEN_CONTROL_ISOLATION_SCOPE_INVALID")).verify();
        verify(runs, never()).loadRevisionItems(any());
        verify(isolation, never()).seal(any());
    }

    private Mono<PushGoldenControlIsolationPort.Receipt> attest() {
        return service.attest(project, golden, candidate, control, revisionId, "audit-control");
    }

    private DatasetRevision revision(ContaminationStatus status, String hash) {
        return new DatasetRevision(revisionId, project, control, 1, 120,
            DatasetPurpose.HELD_OUT, 120, hash, null, null, status, null, "owner", now.minusSeconds(1));
    }

    private ObjectNode evidence() {
        var value = mapper.createObjectNode();
        value.put("schemaVersion", "ai-operated-golden-control-isolation-evidence-v1");
        value.put("projectId", project.toString());
        value.put("goldenDatasetId", golden.toString());
        value.put("controlDatasetId", control.toString());
        value.put("controlRevisionId", revisionId.toString());
        value.put("sourceCount", 120);
        value.put("referenceCount", 36000);
        value.put("bindingHash", canonicalizer.sha256(binding));
        value.put("inputHash", canonicalizer.sha256(items.stream().map(item ->
            PushContentFingerprints.normalizedContentHash(new NormalizedContent(item.input().title(),
                item.input().body(), null, null))).toList()));
        value.put("referenceScopeHash", "f".repeat(64));
        value.put("status", "PASSED");
        value.put("containsSourceContent", false);
        return value;
    }
}
