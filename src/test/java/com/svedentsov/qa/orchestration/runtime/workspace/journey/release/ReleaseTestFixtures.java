package com.svedentsov.qa.orchestration.runtime.workspace.journey.release;

import com.fasterxml.jackson.databind.ObjectMapper;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.release.ReleaseContracts.*;

final class ReleaseTestFixtures {

    static final Instant AS_OF = Instant.parse("2026-07-11T12:00:00Z");
    static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();
    static final ReleaseHashing HASHING = new ReleaseHashing(MAPPER);

    private static final Map<EvidenceKind, QualityDimension> DIMENSIONS = dimensions();

    private ReleaseTestFixtures() {
    }

    static ReleaseScope scope() {
        return new ReleaseScope(
            "tenant-a",
            UUID.fromString("81000000-0000-0000-0000-000000000001"),
            UUID.fromString("81000000-0000-0000-0000-000000000002"),
            UUID.fromString("81000000-0000-0000-0000-000000000003"),
            UUID.fromString("81000000-0000-0000-0000-000000000004"),
            "release-2026-07", "2026.7.11", "candidate-42", "staging", "a".repeat(40));
    }

    static AssessCommand command() {
        return new AssessCommand(
            UUID.fromString("82000000-0000-0000-0000-000000000001"),
            UUID.fromString("82000000-0000-0000-0000-000000000002"),
            scope(), AS_OF, ReleaseGatePolicy.POLICY_VERSION);
    }

    static List<ReleaseEvidencePort> completePorts() {
        return ports(Map.of());
    }

    static List<ReleaseEvidencePort> ports(Map<EvidenceKind, SignalOverride> overrides) {
        ReleaseScope scope = scope();
        List<ReleaseEvidencePort> result = new ArrayList<>();
        for (JourneySource source : JourneySource.values()) {
            JourneyEvidenceBundle bundle = bundle(scope, source, overrides);
            result.add(new FixedPort(source, Mono.just(new EvidenceReadResult(
                source, ReadStatus.PRESENT, bundle, AS_OF, "PRESENT"))));
        }
        return List.copyOf(result);
    }

    static JourneyEvidenceBundle bundle(
        ReleaseScope scope,
        JourneySource source,
        Map<EvidenceKind, SignalOverride> overrides
    ) {
        List<EvidenceArtifact> artifacts = java.util.Arrays.stream(EvidenceKind.values())
            .filter(kind -> kind.source() == source)
            .map(kind -> artifact(kind, overrides.get(kind)))
            .toList();
        JourneyEvidenceBundle draft = new JourneyEvidenceBundle(
            source, stableId("bundle:" + source), HASHING.scopeBindingHash(scope),
            "watermark-" + source.name().toLowerCase(), artifacts, AS_OF.minusSeconds(60), ZERO_SHA256);
        return new JourneyEvidenceBundle(
            draft.source(), draft.bundleId(), draft.releaseBindingHash(), draft.sourceWatermark(),
            draft.artifacts(), draft.capturedAt(), HASHING.bundleHash(draft));
    }

    static EvidenceArtifact artifact(EvidenceKind kind, SignalOverride override) {
        SignalState state = override == null ? SignalState.PASS : override.state();
        SignalSeverity severity = override == null ? SignalSeverity.INFO : override.severity();
        String factKey = override == null ? "fact-" + kind.name().toLowerCase() : override.factKey();
        String observedHash = override == null ? sha("value:" + kind) : override.observedValueHash();
        QualitySignal signal = signal(kind, state, severity, factKey, observedHash);
        EvidenceVersion versionDraft = new EvidenceVersion(
            1, "release-evidence." + kind.name().toLowerCase(), 1, 1,
            sha("content:" + kind + ":" + observedHash), ZERO_SHA256);
        EvidenceVersion version = new EvidenceVersion(
            versionDraft.schemaVersion(), versionDraft.contractId(), versionDraft.contractVersion(),
            versionDraft.recordVersion(), versionDraft.contentHash(), HASHING.versionHash(versionDraft));
        EvidenceEvaluation evaluation = switch (state) {
            case PASS -> EvidenceEvaluation.PASSED;
            case WARN -> EvidenceEvaluation.WARNING;
            case FAIL -> EvidenceEvaluation.FAILED;
            case UNKNOWN -> EvidenceEvaluation.UNKNOWN;
        };
        return new EvidenceArtifact(
            stableId("artifact:" + kind), kind,
            "evidence://immutable/" + kind.name().toLowerCase(), version,
            EvidenceIntegrity.VERIFIED, evaluation, AS_OF.minusSeconds(300),
            AS_OF.plusSeconds(86_400), List.of(signal));
    }

