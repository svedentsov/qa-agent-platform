package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant.QaAssistantContracts.*;

final class QaAssistantTestFixtures {

    static final Instant NOW = Instant.parse("2026-07-11T12:00:00Z");
    static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();

    private QaAssistantTestFixtures() {
    }

    static AssistantScope scope() {
        return new AssistantScope(
            "tenant-j8",
            UUID.fromString("41800000-0000-0000-0000-000000000001"),
            UUID.fromString("41800000-0000-0000-0000-000000000002"),
            UUID.fromString("41800000-0000-0000-0000-000000000003")
        );
    }

    static String sha(String value) {
        return QaAssistantHashing.derivedHash("fixture", List.of(value));
    }

    static EvidenceRef evidence(
        EvidenceKind kind,
        String contentHash,
        Instant observedAt
    ) {
        return new EvidenceRef(
            UUID.nameUUIDFromBytes((kind + ":" + contentHash + ":" + observedAt).getBytes()),
            scope().scopeHash(), kind, contentHash, EvidenceIntegrity.VERIFIED,
            "fixture-authority", kind.name().toLowerCase(), observedAt
        );
    }

    static ContextClaim claim(ContextKind kind) {
        return new ContextClaim(
            kind,
            "artifact://j8/" + kind.name().toLowerCase(),
            "receipt://j8/" + kind.name().toLowerCase()
        );
    }

    static VerifiedContext context(ContextKind kind, Instant observedAt) {
        String artifactHash = sha("context:" + kind);
        return new VerifiedContext(
            kind, claim(kind).artifactRef(), artifactHash,
            evidence(EvidenceKind.CONTEXT, artifactHash, observedAt)
        );
    }

    static List<ContextClaim> requiredClaims(QaIntent intent) {
        return new QaIntentCatalog().definition(intent).requiredContext().stream()
            .map(QaAssistantTestFixtures::claim)
            .toList();
    }

    static CreateSessionCommand createCommand(QaIntent intent) {
        return new CreateSessionCommand(scope(), intent, "j8-create", NOW);
    }

    static ShowPlanCommand planCommand(QaIntent intent, List<ContextClaim> claims) {
        return new ShowPlanCommand(
            scope(),
            UUID.fromString("41800000-0000-0000-0000-000000000004"),
            intent,
            "Проверить пользовательский сценарий и показать подтверждённый результат",
            claims,
            "j8-plan",
            NOW.plusSeconds(1)
        );
    }

    static QaAssistantService service(
        InMemoryRepository repository,
        FakeLauncher launcher
    ) {
        QaIntentCatalog catalog = new QaIntentCatalog();
        return new QaAssistantService(
            repository,
            scope -> Mono.empty(),
            new FakeContextVerifier(),
            new FakeApprovalVerifier(),
            launcher,
            new QaAssistantPlanner(catalog),
            new QaAssistantRunVerifier()
        );
    }

    static AssistantSessionSnapshot ready(
        QaAssistantService service,
        QaIntent intent
    ) {
        service.createSession(createCommand(intent)).block();
        return service.showPlan(planCommand(intent, requiredClaims(intent))).block();
    }

    static StartRunCommand startCommand(
        AssistantSessionSnapshot ready,
        boolean confirmed,
        boolean withApproval
    ) {
        Optional<DangerousRunApprovalClaim> approval = withApproval
            ? Optional.of(new DangerousRunApprovalClaim(
                UUID.fromString("41800000-0000-0000-0000-000000000006"),
                "receipt://j8/dangerous-approval"
            ))
            : Optional.empty();
        return new StartRunCommand(
            ready.scope(),
            UUID.fromString("41800000-0000-0000-0000-000000000005"),
            ready.latestPlan().orElseThrow().planHash(),
            confirmed,
            approval,
            "j8-start",
            NOW.plusSeconds(2)
        );
    }

    static final class InMemoryRepository implements QaAssistantRepository {
        final Map<UUID, List<AssistantSessionSnapshot>> history = new LinkedHashMap<>();

        @Override
        public Mono<AssistantSessionSnapshot> append(AssistantSessionSnapshot snapshot) {
            QaAssistantIntegrity.requireSnapshot(snapshot);
            List<AssistantSessionSnapshot> values = history.computeIfAbsent(
                snapshot.scope().sessionId(), ignored -> new ArrayList<>()
            );
            AssistantSessionSnapshot replay = values.stream()
                .filter(item -> item.lastIdempotencyKey().equals(snapshot.lastIdempotencyKey()))
                .findFirst().orElse(null);
            if (replay != null) {
                return replay.equals(snapshot)
                    ? Mono.just(replay)
                    : Mono.error(new IllegalStateException("J8_IDEMPOTENCY_CONFLICT"));
            }
            if (values.isEmpty()) {
                if (snapshot.sequence() != 1) {
                    return Mono.error(new IllegalStateException("J8_INITIAL_SEQUENCE_INVALID"));
                }
            } else {
                AssistantSessionSnapshot current = values.getLast();
                if (snapshot.sequence() != current.sequence() + 1
                    || !snapshot.previousSnapshotHash().equals(current.snapshotHash())
                    || !snapshot.scope().equals(current.scope())
                    || snapshot.intent() != current.intent()) {
                    return Mono.error(new IllegalStateException("J8_CHAIN_INVALID"));
                }
            }
            values.add(snapshot);
            return Mono.just(snapshot);
        }

