package com.svedentsov.qa.orchestration.runtime.learning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryIntegrity;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentLearningEvaluationInputGateBoundaryTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private AgentRuntimeTrajectoryService trajectoryService;
    private AgentLearningEvaluationInputGate gate;

    @BeforeEach
    void setUp() {
        trajectoryService = mock(AgentRuntimeTrajectoryService.class);
        gate = new AgentLearningEvaluationInputGate(
                trajectoryService,
                mock(AgentLearningTrustedEvaluationReceiptGate.class),
                mapper
        );
    }

    @Test
    void emptyEvaluationCarriesBindingFindingsTrainingReferencesAndUnverifiedArtifactState() {
        AgentLearningCandidate candidate = candidate();
        AgentLearningEvaluationIntegrity.FrozenCandidate frozen = new AgentLearningEvaluationIntegrity.FrozenCandidate(
                "candidate:v1", "{}", "a".repeat(64), "{}", "b".repeat(64), "UNVERIFIED", false);
        AgentLearningEvidencePackageGate.Binding binding = new AgentLearningEvidencePackageGate.Binding(
                null, List.of("existing-hard"), List.of("existing-soft"));

        AgentLearningEvaluationInputGate.Comparison comparison = gate.evaluate(
                candidate, null, List.of("selection-ref", "selection-ref", " "), frozen,
                "baseline:v1", 2, 0.03d, binding, Map.of());

        assertThat(comparison.sampleSize()).isZero();
        assertThat(comparison.scoreBefore()).isZero();
        assertThat(comparison.scoreAfter()).isZero();
        assertThat(comparison.dataSufficient()).isFalse();
        assertThat(comparison.confidenceConditionMet()).isFalse();
        assertThat(comparison.hardFailures()).containsExactly("existing-hard");
        assertThat(comparison.softFindings())
                .contains("existing-soft", "candidate_artifact_not_verified", "evaluation_set_too_small:0");
        assertThat(comparison.trainingReferences()).contains("selection-ref");
        assertThat(comparison.datasetId()).isEmpty();

        AgentLearningEvaluationInputGate.Comparison normalized = new AgentLearningEvaluationInputGate.Comparison(
                null, null, null, null, null, null, null, null, null,
                null, null, 0, 0, 0, 0, 0, false, false, null, null);
        assertThat(normalized.datasetId()).isEmpty();
        assertThat(normalized.exampleSnapshots()).isEmpty();
        assertThat(normalized.hardFailures()).isEmpty();
    }

    @Test
    void evidenceAndTrainingReferenceHelpersCoverNullSummaryTraceFallbackAndAllReferenceKinds() {
        AgentRuntimeTrajectory trajectory = trajectory();
        when(trajectoryService.parseEvalSummary(trajectory)).thenReturn(null);
        when(trajectoryService.parseTrace(trajectory)).thenReturn(List.of(
                Map.of("details", Map.of("runtimeModeId", "TMS_WORKER")),
                Map.of("runtimeModeFingerprint", "mode-fp")));

        Object evidence = invoke("evidence", new Class<?>[]{AgentRuntimeTrajectory.class}, trajectory);
        assertThat((Map<?, ?>) accessor(evidence, "evalSummary")).isEmpty();
        assertThat(accessor(evidence, "runtimeModeId")).isEqualTo("TMS_WORKER");
        assertThat(accessor(evidence, "runtimeModeFingerprint")).isEqualTo("mode-fp");

        when(trajectoryService.parseEvalSummary(trajectory)).thenReturn(Map.of(
                "runtimeModeId", "AGENT", "runtimeModeFingerprint", "summary-fp"));
        when(trajectoryService.parseTrace(trajectory)).thenReturn(null);
        evidence = invoke("evidence", new Class<?>[]{AgentRuntimeTrajectory.class}, trajectory);
        assertThat(accessor(evidence, "runtimeModeId")).isEqualTo("AGENT");
        assertThat(accessor(evidence, "runtimeModeFingerprint")).isEqualTo("summary-fp");

        AgentLearningCandidate candidate = candidate();
        List<String> references = invoke("trainingReferences",
                new Class<?>[]{AgentLearningCandidate.class}, candidate);
        assertThat(references).contains(
                candidate.getSourceTrajectoryId().toString(),
                "trajectory:" + candidate.getSourceTrajectoryId(),
                candidate.getEvidencePackageId().toString(),
                "evidence-package:" + candidate.getEvidencePackageId(),
                candidate.getEvidencePackageHash());
        assertThat(references).anyMatch(value -> value.startsWith("evidence-item:"));

        candidate.setSourceTrajectoryId(null);
        candidate.setEvidencePackageId(null);
        candidate.setEvidencePackageHash(" ");
        candidate.setEvidenceItemIdsJson("[]");
        assertThat(this.<List<String>>invoke("trainingReferences",
                new Class<?>[]{AgentLearningCandidate.class}, candidate)).isEmpty();
        assertThat(this.<Set<String>>invoke("normalizedKeys", new Class<?>[]{List.class}, (Object) null)).isEmpty();
        assertThat(this.<Set<String>>invoke("normalizedKeys", new Class<?>[]{List.class},
                List.of(" Value ", "value", " "))).containsExactly("value");
    }

    @Test
    void leakagePoisonScopeAndCoordinateHelpersCoverDirectHashProvenanceIntegrityAndFallbacks() {
        AgentLearningCandidate candidate = candidate();
        AgentRuntimeTrajectory trajectory = trajectory();
        candidate.setSourceTrajectoryId(trajectory.getId());
        assertThat(leaks(candidate, trajectory, "source", "hash", Set.of())).isTrue();

        candidate.setSourceTrajectoryId(UUID.randomUUID());
        assertThat(leaks(candidate, trajectory, "source", "hash", Set.of("source"))).isTrue();
        assertThat(leaks(candidate, trajectory, "other", "hash",
                Set.of(trajectory.getId().toString().toLowerCase()))).isTrue();
        assertThat(leaks(candidate, trajectory, "other", "HASH", Set.of("hash"))).isTrue();
        assertThat(leaks(candidate, trajectory, "other", "", Set.of())).isFalse();

        trajectory.setIntegrityStatus("UNVERIFIED");
        assertThat(poisoned(trajectory, Map.of())).isTrue();
        trajectory.setIntegrityStatus("VERIFIED");
        trajectory.setExecutionProvenance("REAL");
        trajectory.setIntegrityHash(AgentRuntimeTrajectoryIntegrity.hash(trajectory, mapper));
        assertThat(poisoned(trajectory, Map.of())).isFalse();
        trajectory.setExecutionProvenance("UNKNOWN");
        trajectory.setIntegrityHash(AgentRuntimeTrajectoryIntegrity.hash(trajectory, mapper));
        assertThat(poisoned(trajectory, Map.of())).isTrue();
        trajectory.setExecutionProvenance("REAL");
        trajectory.setIntegrityHash(AgentRuntimeTrajectoryIntegrity.hash(trajectory, mapper));
        assertThat(poisoned(trajectory, Map.of("poisoned", true))).isTrue();
        assertThat(poisoned(trajectory, Map.of("dataQuality", "POISONED"))).isTrue();
        trajectory.setIntegrityHash("bad");
        assertThat(poisoned(trajectory, Map.of())).isTrue();

        assertThat((String) invoke("runtimeModeFingerprint", new Class<?>[]{Map.class}, Map.of())).isEmpty();
        assertThat((String) invoke("runtimeModeFingerprint", new Class<?>[]{Map.class},
                Map.of("modeFingerprint", "fp"))).isEqualTo("fp");
        assertThat(bool("coordinateMatches", new Class<?>[]{Object.class, String.class}, null, "actual")).isTrue();
        assertThat(bool("coordinateMatches", new Class<?>[]{Object.class, String.class}, " ", "actual")).isTrue();
        assertThat(bool("coordinateMatches", new Class<?>[]{Object.class, String.class}, "Expected", " expected "))
                .isTrue();
        assertThat(bool("coordinateMatches", new Class<?>[]{Object.class, String.class}, "expected", "other"))
                .isFalse();
    }

    @Test
    void numberTextMathMarkerTruthAndDistinctHelpersCoverEveryScalarBoundary() {
        assertThat((Double) invoke("firstDouble", new Class<?>[]{Map.class, String[].class},
                null, new String[]{"a"})).isNull();
        assertThat((Double) invoke("firstDouble", new Class<?>[]{Map.class, String[].class},
                Map.of("a", 1), new String[]{"a"})).isEqualTo(1.0d);
        assertThat((Double) invoke("firstDouble", new Class<?>[]{Map.class, String[].class},
                Map.of("a", " 0.5 "), new String[]{"a"})).isEqualTo(0.5d);
        assertThat((Double) invoke("firstDouble", new Class<?>[]{Map.class, String[].class},
                Map.of("a", "bad"), new String[]{"a"})).isNull();

        assertThat((Integer) invoke("firstInteger", new Class<?>[]{Map.class, String[].class},
                Map.of("a", 2), new String[]{"a"})).isEqualTo(2);
        assertThat((Integer) invoke("firstInteger", new Class<?>[]{Map.class, String[].class},
                Map.of("a", 2.5), new String[]{"a"})).isNull();
        assertThat((Integer) invoke("firstInteger", new Class<?>[]{Map.class, String[].class},
                Map.of("a", " 3 "), new String[]{"a"})).isEqualTo(3);
        assertThat((Integer) invoke("firstInteger", new Class<?>[]{Map.class, String[].class},
                Map.of("a", "bad"), new String[]{"a"})).isNull();
        assertThat((Integer) invoke("firstInteger", new Class<?>[]{Map.class, String[].class},
                null, new String[]{"a"})).isNull();

        List<Map<String, Object>> trace = List.of(
                Map.of("a", " "),
                Map.of("details", Map.of("b", " nested ")));
        assertThat((String) invoke("firstText", new Class<?>[]{List.class, String[].class},
                trace, new String[]{"b"})).isEqualTo("nested");
        assertThat((String) invoke("firstText", new Class<?>[]{List.class, String[].class},
                List.of(Map.of()), new String[]{"x"})).isNull();
        assertThat((String) invoke("firstText", new Class<?>[]{Map.class, String[].class},
                null, new String[]{"x"})).isNull();
        assertThat((String) invoke("firstText", new Class<?>[]{Map.class, String[].class},
                Map.of("x", " value "), new String[]{"x"})).isEqualTo("value");

        for (Double invalid : new Double[]{null, Double.NaN, -0.1d, 1.1d}) {
            assertThat(bool("validScore", new Class<?>[]{Double.class}, invalid)).isFalse();
        }
        assertThat(bool("validScore", new Class<?>[]{Double.class}, 0.0d)).isTrue();
        assertThat(bool("validScore", new Class<?>[]{Double.class}, 1.0d)).isTrue();
        assertThat((Double) invoke("mean", new Class<?>[]{List.class}, (Object) null)).isZero();
        assertThat((Double) invoke("mean", new Class<?>[]{List.class}, List.of(1.0d, 3.0d))).isEqualTo(2.0d);
        assertThat((Double) invoke("standardError", new Class<?>[]{List.class, double.class},
                List.of(1.0d), 1.0d)).isZero();
        assertThat((Double) invoke("standardError", new Class<?>[]{List.class, double.class},
                List.of(1.0d, 3.0d), 2.0d)).isEqualTo(1.0d);
        assertThat((String) invoke("only", new Class<?>[]{Set.class}, (Object) null)).isEmpty();
        assertThat((String) invoke("only", new Class<?>[]{Set.class}, Set.of("one"))).isEqualTo("one");
        assertThat((String) invoke("only", new Class<?>[]{Set.class}, Set.of("one", "two"))).isEmpty();
        assertThat((String) invoke("firstNonBlank", new Class<?>[]{String[].class}, (Object) null)).isEmpty();
        assertThat((String) invoke("firstNonBlank", new Class<?>[]{String[].class},
                (Object) new String[]{null, " ", " value "})).isEqualTo("value");
        assertThat((String) invoke("marker", new Class<?>[]{String.class}, "a b/" )).isEqualTo("a_b_");
        assertThat((String) invoke("marker", new Class<?>[]{String.class}, "x".repeat(90))).hasSize(80);
        assertThat((String) invoke("normalize", new Class<?>[]{String.class}, " Value ")).isEqualTo("value");
        assertThat((String) invoke("text", new Class<?>[]{String.class}, (Object) null)).isEmpty();
        assertThat(bool("isBlank", new Class<?>[]{String.class}, (Object) null)).isTrue();
        assertThat(bool("isBlank", new Class<?>[]{String.class}, "x")).isFalse();
        assertThat(bool("truthy", new Class<?>[]{Object.class}, true)).isTrue();
        assertThat(bool("truthy", new Class<?>[]{Object.class}, " true ")).isTrue();
        assertThat(bool("truthy", new Class<?>[]{Object.class}, 1)).isFalse();

        List<String> target = new ArrayList<>();
        invoke("addDistinct", new Class<?>[]{List.class, String.class}, target, " ");
        invoke("addDistinct", new Class<?>[]{List.class, String.class}, target, "value");
        invoke("addDistinct", new Class<?>[]{List.class, String.class}, target, "value");
        assertThat(target).containsExactly("value");
    }

    private AgentLearningCandidate candidate() {
        AgentLearningCandidate candidate = new AgentLearningCandidate();
        candidate.setId(UUID.randomUUID());
        candidate.setSourceTrajectoryId(UUID.randomUUID());
        candidate.setEvidencePackageId(UUID.randomUUID());
        candidate.setEvidencePackageHash("a".repeat(64));
        UUID item = UUID.randomUUID();
        candidate.setEvidenceItemIdsJson("[\"" + item + "\"]");
        return candidate;
    }

    private AgentRuntimeTrajectory trajectory() {
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setId(UUID.randomUUID());
        trajectory.setSessionId(UUID.randomUUID());
        trajectory.setStatus("SUCCESS");
        trajectory.setExecutionProvenance("REAL");
        trajectory.setIntegrityStatus("VERIFIED");
        trajectory.setUserContentHash("b".repeat(64));
        trajectory.setIntegrityHash("c".repeat(64));
        return trajectory;
    }

    private boolean leaks(AgentLearningCandidate candidate, AgentRuntimeTrajectory trajectory,
                          String sourceRef, String contentHash, Set<String> keys) {
        return bool("leaksTrainingData",
                new Class<?>[]{AgentLearningCandidate.class, AgentRuntimeTrajectory.class,
                        String.class, String.class, Set.class},
                candidate, trajectory, sourceRef, contentHash, keys);
    }

    private boolean poisoned(AgentRuntimeTrajectory trajectory, Map<String, Object> eval) {
        return bool("poisoned", new Class<?>[]{AgentRuntimeTrajectory.class, Map.class}, trajectory, eval);
    }

    private boolean bool(String method, Class<?>[] types, Object... arguments) {
        return invoke(method, types, arguments);
    }

    private Object accessor(Object target, String name) {
        try {
            Method method = target.getClass().getDeclaredMethod(name);
            method.setAccessible(true);
            return method.invoke(target);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(String methodName, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = AgentLearningEvaluationInputGate.class.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return (T) method.invoke(gate, arguments);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
