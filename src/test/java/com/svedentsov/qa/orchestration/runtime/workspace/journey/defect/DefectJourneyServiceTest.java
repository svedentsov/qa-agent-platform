package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.*;
import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyCommandReservationPort.*;
import static org.assertj.core.api.Assertions.assertThat;

class DefectJourneyServiceTest {

    @Test
    void completesTheTypedPathThroughARealSeparateRetestReceipt() {
        TestRunGateway runGateway = new TestRunGateway();
        TestDefectGateway defectGateway = new TestDefectGateway();
        TestRepository repository = new TestRepository();
        DefectJourneyService service = service(
            runGateway,
            (scope, original) -> Mono.just(List.of(DefectJourneyTestFixtures.profile(false))),
            (scope, original, clusters) -> Mono.just(Optional.of(
                DefectJourneyTestFixtures.rootCause(original, clusters)
            )),
            (scope, original, clusters, cause) -> Mono.just(Optional.of(
                DefectJourneyTestFixtures.recipe(original, cause)
            )),
            defectGateway,
            repository
        );

        Mono<JourneySnapshot> journey = service.analyze(analyzeCommand())
            .flatMap(analyzed -> service.reproduce(new ReproduceCommand(
                analyzed,
                UUID.fromString("31000000-0000-0000-0000-000000000001"),
                UUID.fromString("32000000-0000-0000-0000-000000000002"),
                "reproduce:j3:1",
                DefectJourneyTestFixtures.sha("reproduction-ci-config"),
                DefectJourneyTestFixtures.NOW.plusSeconds(20)
            )))
            .flatMap(reproduced -> {
                DefectDraft draft = DefectJourneyTestFixtures.draft(reproduced);
                Instant approvedAt = DefectJourneyTestFixtures.NOW.plusSeconds(40);
                EvidenceRef approval = DefectJourneyTestFixtures.evidence(
                    "approval:j3:1", EvidenceKind.APPROVAL, draft.draftHash(),
                    EvidenceIntegrity.VERIFIED, approvedAt
                );
                return service.approveDefect(new ApproveDefectCommand(
                    reproduced,
                    UUID.fromString("33000000-0000-0000-0000-000000000003"),
                    "approve:j3:1",
                    "tester:igor",
                    ApprovalDecision.APPROVED,
                    approval,
                    draft,
                    approvedAt
                ));
            })
            .flatMap(approved -> service.createDefect(new CreateDefectCommand(
                approved,
                UUID.fromString("34000000-0000-0000-0000-000000000004"),
                UUID.fromString("35000000-0000-0000-0000-000000000005"),
                "create-defect:j3:1",
                DefectJourneyTestFixtures.NOW.plusSeconds(50)
            )))
            .flatMap(created -> service.retest(new RetestCommand(
                created,
                UUID.fromString("36000000-0000-0000-0000-000000000006"),
                UUID.fromString("37000000-0000-0000-0000-000000000007"),
                UUID.fromString("38000000-0000-0000-0000-000000000008"),
                "retest:j3:1",
                DefectJourneyTestFixtures.FIXED_COMMIT,
                DefectJourneyTestFixtures.sha("retest-ci-config"),
                DefectJourneyTestFixtures.NOW.plusSeconds(60)
            )));

        StepVerifier.create(journey)
            .assertNext(completed -> {
                assertThat(completed.stage()).isEqualTo(JourneyStage.RETEST_PASSED);
                assertThat(completed.sequence()).isEqualTo(5);
                assertThat(completed.retestReceipt()).isPresent();
                assertThat(completed.retestReceipt().orElseThrow().status())
                    .isEqualTo(RetestStatus.PASSED);
                assertThat(completed.retestReceipt().orElseThrow().runReceipt().locator())
                    .isNotEqualTo(completed.originalRun().locator());
                assertThat(completed.retestReceipt().orElseThrow().fixedCommitHash())
                    .isEqualTo(DefectJourneyTestFixtures.FIXED_COMMIT);
                assertThat(completed.snapshotHash())
                    .isEqualTo(DefectJourneyHashing.snapshotHash(completed));
            })
            .verifyComplete();

        assertThat(repository.snapshots).extracting(JourneySnapshot::stage).containsExactly(
            JourneyStage.ANALYZED,
            JourneyStage.REPRODUCED,
            JourneyStage.DEFECT_APPROVED,
            JourneyStage.DEFECT_CREATED,
            JourneyStage.RETEST_PASSED
        );
        assertThat(runGateway.startedPurposes).containsExactly(RunPurpose.REPRODUCTION, RunPurpose.RETEST);
        assertThat(defectGateway.createCalls).hasValue(1);
        assertThat(runGateway.startedRequests).allSatisfy(request -> {
            assertThat(request.executionSpec().runnerProfile()).isEqualTo("junit5:orders");
            assertThat(request.executionSpec().environmentHash())
                .isEqualTo(DefectJourneyTestFixtures.sha("reproduction-environment"));
            assertThat(request.executionSpec().inputBundleHash())
                .isEqualTo(DefectJourneyTestFixtures.sha("reproduction-inputs"));
        });
        assertThat(defectGateway.request.get().draft().titleArtifact().artifactId())
            .isEqualTo("artifact:j3:defect-title");
        assertThat(defectGateway.request.get().draft().descriptionArtifact().artifactId())
            .isEqualTo("artifact:j3:defect-description");
    }