        @Override
        public Mono<AssistantSessionSnapshot> latest(UUID sessionId) {
            List<AssistantSessionSnapshot> values = history.get(sessionId);
            return values == null || values.isEmpty()
                ? Mono.empty()
                : Mono.just(values.getLast());
        }

        @Override
        public Mono<AssistantSessionSnapshot> findByIdempotencyKey(
            UUID sessionId,
            String idempotencyKey
        ) {
            List<AssistantSessionSnapshot> values = history.getOrDefault(sessionId, List.of());
            return Mono.justOrEmpty(values.stream()
                .filter(item -> item.lastIdempotencyKey().equals(idempotencyKey))
                .findFirst());
        }
    }

    static final class FakeContextVerifier implements QaAssistantContextVerifier {
        @Override
        public Mono<List<VerifiedContext>> verify(
            AssistantScope scope,
            List<ContextClaim> claims
        ) {
            if (!scope.equals(QaAssistantTestFixtures.scope())) {
                return Mono.error(new SecurityException("wrong scope"));
            }
            return Mono.just(claims.stream()
                .map(item -> context(item.kind(), NOW.plusMillis(500)))
                .toList());
        }
    }

    static final class FakeApprovalVerifier implements QaAssistantApprovalVerifier {
        @Override
        public Mono<VerifiedRunApproval> verify(
            AssistantScope scope,
            AssistantPlan plan,
            DangerousRunApprovalClaim claim
        ) {
            EvidenceRef evidence = evidence(
                EvidenceKind.APPROVAL, plan.planHash(), NOW.plusMillis(1_500)
            );
            VerifiedRunApproval draft = new VerifiedRunApproval(
                claim.approvalId(), scope.scopeHash(), plan.planHash(), "qa-lead",
                evidence, NOW.plusMillis(1_500), NO_HASH
            );
            return Mono.just(new VerifiedRunApproval(
                draft.approvalId(), draft.scopeHash(), draft.planHash(), draft.actorId(),
                draft.evidence(), draft.approvedAt(), QaAssistantHashing.approvalHash(draft)
            ));
        }
    }

    static final class FakeLauncher implements QaJourneyLauncherPort {
        final AtomicInteger starts = new AtomicInteger();
        final AtomicInteger fetches = new AtomicInteger();
        StartRunRequest request;
        OfficialRunHandle handle;
        boolean finished;
        boolean failed;

        @Override
        public Mono<OfficialRunHandle> start(StartRunRequest request) {
            starts.incrementAndGet();
            this.request = request;
            Instant acceptedAt = request.requestedAt().plusSeconds(1);
            this.handle = new OfficialRunHandle(
                "verified-journey-runtime",
                "run-j8-" + request.runId(),
                request.binding().bindingHash(),
                evidence(EvidenceKind.RUN_ACCEPTED, request.binding().bindingHash(), acceptedAt),
                acceptedAt
            );
            return Mono.just(handle);
        }

        @Override
        public Mono<OfficialRunProgressClaim> fetchOfficialProgress(
            OfficialRunHandle handle
        ) {
            fetches.incrementAndGet();
            List<ProgressEvent> events = new ArrayList<>();
            if (finished) {
                for (int index = 0; index < request.orderedStepCodes().size(); index++) {
                    ProgressStatus status = failed && index == request.orderedStepCodes().size() - 1
                        ? ProgressStatus.FAILED
                        : ProgressStatus.COMPLETED;
                    events.add(progressEvent(
                        index + 1L, request.orderedStepCodes().get(index), status,
                        this.handle.acceptedAt().plusSeconds(index + 1L)
                    ));
                }
                RunOutcome outcome = failed ? RunOutcome.FAILED : RunOutcome.PASSED;
                String digest = sha("run-result:" + outcome);
                Instant fetchedAt = this.handle.acceptedAt().plusSeconds(10);
                return Mono.just(new OfficialRunProgressClaim(
                    this.handle, request.binding(), events, RunStatus.FINISHED,
                    Optional.of(outcome), digest,
                    List.of(evidence(EvidenceKind.RUN_RESULT, digest, fetchedAt)),
                    fetchedAt
                ));
            }
            events.add(progressEvent(
                1, request.orderedStepCodes().getFirst(), ProgressStatus.STARTED,
                this.handle.acceptedAt().plusSeconds(1)
            ));
            return Mono.just(new OfficialRunProgressClaim(
                this.handle, request.binding(), events, RunStatus.RUNNING,
                Optional.empty(), NO_HASH, List.of(),
                this.handle.acceptedAt().plusSeconds(2)
            ));
        }

        private ProgressEvent progressEvent(
            long sequence,
            String stepCode,
            ProgressStatus status,
            Instant occurredAt
        ) {
            String artifact = sha("event:" + sequence + ":" + stepCode + ":" + status);
            ProgressEvent draft = new ProgressEvent(
                sequence, stepCode, status,
                status == ProgressStatus.COMPLETED ? "Шаг завершён" : "Шаг выполняется",
                artifact,
                evidence(EvidenceKind.RUN_EVENT, artifact, occurredAt),
                occurredAt,
                NO_HASH
            );
            return new ProgressEvent(
                draft.sequence(), draft.stepCode(), draft.status(), draft.message(),
                draft.eventArtifactHash(), draft.evidence(), draft.occurredAt(),
                QaAssistantHashing.progressEventHash(draft)
            );
        }
    }
}
