package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .EvaluatorSelection;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .StrictnessCode;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushEvaluatorSelectionResolverTest {

    @Test
    void keepsExplicitEvaluatorOrderFromTheProfile() {
        ConfigurableProfileForm form = form(List.of(
                selection("CHECK_B", "version-b"),
                selection("CHECK_A", "version-a")
        ));

        var resolution = PushEvaluatorSelectionResolver.resolve(form);

        assertThat(resolution.mode()).isEqualTo(
                PushEvaluatorSelectionResolver.ResolutionMode.EXPLICIT
        );
        assertThat(resolution.ruleCodes()).containsExactly(
                "CHECK_B",
                "CHECK_A"
        );
        assertThat(resolution.strictnessByRule()).containsOnly(
                org.assertj.core.data.MapEntry.entry(
                        "CHECK_B",
                        StrictnessCode.REVIEW
                ),
                org.assertj.core.data.MapEntry.entry(
                        "CHECK_A",
                        StrictnessCode.REVIEW
                )
        );
    }

    @Test
    void doesNotInferAnyEvaluatorWhenTheProfileSelectionIsEmpty() {
        var resolution = PushEvaluatorSelectionResolver.resolve(
                form(List.of())
        );

        assertThat(resolution.ruleCodes()).isEmpty();
        assertThat(resolution.strictnessByRule()).isEmpty();
    }

    @Test
    void omitsDisabledEvaluatorFromDispatchWithoutMutatingItsSelection() {
        EvaluatorSelection enabled = selection("CHECK_A", "version-a");
        EvaluatorSelection disabled = new EvaluatorSelection(
                "CHECK_B",
                UUID.nameUUIDFromBytes(
                        "version-b".getBytes(StandardCharsets.UTF_8)
                ),
                Map.of(),
                Map.of(),
                false
        );
        ConfigurableProfileForm form = form(List.of(enabled, disabled));

        var resolution = PushEvaluatorSelectionResolver.resolve(form);

        assertThat(resolution.ruleCodes()).containsExactly("CHECK_A");
        assertThat(resolution.strictnessByRule()).containsOnlyKeys("CHECK_A");
        assertThat(form.evaluatorBindings()).containsExactly(enabled, disabled);
    }

    private static ConfigurableProfileForm form(
            List<EvaluatorSelection> selections
    ) {
        ConfigurableProfileForm source = PushProfileCatalogContracts
                .recommendedPreset();
        return new ConfigurableProfileForm(
                source.schemaVersion(),
                source.name(),
                source.description(),
                source.preset(),
                selections
        );
    }

    private static EvaluatorSelection selection(
            String code,
            String versionSeed
    ) {
        return new EvaluatorSelection(
                code,
                UUID.nameUUIDFromBytes(
                        versionSeed.getBytes(StandardCharsets.UTF_8)
                ),
                Map.of(),
                Map.of(),
                true
        );
    }
}