    @Test
    void continuesFromVerifiedFailureArtifactsWithoutRepeatingEarlierPorts() {
        TestRunGateway runGateway = new TestRunGateway();
        TestRepository repository = new TestRepository();
        AtomicInteger historyCalls = new AtomicInteger();
        AtomicInteger causeCalls = new AtomicInteger();
        AtomicInteger plannerCalls = new AtomicInteger();
        DefectJourneyService service = service(
            runGateway,
            (scope, original) -> {
                historyCalls.incrementAndGet();
                return Mono.just(List.of(DefectJourneyTestFixtures.profile(false)));
            },
            (scope, original, clusters) -> {
                causeCalls.incrementAndGet();
                return Mono.just(Optional.of(DefectJourneyTestFixtures.rootCause(original, clusters)));
            },
            (scope, original, clusters, cause) -> {
                plannerCalls.incrementAndGet();
                return Mono.just(Optional.of(DefectJourneyTestFixtures.recipe(original, cause)));
            },
            new TestDefectGateway(),
            repository
        );

        Mono<JourneySnapshot> result = service.verifyOriginalRun(analyzeCommand())
            .map(original -> service.clusterVerified(
                analyzeCommand(), original, List.of(DefectJourneyTestFixtures.profile(false))
            ))
            .flatMap(stage -> service.completeAnalysisVerified(analyzeCommand(), stage)
                .flatMap(first -> service.completeAnalysisVerified(analyzeCommand(), stage)
                    .map(second -> {
                        assertThat(second).isEqualTo(first);
                        return second;
                    })));

        StepVerifier.create(result)
            .assertNext(snapshot -> assertThat(snapshot.analysis().status())
                .isEqualTo(AnalysisStatus.READY))
            .verifyComplete();
        assertThat(runGateway.originalFetchCalls).hasValue(1);
        assertThat(historyCalls).hasValue(0);
        assertThat(causeCalls).hasValue(1);
        assertThat(plannerCalls).hasValue(1);
        assertThat(repository.snapshots).hasSize(1);
    }

    @Test
    void replaysCompletedAnalysisBeforeReadingOrAnalyzingTheRunAgain() {
        TestRunGateway runGateway = new TestRunGateway();
        TestRepository repository = new TestRepository();
        AtomicInteger historyCalls = new AtomicInteger();
        AtomicInteger causeCalls = new AtomicInteger();
        AtomicInteger plannerCalls = new AtomicInteger();
        DefectJourneyService service = service(
            runGateway,
            (scope, original) -> {
                historyCalls.incrementAndGet();
                return Mono.just(List.of(DefectJourneyTestFixtures.profile(false)));
            },
            (scope, original, clusters) -> {
                causeCalls.incrementAndGet();
                return Mono.just(Optional.of(DefectJourneyTestFixtures.rootCause(original, clusters)));
            },
            (scope, original, clusters, cause) -> {
                plannerCalls.incrementAndGet();
                return Mono.just(Optional.of(DefectJourneyTestFixtures.recipe(original, cause)));
            },
            new TestDefectGateway(),
            repository
        );
        DefectJourneyService restartedService = service(
            runGateway,
            (scope, original) -> {
                historyCalls.incrementAndGet();
                return Mono.just(List.of(DefectJourneyTestFixtures.profile(false)));
            },
            (scope, original, clusters) -> {
                causeCalls.incrementAndGet();
                return Mono.just(Optional.of(DefectJourneyTestFixtures.rootCause(original, clusters)));
            },
            (scope, original, clusters, cause) -> {
                plannerCalls.incrementAndGet();
                return Mono.just(Optional.of(DefectJourneyTestFixtures.recipe(original, cause)));
            },
            new TestDefectGateway(),
            repository
        );

        Mono<List<JourneySnapshot>> replay = service.analyze(analyzeCommand())
            .flatMap(first -> restartedService.analyze(analyzeCommand())
                .map(second -> List.of(first, second)));

        StepVerifier.create(replay)
            .assertNext(results -> assertThat(results.get(1)).isEqualTo(results.get(0)))
            .verifyComplete();
        assertThat(runGateway.originalFetchCalls).hasValue(1);
        assertThat(historyCalls).hasValue(1);
        assertThat(causeCalls).hasValue(1);
        assertThat(plannerCalls).hasValue(1);
        assertThat(repository.snapshots).hasSize(1);
    }

