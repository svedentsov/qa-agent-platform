package com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.testdata.TestDataContracts.*;
import static org.assertj.core.api.Assertions.assertThat;

class TestDataJourneyContractsTest {

    @Test
    void publicServiceBoundaryContainsOnlyFiveLifecycleOperations() {
        Set<String> methods = Arrays.stream(TestDataJourneyService.class.getDeclaredMethods())
            .filter(method -> Modifier.isPublic(method.getModifiers()))
            .map(method -> method.getName())
            .collect(Collectors.toSet());

        assertThat(methods).containsExactlyInAnyOrder("prepare", "provision", "issue", "cleanup", "assess");
    }

    @Test
    void commandsCannotSupplySuccessApprovalOrRawDatasetRows() {
        Set<String> planFields = Arrays.stream(PreparePlanCommand.class.getRecordComponents())
            .map(component -> component.getName().toLowerCase(java.util.Locale.ROOT))
            .collect(Collectors.toSet());
        Set<String> provisionFields = Arrays.stream(ProvisionCommand.class.getRecordComponents())
            .map(component -> component.getName().toLowerCase(java.util.Locale.ROOT))
            .collect(Collectors.toSet());
        Set<String> materializationFields = Arrays.stream(MaterializationClaim.class.getRecordComponents())
            .map(component -> component.getName().toLowerCase(java.util.Locale.ROOT))
            .collect(Collectors.toSet());

        assertThat(planFields).doesNotContain("approved", "success", "dataset", "rows", "payload", "sql");
        assertThat(provisionFields).doesNotContain("approved", "success", "validationstatus");
        assertThat(materializationFields)
            .contains("contenthash", "manifesthash", "quarantinehandlehash")
            .doesNotContain("data", "records", "payload", "rawdata", "sql");
    }

    @Test
    void everyExternalEffectHasASeparateVerifierBoundary() {
        assertThat(TestDataJourneyService.class.getConstructors()).singleElement()
            .satisfies(constructor -> assertThat(Arrays.asList(constructor.getParameterTypes()))
                .contains(
                    TestDataEvidenceVerifier.class,
                    TestDataMaterializer.class,
                    TestDataValidator.class,
                    TestDataStorage.class,
                    TestDataBinder.class,
                    TestDataJourneyRepository.class));
    }
}
