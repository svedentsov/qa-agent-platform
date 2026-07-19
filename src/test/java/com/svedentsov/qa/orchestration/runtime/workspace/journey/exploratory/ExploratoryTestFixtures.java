package com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory;

import com.fasterxml.jackson.databind.ObjectMapper;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.*;

final class ExploratoryTestFixtures {

    static final Instant NOW = Instant.parse("2026-07-11T10:00:00Z");
    static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();
    static final ExploratoryHashing HASHING = new ExploratoryHashing(MAPPER);

    private ExploratoryTestFixtures() {
    }

    static Scope scope() {
        return new Scope(
            UUID.fromString("10000000-0000-0000-0000-000000000001"),
            UUID.fromString("10000000-0000-0000-0000-000000000002"),
            UUID.fromString("10000000-0000-0000-0000-000000000003"));
    }

    static SanitizedText safe(String value) {
        return new SanitizedText(value, SanitizationStatus.CLEAN, sha("scanner:" + value));
    }

    static PrepareCommand prepareCommand(String policyVersion) {
        return prepareCommand(scope(), policyVersion);
    }

    static PrepareCommand prepareCommand(Scope scope, String policyVersion) {
        return new PrepareCommand(
            UUID.fromString("20000000-0000-0000-0000-000000000001"),
            UUID.fromString("20000000-0000-0000-0000-000000000002"),
            scope,
            safe("Проверить оформление заказа без отправки данных"),
            EnvironmentKind.TEST,
            "https://shop.test.example/catalog",
            List.of(new AllowedOrigin(BrowserScheme.HTTPS, "shop.test.example", 443, false)),
            List.of(
                BrowserActionKind.NAVIGATE,
                BrowserActionKind.READ_PAGE,
                BrowserActionKind.CLICK,
                BrowserActionKind.TAKE_SCREENSHOT,
                BrowserActionKind.CAPTURE_HAR,
                BrowserActionKind.READ_CONSOLE),
            List.of(InputDataClass.NONE, InputDataClass.SYNTHETIC, InputDataClass.MASKED),
            List.of(safe("Проверить каталог и карточку товара")),
            List.of(safe("Остановиться при попытке изменения данных")),
            Duration.ofMinutes(10),
            policyVersion,
            NOW);
    }

    static ExplorationPlan plan(String policyVersion) {
        PrepareCommand value = prepareCommand(policyVersion);
        ExplorationPlan draft = new ExplorationPlan(
            value.journeyId(), value.planId(), value.scope(), value.mission(), value.environment(),
            value.startUri(), value.allowedOrigins(), value.allowedActions(), value.allowedInputData(),
            value.objectives(), value.stopConditions(), value.timebox(), value.policyVersion(),
            value.requestedAt(), ZERO_SHA256, "pending");
        String hash = HASHING.planHash(draft);
        ExplorationPlan withHash = new ExplorationPlan(
            draft.journeyId(), draft.planId(), draft.scope(), draft.mission(), draft.environment(),
            draft.startUri(), draft.allowedOrigins(), draft.allowedActions(), draft.allowedInputData(),
            draft.objectives(), draft.stopConditions(), draft.timebox(), draft.policyVersion(),
            draft.createdAt(), hash, "pending");
        return new ExplorationPlan(
            withHash.journeyId(), withHash.planId(), withHash.scope(), withHash.mission(), withHash.environment(),
            withHash.startUri(), withHash.allowedOrigins(), withHash.allowedActions(), withHash.allowedInputData(),
            withHash.objectives(), withHash.stopConditions(), withHash.timebox(), withHash.policyVersion(),
            withHash.createdAt(), withHash.planHash(), ExploratoryHashing.planKey(withHash));
    }

    static ActionIntent action(int sequence) {
        return action(sequence, BrowserActionKind.READ_PAGE, ActionEffect.READ_ONLY,
            "https://shop.test.example/catalog", InputDataClass.NONE);
    }

