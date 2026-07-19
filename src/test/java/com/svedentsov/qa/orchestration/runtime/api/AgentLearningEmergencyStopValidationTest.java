package com.svedentsov.qa.orchestration.runtime.api;

import jakarta.validation.Valid;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

class AgentLearningEmergencyStopValidationTest {

    @Test
    void rejectsMissingStopIdAndTargetBeforeControllerDereferencesTarget() throws Exception {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            var request = new AgentLearningApiDtos.CanaryEmergencyStopRequest(null, null, "stop");

            assertThat(validator.validate(request))
                    .extracting(violation -> violation.getPropertyPath().toString())
                    .containsExactlyInAnyOrder("stopId", "target");
        }

        Method endpoint = AgentLearningController.class.getDeclaredMethod(
                "emergencyStopCanary",
                AgentLearningApiDtos.CanaryEmergencyStopRequest.class);
        assertThat(endpoint.getParameterAnnotations()[0])
                .anyMatch(annotation -> annotation.annotationType() == Valid.class);
    }
}