    @Test
    void finalizesVerifiedCauseAndRecipeWithoutCallingTheirPortsAgain() {
        TestRunGateway runGateway = new TestRunGateway();
        TestRepository repository = new TestRepository();
        AtomicInteger causeCalls = new AtomicInteger();
        AtomicInteger plannerCalls = new AtomicInteger();
        DefectJourneyService service = service(
            runGateway,
            (scope, original) -> Mono.just(List.of()),
            (scope, original, clusters) -> {
                causeCalls.incrementAndGet();
                return Mono.error(new AssertionError("root-cause port must not be called"));
            },
            (scope, original, clusters, cause) -> {
                plannerCalls.incrementAndGet();
                return Mono.error(new AssertionError("planner port must not be called"));
            },
            new TestDefectGateway(),
            repository
        );

        Mono<JourneySnapshot> result = service.verifyOriginalRun(analyzeCommand())
            .map(original -> service.clusterVerified(
                analyzeCommand(), original, List.of(DefectJourneyTestFixtures.profile(false))
            ))
            .flatMap(stage -> {
                RootCauseAssessment cause = DefectJourneyTestFixtures.rootCause(
                    stage.originalRun(), stage.clusters()
                );
                ReproductionRecipe recipe = DefectJourneyTestFixtures.recipe(
                    stage.originalRun(), cause
                );
                return service.completeAnalysisVerified(
                    analyzeCommand(), stage, Optional.of(cause), Optional.of(recipe)
                );
            });

        StepVerifier.create(result)
            .assertNext(snapshot -> assertThat(snapshot.analysis().status())
                .isEqualTo(AnalysisStatus.READY))
            .verifyComplete();
        assertThat(causeCalls).hasValue(0);
        assertThat(plannerCalls).hasValue(0);
        assertThat(repository.snapshots).hasSize(1);
    }

    @Test
    void returnsAnExactReplayAndRejectsAConflictingRepeatBeforeStartingAnotherRun() {
        TestRunGateway runGateway = new TestRunGateway();
        TestRepository repository = new TestRepository();
        DefectJourneyService service = service(
            runGateway,
            (scope, original) -> Mono.just(List.of(DefectJourneyTestFixtures.profile(false))),
            (scope, original, clusters) -> Mono.just(Optional.of(
                DefectJourneyTestFixtures.rootCause(original, clusters)
            )),
            (scope, original, clusters, cause) -> Mono.just(Optional.of(
                DefectJourneyTestFixtures.recipe(original, cause)
            )),
            new TestDefectGateway(),
            repository
        );

        Mono<List<JourneySnapshot>> replay = service.analyze(analyzeCommand())
            .flatMap(analyzed -> {
                ReproduceCommand command = new ReproduceCommand(
                    analyzed,
                    UUID.fromString("51000000-0000-0000-0000-000000000001"),
                    UUID.fromString("52000000-0000-0000-0000-000000000002"),
                    "reproduce:j3:replay",
                    DefectJourneyTestFixtures.sha("reproduction-ci-config"),
                    DefectJourneyTestFixtures.NOW.plusSeconds(20)
                );
                return service.reproduce(command)
                    .flatMap(first -> service.reproduce(command)
                        .map(second -> List.of(first, second)));
            });

        StepVerifier.create(replay)
            .assertNext(results -> assertThat(results.get(1)).isEqualTo(results.get(0)))
            .verifyComplete();
        assertThat(runGateway.startedPurposes).containsExactly(RunPurpose.REPRODUCTION);

        JourneySnapshot analyzed = repository.snapshots.get(0);
        ReproduceCommand conflict = new ReproduceCommand(
            analyzed,
            UUID.fromString("53000000-0000-0000-0000-000000000003"),
            UUID.fromString("54000000-0000-0000-0000-000000000004"),
            "reproduce:j3:replay",
            DefectJourneyTestFixtures.sha("another-reproduction-ci-config"),
            DefectJourneyTestFixtures.NOW.plusSeconds(21)
        );
        StepVerifier.create(service.reproduce(conflict))
            .expectErrorMatches(error -> error instanceof IllegalStateException
                && "J3_IDEMPOTENCY_KEY_CONFLICT".equals(error.getMessage()))
            .verify();
        assertThat(runGateway.startedPurposes).containsExactly(RunPurpose.REPRODUCTION);
    }