    static QualitySignal signal(
        EvidenceKind kind,
        SignalState state,
        SignalSeverity severity,
        String factKey,
        String observedHash
    ) {
        String id = "signal-" + kind.name().toLowerCase();
        if (state == SignalState.UNKNOWN) {
            return new QualitySignal(
                id, factKey, DIMENSIONS.get(kind), state, severity,
                0, 0, null, null, observedHash);
        }
        int actual = switch (state) {
            case PASS -> 10_000;
            case WARN -> 8_000;
            case FAIL -> 5_000;
            case UNKNOWN -> throw new IllegalStateException();
        };
        return new QualitySignal(
            id, factKey, DIMENSIONS.get(kind), state, severity,
            actual / 100, 100, actual, 9_000, observedHash);
    }

    static ReleaseGateAssessment assessment(List<ReleaseEvidencePort> ports) {
        InMemoryRepository repository = new InMemoryRepository();
        return service(ports, repository).assess(command()).block();
    }

    static ReleaseGateService service(
        List<ReleaseEvidencePort> ports,
        ReleaseGateRepository repository
    ) {
        return new ReleaseGateService(
            ports, new FakeReviewVerifier(), new FakeExceptionVerifier(), repository, HASHING);
    }

    static DecisionReviewClaim reviewClaim(ReleaseGateAssessment assessment) {
        ReleaseGateDecision decision = assessment.decision();
        return new DecisionReviewClaim(
            UUID.fromString("83000000-0000-0000-0000-000000000001"),
            decision.decisionId(), decision.decisionHash(), decision.snapshotHash(), decision.scope(),
            decision.outcome(), ReviewDisposition.ACKNOWLEDGED, "qa-lead-42", AuthorityRole.QA_LEAD,
            AS_OF.plusSeconds(20), "release-review-receipt", sha("release-review-receipt"));
    }

    static ReleaseExceptionClaim exceptionClaim(ReleaseGateAssessment assessment) {
        ReleaseGateDecision decision = assessment.decision();
        ReleaseEvidenceSnapshot snapshot = assessment.snapshot();
        Instant issuedAt = AS_OF.plusSeconds(1);
        Instant validFrom = AS_OF.plusSeconds(10);
        ReleaseExceptionRequest draft = new ReleaseExceptionRequest(
            UUID.fromString("84000000-0000-0000-0000-000000000001"),
            decision.decisionId(), snapshot.snapshotId(), decision.decisionHash(), snapshot.snapshotHash(),
            decision.scope(), decision.outcome(), ExceptionType.TEMPORARY_RISK_ACCEPTANCE,
            decision.blockingSignalIds(), safe("Риск ограничен тестовой средой"),
            List.of(safe("Включить наблюдение и откат")), "risk-owner-42",
            validFrom, validFrom.plusSeconds(7_200), issuedAt, ZERO_SHA256);
        ReleaseExceptionRequest request = new ReleaseExceptionRequest(
            draft.exceptionId(), draft.decisionId(), draft.snapshotId(), draft.decisionHash(),
            draft.snapshotHash(), draft.scope(), draft.originalOutcome(), draft.type(),
            draft.targetedSignalIds(), draft.reason(), draft.conditions(), draft.mitigationOwner(),
            draft.validFrom(), draft.expiresAt(), draft.issuedAt(), HASHING.exceptionPayloadHash(draft));
        List<ApprovalSignature> signatures = List.of(
            signature(AuthorityRole.QA_LEAD, "qa-lead-42", request),
            signature(AuthorityRole.RISK_OWNER, "risk-owner-42", request));
        return new ReleaseExceptionClaim(request, signatures);
    }

    static SanitizedText safe(String value) {
        return new SanitizedText(value, SanitizationStatus.CLEAN, sha("scanner:" + value));
    }

