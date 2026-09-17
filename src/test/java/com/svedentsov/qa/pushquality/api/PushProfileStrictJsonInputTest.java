package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.api.PushProfileDraftController
        .CreateRecommendedDraftRequest;
import com.svedentsov.qa.pushquality.api.PushProfileDraftController
        .UpdateDraftRequest;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ConfigurablePresetCode;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .EvaluatorSelection;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushProfileStrictJsonInputTest {

    private final ObjectMapper mapper = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build()
            .findAndRegisterModules();

    @Test
    void everyProfileCommandRejectsUnknownJsonProperties() {
        ConfigurableProfileForm source = PushProfileCatalogContracts
                .recommendedPreset();
        var form = new ConfigurableProfileForm(
                source.schemaVersion(), source.name(), source.description(),
                source.preset(),
                List.of(new EvaluatorSelection(
                "LANGUAGE_RELATION_EVALUATE",
                java.util.UUID.fromString(
                        "10000000-0000-0000-0000-000000000001"
                ),
                Map.of(),
                Map.of(),
                true
        )));
        List<StrictCandidate> candidates = List.of(
                candidate(new CreateRecommendedDraftRequest(
                        ConfigurablePresetCode.RECOMMENDED
                )),
                candidate(new UpdateDraftRequest(form)),
                candidate(new PushProfileLifecycleController
                        .RetireProfileRequest("REPLACED")),
                candidate(form),
                candidate(form.evaluatorBindings().getFirst())
        );

        for (StrictCandidate candidate : candidates) {
            ObjectNode json = mapper.valueToTree(candidate.value());
            json.put("unsupportedSafetyOverride", "must-not-be-accepted");

            assertThatThrownBy(() -> mapper.treeToValue(
                    json,
                    candidate.type()
            )).as(candidate.type().getSimpleName())
                    .hasMessageContaining("unsupportedSafetyOverride")
                    .hasMessageNotContaining("must-not-be-accepted");
        }

        ObjectNode removedField = mapper.valueToTree(form);
        removedField.putObject("allowances");
        assertThatThrownBy(() -> mapper.treeToValue(
                removedField,
                ConfigurableProfileForm.class
        )).hasMessageContaining("allowances");
    }

    private static StrictCandidate candidate(Object value) {
        return new StrictCandidate(value, value.getClass());
    }

    private record StrictCandidate(Object value, Class<?> type) {
    }
}
