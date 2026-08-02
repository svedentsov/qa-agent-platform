package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.svedentsov.qa.pushquality.api.PushProfileBuilderController
        .CreateDraftRequest;
import com.svedentsov.qa.pushquality.api.PushProfileBuilderController
        .UpdateDraftRequest;
import com.svedentsov.qa.pushquality.api.PushProfileCalibrationController
        .StartCheckRequest;
import com.svedentsov.qa.pushquality.api.PushProfileLifecycleController
        .RetireProfileRequest;
import com.svedentsov.qa.pushquality.api.PushProfilePromptController
        .UpdatePromptRequest;
import com.svedentsov.qa.pushquality.application.PushProfileBuilderCompiler;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .PresetCode;
import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .ProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .PreviewMode;
import com.svedentsov.qa.pushquality.domain.PushProfilePreviewContracts
        .PreviewRequest;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushProfileStrictJsonInputTest {

    private final ObjectMapper mapper = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build()
            .findAndRegisterModules();

    @Test
    void everyProfileBuilderCommandRejectsUnknownJsonProperties() {
        ProfileForm form = new PushProfileBuilderCompiler(mapper)
                .preset(PresetCode.RECOMMENDED);
        List<StrictCandidate> candidates = List.of(
                candidate(new CreateDraftRequest(
                        PresetCode.RECOMMENDED,
                        null
                )),
                candidate(new UpdateDraftRequest(form)),
                candidate(form),
                candidate(form.scope()),
                candidate(form.allowances()),
                candidate(form.decision()),
                candidate(new UpdatePromptRequest("Проверь {{title}}")),
                candidate(new StartCheckRequest(
                        SemanticTaskType.CLAIM_EXTRACT
                )),
                candidate(new RetireProfileRequest("REPLACED")),
                candidate(new PreviewRequest(
                        PreviewMode.SYNTHETIC,
                        "service-status",
                        null,
                        null
                ))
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
    }

    private static StrictCandidate candidate(Object value) {
        return new StrictCandidate(value, value.getClass());
    }

    private record StrictCandidate(Object value, Class<?> type) {
    }
}