    @Test
    void failsClosedOnAnUnfinishedReservationBeforeStartingAnExternalRun() {
        TestRunGateway runGateway = new TestRunGateway();
        TestRepository repository = new TestRepository();
        DefectJourneyService service = service(
            runGateway,
            (scope, original) -> Mono.just(List.of(DefectJourneyTestFixtures.profile(false))),
            (scope, original, clusters) -> Mono.just(Optional.of(
                DefectJourneyTestFixtures.rootCause(original, clusters)
            )),
            (scope, original, clusters, cause) -> Mono.just(Optional.of(
                DefectJourneyTestFixtures.recipe(original, cause)
            )),
            new TestDefectGateway(),
            repository
        );

        Mono<JourneySnapshot> result = service.analyze(analyzeCommand())
            .flatMap(analyzed -> {
                ReproduceCommand command = new ReproduceCommand(
                    analyzed,
                    UUID.fromString("71000000-0000-0000-0000-000000000001"),
                    UUID.fromString("72000000-0000-0000-0000-000000000002"),
                    "reproduce:j3:unfinished",
                    DefectJourneyTestFixtures.sha("reproduction-ci-config"),
                    DefectJourneyTestFixtures.NOW.plusSeconds(20)
                );
                ReservationRequest unfinished = new ReservationRequest(
                    UUID.fromString("73000000-0000-0000-0000-000000000003"),
                    UUID.fromString("74000000-0000-0000-0000-000000000004"),
                    analyzed.journeyId(), analyzed.scope(), analyzed.sequence() + 1,
                    analyzed.snapshotHash(), command.idempotencyKey(),
                    DefectJourneyHashing.reproduceCommandHash(command), command.requestedAt()
                );
                return repository.reserve(unfinished).then(service.reproduce(command));
            });

        StepVerifier.create(result)
            .expectErrorMatches(error -> error instanceof IllegalStateException
                && "J3_COMMAND_IN_PROGRESS".equals(error.getMessage()))
            .verify();
        assertThat(runGateway.startedPurposes).isEmpty();
    }

    @Test
    void rejectsAnotherCommandForTheReservedSequenceBeforeStartingAnExternalRun() {
        TestRunGateway runGateway = new TestRunGateway();
        TestRepository repository = new TestRepository();
        DefectJourneyService service = service(
            runGateway,
            (scope, original) -> Mono.just(List.of(DefectJourneyTestFixtures.profile(false))),
            (scope, original, clusters) -> Mono.just(Optional.of(
                DefectJourneyTestFixtures.rootCause(original, clusters)
            )),
            (scope, original, clusters, cause) -> Mono.just(Optional.of(
                DefectJourneyTestFixtures.recipe(original, cause)
            )),
            new TestDefectGateway(),
            repository
        );

        Mono<JourneySnapshot> result = service.analyze(analyzeCommand())
            .flatMap(analyzed -> {
                ReproduceCommand command = new ReproduceCommand(
                    analyzed,
                    UUID.fromString("81000000-0000-0000-0000-000000000001"),
                    UUID.fromString("82000000-0000-0000-0000-000000000002"),
                    "reproduce:j3:contender",
                    DefectJourneyTestFixtures.sha("reproduction-ci-config"),
                    DefectJourneyTestFixtures.NOW.plusSeconds(20)
                );
                ReservationRequest occupied = new ReservationRequest(
                    UUID.fromString("83000000-0000-0000-0000-000000000003"),
                    UUID.fromString("84000000-0000-0000-0000-000000000004"),
                    analyzed.journeyId(), analyzed.scope(), analyzed.sequence() + 1,
                    analyzed.snapshotHash(), "reproduce:j3:other-command",
                    DefectJourneyTestFixtures.sha("another-command"), command.requestedAt()
                );
                return repository.reserve(occupied).then(service.reproduce(command));
            });

        StepVerifier.create(result)
            .expectErrorMatches(error -> error instanceof IllegalStateException
                && "J3_IDEMPOTENCY_KEY_CONFLICT".equals(error.getMessage()))
            .verify();
        assertThat(runGateway.startedPurposes).isEmpty();
    }

    @Test
    void restartRepairsTheExactAppendCompletionGapWithoutRepeatingTheExternalRun() {
        TestRunGateway runGateway = new TestRunGateway();
        TestRepository repository = new TestRepository();
        DefectJourneyService service = service(
            runGateway,
            (scope, original) -> Mono.just(List.of(DefectJourneyTestFixtures.profile(false))),
            (scope, original, clusters) -> Mono.just(Optional.of(
                DefectJourneyTestFixtures.rootCause(original, clusters)
            )),
            (scope, original, clusters, cause) -> Mono.just(Optional.of(
                DefectJourneyTestFixtures.recipe(original, cause)
            )),
            new TestDefectGateway(),
            repository
        );
        AtomicReference<JourneySnapshot> analyzedRef = new AtomicReference<>();
        AtomicReference<ReproduceCommand> commandRef = new AtomicReference<>();

        StepVerifier.create(service.analyze(analyzeCommand())
            .flatMap(analyzed -> {
                analyzedRef.set(analyzed);
                ReproduceCommand command = new ReproduceCommand(
                    analyzed,
                    UUID.fromString("91000000-0000-0000-0000-000000000001"),
                    UUID.fromString("92000000-0000-0000-0000-000000000002"),
                    "reproduce:j3:append-complete-gap",
                    DefectJourneyTestFixtures.sha("reproduction-ci-config"),
                    DefectJourneyTestFixtures.NOW.plusSeconds(20)
                );
                commandRef.set(command);
                repository.failNextCompletion = true;
                return service.reproduce(command);
            }))
            .expectErrorMatches(error -> error instanceof IllegalStateException
                && "SIMULATED_CRASH_AFTER_J3_APPEND".equals(error.getMessage()))
            .verify();
        assertThat(runGateway.startedPurposes).containsExactly(RunPurpose.REPRODUCTION);

        DefectJourneyService restarted = service(
            runGateway,
            (scope, original) -> Mono.error(new AssertionError("history must not be read")),
            (scope, original, clusters) -> Mono.error(new AssertionError("cause must not be read")),
            (scope, original, clusters, cause) -> Mono.error(new AssertionError("plan must not be read")),
            new TestDefectGateway(),
            repository
        );
        StepVerifier.create(restarted.reproduce(commandRef.get()))
            .assertNext(replayed -> {
                assertThat(replayed.previousSnapshotHash())
                    .isEqualTo(analyzedRef.get().snapshotHash());
                assertThat(replayed.lastIdempotencyKey())
                    .isEqualTo("reproduce:j3:append-complete-gap");
            })
            .verifyComplete();
        assertThat(runGateway.startedPurposes).containsExactly(RunPurpose.REPRODUCTION);
    }

