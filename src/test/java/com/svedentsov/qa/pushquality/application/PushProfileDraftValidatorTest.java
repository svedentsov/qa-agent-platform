package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .EvaluatorSelection;
import com.svedentsov.qa.pushquality.domain.PushProfileDraftContracts
        .IssueSeverity;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushProfileDraftValidatorTest {

    private final PushProfileDraftValidator validator =
            new PushProfileDraftValidator(
                    new ObjectMapper().findAndRegisterModules()
            );

    @Test
    void selectedEvaluatorVersionIsValidAndFingerprintIsCanonicalSha256() {
        ConfigurableProfileForm form = withBindings(List.of(
                new EvaluatorSelection(
                        "LANGUAGE_RELATION_EVALUATE",
                        id("language-version"),
                        Map.of(),
                        Map.of(),
                        true
                )
        ));

        assertThat(validator.validate(form)).isEmpty();
        assertThat(validator.fingerprint(form))
                .matches("[0-9a-f]{64}")
                .isEqualTo(validator.fingerprint(form));
    }

    @Test
    void reportsAnEmptyEvaluatorSelectionInClearRussian() {
        assertThat(validator.validate(withBindings(List.of())))
                .singleElement()
                .satisfies(issue -> {
                    assertThat(issue.severity())
                            .isEqualTo(IssueSeverity.ERROR);
                    assertThat(issue.code()).isEqualTo(
                            "PROFILE_EVALUATORS_REQUIRED"
                    );
                    assertThat(issue.fieldPath()).isEqualTo(
                            "evaluatorBindings"
                    );
                    assertThat(issue.message()).containsPattern(
                            "[А-Яа-яЁё]"
                    );
                    assertThat(issue.correction()).containsPattern(
                            "[А-Яа-яЁё]"
                    );
                });
    }

    @Test
    void exactEvaluatorVersionParticipatesInTheProfileFingerprint() {
        ConfigurableProfileForm first = withBindings(List.of(
                new EvaluatorSelection(
                        "CUSTOM_CHECK", id("version-one"),
                        Map.of(), Map.of(), true
                )
        ));
        ConfigurableProfileForm second = withBindings(List.of(
                new EvaluatorSelection(
                        "CUSTOM_CHECK", id("version-two"),
                        Map.of(), Map.of(), true
                )
        ));

        assertThat(validator.fingerprint(first))
                .isNotEqualTo(validator.fingerprint(second));
    }

    private static ConfigurableProfileForm withBindings(
            List<EvaluatorSelection> bindings
    ) {
        ConfigurableProfileForm source = PushProfileCatalogContracts
                .recommendedPreset();
        return new ConfigurableProfileForm(
                source.schemaVersion(),
                source.name(),
                source.description(),
                source.preset(),
                bindings
        );
    }

    private static UUID id(String seed) {
        return UUID.nameUUIDFromBytes(
                seed.getBytes(StandardCharsets.UTF_8)
        );
    }
}
