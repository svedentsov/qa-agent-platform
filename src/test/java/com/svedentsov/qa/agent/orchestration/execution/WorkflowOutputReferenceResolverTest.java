package com.svedentsov.qa.agent.orchestration.execution;

import com.svedentsov.qa.shared.exception.ProcessingException;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkflowOutputReferenceResolverTest {

    private final WorkflowOutputReferenceResolver resolver = new WorkflowOutputReferenceResolver();

    @Test
    void resolvesWorkflowStepOutputReference() {
        Map<String, Object> context = Map.of(
                "workflowSteps", Map.of(
                        "step-1", Map.of(
                                "details", Map.of("artifact", "checkout-test")
                        )
                )
        );

        Map<String, Object> resolved = resolver.resolveArguments(
                Map.of("artifact", Map.of("$ref", "workflowSteps.step-1.details.artifact")),
                context
        );

        assertThat(resolved).containsEntry("artifact", "checkout-test");
    }

    @Test
    void rejectsMissingWorkflowStepOutputReference() {
        assertThatThrownBy(() -> resolver.resolveArguments(
                Map.of("artifact", Map.of("$ref", "workflowSteps.step-1.details.artifact")),
                Map.of("workflowSteps", Map.of())
        ))
                .isInstanceOf(ProcessingException.class)
                .hasMessageContaining("cannot be resolved");
    }
}