    @Test
    void returnsCreatedDefectReplayBeforeCallingTheTrackerAgain() {
        TestRunGateway runGateway = new TestRunGateway();
        TestDefectGateway defectGateway = new TestDefectGateway();
        TestRepository repository = new TestRepository();
        DefectJourneyService service = service(
            runGateway,
            (scope, original) -> Mono.just(List.of(DefectJourneyTestFixtures.profile(false))),
            (scope, original, clusters) -> Mono.just(Optional.of(
                DefectJourneyTestFixtures.rootCause(original, clusters)
            )),
            (scope, original, clusters, cause) -> Mono.just(Optional.of(
                DefectJourneyTestFixtures.recipe(original, cause)
            )),
            defectGateway,
            repository
        );
        AtomicReference<JourneySnapshot> approvedRef = new AtomicReference<>();

        Mono<List<JourneySnapshot>> replay = service.analyze(analyzeCommand())
            .flatMap(analyzed -> service.reproduce(new ReproduceCommand(
                analyzed,
                UUID.fromString("61000000-0000-0000-0000-000000000001"),
                UUID.fromString("62000000-0000-0000-0000-000000000002"),
                "reproduce:j3:defect-replay",
                DefectJourneyTestFixtures.sha("reproduction-ci-config"),
                DefectJourneyTestFixtures.NOW.plusSeconds(20)
            )))
            .flatMap(reproduced -> {
                DefectDraft draft = DefectJourneyTestFixtures.draft(reproduced);
                Instant at = DefectJourneyTestFixtures.NOW.plusSeconds(40);
                return service.approveDefect(new ApproveDefectCommand(
                    reproduced,
                    UUID.fromString("63000000-0000-0000-0000-000000000003"),
                    "approve:j3:defect-replay",
                    "tester:igor",
                    ApprovalDecision.APPROVED,
                    DefectJourneyTestFixtures.evidence(
                        "approval:j3:defect-replay", EvidenceKind.APPROVAL, draft.draftHash(),
                        EvidenceIntegrity.VERIFIED, at
                    ),
                    draft,
                    at
                ));
            })
            .flatMap(approved -> {
                approvedRef.set(approved);
                CreateDefectCommand command = new CreateDefectCommand(
                    approved,
                    UUID.fromString("64000000-0000-0000-0000-000000000004"),
                    UUID.fromString("65000000-0000-0000-0000-000000000005"),
                    "create-defect:j3:replay",
                    DefectJourneyTestFixtures.NOW.plusSeconds(50)
                );
                return service.createDefect(command)
                    .flatMap(first -> service.createDefect(command)
                        .map(second -> List.of(first, second)));
            });

        StepVerifier.create(replay)
            .assertNext(results -> assertThat(results.get(1)).isEqualTo(results.get(0)))
            .verifyComplete();
        assertThat(defectGateway.createCalls).hasValue(1);

        CreateDefectCommand conflict = new CreateDefectCommand(
            approvedRef.get(),
            UUID.fromString("66000000-0000-0000-0000-000000000006"),
            UUID.fromString("67000000-0000-0000-0000-000000000007"),
            "create-defect:j3:replay",
            DefectJourneyTestFixtures.NOW.plusSeconds(51)
        );
        StepVerifier.create(service.createDefect(conflict))
            .expectErrorMatches(error -> error instanceof IllegalStateException
                && "J3_IDEMPOTENCY_KEY_CONFLICT".equals(error.getMessage()))
            .verify();
        assertThat(defectGateway.createCalls).hasValue(1);
    }

