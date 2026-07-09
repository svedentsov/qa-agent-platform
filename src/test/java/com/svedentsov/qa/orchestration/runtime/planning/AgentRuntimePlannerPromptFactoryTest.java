package com.svedentsov.qa.orchestration.runtime.planning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimePlannerPromptFactoryTest {

    private final AgentRuntimePlannerPromptFactory factory = new AgentRuntimePlannerPromptFactory(new ObjectMapper());

    @Test
    void promptContainsStrictJsonContractAndFinalAnswerExample() {
        String prompt = factory.prompt(state("Answer in one sentence"));

        assertThat(prompt)
                .contains("Return exactly one JSON object")
                .contains("Do not return a schema")
                .contains("\"type\": \"FINAL_ANSWER\"")
                .contains("ANSWER\", \"RESPONSE\", \"PLAN\"")
                .contains("CapabilitySolution")
                .contains("Do not put a capability, agent, or pipeline name in \"type\"")
                .contains("The \"query\" field is the user request for this turn")
                .contains("Preserve explicit user constraints from the query")
                .contains("Use memorySnapshot and experienceMemory only when they are directly relevant to the query")
                .contains("CALL_AGENT, DELEGATE_TASK, and CALL_PIPELINE execute work")
                .contains("Choose CALL_AGENT, DELEGATE_TASK, or CALL_PIPELINE only when the query explicitly asks")
                .contains("Never call an accessibility, CI/CD, commit, generation, audit, or code-changing capability")
                .contains("contextReferences")
                .contains("referenced source")
                .contains("Do not use DETERMINISTIC_COMMAND for read-only")
                .contains("When a RUNTIME_PLANNER_REPAIR observation exists")
                .contains("Do not call commit, CI/CD, generation, or code-changing pipelines")
                .contains("arguments.answer")
                .contains("\"query\":\"Answer in one sentence\"");
    }

    @Test
    void finalAnswerRepairPromptKeepsAlreadySelectedFinalAnswer() {
        AgentRuntimeObservation repair = new AgentRuntimePlannerRepairException(
                "Final answer is missing answer text.",
                AgentRuntimePlannerDecisionRepairDetails.finalAnswerMissing(Map.of()).toMap()
        ).observation();

        String prompt = factory.finalAnswerRepairPrompt(state(
                "Коротко объясни QA Agent Platform одним предложением.",
                List.of(repair),
                3
        ));

        assertThat(prompt)
                .contains("repairing an already selected FINAL_ANSWER")
                .contains("Do not select a new capability, agent, pipeline")
                .contains("Preserve explicit user constraints")
                .contains("\"type\": \"FINAL_ANSWER\"")
                .contains("\"arguments\": {\"answer\":")
                .contains("\"query\":\"Коротко объясни QA Agent Platform одним предложением.\"")
                .contains("RUNTIME_PLANNER_REPAIR");
    }

    private AgentRuntimeState state(String query) {
        return state(query, List.of(), 0);
    }

    private AgentRuntimeState state(String query, List<AgentRuntimeObservation> observations, int iteration) {
        UniversalRequest request = new UniversalRequest(
                query,
                UUID.randomUUID(),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                null,
                InteractionMode.AGENT
        );
        return new AgentRuntimeState(
                request,
                new AgentContext(Map.of("query", request.query())),
                new AgentCapabilityCatalog(
                        0,
                        CapabilityProfile.AGENT,
                        Instant.now(),
                        List.of(),
                        List.of()
                ),
                observations,
                iteration
        );
    }
}
