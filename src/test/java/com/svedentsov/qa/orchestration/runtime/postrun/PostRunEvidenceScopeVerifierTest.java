package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidence;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PostRunEvidenceScopeVerifierTest {

    private final PostRunEvidenceScopeVerifier verifier = new PostRunEvidenceScopeVerifier();

    @Test
    void rejectsEveryMissingAuthoritativeInput() {
        Fixture fixture = fixture(details(), null);
        assertThat(verifier.verified(null, fixture.trajectory(), fixture.evidence(), fixture.request())).isFalse();
        assertThat(verifier.verified(fixture.review(), null, fixture.evidence(), fixture.request())).isFalse();
        assertThat(verifier.verified(fixture.review(), fixture.trajectory(), null, fixture.request())).isFalse();
    }

    @Test
    void verifiesNestedRuntimeStartWithExactScopeAndOptionalRequest() {
        Map<String, Object> nested = Map.of("wrapper", List.of(Map.of("scope", details())));
        Fixture fixture = fixture(nested, null);

        assertThat(verifier.verified(
                fixture.review(), fixture.trajectory(), fixture.evidence(), fixture.request())).isTrue();
        assertThat(verifier.verified(
                fixture.review(), fixture.trajectory(), fixture.evidence(), null)).isTrue();

        Map<String, Object> modeOnly = new LinkedHashMap<>(details());
        modeOnly.remove("tenantId");
        modeOnly.remove("projectId");
        modeOnly.remove("workspaceId");
        Fixture optionalCoordinates = fixture(modeOnly, null);
        optionalCoordinates.review().setTenantId(null);
        optionalCoordinates.review().setProjectId(" ");
        optionalCoordinates.review().setWorkspaceId(null);
        PostRunReviewRequest blankCoordinates = request(
                optionalCoordinates.review(), " ", null, " ", optionalCoordinates.review().getSessionId());
        assertThat(verifier.verified(optionalCoordinates.review(), optionalCoordinates.trajectory(),
                optionalCoordinates.evidence(), blankCoordinates)).isTrue();
    }

    @Test
    void rejectsEachPersistedReviewCoordinateMismatchIndependently() {
        for (int coordinate = 0; coordinate < 6; coordinate++) {
            Fixture fixture = fixture(details(), null);
            switch (coordinate) {
                case 0 -> fixture.review().setTenantId("wrong");
                case 1 -> fixture.review().setProjectId("wrong");
                case 2 -> fixture.review().setWorkspaceId("wrong");
                case 3 -> fixture.review().setSessionId("wrong");
                case 4 -> fixture.review().setRuntimeModeId("wrong");
                case 5 -> fixture.review().setRuntimeModeFingerprint("wrong");
                default -> throw new IllegalStateException();
            }
            assertThat(verifier.verified(
                    fixture.review(), fixture.trajectory(), fixture.evidence(), fixture.request())).isFalse();
        }
    }

    @Test
    void rejectsEachRuntimeStartAndRequestMismatchIndependently() {
        String[] keys = {
                "tenantId", "projectId", "workspaceId", "sessionId", "runtimeModeId", "runtimeModeFingerprint"
        };
        for (String key : keys) {
            Map<String, Object> changed = new LinkedHashMap<>(details());
            changed.put(key, "wrong");
            Fixture fixture = fixture(changed, null);
            assertThat(verifier.verified(
                    fixture.review(), fixture.trajectory(), fixture.evidence(), fixture.request())).isFalse();
        }

        for (int coordinate = 0; coordinate < 4; coordinate++) {
            Fixture fixture = fixture(details(), null);
            PostRunReviewRequest changed = switch (coordinate) {
                case 0 -> request(fixture.review(), "wrong", "project-a", "workspace-a",
                        fixture.review().getSessionId());
                case 1 -> request(fixture.review(), "tenant-a", "wrong", "workspace-a",
                        fixture.review().getSessionId());
                case 2 -> request(fixture.review(), "tenant-a", "project-a", "wrong",
                        fixture.review().getSessionId());
                case 3 -> request(fixture.review(), "tenant-a", "project-a", "workspace-a", "wrong");
                default -> throw new IllegalStateException();
            };
            assertThat(verifier.verified(
                    fixture.review(), fixture.trajectory(), fixture.evidence(), changed)).isFalse();
        }
    }

    @Test
    void rejectsEvidenceModeMismatchAndMissingOrForeignTraceSession() {
        Fixture fixture = fixture(details(), null);
        PostRunEvidencePackage wrongMode = evidence(fixture.review(), "wrong", "mode-fp");
        PostRunEvidencePackage wrongFingerprint = evidence(fixture.review(), "TMS_WORKER", "wrong");
        assertThat(verifier.verified(
                fixture.review(), fixture.trajectory(), wrongMode, fixture.request())).isFalse();
        assertThat(verifier.verified(
                fixture.review(), fixture.trajectory(), wrongFingerprint, fixture.request())).isFalse();

        Map<String, Object> noTraceSession = new LinkedHashMap<>(details());
        noTraceSession.remove("sessionId");
        Fixture noSession = fixture(noTraceSession, null);
        assertThat(verifier.verified(
                noSession.review(), noSession.trajectory(), noSession.evidence(), noSession.request())).isTrue();

        Fixture noTrustedSession = fixture(details(), null, true);
        assertThat(verifier.verified(noTrustedSession.review(), noTrustedSession.trajectory(),
                noTrustedSession.evidence(), noTrustedSession.request())).isFalse();
    }

    @Test
    void skipsNonStartAndMalformedEventsThenReadsModeAliases() {
        Map<String, Object> aliased = new LinkedHashMap<>(details());
        aliased.remove("runtimeModeId");
        aliased.remove("runtimeModeFingerprint");
        aliased.put("modeId", "TMS_WORKER");
        aliased.put("modeFingerprint", "mode-fp");
        List<Map<String, Object>> prefix = List.of(
                Map.of(),
                Map.of("event", "other", "details", details()),
                Map.of("event", "agent_runtime_started", "details", "not-a-map")
        );
        Fixture fixture = fixture(aliased, prefix);

        assertThat(verifier.verified(
                fixture.review(), fixture.trajectory(), fixture.evidence(), fixture.request())).isTrue();
    }

    private Fixture fixture(Map<String, Object> details, List<Map<String, Object>> prefix) {
        return fixture(details, prefix, false);
    }

    private Fixture fixture(
            Map<String, Object> details,
            List<Map<String, Object>> prefix,
            boolean missingTrustedSession
    ) {
        PostRunReviewRecord review = new PostRunReviewRecord();
        review.setId(UUID.randomUUID());
        review.setTrajectoryId(UUID.randomUUID());
        review.setTenantId("tenant-a");
        review.setProjectId("project-a");
        review.setWorkspaceId("workspace-a");
        UUID sessionId = UUID.randomUUID();
        review.setSessionId(sessionId.toString());
        review.setRuntimeModeId("TMS_WORKER");
        review.setRuntimeModeFingerprint("mode-fp");

        List<Map<String, Object>> trace = new ArrayList<>();
        if (prefix != null) {
            trace.addAll(prefix);
        }
        trace.add(Map.of("event", "agent_runtime_started", "details",
                bindSession(details, sessionId.toString())));
        CompletedRunEvidence trajectory = new CompletedRunEvidence(
                review.getTrajectoryId(), null, missingTrustedSession ? null : sessionId,
                "AGENT", "COMPLETED", trace.size(), "done", false, null, null,
                Instant.parse("2026-07-01T00:00:00Z"), trace,
                "REAL", "VERIFIED", "a".repeat(64), false, true, null, null, Map.of());
        PostRunEvidencePackage evidence = evidence(review, "TMS_WORKER", "mode-fp");
        return new Fixture(review, trajectory, evidence,
                request(review, "tenant-a", "project-a", "workspace-a", review.getSessionId()));
    }

    private Map<String, Object> details() {
        return Map.of(
                "tenantId", "tenant-a",
                "projectId", "project-a",
                "workspaceId", "workspace-a",
                "sessionId", "placeholder",
                "runtimeModeId", "TMS_WORKER",
                "runtimeModeFingerprint", "mode-fp"
        );
    }

    private Map<String, Object> bindSession(Map<String, Object> source, String sessionId) {
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, value) -> result.put(key,
                "sessionId".equals(key) && "placeholder".equals(value)
                        ? sessionId
                        : bindNested(value, sessionId)));
        return result;
    }

    private Object bindNested(Object value, String sessionId) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> nested = new LinkedHashMap<>();
            map.forEach((key, item) -> nested.put(String.valueOf(key),
                    "sessionId".equals(String.valueOf(key)) && "placeholder".equals(item)
                            ? sessionId
                            : bindNested(item, sessionId)));
            return nested;
        }
        if (value instanceof Iterable<?> iterable) {
            List<Object> nested = new ArrayList<>();
            iterable.forEach(item -> nested.add(bindNested(item, sessionId)));
            return nested;
        }
        return value;
    }

    private PostRunReviewRequest request(
            PostRunReviewRecord review,
            String tenant,
            String project,
            String workspace,
            String session
    ) {
        return new PostRunReviewRequest(
                review.getTrajectoryId(), null, tenant, project, workspace, session,
                review.getRuntimeModeId(), review.getRuntimeModeFingerprint(), "runtime", false);
    }

    private PostRunEvidencePackage evidence(PostRunReviewRecord review, String mode, String fingerprint) {
        return new PostRunEvidencePackage(
                review.getTrajectoryId(), null, "runtime", "COMPLETED", false, "done", 1,
                "AGENT", mode, fingerprint, List.of("event"), List.of(), List.of(), Map.of(),
                PostRunEvidenceProvenance.REAL);
    }

    private record Fixture(
            PostRunReviewRecord review,
            CompletedRunEvidence trajectory,
            PostRunEvidencePackage evidence,
            PostRunReviewRequest request
    ) {
    }
}