    @Test
    void keepsAnalysisNotEvaluatedAndDoesNotInventACause() {
        TestRunGateway runGateway = new TestRunGateway();
        AtomicInteger plannerCalls = new AtomicInteger();
        DefectJourneyService service = service(
            runGateway,
            (scope, original) -> Mono.just(List.of(DefectJourneyTestFixtures.profile(false))),
            (scope, original, clusters) -> Mono.just(Optional.empty()),
            (scope, original, clusters, cause) -> {
                plannerCalls.incrementAndGet();
                return Mono.just(Optional.empty());
            },
            new TestDefectGateway(),
            new TestRepository()
        );

        StepVerifier.create(service.analyze(analyzeCommand()))
            .assertNext(snapshot -> {
                assertThat(snapshot.stage()).isEqualTo(JourneyStage.ANALYZED);
                assertThat(snapshot.analysis().status()).isEqualTo(AnalysisStatus.NOT_EVALUATED);
                assertThat(snapshot.analysis().reasonCode()).isEqualTo("ROOT_CAUSE_MISSING");
                assertThat(snapshot.analysis().recipe()).isEmpty();
            })
            .verifyComplete();
        assertThat(plannerCalls).hasValue(0);
    }

    @Test
    void rejectsDefectApprovalWithoutVerifiedExactEvidence() {
        TestRunGateway runGateway = new TestRunGateway();
        TestDefectGateway defectGateway = new TestDefectGateway();
        DefectJourneyService service = service(
            runGateway,
            (scope, original) -> Mono.just(List.of(DefectJourneyTestFixtures.profile(false))),
            (scope, original, clusters) -> Mono.just(Optional.of(
                DefectJourneyTestFixtures.rootCause(original, clusters)
            )),
            (scope, original, clusters, cause) -> Mono.just(Optional.of(
                DefectJourneyTestFixtures.recipe(original, cause)
            )),
            defectGateway,
            new TestRepository()
        );

        Mono<JourneySnapshot> invalidApproval = service.analyze(analyzeCommand())
            .flatMap(analyzed -> service.reproduce(new ReproduceCommand(
                analyzed,
                UUID.fromString("41000000-0000-0000-0000-000000000001"),
                UUID.fromString("42000000-0000-0000-0000-000000000002"),
                "reproduce:j3:approval-test",
                DefectJourneyTestFixtures.sha("reproduction-ci-config"),
                DefectJourneyTestFixtures.NOW.plusSeconds(20)
            )))
            .flatMap(reproduced -> {
                DefectDraft draft = DefectJourneyTestFixtures.draft(reproduced);
                Instant at = DefectJourneyTestFixtures.NOW.plusSeconds(40);
                EvidenceRef unverified = DefectJourneyTestFixtures.evidence(
                    "approval:unverified", EvidenceKind.APPROVAL, draft.draftHash(),
                    EvidenceIntegrity.UNVERIFIED, at
                );
                return service.approveDefect(new ApproveDefectCommand(
                    reproduced,
                    UUID.fromString("43000000-0000-0000-0000-000000000003"),
                    "approve:j3:invalid",
                    "tester:igor",
                    ApprovalDecision.APPROVED,
                    unverified,
                    draft,
                    at
                ));
            });

        StepVerifier.create(invalidApproval)
            .expectErrorMatches(error -> error instanceof IllegalArgumentException
                && "DEFECT_APPROVAL_EVIDENCE_INVALID".equals(error.getMessage()))
            .verify();
        assertThat(defectGateway.createCalls).hasValue(0);
    }

    private AnalyzeCommand analyzeCommand() {
        return new AnalyzeCommand(
            DefectJourneyTestFixtures.JOURNEY_ID,
            DefectJourneyTestFixtures.SCOPE,
            UUID.fromString("39000000-0000-0000-0000-000000000009"),
            DefectJourneyTestFixtures.locator("1001"),
            DefectJourneyTestFixtures.ORIGINAL_COMMIT,
            DefectJourneyTestFixtures.ORIGINAL_TESTS,
            DefectJourneyTestFixtures.sha("original-config"),
            DefectJourneyTestFixtures.sha("code-snapshot"),
            "analyze:j3:1",
            DefectJourneyTestFixtures.NOW
        );
    }

    private DefectJourneyService service(
        OfficialTestRunGateway runGateway,
        FlakinessHistoryPort history,
        RootCauseAnalyzerPort cause,
        ReproductionPlannerPort planner,
        DefectTrackerGateway defectGateway,
        TestRepository repository
    ) {
        DefectJourneyProperties properties = new DefectJourneyProperties();
        return new DefectJourneyService(
            runGateway,
            history,
            cause,
            planner,
            defectGateway,
            new FailureClusterer(properties),
            new DefectRunReceiptVerifier(),
            new DefectTrackerReceiptVerifier(),
            new DefectJourneyTransitionPolicy(),
            repository,
            repository,
            repository,
            properties
        );
    }

    private static final class TestRunGateway implements OfficialTestRunGateway {
        private final DefectRunReceiptVerifier verifier = new DefectRunReceiptVerifier();
        private final Map<RunLocator, Started> started = new HashMap<>();
        private final List<RunPurpose> startedPurposes = new ArrayList<>();
        private final List<RunStartRequest> startedRequests = new ArrayList<>();
        private final AtomicInteger originalFetchCalls = new AtomicInteger();

