package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPilotPort.CalibrationRevision;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPilotPort.CreatePilot;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPilotPort.EvidenceRow;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPilotPort.Pilot;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPilotPort.PilotSlot;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPilotPort.ReadyPilot;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPolicyPort.StoredPolicy;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPolicyService.NumericOutcomeMapping;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPolicyService.PolicyDraft;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.AnnotationPilotStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonSide;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.EvaluatorVersionRef;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.MetricCode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.MetricThreshold;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.PolicyStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.RiskMode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.RunSlotStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.StatisticalPolicy;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.TaskType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.TechnicalPolicy;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushEvaluatorQualityPilotServiceTest {

    private static final UUID PROJECT = uuid(1);
    private static final UUID POLICY = uuid(2);
    private static final UUID DATASET = uuid(3);
    private static final UUID REVISION = uuid(4);
    private static final UUID PUBLICATION = uuid(5);
    private static final UUID BASELINE = uuid(6);
    private static final UUID CANDIDATE = uuid(7);
    private static final UUID PILOT_ID = uuid(8);
    private static final UUID RUN_ID = uuid(9);
    private static final UUID RUN_PUBLICATION = uuid(10);
    private static final String EVALUATOR = "TOV_TITLE_LENGTH";
    private static final String HASH = "a".repeat(64);
    private static final Instant NOW = Instant.parse("2026-08-30T10:00:00Z");

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private PushEvaluatorQualityPilotPort pilots;
    private PushEvaluatorQualityComparisonPort comparisons;
    private PushEvaluatorQualityPilotService service;
    private PolicyDraft policy;

    @BeforeEach
    void setUp() {
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        pilots = mock(PushEvaluatorQualityPilotPort.class);
        PushEvaluatorQualityPolicyPort policies = mock(
            PushEvaluatorQualityPolicyPort.class
        );
        comparisons = mock(PushEvaluatorQualityComparisonPort.class);
        RequestIdentity identity = RequestIdentity.authenticated(
            "qa-lead", "qa-lead-id", List.of("ROLE_QA_LEAD"),
            List.of(), List.of(PROJECT.toString()), List.of()
        );
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(identity));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        policy = policy();
        when(policies.list(PROJECT, EVALUATOR)).thenReturn(Flux.just(
            new StoredPolicy(
                POLICY, PROJECT, EVALUATOR, 1, PolicyStatus.PUBLISHED,
                TaskType.BINARY, RiskMode.BALANCED, MetricCode.F1,
                mapper.valueToTree(policy), HASH, "policy-author", NOW, NOW, null
            )
        ));
        when(pilots.findCalibrationRevision(PROJECT, DATASET, REVISION))
            .thenReturn(Mono.just(revision()));
        when(comparisons.findVersion(EVALUATOR, BASELINE))
            .thenReturn(Mono.just(version(BASELINE, 1, "b".repeat(64))));
        when(comparisons.findVersion(EVALUATOR, CANDIDATE))
            .thenReturn(Mono.just(version(CANDIDATE, 2, "c".repeat(64))));
        when(pilots.create(any())).thenAnswer(invocation -> {
            CreatePilot command = invocation.getArgument(0);
            return Mono.just(from(command, AnnotationPilotStatus.RUN_SLOTS_RESERVED));
        });
        service = new PushEvaluatorQualityPilotService(
            projects, permissions, pilots, policies, comparisons, mapper,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void reservesOneInitialSlotAndExactlyTwoPairSlots() {
        StepVerifier.create(service.create(
                PROJECT, EVALUATOR, ComparisonType.INITIAL_BASELINE,
                POLICY, DATASET, REVISION, PUBLICATION, null, CANDIDATE,
                1.1, 0.9, 1_000, 752_001L,
                "pilot-initial-key-0001", uuid(20)
            ))
            .assertNext(pilot -> {
                assertThat(pilot.mode()).isEqualTo(ComparisonType.INITIAL_BASELINE);
                assertThat(pilot.baseline()).isNull();
            })
            .verifyComplete();
        StepVerifier.create(service.create(
                PROJECT, EVALUATOR, ComparisonType.PAIR,
                POLICY, DATASET, REVISION, PUBLICATION, BASELINE, CANDIDATE,
                1.1, 0.9, 1_000, 752_002L,
                "pilot-pair-key-000002", uuid(21)
            ))
            .assertNext(pilot -> assertThat(pilot.mode())
                .isEqualTo(ComparisonType.PAIR))
            .verifyComplete();

        ArgumentCaptor<CreatePilot> captor = ArgumentCaptor.forClass(
            CreatePilot.class
        );
        org.mockito.Mockito.verify(pilots, org.mockito.Mockito.times(2))
            .create(captor.capture());
        assertThat(captor.getAllValues().get(0).slots())
            .extracting(PushEvaluatorQualityPilotPort.SlotSeed::side)
            .containsExactly(ComparisonSide.CANDIDATE);
        assertThat(captor.getAllValues().get(1).slots())
            .extracting(PushEvaluatorQualityPilotPort.SlotSeed::side)
            .containsExactly(ComparisonSide.BASELINE, ComparisonSide.CANDIDATE);
        assertThat(captor.getAllValues())
            .allSatisfy(command -> {
                assertThat(command.requestFingerprint()).hasSize(64);
                assertThat(command.slots())
                    .allSatisfy(slot -> {
                        assertThat(slot.requestFingerprint()).hasSize(64);
                        assertThat(slot.idempotencyKeyHash()).hasSize(64);
                    });
            });
    }

    @Test
    void pairForbidsIdenticalVersionsAndInitialForbidsAnyBaseline() {
        assertThatThrownBy(() -> service.create(
            PROJECT, EVALUATOR, ComparisonType.PAIR,
            POLICY, DATASET, REVISION, PUBLICATION, CANDIDATE, CANDIDATE,
            1, 1, 1_000, 1L, "pilot-shape-key-0001", null
        )).isInstanceOf(PushQualityFailure.class)
            .hasMessageContaining("PAIR_PILOT_DISTINCT_VERSIONS_REQUIRED");
        assertThatThrownBy(() -> service.create(
            PROJECT, EVALUATOR, ComparisonType.INITIAL_BASELINE,
            POLICY, DATASET, REVISION, PUBLICATION, BASELINE, CANDIDATE,
            1, 1, 1_000, 1L, "pilot-shape-key-0002", null
        )).isInstanceOf(PushQualityFailure.class)
            .hasMessageContaining("INITIAL_BASELINE_PILOT_FORBIDS_BASELINE");
    }

    @Test
    void aggregateDerivesInitialCellsAndImmutableReadySnapshotOnServer() {
        Pilot pilot = aggregatingPilot();
        List<EvidenceRow> rows = evidenceRows();
        PilotSlot slot = completedSlot(pilot);
        when(pilots.loadEvidence(PILOT_ID, ComparisonType.INITIAL_BASELINE))
            .thenReturn(Flux.fromIterable(rows));
        when(pilots.slots(PILOT_ID)).thenReturn(Flux.just(slot));
        when(pilots.markReady(any())).thenReturn(Mono.just(pilot));

        StepVerifier.create(service.aggregate(pilot, "pilot-worker-test"))
            .expectNext(pilot)
            .verifyComplete();

        ArgumentCaptor<ReadyPilot> captor = ArgumentCaptor.forClass(
            ReadyPilot.class
        );
        org.mockito.Mockito.verify(pilots).markReady(captor.capture());
        ReadyPilot ready = captor.getValue();
        assertThat(ready.expectedRevision()).isEqualTo(4);
        assertThat(ready.sampleSizeMethod()).contains("INITIAL_BASELINE");
        assertThat(ready.targetSize()).isPositive();
        assertThat(ready.observedSize()).isEqualTo(100);
        assertThat(ready.snapshotHash()).hasSize(64);
        assertThat(ready.snapshot().path("mode").asText())
            .isEqualTo("INITIAL_BASELINE");
        assertThat(ready.snapshot().path("baselineVersion").isNull()).isTrue();
        assertThat(ready.snapshot().path("runSlots")).hasSize(1);
        assertThat(ready.snapshot().at("/runSlots/0/runId").asText())
            .isEqualTo(RUN_ID.toString());
        assertThat(ready.snapshot().at(
            "/runSlots/0/runProfilePublicationId"
        ).asText()).isEqualTo(RUN_PUBLICATION.toString());
        assertThat(ready.snapshot().path("jointCells"))
            .allSatisfy(cell -> assertThat(cell.path("baselinePrediction").isNull()
                || cell.path("baselinePrediction").isMissingNode()).isTrue());
    }

    private Pilot aggregatingPilot() {
        return new Pilot(
            PILOT_ID, PROJECT, EVALUATOR, ComparisonType.INITIAL_BASELINE,
            POLICY, HASH, mapper.valueToTree(policy), revision(), PUBLICATION,
            null, version(CANDIDATE, 2, "c".repeat(64)), 1.1, 0.9,
            1_000, 752_003L, AnnotationPilotStatus.AGGREGATING,
            null, null, null, null, null, null, HASH, 4, null,
            "qa-lead-id", uuid(30), NOW, NOW, null
        );
    }

    private static PilotSlot completedSlot(Pilot pilot) {
        return new PilotSlot(
            uuid(31), pilot.id(), PROJECT, EVALUATOR,
            ComparisonSide.CANDIDATE, DATASET, REVISION, PUBLICATION,
            pilot.candidate(), HASH, HASH, RunSlotStatus.COMPLETED,
            RUN_ID, RUN_PUBLICATION, null, null, 1, 4, 1, null
        );
    }

    private List<EvidenceRow> evidenceRows() {
        List<EvidenceRow> rows = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            String decision = index < 50 ? "PASS" : "BLOCK";
            JsonNode oracle = mapper.valueToTree(Map.of(
                "evaluatorExpectations", Map.of(
                    EVALUATOR, Map.of("decision", decision)
                )
            ));
            JsonNode prediction = mapper.valueToTree(Map.of(
                EVALUATOR, Map.of(
                    "decision", "ABSTAIN",
                    "score", "PASS".equals(decision) ? 1.0 : 0.5
                )
            ));
            rows.add(new EvidenceRow(
                uuid(100 + index), "ALL", oracle, null, null, null,
                "COMPLETED", prediction, null
            ));
        }
        return rows;
    }

    private static Pilot from(CreatePilot command, AnnotationPilotStatus status) {
        return new Pilot(
            command.id(), command.projectId(), command.evaluatorCode(),
            command.mode(), command.policyVersionId(), command.policyContentHash(),
            new ObjectMapper().createObjectNode(), command.revision(),
            command.profilePublicationId(), command.baseline(), command.candidate(),
            command.designEffect(), command.expectedUsableFraction(),
            command.simulationReplications(), command.deterministicSeed(), status,
            null, null, null, null, null, null, command.requestFingerprint(),
            2, null, command.actorId(), command.correlationId(), command.now(),
            command.now(), null
        );
    }

    private static CalibrationRevision revision() {
        return new CalibrationRevision(DATASET, REVISION, HASH, HASH, 100);
    }

    private static EvaluatorVersionRef version(
        UUID id,
        int version,
        String digest
    ) {
        return new EvaluatorVersionRef(id, version, digest, "version-author");
    }

    private static PolicyDraft policy() {
        MetricThreshold threshold = new MetricThreshold(
            MetricCode.F1, 0.70, 0.03, 0.03, 0.04, 0.05, 10, 10
        );
        return new PolicyDraft(
            TaskType.BINARY, RiskMode.BALANCED, MetricCode.F1, List.of(),
            Set.of(EvidenceSource.GOLDEN, EvidenceSource.PRODUCTION),
            Map.of(
                "PASS", "NEGATIVE", "BLOCK", "POSITIVE",
                "REVIEW", "POSITIVE", "WARN", "POSITIVE",
                "ABSTAIN", "ABSTAINED"
            ),
            Map.of(MetricCode.F1, threshold),
            new TechnicalPolicy(
                0.95, 0.90, 0.10, 0, 0, 0, 0, 0, Map.of(), false
            ),
            new StatisticalPolicy(
                0.05, 0.95, 0.80, 1_000, 752_003L,
                0.80, 0.05, Map.of(MetricCode.F1, 0.05)
            ),
            List.of(),
            new NumericOutcomeMapping(0.75, "POSITIVE", "NEGATIVE")
        );
    }

    private static UUID uuid(int suffix) {
        return UUID.fromString(
            "75200000-0000-0000-0000-" + String.format("%012d", suffix)
        );
    }
}