    static ActionIntent action(
        int sequence,
        BrowserActionKind kind,
        ActionEffect effect,
        String uri,
        InputDataClass dataClass
    ) {
        int bytes = dataClass == InputDataClass.NONE ? 0 : 12;
        String hash = dataClass == InputDataClass.NONE ? EMPTY_SHA256 : sha("input:" + sequence);
        return new ActionIntent(
            UUID.nameUUIDFromBytes(("action:" + sequence).getBytes(StandardCharsets.UTF_8)),
            sequence, kind, effect, uri, sha("selector:" + sequence),
            new InputDescriptor(dataClass, bytes, hash), NOW.plusSeconds(sequence));
    }

    static Finding finding(ExplorationRun run) {
        ActionTraceEntry entry = run.trace().getFirst();
        UUID screenshot = entry.receipt().claim().artifacts().stream()
            .filter(item -> item.kind() == EvidenceKind.SCREENSHOT)
            .findFirst().orElseThrow().artifactId();
        return new Finding(
            UUID.fromString("30000000-0000-0000-0000-000000000001"),
            FindingSeverity.HIGH,
            safe("Кнопка оформления недоступна с клавиатуры"),
            safe("Фокус пропускает кнопку"),
            safe("Кнопка получает видимый фокус"),
            List.of(entry.intent().actionId()),
            List.of(screenshot));
    }

    static HumanReviewClaim reviewClaim(FindingPackage findings) {
        Finding finding = findings.findings().getFirst();
        return new HumanReviewClaim(
            UUID.fromString("40000000-0000-0000-0000-000000000001"),
            findings.packageId(), findings.journeyId(), findings.runId(), findings.scope(),
            findings.packageHash(), findings.runHash(), "reviewer-42",
            List.of(new FindingReviewItem(
                finding.findingId(), HumanVerdict.CONFIRMED, true, safe("Воспроизведено вручную"))),
            NOW.plusSeconds(100), "human-server-receipt", sha("human-server-receipt"));
    }

