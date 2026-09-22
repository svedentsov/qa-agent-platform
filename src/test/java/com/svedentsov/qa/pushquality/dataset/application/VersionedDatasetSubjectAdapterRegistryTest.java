package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.FieldKind;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.InputField;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.VersionedSubjectSchema;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.reference;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class VersionedDatasetSubjectAdapterRegistryTest {

    @Test
    void resolvesPushAndSecondTypedFixtureWithoutAnyGenericJsonFallback() {
        VersionedDatasetSubjectAdapter push = new PushMessageEvaluatorDatasetSubjectAdapter();
        VersionedDatasetSubjectAdapter fixture = () -> fixtureSchema();
        VersionedDatasetSubjectAdapterRegistry registry =
            new VersionedDatasetSubjectAdapterRegistry(List.of(push, fixture));

        assertThat(registry.require(
            PushMessageEvaluatorDatasetSubjectAdapter.SUBJECT_TYPE,
            PushMessageEvaluatorDatasetSubjectAdapter.ADAPTER_VERSION
        )).isEqualTo(push.subjectSchema());
        assertThat(registry.require("FIXTURE_AGENT_EVALUATOR", 1))
            .isEqualTo(fixtureSchema());
        assertThatIllegalArgumentException().isThrownBy(() -> registry.require(
            "FIXTURE_AGENT_EVALUATOR", 2
        )).withMessage("PUSH_DATASET_SUBJECT_SCHEMA_UNSUPPORTED");
    }

    @Test
    void rejectsDuplicateAdapterVersionsInsteadOfSelectingAnImplicitFallback() {
        VersionedDatasetSubjectAdapter adapter = () -> fixtureSchema();

        assertThatIllegalStateException().isThrownBy(() ->
            new VersionedDatasetSubjectAdapterRegistry(List.of(adapter, adapter))
        ).withMessage("PUSH_DATASET_SUBJECT_ADAPTER_DUPLICATE");
    }

    private static VersionedSubjectSchema fixtureSchema() {
        return new VersionedSubjectSchema(
            "FIXTURE_AGENT_EVALUATOR",
            1,
            reference("fixture-agent-input", 1),
            reference("fixture-agent-expected-output", 1),
            reference("fixture-agent-oracle", 1),
            reference("fixture-agent-metrics", 1),
            List.of(
                new InputField("requestSummary", FieldKind.TEXT, true, 4_096),
                new InputField("acceptanceRule", FieldKind.TEXTAREA, true, 8_192)
            )
        );
    }
}
