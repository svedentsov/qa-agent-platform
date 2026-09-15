package com.svedentsov.qa.pushquality.evaluatorquality.application;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PushGoldenReleaseContractTest {
    @Test
    void retiredManifestWriteContractIsAbsent() {
        assertThat(Arrays.stream(PushGoldenDatasetReleasePort.ReleaseContext.class.getRecordComponents())
            .map(java.lang.reflect.RecordComponent::getName).toList())
            .doesNotContain("qaLeadVerdict", "qaLeadRationale", "decidedAt", "controlEvidenceId", "controlRevisionId",
                "decisionExecutionReceiptId", "controlEvidenceHash", "replayComparisonId", "replayProductionRevisionId",
                "replayComparisonType", "replayRecommendation", "replayContentHash", "replayMetricSnapshotHash", "replayEvidenceHash");
        for (Class<?> type : List.of(PushGoldenDatasetReleaseService.class,
            PushGoldenDatasetReleasePort.class,
            com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenDatasetReleaseRepository.class)) {
            assertThat(Arrays.stream(type.getDeclaredMethods()).map(java.lang.reflect.Method::getName).toList())
                .doesNotContain("publishManifest", "findManifest", "listPublishedEntries", "insertManifest", "insertManifestEntry",
                    "decide", "decideAi", "recordIndependentControl", "recordAiControlEvidence", "findAiControlEvidence", "findReplayEvidence",
                    "hasControlIsolation");
        }
        assertThat(Arrays.stream(PushGoldenDatasetReleasePort.class.getDeclaredClasses()).map(Class::getSimpleName).toList())
            .doesNotContain("GoldenManifest", "PublishManifest", "ManifestEntry", "ReplayEvidence", "AiControlEvidence",
                "RecordAiControlEvidence", "DecideRelease", "ReleaseDecision");
    }

    @Test
    void retiredReadersAndImplicitHumanCommandOverloadsAreAbsent() {
        var methods = Arrays.stream(PushGoldenDatasetReleaseService.class.getDeclaredMethods())
            .filter(method -> java.lang.reflect.Modifier.isPublic(method.getModifiers())).toList();
        assertThat(methods).noneMatch(method -> List.of("view", "viewManifest").contains(method.getName()));
        assertThat(methods.stream().filter(method -> method.getName().equals("materialize")).toList())
            .singleElement().satisfies(method -> assertThat(method.getParameterCount()).isEqualTo(6));
        assertThat(methods).noneMatch(method -> method.getName().equals("decide"));
    }

    @Test
    void releaseRecordsRequireTheirCompleteCanonicalContract() {
        for (Class<?> type : List.of(
            PushGoldenDatasetReleasePort.MaterializeRelease.class,
            PushGoldenDatasetReleasePort.ReleaseCandidate.class
        )) {
            assertThat(type.isRecord()).as(type.getSimpleName()).isTrue();
            assertThat(type.getDeclaredConstructors()).as(type.getSimpleName()).hasSize(1);
            assertThat(type.getDeclaredConstructors()[0].getParameterTypes())
                .as("No implicit authority or progress defaults in %s", type.getSimpleName())
                .containsExactly(Arrays.stream(type.getRecordComponents())
                    .map(java.lang.reflect.RecordComponent::getType).toArray(Class<?>[]::new));
        }
    }
}
