package com.svedentsov.qa.orchestration.runtime.planning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentContextReferenceResolver;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeDecisionRepairServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AgentRuntimeDecisionRepairService service = new AgentRuntimeDecisionRepairService(
            objectMapper,
            new JsonExtractorUtil(objectMapper),
            new AgentRuntimePlannerDecisionMapper(new AgentRuntimePlannerCapabilityLookup())
    );

    @Test
    void parsesRegularPlannerJsonDecision() {
        AgentRuntimeDecision decision = service.parseDecision("""
                {"type":"CALL_AGENT","target":"root-cause-analyzer","arguments":{"query":"Find RCA"},"rationale":"best match"}
                """, state(catalog(agent("root-cause-analyzer"))));

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
        assertThat(decision.target()).isEqualTo("root-cause-analyzer");
        assertThat(decision.arguments()).containsEntry("query", "Find RCA");
    }

    @Test
    void parsesProviderNativeToolCallDecision() {
        AgentRuntimeDecision decision = service.parseDecision("""
                {
                  "id": "response-1",
                  "tool_calls": [
                    {
                      "id": "call-1",
                      "function": {
                        "name": "CALL_AGENT",
                        "arguments": "{\\"target\\":\\"root-cause-analyzer\\",\\"query\\":\\"Find RCA\\"}"
                      }
                    }
                  ]
                }
                """, state(catalog(agent("root-cause-analyzer"))));

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
        assertThat(decision.target()).isEqualTo("root-cause-analyzer");
        assertThat(decision.arguments())
                .containsEntry("query", "Find RCA")
                .containsEntry("providerNativeToolCall", true)
                .containsEntry("providerToolCallId", "call-1");
    }

    @Test
    void treatsPlainModelAnswerAsFinalAnswer() {
        String answer = "QA Agent Platform coordinates AI-assisted QA workflows, agents, tests, diagnostics, and delivery evidence.";

        AgentRuntimeDecision decision = service.parseDecision(
                answer,
                state(catalog(agent("root-cause-analyzer")))
        );

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
        assertThat(decision.arguments()).containsEntry("answer", answer);
    }

    @Test
    void treatsAnswerOnlyJsonAsFinalAnswer() {
        String answer = "QA Agent Platform coordinates AI-assisted QA workflows, tests, diagnostics, and delivery evidence.";

        AgentRuntimeDecision decision = service.parseDecision(
                """
                {"answer":"%s"}
                """.formatted(answer),
                state(catalog(agent("root-cause-analyzer")))
        );

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
        assertThat(decision.arguments()).containsEntry("answer", answer);
    }

    @Test
    void treatsArgumentsAnswerWithoutTypeAsFinalAnswer() {
        String answer = "QA Agent Platform coordinates AI-assisted QA workflows, tests, diagnostics, and delivery evidence.";

        AgentRuntimeDecision decision = service.parseDecision(
                """
                {"arguments":{"finalAnswer":"%s"}}
                """.formatted(answer),
                state(catalog(agent("root-cause-analyzer")))
        );

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
        assertThat(decision.arguments()).containsEntry("answer", answer);
    }

    @Test
    void treatsKnownActionAliasAsDecisionType() {
        String answer = "QA Agent Platform coordinates AI-assisted QA workflows, tests, diagnostics, and delivery evidence.";

        AgentRuntimeDecision decision = service.parseDecision(
                """
                {"action":"FINAL_ANSWER","response":"%s","reason":"simple direct answer"}
                """.formatted(answer),
                state(catalog(agent("root-cause-analyzer")))
        );

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
        assertThat(decision.arguments()).containsEntry("answer", answer);
        assertThat(decision.rationale()).isEqualTo("simple direct answer");
    }

    @Test
    void treatsAnswerTypeAliasWithResponseAsFinalAnswer() {
        String answer = "QA Agent Platform coordinates AI-assisted QA workflows, tests, diagnostics, and delivery evidence.";

        AgentRuntimeDecision decision = service.parseDecision(
                """
                {"type":"ANSWER","response":"%s","rationale":"simple response"}
                """.formatted(answer),
                state(catalog(agent("root-cause-analyzer")))
        );

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
        assertThat(decision.arguments()).containsEntry("answer", answer);
        assertThat(decision.rationale()).isEqualTo("simple response");
    }

    @Test
    void treatsPlanTypeAliasWithFinalAnswerAsFinalAnswer() {
        String answer = "QA Agent Platform coordinates AI-assisted QA workflows, tests, diagnostics, and delivery evidence.";

        AgentRuntimeDecision decision = service.parseDecision(
                """
                {"type":"PLAN","arguments":{"text":"%s"},"rationale":"answer is already available"}
                """.formatted(answer),
                state(catalog(agent("root-cause-analyzer")))
        );

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
        assertThat(decision.arguments()).containsEntry("text", answer);
    }

    @Test
    void treatsCapabilitySolutionAliasWithSolutionAsFinalAnswer() {
        String answer = "QA Agent Platform coordinates AI-assisted QA workflows, tests, diagnostics, and delivery evidence.";

        AgentRuntimeDecision decision = service.parseDecision(
                """
                {"type":"CapabilitySolution","solution":"%s","rationale":"solution text is final"}
                """.formatted(answer),
                state(catalog(agent("root-cause-analyzer")))
        );

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
        assertThat(decision.arguments()).containsEntry("answer", answer);
        assertThat(decision.rationale()).isEqualTo("solution text is final");
    }

    @Test
    void rejectsFinalAnswerThatDoesNotAnswerCurrentQuery() {
        String wrongAnswer = "Sure! Here is a concise recap of the project progress over the past ten days. Day one: UI mock-ups were approved.";

        assertThatThrownBy(() -> service.parseDecision(
                """
                {"type":"FINAL_ANSWER","arguments":{"answer":"%s"},"rationale":"final"}
                """.formatted(wrongAnswer),
                state("Коротко объясни, что делает платформа QA Agent Platform. Ответь одним предложением.", catalog())
        ))
                .isInstanceOfSatisfying(AgentRuntimePlannerRepairException.class, repair -> {
                    assertThat(repair.observation().details())
                            .containsEntry("decisionType", "FINAL_ANSWER")
                            .containsEntry("repairCode", "FINAL_ANSWER_OFF_QUERY")
                            .containsEntry("answerIssue", "LANGUAGE_MISMATCH")
                            .containsEntry("querySubject", "QA Agent Platform");
                    assertThat(repair.observation().plannerMessageContent())
                            .contains("did not answer the current user query")
                            .contains("arguments.answer")
                            .contains("QA Agent Platform");
                });
    }

    @Test
    void rejectsFinalAnswerForReferencedSourceWhenEvidenceWasNotObserved() {
        String answer = "This page contains API guidance and general testing advice.";
        String testCaseId = "114830ce-6bb5-43db-811a-01d9cc0c4db0";

        assertThatThrownBy(() -> service.parseDecision(
                """
                {"type":"FINAL_ANSWER","arguments":{"answer":"%s"},"rationale":"direct answer"}
                """.formatted(answer),
                state("What is the content of test http://localhost:8080/tms/" + testCaseId + "/edit ?", catalog())
        ))
                .isInstanceOfSatisfying(AgentRuntimePlannerRepairException.class, repair -> {
                    assertThat(repair.observation().details())
                            .containsEntry("decisionType", "FINAL_ANSWER")
                            .containsEntry("repairCode", "FINAL_ANSWER_MISSING_CONTEXT_EVIDENCE")
                            .containsEntry("answerIssue", "MISSING_CONTEXT_EVIDENCE");
                    assertThat(repair.observation().details().get("contextReferenceTypes").toString())
                            .contains("TMS_TEST_CASE");
                    assertThat(repair.observation().plannerMessageContent())
                            .contains("no source evidence has been observed yet")
                            .contains("Choose CALL_RAG");
                });
    }

    @Test
    void acceptsFinalAnswerForReferencedSourceAfterEvidenceWasObserved() {
        String answer = "Test case: Admin can obtain a token. Expected result: token is returned.";
        String testCaseId = "114830ce-6bb5-43db-811a-01d9cc0c4db0";
        AgentRuntimeObservation tmsEvidence = new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.SUCCESS,
                "TMS test case content",
                Map.of("evidenceType", "TMS_TEST_CASE", "testCaseId", testCaseId)
        );

        AgentRuntimeDecision decision = service.parseDecision(
                """
                {"type":"FINAL_ANSWER","arguments":{"answer":"%s"},"rationale":"evidence observed"}
                """.formatted(answer),
                state(
                        "What is the content of test http://localhost:8080/tms/" + testCaseId + "/edit ?",
                        catalog(),
                        List.of(tmsEvidence)
                )
        );

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
        assertThat(decision.arguments()).containsEntry("answer", answer);
    }

    @Test
    void acceptsFinalAnswerThatMatchesCurrentRussianQuery() {
        String answer = "QA Agent Platform помогает QA-команде запускать агентские сценарии, анализировать качество и управлять тестированием в одном рабочем контуре.";

        AgentRuntimeDecision decision = service.parseDecision(
                """
                {"type":"FINAL_ANSWER","arguments":{"answer":"%s"},"rationale":"direct answer"}
                """.formatted(answer),
                state("Коротко объясни, что делает платформа QA Agent Platform. Ответь одним предложением.", catalog())
        );

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
        assertThat(decision.arguments()).containsEntry("answer", answer);
    }

    @Test
    void doesNotTreatToolLikeTextAsPlainFinalAnswer() {
        assertThatThrownBy(() -> service.parseDecision(
                "CALL_AGENT root-cause-analyzer with query Find RCA",
                state(catalog(agent("root-cause-analyzer")))
        ))
                .isInstanceOf(AgentRuntimePlannerRepairException.class);
    }

    @Test
    void doesNotTreatTargetOnlyJsonAsFinalAnswer() {
        assertThatThrownBy(() -> service.parseDecision(
                """
                {"target":"root-cause-analyzer","arguments":{"query":"Find RCA"}}
                """,
                state(catalog(agent("root-cause-analyzer")))
        ))
                .isInstanceOfSatisfying(AgentRuntimePlannerRepairException.class, repair ->
                        assertThat(repair.observation().details()).containsEntry("repairable", true));
    }

    @Test
    void doesNotInferUnknownActionAliasAsFinalAnswer() {
        assertThatThrownBy(() -> service.parseDecision(
                """
                {"action":"respond","arguments":{"answer":"QA Agent Platform coordinates AI-assisted QA workflows and diagnostics."}}
                """,
                state(catalog(agent("root-cause-analyzer")))
        ))
                .isInstanceOf(AgentRuntimePlannerRepairException.class);
    }

    @Test
    void doesNotTreatPlanTypeAliasWithoutAnswerAsFinalAnswer() {
        assertThatThrownBy(() -> service.parseDecision(
                """
                {"type":"PLAN","steps":["think","answer"]}
                """,
                state(catalog(agent("root-cause-analyzer")))
        ))
                .isInstanceOf(AgentRuntimePlannerRepairException.class);
    }

    @Test
    void reportsCapabilityNameUsedAsDecisionTypeAlias() {
        assertThatThrownBy(() -> service.parseDecision(
                """
                {"decisionType":"git-commit-pipeline","arguments":{"query":"Commit current changes"}}
                """,
                state(catalog(pipeline("git-commit-pipeline")))
        ))
                .isInstanceOfSatisfying(AgentRuntimePlannerRepairException.class, repair -> {
                    assertThat(repair.observation().details())
                            .containsEntry("repairCode", "TARGET_IN_TYPE_FIELD")
                            .containsEntry("decisionType", "git-commit-pipeline")
                            .containsEntry("target", "git-commit-pipeline")
                            .containsEntry("repairable", true);
                    assertThat(repair.observation().plannerMessageContent())
                            .contains("Previous planner output is invalid")
                            .contains("repair with FINAL_ANSWER")
                            .contains("Never put capability, agent, or pipeline names in type")
                            .contains("Allowed types");
                });
    }

    @Test
    void returnsRepairSignalForContentPolicyBlock() {
        assertThatThrownBy(() -> service.parseDecision(
                "The request was blocked by policy due to content policy restrictions.",
                state(catalog(agent("root-cause-analyzer")))
        ))
                .isInstanceOfSatisfying(AgentRuntimePlannerRepairException.class, repair ->
                        assertThat(repair.observation().details())
                                .containsEntry("repairCode", "CONTENT_POLICY_BLOCK")
                                .containsEntry("plannerFailure", true)
                                .containsEntry("repairable", true));
    }

    @Test
    void returnsRepairSignalForMalformedPlannerJson() {
        assertThatThrownBy(() -> service.parseDecision(
                "this is not a planner decision",
                state(catalog(agent("root-cause-analyzer")))
        ))
                .isInstanceOfSatisfying(AgentRuntimePlannerRepairException.class, repair -> {
                    assertThat(repair.observation().summary()).contains("некорректное JSON-решение");
                    assertThat(repair.observation().details()).containsEntry("repairable", true);
                });
    }

    @Test
    void repairDetailsUseRuntimeMapContract() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("repairCode", "TEST_REPAIR");
        details.put("nullable", null);
        details.put(null, "dropped");

        AgentRuntimePlannerRepairException repair = new AgentRuntimePlannerRepairException("repair", details);

        assertThat(repair.observation().details())
                .containsEntry("repairCode", "TEST_REPAIR")
                .containsEntry("repairable", true)
                .doesNotContainKey("nullable")
                .doesNotContainKey(null);
        assertThatThrownBy(() -> repair.observation().details().put("changed", true))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private AgentRuntimeState state(AgentCapabilityCatalog catalog) {
        return state("Build regression tests", catalog);
    }

    private AgentRuntimeState state(String query, AgentCapabilityCatalog catalog) {
        return state(query, catalog, List.of());
    }

    private AgentRuntimeState state(
            String query,
            AgentCapabilityCatalog catalog,
            List<AgentRuntimeObservation> observations
    ) {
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
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("query", request.query());
        AgentContext context = new AgentContext(request.sessionId(), "", payload);
        payload.put(
                AgentTurnContextBuilder.CONTEXT_REFERENCES_KEY,
                new AgentContextReferenceResolver().resolve(request, context, null)
        );
        return new AgentRuntimeState(
                request,
                new AgentContext(request.sessionId(), "", payload),
                catalog,
                observations,
                0
        );
    }

    private AgentCapabilityCatalog catalog(AgentCapability... capabilities) {
        return new AgentCapabilityCatalog(
                0,
                CapabilityProfile.AGENT,
                Instant.now(),
                List.of(capabilities),
                List.of()
        );
    }

    private AgentCapability agent(String name) {
        return new AgentCapability(
                name,
                AgentCapabilityType.SYSTEM_AGENT,
                "Agent",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                CapabilityAvailability.available(),
                Map.of(),
                List.of()
        );
    }

    private AgentCapability pipeline(String name) {
        return new AgentCapability(
                name,
                AgentCapabilityType.PIPELINE,
                "Pipeline",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                CapabilityAvailability.available(),
                Map.of(),
                List.of()
        );
    }
}