    static String sha(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    static final class FakeBrowser implements ExploratoryBrowserPort {
        final AtomicInteger opens = new AtomicInteger();
        final AtomicInteger actions = new AtomicInteger();
        final AtomicInteger closes = new AtomicInteger();
        boolean unsafeEvidence;
        boolean intervention;
        private Instant openedAt;
        private UUID sessionId;

        @Override
        public Mono<BrowserSessionClaim> open(OpenSessionRequest request) {
            opens.incrementAndGet();
            openedAt = request.requestedAt().plusSeconds(1);
            sessionId = stableId(request.idempotencyKey());
            return Mono.just(new BrowserSessionClaim(
                sessionId, stableId("isolation:" + request.idempotencyKey()), request.requestHash(),
                request.planHash(), "isolated-browser", true, true, true, true,
                openedAt, request.expiresAt(), "open-receipt", sha("open:" + request.requestHash())));
        }

        @Override
        public Mono<BrowserActionClaim> perform(PerformActionRequest request) {
            int call = actions.incrementAndGet();
            Instant started = openedAt.plusSeconds(call);
            List<BrowserArtifactClaim> artifacts = new ArrayList<>();
            artifacts.add(artifact(request.intent(), EvidenceKind.SCREENSHOT,
                unsafeEvidence ? SanitizationStatus.UNKNOWN : SanitizationStatus.CLEAN));
            artifacts.add(artifact(request.intent(), EvidenceKind.HAR, SanitizationStatus.REDACTED));
            artifacts.add(artifact(request.intent(), EvidenceKind.CONSOLE, SanitizationStatus.CLEAN));
            return Mono.just(new BrowserActionClaim(
                sessionId, request.intent().actionId(), request.intent().sequence(), request.requestHash(),
                request.policyDecisionHash(), request.intent().targetUri(), request.intent().effect(),
                intervention, intervention, intervention, intervention,
                artifacts, started, started.plusMillis(100), "action-receipt-" + call,
                sha("action:" + request.requestHash())));
        }

        @Override
        public Mono<BrowserSessionClosedClaim> close(CloseSessionRequest request) {
            closes.incrementAndGet();
            return Mono.just(new BrowserSessionClosedClaim(
                request.sessionId(), request.requestHash(), request.traceHash(), request.recordedActions(),
                true, true, request.requestedAt().plusSeconds(1), "close-receipt",
                sha("close:" + request.requestHash())));
        }

        private BrowserArtifactClaim artifact(
            ActionIntent action,
            EvidenceKind kind,
            SanitizationStatus status
        ) {
            String source = sha(action.actionId() + ":" + kind + ":source");
            String safeHash = status == SanitizationStatus.REDACTED
                ? sha(action.actionId() + ":" + kind + ":redacted") : source;
            String reference = status.safeToPersist()
                ? "artifact://sanitized/" + action.actionId() + "/" + kind.name().toLowerCase()
                : null;
            return new BrowserArtifactClaim(
                stableId(action.actionId() + ":" + kind), kind, reference, source, safeHash, 100,
                status, sha("scanner:" + action.actionId() + ":" + kind), openedAt.plusSeconds(1));
        }
    }

    static final class FakeBrowserVerifier implements ExploratoryBrowserReceiptVerifier {
        @Override
        public Mono<VerifiedSessionReceipt> verifyOpen(OpenSessionRequest request, BrowserSessionClaim claim) {
            VerifiedSessionReceipt draft = new VerifiedSessionReceipt(
                claim, "browser-verifier", claim.openedAt(), ZERO_SHA256);
            return Mono.just(new VerifiedSessionReceipt(
                claim, draft.verifierId(), draft.verifiedAt(), HASHING.sessionReceiptHash(draft)));
        }

        @Override
        public Mono<VerifiedActionReceipt> verifyAction(
            PerformActionRequest request,
            BrowserActionClaim claim
        ) {
            VerifiedActionReceipt draft = new VerifiedActionReceipt(
                claim, "browser-verifier", claim.finishedAt(), ZERO_SHA256);
            return Mono.just(new VerifiedActionReceipt(
                claim, draft.verifierId(), draft.verifiedAt(), HASHING.actionReceiptHash(draft)));
        }

        @Override
        public Mono<VerifiedSessionClosedReceipt> verifyClose(
            CloseSessionRequest request,
            BrowserSessionClosedClaim claim
        ) {
            VerifiedSessionClosedReceipt draft = new VerifiedSessionClosedReceipt(
                claim, "browser-verifier", claim.closedAt(), ZERO_SHA256);
            return Mono.just(new VerifiedSessionClosedReceipt(
                claim, draft.verifierId(), draft.verifiedAt(), HASHING.closedReceiptHash(draft)));
        }
    }

    static final class FakeHumanVerifier implements ExploratoryHumanReviewVerifier {
        @Override
        public Mono<VerifiedHumanReview> verify(FindingPackage findings, HumanReviewClaim claim) {
            String key = ExploratoryHashing.reviewKey(claim);
            VerifiedHumanReview draft = new VerifiedHumanReview(
                claim, "human-verifier", claim.reviewedAt().plusSeconds(1), ZERO_SHA256, key);
            return Mono.just(new VerifiedHumanReview(
                claim, draft.verifierId(), draft.verifiedAt(), HASHING.humanReviewHash(draft), key));
        }
    }

    static final class InMemoryRepository implements ExploratoryJourneyRepository {
        final Map<String, Object> values = new LinkedHashMap<>();

        @Override
        public Mono<ExplorationPlan> appendPlan(ExplorationPlan value) {
            return append(value.idempotencyKey(), value);
        }

        @Override
        public Mono<ExplorationRun> appendRun(ExplorationRun value) {
            return append(value.idempotencyKey(), value);
        }

        @Override
        public Mono<FindingPackage> appendFindings(FindingPackage value) {
            return append(value.idempotencyKey(), value);
        }

        @Override
        public Mono<VerifiedHumanReview> appendHumanReview(VerifiedHumanReview value) {
            return append(value.idempotencyKey(), value);
        }

        @SuppressWarnings("unchecked")
        private <T> Mono<T> append(String key, T value) {
            Object existing = values.putIfAbsent(key, value);
            if (existing != null && !existing.equals(value)) {
                return Mono.error(new ExploratoryJourneyException(
                    ExploratoryFailureCode.IDEMPOTENCY_CONFLICT, "different replay"));
            }
            return Mono.just((T) (existing == null ? value : existing));
        }
    }

    private static UUID stableId(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }
}
