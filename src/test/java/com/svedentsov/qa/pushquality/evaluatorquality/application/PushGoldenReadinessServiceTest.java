package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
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
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_GOLDEN_CURATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushGoldenReadinessServiceTest {

    private static final UUID PROJECT = UUID.fromString(
        "76100000-0000-4000-8000-000000000001"
    );
    private static final UUID PROGRAM = UUID.fromString(
        "76100000-0000-4000-8000-000000000002"
    );
    private static final UUID PLAN = UUID.fromString(
        "76100000-0000-4000-8000-000000000003"
    );
    private static final UUID BATCH = UUID.fromString(
        "76100000-0000-4000-8000-000000000004"
    );
    private static final Instant NOW = Instant.parse("2026-09-01T01:00:00Z");

    private final ObjectMapper mapper = new ObjectMapper();
    private PushGoldenReadinessPort port;
    private PushGoldenReadinessService service;

    @BeforeEach
    void setUp() {
        PushProjectScopeAuthorizer projects = mock(
            PushProjectScopeAuthorizer.class
        );
        PermissionDecisionService permissions = mock(
            PermissionDecisionService.class
        );
        port = mock(PushGoldenReadinessPort.class);
        RequestIdentity identity = RequestIdentity.authenticated(
            "golden-curator",
            "76100000-0000-4000-8000-000000000015",
            List.of("ROLE_QA_LEAD"), List.of(),
            List.of(PROJECT.toString()), List.of()
        );
        when(projects.requireProjectAccess(PROJECT))
            .thenReturn(Mono.just(identity));
        when(permissions.require(PUSH_QUALITY_GOLDEN_CURATE))
            .thenReturn(Mono.empty());
        service = new PushGoldenReadinessService(
            projects, permissions, port, mapper,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void marksBalancedCompleteWaveReady() {
        when(port.findContext(PROJECT, PROGRAM)).thenReturn(Mono.just(
            context(600, 600)
        ));
        when(port.listObservations(PROJECT, PROGRAM))
            .thenReturn(Flux.fromIterable(observations(true)));
        when(port.recordAssessment(any())).thenAnswer(invocation -> {
            PushGoldenReadinessPort.RecordAssessment command =
                invocation.getArgument(0);
            int ready = (int) command.assessments().stream()
                .filter(value -> "READY".equals(value.status())).count();
            return Mono.just(new PushGoldenReadinessPort.AssessmentResult(
                PROGRAM, PROJECT, "LABELING", 1, ready, 1 - ready,
                command.currentTarget(), command.nextTarget(),
                command.recommendation(), 8, NOW, false
            ));
        });

        StepVerifier.create(service.assess(
                PROJECT, PROGRAM, 7, "golden-readiness-ready-0001", null
            ))
            .assertNext(result -> {
                assertThat(result.readyCount()).isOne();
                assertThat(result.insufficientCount()).isZero();
                assertThat(result.recommendation())
                    .isEqualTo("READY_TO_PUBLISH");
                assertThat(result.nextTarget()).isNull();
            })
            .verifyComplete();

        ArgumentCaptor<PushGoldenReadinessPort.RecordAssessment> captured =
            ArgumentCaptor.forClass(
                PushGoldenReadinessPort.RecordAssessment.class
            );
        verify(port).recordAssessment(captured.capture());
        var assessment = captured.getValue().assessments().getFirst();
        assertThat(assessment.status()).isEqualTo("READY");
        assertThat(assessment.oraclePositiveCount()).isEqualTo(60);
        assertThat(assessment.oracleNegativeCount()).isEqualTo(60);
        assertThat(assessment.minimumSliceCount()).isEqualTo(120);
        assertThat(assessment.agreementAlphaLower()).isEqualTo(1.0);
        assertThat(assessment.agreementCiHalfWidth()).isZero();
        assertThat(assessment.reasonCodes()).isEmpty();
    }

    @Test
    void recommendsOneCommonSixtyItemWaveWhenAnyPlanIsInsufficient() {
        when(port.findContext(PROJECT, PROGRAM)).thenReturn(Mono.just(
            context(600, 600)
        ));
        when(port.listObservations(PROJECT, PROGRAM))
            .thenReturn(Flux.fromIterable(observations(false)));
        when(port.recordAssessment(any())).thenAnswer(invocation -> {
            PushGoldenReadinessPort.RecordAssessment command =
                invocation.getArgument(0);
            return Mono.just(new PushGoldenReadinessPort.AssessmentResult(
                PROGRAM, PROJECT, "LABELING", 1, 0, 1,
                command.currentTarget(), command.nextTarget(),
                command.recommendation(), 8, NOW, false
            ));
        });

        StepVerifier.create(service.assess(
                PROJECT, PROGRAM, 7,
                "golden-readiness-expand-0001", UUID.randomUUID()
            ))
            .assertNext(result -> {
                assertThat(result.readyCount()).isZero();
                assertThat(result.insufficientCount()).isOne();
                assertThat(result.recommendation()).isEqualTo("EXPAND_BY_60");
                assertThat(result.nextTarget()).isEqualTo(180);
            })
            .verifyComplete();

        ArgumentCaptor<PushGoldenReadinessPort.RecordAssessment> captured =
            ArgumentCaptor.forClass(
                PushGoldenReadinessPort.RecordAssessment.class
            );
        verify(port).recordAssessment(captured.capture());
        var assessment = captured.getValue().assessments().getFirst();
        assertThat(assessment.status()).isEqualTo("INSUFFICIENT_EVIDENCE");
        assertThat(assessment.reasonCodes()).contains(
            "ORACLE_POSITIVE_MINIMUM_NOT_REACHED",
            "AGREEMENT_LOWER_BOUND_NOT_REACHED",
            "AGREEMENT_INTERVAL_TOO_WIDE"
        );
    }

    @Test
    void expansionIsASeparateExplicitCuratorCommand() {
        when(port.expandWave(any())).thenReturn(Mono.just(
            new PushGoldenReadinessPort.ExpansionResult(
                PROGRAM, PROJECT, "LABELING", 56,
                120, 180, 3_360, 9, NOW, false
            )
        ));

        StepVerifier.create(service.expand(
                PROJECT, PROGRAM, 8,
                "golden-wave-expansion-0001", null
            ))
            .assertNext(result -> {
                assertThat(result.previousTarget()).isEqualTo(120);
                assertThat(result.expandedTarget()).isEqualTo(180);
                assertThat(result.addedUnits()).isEqualTo(56 * 60);
            })
            .verifyComplete();

        verify(port).expandWave(any());
    }

    private PushGoldenReadinessPort.ProgramContext context(
        int sourceItems,
        int maximumTarget
    ) {
        return new PushGoldenReadinessPort.ProgramContext(
            PROGRAM, PROJECT, "LABELING", 7, 1, sourceItems,
            60, maximumTarget, 60, 60, 20, 0.80, 0.05
        );
    }

    private List<PushGoldenReadinessPort.Observation> observations(
        boolean balanced
    ) {
        var outcome = mapper.createObjectNode()
            .put("PASS", "NEGATIVE")
            .put("BLOCK", "POSITIVE")
            .put("ABSTAIN", "ABSTAINED");
        var floors = mapper.createArrayNode();
        var slices = mapper.valueToTree(
            PushGoldenReadinessService.REQUIRED_SHARED_SLICES
        );
        return IntStream.rangeClosed(1, 120)
            .mapToObj(ordinal -> {
                String label = balanced && ordinal <= 60 ? "FAIL" : "PASS";
                return new PushGoldenReadinessPort.Observation(
                    PLAN, "TOV_TEST", 2, 120, 600,
                    BATCH, 4, "READY_TO_PUBLISH", outcome, floors,
                    UUID.nameUUIDFromBytes(("unit-" + ordinal).getBytes()),
                    ordinal, "ADJUDICATED", label, label, label, slices
                );
            }).toList();
    }
}
