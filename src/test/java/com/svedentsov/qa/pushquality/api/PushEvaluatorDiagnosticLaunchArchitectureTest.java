package com.svedentsov.qa.pushquality.api;

import com.svedentsov.qa.pushquality.application.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-architecture")
class PushEvaluatorDiagnosticLaunchArchitectureTest {
    @Test void requestDoesNotAcceptTrustedExecutionStateOrProtectedLabels() {
        assertThat(Arrays.stream(PushEvaluatorTestRunService.Selection.class.getRecordComponents()).map(value -> value.getName()))
            .containsExactly("datasetId", "revisionId", "itemIds", "referenceVersions", "referenceEntries");
        assertThat(PushEvaluatorMappingSourceReader.MAX_ITEMS).isEqualTo(10);
        assertThat(PushEvaluatorMappingSourceReader.MAX_TEST_ITEMS).isEqualTo(20);
    }

    @Test void preparationCannotAcquireAProfilePublisherControlOracleOrProviderDispatchPort() {
        for (var type : List.of(PushEvaluatorTestRunService.class, PushEvaluatorSavedVersionMaterialFactory.class,
            PushEvaluatorTestDependencyResolver.class)) {
            assertThat(Arrays.stream(type.getDeclaredFields()).map(field -> field.getType().getSimpleName()))
                .doesNotContain("PushEvaluatorProfilePublicationPort", "PushDatasetTestRunPort", "PushDatasetPort",
                    "PushEvaluatorQualityComparisonPort", "PushSemanticAgentInvoker", "PushSemanticLlmExchangePort",
                    "PushEvaluationApplicationService", "PushArtifactStorePort");
        }
    }

    @Test void durablePortRequiresFullSelfValidatingDependenciesNotOnlyAnOpaqueCallerHash() {
        assertThat(Arrays.stream(PushEvaluatorTestRunPort.Create.class.getRecordComponents()).map(field -> field.getName()))
            .contains("dependencies").doesNotContain("dependencyFingerprint", "approvalId", "profileId", "oracle", "inputJson");
        assertThat(Arrays.stream(PushEvaluatorTestDependencies.class.getRecordComponents()).map(field -> field.getName()))
            .contains("inference", "transport", "capability", "references", "runtimeContracts", "materialFingerprint", "fingerprint")
            .doesNotContain("rawInstruction", "profileId", "oracle", "inputJson", "endpoint", "credentials");
    }
}