    static String sha(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private static ApprovalSignature signature(
        AuthorityRole role,
        String subject,
        ReleaseExceptionRequest request
    ) {
        return new ApprovalSignature(
            role, subject, request.payloadHash(), request.validFrom(),
            "exception-" + role.name().toLowerCase(), sha("exception-signature:" + role));
    }

    private static UUID stableId(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }

    private static Map<EvidenceKind, QualityDimension> dimensions() {
        Map<EvidenceKind, QualityDimension> result = new EnumMap<>(EvidenceKind.class);
        result.put(EvidenceKind.J1_REQUIREMENT_COVERAGE, QualityDimension.REQUIREMENTS);
        result.put(EvidenceKind.J1_TMS_PUBLICATION, QualityDimension.COVERAGE);
        result.put(EvidenceKind.J2_REGRESSION_ASSESSMENT, QualityDimension.REGRESSION);
        result.put(EvidenceKind.J2_CI_RECEIPT, QualityDimension.PERFORMANCE);
        result.put(EvidenceKind.J3_FAILURE_TRIAGE, QualityDimension.DEFECTS);
        result.put(EvidenceKind.J3_DEFECT_RETEST_STATUS, QualityDimension.DEFECTS);
        result.put(EvidenceKind.J4_EXPLORATORY_RUN, QualityDimension.EXPLORATORY);
        result.put(EvidenceKind.J4_HUMAN_FINDING_REVIEW, QualityDimension.EXPLORATORY);
        result.put(EvidenceKind.J5_SECURITY_ASSESSMENT, QualityDimension.SECURITY);
        result.put(EvidenceKind.J5_SANDBOX_RECEIPT, QualityDimension.SECURITY);
        result.put(EvidenceKind.J6_PRIVACY_VALIDATION, QualityDimension.PRIVACY);
        result.put(EvidenceKind.J6_RETENTION_CLEANUP, QualityDimension.PRIVACY);
        return Map.copyOf(result);
    }

    record SignalOverride(
        SignalState state,
        SignalSeverity severity,
        String factKey,
        String observedValueHash
    ) {
        static SignalOverride of(EvidenceKind kind, SignalState state, SignalSeverity severity) {
            return new SignalOverride(
                state, severity, "fact-" + kind.name().toLowerCase(), sha("override:" + kind + ":" + state));
        }
    }

    record FixedPort(JourneySource source, Mono<EvidenceReadResult> result) implements ReleaseEvidencePort {
        @Override
        public Mono<EvidenceReadResult> read(EvidenceQuery query) {
            return result;
        }
    }

    static final class FakeReviewVerifier implements ReleaseGateReviewVerifier {
        @Override
        public Mono<VerifiedDecisionReview> verify(
            ReleaseGateDecision decision,
            DecisionReviewClaim claim
        ) {
            String key = ReleaseHashing.reviewKey(claim);
            VerifiedDecisionReview draft = new VerifiedDecisionReview(
                claim, "release-review-verifier", claim.reviewedAt().plusSeconds(1), ZERO_SHA256, key);
            return Mono.just(new VerifiedDecisionReview(
                claim, draft.verifierId(), draft.verifiedAt(), HASHING.reviewHash(draft), key));
        }
    }

    static final class FakeExceptionVerifier implements ReleaseExceptionVerifier {
        @Override
        public Mono<VerifiedReleaseException> verify(
            ReleaseEvidenceSnapshot snapshot,
            ReleaseGateDecision originalDecision,
            ReleaseExceptionClaim claim
        ) {
            String key = ReleaseHashing.exceptionKey(claim.request());
            VerifiedReleaseException draft = new VerifiedReleaseException(
                claim, ExceptionDisposition.CONDITIONALLY_AUTHORIZED, "release-exception-verifier",
                claim.request().validFrom().plusSeconds(1), ZERO_SHA256, key);
            return Mono.just(new VerifiedReleaseException(
                claim, draft.disposition(), draft.verifierId(), draft.verifiedAt(),
                HASHING.exceptionVerificationHash(draft), key));
        }
    }

    static final class InMemoryRepository implements ReleaseGateRepository {
        final Map<String, Object> values = new LinkedHashMap<>();

        @Override
        public Mono<ReleaseGateAssessment> appendAssessment(ReleaseGateAssessment value) {
            return append(value.snapshot().idempotencyKey(), value);
        }

        @Override
        public Mono<VerifiedDecisionReview> appendReview(VerifiedDecisionReview value) {
            return append(value.idempotencyKey(), value);
        }

        @Override
        public Mono<VerifiedReleaseException> appendException(VerifiedReleaseException value) {
            return append(value.idempotencyKey(), value);
        }

        @SuppressWarnings("unchecked")
        private <T> Mono<T> append(String key, T value) {
            Object existing = values.putIfAbsent(key, value);
            if (existing != null && !existing.equals(value)) {
                return Mono.error(new ReleaseGateException(
                    ReleaseFailureCode.IDEMPOTENCY_CONFLICT, "different replay"));
            }
            return Mono.just((T) (existing == null ? value : existing));
        }
    }
}