        @Override
        public Mono<AuthoritativeRun> fetchOfficial(RunLocator locator) {
            if (locator.externalRunId().equals("1001")) {
                originalFetchCalls.incrementAndGet();
                RunBinding binding = verifier.binding(
                    DefectJourneyTestFixtures.SCOPE,
                    RunPurpose.ORIGINAL,
                    DefectJourneyTestFixtures.ORIGINAL_COMMIT,
                    DefectJourneyTestFixtures.ORIGINAL_TESTS,
                    DefectJourneyTestFixtures.sha("original-config"),
                    DefectJourneyTestFixtures.sha("code-snapshot")
                );
                return Mono.just(DefectJourneyTestFixtures.originalOfficial(binding));
            }
            Started value = started.get(locator);
            return value == null
                ? Mono.empty()
                : Mono.just(DefectJourneyTestFixtures.officialForRequest(
                    value.request(), locator, value.handle().acceptedAt()
                ));
        }

        @Override
        public Mono<RunStartHandle> startReproduction(RunStartRequest request) {
            if (request.binding().purpose() != RunPurpose.REPRODUCTION) {
                return Mono.error(new IllegalArgumentException("REPRODUCTION_PURPOSE_REQUIRED"));
            }
            return startExact(request);
        }

        @Override
        public Mono<RunStartHandle> startRetest(RunStartRequest request) {
            if (request.binding().purpose() != RunPurpose.RETEST) {
                return Mono.error(new IllegalArgumentException("RETEST_PURPOSE_REQUIRED"));
            }
            return startExact(request);
        }

        private Mono<RunStartHandle> startExact(RunStartRequest request) {
            startedPurposes.add(request.binding().purpose());
            startedRequests.add(request);
            String runId = request.binding().purpose() == RunPurpose.REPRODUCTION ? "2001" : "3001";
            RunStartHandle handle = new RunStartHandle(
                DefectJourneyTestFixtures.locator(runId),
                request.binding().bindingHash(),
                request.requestedAt().plusSeconds(1)
            );
            started.put(handle.locator(), new Started(request, handle));
            return Mono.just(handle);
        }

        private record Started(RunStartRequest request, RunStartHandle handle) {
        }
    }

    private static final class TestDefectGateway implements DefectTrackerGateway {
        private final AtomicReference<DefectCreateRequest> request = new AtomicReference<>();
        private final AtomicInteger createCalls = new AtomicInteger();

        @Override
        public Mono<DefectHandle> create(DefectCreateRequest value) {
            createCalls.incrementAndGet();
            request.set(value);
            return Mono.just(new DefectHandle(
                "jira", value.draft().trackerProject(), "QA-413", value.requestHash(),
                value.requestedAt().plusSeconds(1)
            ));
        }

        @Override
        public Mono<AuthoritativeDefect> fetchOfficial(DefectHandle handle) {
            DefectCreateRequest value = request.get();
            if (value == null) {
                return Mono.empty();
            }
            Instant fetchedAt = handle.createdAt().plusSeconds(1);
            String digest = DefectJourneyTestFixtures.sha("jira:QA-413");
            return Mono.just(new AuthoritativeDefect(
                handle,
                value.scope().scopeHash(),
                value.draft().draftHash(),
                value.approvalHash(),
                ExternalDefectStatus.OPEN,
                digest,
                List.of(DefectJourneyTestFixtures.evidence(
                    "jira:QA-413", EvidenceKind.DEFECT_TRACKER, digest,
                    EvidenceIntegrity.VERIFIED, fetchedAt
                )),
                fetchedAt
            ));
        }
    }

