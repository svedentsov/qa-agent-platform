package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_GOLDEN_CURATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushGoldenProgramServiceTest {

    private static final UUID PROJECT = UUID.fromString(
        "75700000-0000-4000-8000-000000000001"
    );
    private static final UUID PUBLICATION = UUID.fromString(
        "75700000-0000-4000-8000-000000000002"
    );
    private static final UUID PROFILE = UUID.fromString(
        "75700000-0000-4000-8000-000000000003"
    );
    private static final UUID VERSION = UUID.fromString(
        "75700000-0000-4000-8000-000000000004"
    );
    private static final Instant NOW = Instant.parse("2026-08-31T16:30:00Z");
    private static final String HASH = "a".repeat(64);

    private final ObjectMapper mapper = new ObjectMapper();
    private PushProjectScopeAuthorizer projects;
    private PermissionDecisionService permissions;
    private PushGoldenProgramPort port;
    private PushGoldenProgramService service;

    @BeforeEach
    void setUp() {
        projects = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        port = mock(PushGoldenProgramPort.class);
        RequestIdentity identity = RequestIdentity.authenticated(
            "qa-lead", "75700000-0000-4000-8000-000000000014",
            List.of("ROLE_QA_LEAD"),
            List.of(), List.of(PROJECT.toString()), List.of()
        );
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(identity));
        when(permissions.require(PUSH_QUALITY_EVALUATION_READ))
            .thenReturn(Mono.empty());
        when(permissions.require(PUSH_QUALITY_GOLDEN_CURATE))
            .thenReturn(Mono.empty());
        service = new PushGoldenProgramService(
            projects, permissions, port,
            mapper,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void listsOnlyRoleEligibleHumansAndExcludesCurrentCurator() {
        UUID actorUserId = UUID.fromString(
            "75700000-0000-4000-8000-000000000014"
        );
        UUID membershipId = UUID.fromString(
            "75700000-0000-4000-8000-000000000015"
        );
        UUID reviewerUserId = UUID.fromString(
            "75700000-0000-4000-8000-000000000016"
        );
        var reviewer = new PushGoldenProgramPort.EligibleParticipant(
            membershipId, reviewerUserId, "reviewer-a", "Reviewer A",
            true, false, false
        );
        when(port.listEligibleParticipants(PROJECT, actorUserId))
            .thenReturn(Flux.just(reviewer));

        StepVerifier.create(service.eligibleParticipants(PROJECT))
            .assertNext(values -> assertThat(values).containsExactly(reviewer))
            .verifyComplete();

        verify(permissions).require(PUSH_QUALITY_GOLDEN_CURATE);
        verify(port).listEligibleParticipants(PROJECT, actorUserId);
    }

    @Test
    void reportsExactBlockingReasonsBeforeAnyGoldenWrite() throws Exception {
        when(port.findPublication(PROJECT, PUBLICATION))
            .thenReturn(Mono.just(profile()));
        when(port.listActiveLlmEvaluators(PROJECT, PUBLICATION))
            .thenReturn(Flux.just(candidate(
                "TOV_PRODUCT_SCENARIO_FIT", "COMPOSITION",
                UUID.randomUUID(), false
            )));
        when(port.participantReadiness(PROJECT)).thenReturn(Mono.just(
            new PushGoldenProgramPort.ParticipantReadiness(
                0, 0, 0, 0, 0, false, false
            )
        ));
        when(port.existingEvidence(PROJECT, PUBLICATION)).thenReturn(Mono.just(
            new PushGoldenProgramPort.ExistingEvidence(
                0, 0, 0, null, null, null, null
            )
        ));

        StepVerifier.create(service.preflight(PROJECT, PUBLICATION))
            .assertNext(result -> {
                assertThat(result.status()).isEqualTo("BLOCKED");
                assertThat(result.draftStatus()).isEqualTo("BLOCKED");
                assertThat(result.generatedAt()).isEqualTo(NOW);
                assertThat(result.activeLlmEvaluatorCount()).isOne();
                assertThat(result.exactProfileBindingCount()).isZero();
                assertThat(result.publishedPolicyCount()).isZero();
                assertThat(result.samplePolicy()).satisfies(policy -> {
                    assertThat(policy.initialTargetPerEvaluator()).isEqualTo(120);
                    assertThat(policy.targetIncrement()).isEqualTo(60);
                    assertThat(policy.maximumTargetPerEvaluator()).isEqualTo(600);
                    assertThat(policy.minimumOraclePositive()).isEqualTo(60);
                    assertThat(policy.minimumOracleNegative()).isEqualTo(60);
                    assertThat(policy.minimumSliceSize()).isEqualTo(20);
                    assertThat(policy.minimumAgreementAlpha()).isEqualTo(0.80);
                    assertThat(policy.maximumAgreementCiHalfWidth()).isEqualTo(0.05);
                });
                assertThat(result.blockers()).extracting(
                    PushGoldenProgramService.Blocker::code
                ).containsExactlyInAnyOrder(
                    "PROFILE_EVALUATOR_VERSION_DRIFT",
                    "GOLDEN_QUALITY_POLICY_MISSING",
                    "FIVE_DISTINCT_HUMANS_REQUIRED",
                    "DISTINCT_ROLE_CAPABLE_TEAM_REQUIRED",
                    "INDEPENDENT_GOLDEN_CURATOR_REQUIRED",
                    "TWO_INDEPENDENT_ANNOTATORS_REQUIRED",
                    "ADJUDICATOR_REQUIRED", "QA_LEAD_REQUIRED",
                    "GOLDEN_CURATOR_REQUIRED",
                    "INDEPENDENT_GOLDEN_CORPUS_REQUIRED"
                );
                assertThat(result.draftBlockers()).extracting(
                    PushGoldenProgramService.Blocker::code
                ).doesNotContain("INDEPENDENT_GOLDEN_CORPUS_REQUIRED");
                assertThat(result.evaluators().getFirst()
                    .systemRiskRecommendation()).isEqualTo("BALANCED");
                assertThat(result.evaluators().getFirst().plannedTargetItems())
                    .isEqualTo(120);
                assertThat(result.evaluators().getFirst().requiredNewItems())
                    .isEqualTo(120);
            })
            .verifyComplete();

        verify(permissions).require(PUSH_QUALITY_EVALUATION_READ);
    }

    @Test
    void becomesReadyToCreateOnlyAfterExactProfilePolicyPeopleAndCorpus()
        throws Exception {
        when(port.findPublication(PROJECT, PUBLICATION))
            .thenReturn(Mono.just(profile()));
        when(port.listActiveLlmEvaluators(PROJECT, PUBLICATION))
            .thenReturn(Flux.just(candidate(
                "TOV_SENSITIVE_INFERENCE_DISCLOSURE", "PRIVACY",
                VERSION, true
            )));
        when(port.participantReadiness(PROJECT)).thenReturn(Mono.just(
            new PushGoldenProgramPort.ParticipantReadiness(
                5, 2, 1, 1, 1, true, true
            )
        ));
        when(port.existingEvidence(PROJECT, PUBLICATION)).thenReturn(Mono.just(
            new PushGoldenProgramPort.ExistingEvidence(
                0, 0, 0, UUID.randomUUID(), "CORPUS_FROZEN", 120, NOW
            )
        ));

        StepVerifier.create(service.preflight(PROJECT, PUBLICATION))
            .assertNext(result -> {
                assertThat(result.status()).isEqualTo("READY_TO_CREATE");
                assertThat(result.draftStatus()).isEqualTo("READY_TO_CREATE");
                assertThat(result.blockers()).isEmpty();
                assertThat(result.draftBlockers()).isEmpty();
                assertThat(result.activeCatalogDigest()).hasSize(64);
                assertThat(result.exactProfileBindingCount()).isOne();
                assertThat(result.publishedPolicyCount()).isOne();
                assertThat(result.evaluators().getFirst()
                    .systemRiskRecommendation()).isEqualTo("FN_SENSITIVE");
            })
            .verifyComplete();
    }

    @Test
    void missingPublicationIsSafeNotFound() {
        when(port.findPublication(PROJECT, PUBLICATION)).thenReturn(Mono.empty());

        StepVerifier.create(service.preflight(PROJECT, PUBLICATION))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).code())
                    .isEqualTo("GOLDEN_PROFILE_PUBLICATION_NOT_FOUND");
            })
            .verify();
    }

    @Test
    void createsAtomicDraftWhenOnlyFutureCorpusRequirementRemains()
        throws Exception {
        when(port.findPublication(PROJECT, PUBLICATION))
            .thenReturn(Mono.just(profile()));
        when(port.listActiveLlmEvaluators(PROJECT, PUBLICATION))
            .thenReturn(Flux.just(candidate(
                "TOV_SENSITIVE_INFERENCE_DISCLOSURE", "PRIVACY",
                VERSION, true
            )));
        when(port.participantReadiness(PROJECT)).thenReturn(Mono.just(
            new PushGoldenProgramPort.ParticipantReadiness(
                5, 2, 1, 1, 1, true, true
            )
        ));
        when(port.existingEvidence(PROJECT, PUBLICATION)).thenReturn(Mono.just(
            new PushGoldenProgramPort.ExistingEvidence(
                0, 0, 0, null, null, null, null
            )
        ));
        when(port.createDraft(any())).thenAnswer(invocation -> {
            PushGoldenProgramPort.CreateDraft command = invocation.getArgument(0);
            return Mono.just(new PushGoldenProgramPort.DraftProgram(
                command.id(), command.projectId(), command.profile().id(),
                "DRAFT", command.evaluatorPlans().size(),
                command.activeCatalogDigest(),
                command.profile().executionPlanDigest(),
                command.requestFingerprint(), 1, command.occurredAt(), false
            ));
        });

        StepVerifier.create(service.createDraft(
            PROJECT, PUBLICATION, "golden-draft-key-0001", null
        )).assertNext(result -> {
            assertThat(result.status()).isEqualTo("DRAFT");
            assertThat(result.evaluatorPlanCount()).isOne();
            assertThat(result.requestFingerprint()).hasSize(64);
            assertThat(result.createdAt()).isEqualTo(NOW);
        }).verifyComplete();

        var command = org.mockito.ArgumentCaptor
            .forClass(PushGoldenProgramPort.CreateDraft.class);
        verify(port).createDraft(command.capture());
        assertThat(command.getValue().actorId())
            .isEqualTo("75700000-0000-4000-8000-000000000014");
        assertThat(command.getValue().idempotencyKeyHash()).hasSize(64);
        assertThat(command.getValue().correlationId()).isNotNull();
        assertThat(command.getValue().evaluatorPlans()).singleElement()
            .satisfies(plan -> {
                assertThat(plan.evaluatorCode())
                    .isEqualTo("TOV_SENSITIVE_INFERENCE_DISCLOSURE");
                assertThat(plan.evaluatorVersionId()).isEqualTo(VERSION);
                assertThat(plan.policyVersionId()).isNotNull();
                assertThat(plan.systemRiskMode()).isEqualTo("FN_SENSITIVE");
                assertThat(plan.initialTarget()).isEqualTo(120);
                assertThat(plan.maximumTarget()).isEqualTo(600);
            });
        verify(permissions).require(PUSH_QUALITY_GOLDEN_CURATE);
    }

    @Test
    void rejectsDraftBeforeRepositoryWhenDistinctRoleTeamIsImpossible()
        throws Exception {
        when(port.findPublication(PROJECT, PUBLICATION))
            .thenReturn(Mono.just(profile()));
        when(port.listActiveLlmEvaluators(PROJECT, PUBLICATION))
            .thenReturn(Flux.just(candidate(
                "TOV_PERSONALIZATION_CONFIDENCE", "COMPOSITION",
                VERSION, true
            )));
        when(port.participantReadiness(PROJECT)).thenReturn(Mono.just(
            new PushGoldenProgramPort.ParticipantReadiness(
                5, 2, 1, 1, 1, false, true
            )
        ));
        when(port.existingEvidence(PROJECT, PUBLICATION)).thenReturn(Mono.just(
            new PushGoldenProgramPort.ExistingEvidence(
                0, 0, 0, null, null, null, null
            )
        ));

        StepVerifier.create(service.createDraft(
            PROJECT, PUBLICATION, "golden-draft-key-0002", null
        )).expectErrorSatisfies(error -> {
            assertThat(error).isInstanceOf(PushQualityFailure.class);
            assertThat(((PushQualityFailure) error).code())
                .isEqualTo("GOLDEN_DRAFT_PREFLIGHT_BLOCKED");
        }).verify();

        verify(port, never()).createDraft(any());
    }

    @Test
    void startsLabelingWithExactRevisionAndCanonicalCommandIdentity() {
        UUID programId = UUID.fromString(
            "76100000-0000-4000-8000-000000000001"
        );
        when(port.startLabeling(any())).thenAnswer(invocation -> {
            PushGoldenProgramPort.StartLabeling command =
                invocation.getArgument(0);
            return Mono.just(new PushGoldenProgramPort.LabelingProgram(
                command.programId(), command.projectId(), "LABELING",
                56, 56, 120, 6_720, 4,
                command.occurredAt(), false
            ));
        });

        StepVerifier.create(service.startLabeling(
            PROJECT, programId, 3,
            "golden-labeling-key-0001", null
        )).assertNext(result -> {
            assertThat(result.id()).isEqualTo(programId);
            assertThat(result.status()).isEqualTo("LABELING");
            assertThat(result.evaluatorPlanCount()).isEqualTo(56);
            assertThat(result.annotationBatchCount()).isEqualTo(56);
            assertThat(result.annotationUnitCount()).isEqualTo(6_720);
            assertThat(result.aggregateRevision()).isEqualTo(4);
        }).verifyComplete();

        var command = org.mockito.ArgumentCaptor
            .forClass(PushGoldenProgramPort.StartLabeling.class);
        verify(port).startLabeling(command.capture());
        assertThat(command.getValue().programId()).isEqualTo(programId);
        assertThat(command.getValue().expectedProgramRevision()).isEqualTo(3);
        assertThat(command.getValue().actorId())
            .isEqualTo("75700000-0000-4000-8000-000000000014");
        assertThat(command.getValue().idempotencyKeyHash()).hasSize(64);
        assertThat(command.getValue().requestFingerprint()).hasSize(64);
        assertThat(command.getValue().occurredAt()).isEqualTo(NOW);
        verify(permissions).require(PUSH_QUALITY_GOLDEN_CURATE);
    }

    @Test
    void rejectsInvalidLabelingRevisionBeforeRepository() {
        StepVerifier.create(service.startLabeling(
            PROJECT, UUID.randomUUID(), 0,
            "golden-labeling-key-0002", null
        )).expectErrorSatisfies(error -> {
            assertThat(error).isInstanceOf(PushQualityFailure.class);
            assertThat(((PushQualityFailure) error).code())
                .isEqualTo("GOLDEN_PROGRAM_REVISION_INVALID");
        }).verify();

        verify(port, never()).startLabeling(any());
    }

    private PushGoldenProgramPort.ProfilePublication profile()
        throws Exception {
        return new PushGoldenProgramPort.ProfilePublication(
            PUBLICATION, PROJECT, PROFILE, 37, HASH, 95,
            mapper.readTree("[]"), NOW.minusSeconds(3600)
        );
    }

    private PushGoldenProgramPort.EvaluatorCandidate candidate(
        String code,
        String family,
        UUID boundVersion,
        boolean policy
    ) throws Exception {
        return new PushGoldenProgramPort.EvaluatorCandidate(
            code, code, family, VERSION, 13, VERSION, 13,
            HASH, "b".repeat(64), "NO_CONTEXT_REQUIRED",
            mapper.readTree("""
                {
                  "evaluatorCode": "%s",
                  "evaluatorVersionId": "%s"
                }
                """.formatted(code, boundVersion)),
            policy ? UUID.randomUUID() : null, 0
        );
    }
}