    private static final class TestRepository
        implements DefectJourneyRepository, DefectJourneyReplayReadPort,
        DefectJourneyCommandReservationPort {
        private final List<JourneySnapshot> snapshots = new ArrayList<>();
        private final Map<String, TestReservation> reservationsByKey = new HashMap<>();
        private final Map<UUID, TestReservation> reservationsById = new HashMap<>();
        private final Map<SequenceSlot, TestReservation> reservationsBySequence = new HashMap<>();
        private boolean failNextCompletion;

        @Override
        public Mono<JourneySnapshot> append(JourneySnapshot snapshot) {
            return Mono.fromSupplier(() -> appendNow(snapshot));
        }

        @Override
        public Mono<JourneySnapshot> findByIdempotencyKey(UUID journeyId, String idempotencyKey) {
            return Mono.defer(() -> Mono.justOrEmpty(findNow(journeyId, idempotencyKey)));
        }

        @Override
        public Mono<ReservationDecision> reserve(ReservationRequest request) {
            return Mono.fromSupplier(() -> reserveNow(request));
        }

        @Override
        public Mono<Void> complete(ReservationRequest request, JourneySnapshot snapshot) {
            return Mono.fromRunnable(() -> completeNow(request, snapshot));
        }

        private synchronized JourneySnapshot appendNow(JourneySnapshot snapshot) {
            snapshots.add(snapshot);
            return snapshot;
        }

        private synchronized Optional<JourneySnapshot> findNow(
            UUID journeyId,
            String idempotencyKey
        ) {
            Optional<JourneySnapshot> stored = snapshots.stream()
                .filter(snapshot -> snapshot.journeyId().equals(journeyId))
                .filter(snapshot -> snapshot.lastIdempotencyKey().equals(idempotencyKey))
                .findFirst();
            if (stored.isEmpty()) {
                return Optional.empty();
            }
            JourneySnapshot snapshot = stored.orElseThrow();
            TestReservation reservation = reservationsByKey.get(
                snapshot.scope().scopeHash() + "\u0000" + idempotencyKey
            );
            return reservation != null
                && snapshot.snapshotHash().equals(reservation.completedSnapshotHash)
                ? stored
                : Optional.empty();
        }

        private synchronized ReservationDecision reserveNow(ReservationRequest request) {
            String key = request.scope().scopeHash() + "\u0000" + request.idempotencyKey();
            TestReservation existing = reservationsByKey.get(key);
            if (existing != null) {
                if (!existing.exactCommand(request)) {
                    throw new IllegalStateException("J3_IDEMPOTENCY_KEY_CONFLICT");
                }
                if (existing.completedSnapshotHash == null) {
                    snapshots.stream()
                        .filter(snapshot -> snapshot.journeyId().equals(request.journeyId()))
                        .filter(snapshot -> snapshot.lastIdempotencyKey()
                            .equals(request.idempotencyKey()))
                        .findFirst()
                        .ifPresent(snapshot -> {
                            if (snapshot.sequence() != request.expectedSequence()
                                || !snapshot.scope().equals(request.scope())
                                || !snapshot.previousSnapshotHash()
                                .equals(request.expectedPreviousSnapshotHash())
                                || !snapshot.lastCommandHash().equals(request.commandHash())) {
                                throw new IllegalStateException(
                                    "J3_COMMAND_RESERVATION_INTEGRITY_ERROR"
                                );
                            }
                            existing.completedSnapshotHash = snapshot.snapshotHash();
                        });
                }
                return existing.completedSnapshotHash == null
                    ? new ReservationDecision(
                        ReservationStatus.IN_PROGRESS, existing.request.reservationId(), Optional.empty()
                    )
                    : new ReservationDecision(
                        ReservationStatus.COMPLETED, existing.request.reservationId(),
                        Optional.of(existing.completedSnapshotHash)
                    );
            }
            SequenceSlot slot = new SequenceSlot(request.journeyId(), request.expectedSequence());
            if (reservationsBySequence.containsKey(slot)) {
                throw new IllegalStateException("J3_IDEMPOTENCY_KEY_CONFLICT");
            }
            TestReservation created = new TestReservation(request);
            reservationsByKey.put(key, created);
            reservationsById.put(request.reservationId(), created);
            reservationsBySequence.put(slot, created);
            return new ReservationDecision(
                ReservationStatus.ACQUIRED, request.reservationId(), Optional.empty()
            );
        }

        private synchronized void completeNow(
            ReservationRequest request,
            JourneySnapshot snapshot
        ) {
            TestReservation reservation = reservationsById.get(request.reservationId());
            if (reservation == null || !reservation.request.ownerToken().equals(request.ownerToken())) {
                throw new IllegalStateException("J3_COMMAND_RESERVATION_OWNER_MISMATCH");
            }
            if (!reservation.exactCommand(request)
                || !snapshot.journeyId().equals(request.journeyId())
                || snapshot.sequence() != request.expectedSequence()
                || !snapshot.previousSnapshotHash().equals(request.expectedPreviousSnapshotHash())
                || !snapshot.lastIdempotencyKey().equals(request.idempotencyKey())
                || !snapshot.lastCommandHash().equals(request.commandHash())
                || snapshots.stream().noneMatch(snapshot::equals)) {
                throw new IllegalStateException("J3_COMMAND_RESERVATION_INTEGRITY_ERROR");
            }
            if (reservation.completedSnapshotHash != null
                && !reservation.completedSnapshotHash.equals(snapshot.snapshotHash())) {
                throw new IllegalStateException("J3_IDEMPOTENCY_KEY_CONFLICT");
            }
            if (failNextCompletion) {
                failNextCompletion = false;
                throw new IllegalStateException("SIMULATED_CRASH_AFTER_J3_APPEND");
            }
            reservation.completedSnapshotHash = snapshot.snapshotHash();
        }

        private static final class TestReservation {
            private final ReservationRequest request;
            private String completedSnapshotHash;

            private TestReservation(ReservationRequest request) {
                this.request = request;
            }

            private boolean exactCommand(ReservationRequest other) {
                return request.journeyId().equals(other.journeyId())
                    && request.scope().equals(other.scope())
                    && request.expectedSequence() == other.expectedSequence()
                    && request.expectedPreviousSnapshotHash()
                    .equals(other.expectedPreviousSnapshotHash())
                    && request.idempotencyKey().equals(other.idempotencyKey())
                    && request.commandHash().equals(other.commandHash())
                    && request.requestedAt().equals(other.requestedAt());
            }
        }

        private record SequenceSlot(UUID journeyId, long sequence) {
        }
    }
}
