package com.svedentsov.qa.orchestration.runtime.planning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentContextReference;
import com.svedentsov.qa.orchestration.runtime.AgentContextReferenceResolver;
import com.svedentsov.qa.orchestration.runtime.AgentContextReferenceType;
import com.svedentsov.qa.orchestration.runtime.AgentContextReferences;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeFinalAnswerArguments;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import com.svedentsov.qa.orchestration.runtime.provider.AgentRuntimeProviderToolCallAdapter;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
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
            new AgentRuntimePlannerDecisionMapper(new AgentRuntimePlannerCapabilityLookup()),
            new AgentRuntimeProviderToolCallAdapter(objectMapper)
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
    void canonicalizesAnOrderedFinalAnswerEvidenceManifest() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();

        AgentRuntimeDecision decision = service.parseDecision("""
                {
                  "type":"FINAL_ANSWER",
                  "arguments":{
                    "answer":"QA Agent Platform coordinates QA workflows.",
                    "usedEvidenceIds":["%s","%s"]
                  },
                  "rationale":"grounded final"
                }
                """.formatted(first, second), state(
                        "What does QA Agent Platform coordinate?",
                        catalog()
                ));

        assertThat(AgentRuntimeFinalAnswerArguments.usedEvidenceIdsFrom(decision))
                .containsExactly(first, second);
    }

    @Test
    void rejectsMalformedFinalAnswerEvidenceManifestWithATypedRepairSignal() {
        assertThatThrownBy(() -> service.parseDecision("""
                {
                  "type":"FINAL_ANSWER",
                  "arguments":{
                    "answer":"QA Agent Platform coordinates QA workflows.",
                    "usedEvidenceIds":["not-a-uuid"]
                  },
                  "rationale":"invalid manifest"
                }
                """, state("What does QA Agent Platform coordinate?", catalog())))
                .isInstanceOfSatisfying(AgentRuntimePlannerRepairException.class, repair ->
                        assertThat(repair.observation().details())
                                .containsEntry("repairCode", "INVALID_USED_EVIDENCE_MANIFEST"));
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
    void mapsAskClarificationToSafeControlledStopWithoutUsingModelText() {
        AgentRuntimeDecision decision = service.parseDecision(
                """
                {"type":"ASK_CLARIFICATION","arguments":{"question":"untrusted model text"},"rationale":"ask user"}
                """,
                state(catalog(agent("test-case-generator")))
        );

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CONTROLLED_STOP);
        assertThat(decision.target()).isNull();
        assertThat(decision.arguments())
                .containsEntry("clarification", true)
                .containsEntry(
                        "answer",
                        "Уточните, пожалуйста, недостающие параметры запроса, чтобы действие можно было выполнить безопасно."
                );
        assertThat(decision.arguments().toString()).doesNotContain("untrusted model text");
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
    void acceptsAsciiExtractiveAnswerThatMatchesExplicitCyrillicOutputTemplate() throws Exception {
        String query = "Используя файл, ответь ровно двумя строками: "
                + "MARKER=<уникальный marker> и OWNER=<имя владельца>.";
        String answer = "MARKER=CODEX-UAT-20260710-BETA-4926\nOWNER=Natalia Orlova";

        AgentRuntimeDecision decision = service.parseDecision(
                """
                {"type":"FINAL_ANSWER","arguments":{"answer":%s},"rationale":"exact extraction"}
                """.formatted(objectMapper.writeValueAsString(answer)),
                state(query, catalog())
        );

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
        assertThat(AgentRuntimeFinalAnswerArguments.answerOrEmptyFrom(decision)).isEqualTo(answer);
    }

    @Test
    void acceptsEvidenceBackedAsciiScalarWhenCyrillicQueryRequestsExactValue() {
        String query = "E2E-KB-025 ACL-retest — какой service tier указан в том же источнике? "
                + "Ответь точным значением.";
        AgentRuntimeObservation evidence = new AgentRuntimeObservation(
                "source_search",
                AgentRuntimeObservation.Status.SUCCESS,
                "Found source content and committed citation-ready evidence.",
                Map.of("sourceCount", 1)
        );

        AgentRuntimeDecision decision = service.parseDecision(
                """
                {"type":"FINAL_ANSWER","arguments":{"answer":"aurora-read"},"rationale":"exact extraction"}
                """,
                state(query, catalog(), List.of(evidence))
        );

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
        assertThat(AgentRuntimeFinalAnswerArguments.answerOrEmptyFrom(decision)).isEqualTo("aurora-read");
    }

    @Test
    void rejectsUnsourcedAsciiScalarForCyrillicExactValueQuery() {
        assertThatThrownBy(() -> service.parseDecision(
                """
                {"type":"FINAL_ANSWER","arguments":{"answer":"aurora-read"},"rationale":"guess"}
                """,
                state("Какое значение указано в источнике? Ответь точным значением.", catalog())
        ))
                .isInstanceOfSatisfying(AgentRuntimePlannerRepairException.class, repair ->
                        assertThat(repair.observation().details())
                                .containsEntry("answerIssue", "LANGUAGE_MISMATCH"));
    }

    @Test
    void rejectsAsciiProseEvenWhenExactValueQueryHasSourceEvidence() {
        AgentRuntimeObservation evidence = new AgentRuntimeObservation(
                "source_search",
                AgentRuntimeObservation.Status.SUCCESS,
                "evidence",
                Map.of("sourceCount", 1)
        );

        assertThatThrownBy(() -> service.parseDecision(
                """
                {"type":"FINAL_ANSWER","arguments":{"answer":"The configured tier is aurora-read"},"rationale":"prose"}
                """,
                state("Какой service tier указан? Ответь точным значением.", catalog(), List.of(evidence))
        ))
                .isInstanceOfSatisfying(AgentRuntimePlannerRepairException.class, repair ->
                        assertThat(repair.observation().details())
                                .containsEntry("answerIssue", "LANGUAGE_MISMATCH"));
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
                            .contains("SOURCE_LIST")
                            .contains("SOURCE_SEARCH or SOURCE_READ")
                            .contains("CALL_RAG only for legacy/project/URL/TMS context");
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

    @Test
    void jsonAliasAndActionHelpersCoverNullScalarEveryAnswerKeyAndTypeVariant() throws Exception {
        assertThat(this.<Map<String, Object>>invoke("objectMap",
                new Class<?>[]{com.fasterxml.jackson.databind.JsonNode.class}, (Object) null)).isEmpty();
        assertThat(this.<Map<String, Object>>invoke("objectMap",
                new Class<?>[]{com.fasterxml.jackson.databind.JsonNode.class}, objectMapper.readTree("1"))).isEmpty();
        assertThat(this.<Map<String, Object>>invoke("objectMap",
                new Class<?>[]{com.fasterxml.jackson.databind.JsonNode.class}, objectMapper.readTree("{\"a\":1}")))
                .containsEntry("a", 1);

        assertThat(bool("hasAnswerArgument", new Class<?>[]{Map.class}, (Object) null)).isFalse();
        assertThat(bool("hasAnswerArgument", new Class<?>[]{Map.class}, Map.of())).isFalse();
        for (String key : List.of("answer", "response", "finalAnswer", "final_answer", "content",
                "text", "message", "solution", "result", "output")) {
            assertThat(bool("hasAnswerArgument", new Class<?>[]{Map.class}, Map.of(key, "value"))).isTrue();
        }
        assertThat(bool("hasAnswerArgument", new Class<?>[]{Map.class}, Map.of("other", "value"))).isFalse();

        assertThat((String) invoke("firstText",
                new Class<?>[]{com.fasterxml.jackson.databind.JsonNode.class, String[].class}, null,
                new String[]{"a"})).isEmpty();
        assertThat((String) invoke("firstText",
                new Class<?>[]{com.fasterxml.jackson.databind.JsonNode.class, String[].class},
                objectMapper.readTree("{\"a\":1,\"b\":\" value \"}"), new String[]{"a", "b"}))
                .isEqualTo("value");
        assertThat((String) invoke("textValue", new Class<?>[]{com.fasterxml.jackson.databind.JsonNode.class},
                objectMapper.nullNode())).isEmpty();
        assertThat((String) invoke("textValue", new Class<?>[]{com.fasterxml.jackson.databind.JsonNode.class},
                objectMapper.getNodeFactory().numberNode(1))).isEmpty();

        assertThat(bool("hasArgumentActionMarker",
                new Class<?>[]{com.fasterxml.jackson.databind.JsonNode.class}, (Object) null)).isFalse();
        for (String key : List.of("command", "agent", "capability", "pipeline")) {
            assertThat(bool("hasArgumentActionMarker",
                    new Class<?>[]{com.fasterxml.jackson.databind.JsonNode.class},
                    objectMapper.readTree("{\"" + key + "\":\"run\"}"))).isTrue();
        }
        for (String key : List.of("target", "action", "name")) {
            assertThat(bool("hasActionField", new Class<?>[]{com.fasterxml.jackson.databind.JsonNode.class},
                    objectMapper.readTree("{\"" + key + "\":\"run\"}"))).isTrue();
        }
        assertThat(bool("hasNonBlankText",
                new Class<?>[]{com.fasterxml.jackson.databind.JsonNode.class, String.class}, null, "x")).isFalse();
        assertThat(bool("hasNonBlank", new Class<?>[]{String.class}, (Object) null)).isFalse();
        assertThat(bool("hasNonBlank", new Class<?>[]{String.class}, "x")).isTrue();

        assertThat((String) invoke("normalizedDecisionType", new Class<?>[]{String.class}, (Object) null)).isEmpty();
        assertThat((String) invoke("normalizedDecisionType", new Class<?>[]{String.class}, "final-answer"))
                .isEqualTo("FINAL_ANSWER");
        assertThat((String) invoke("normalizedDecisionType", new Class<?>[]{String.class}, "unknown"))
                .isEmpty();
        for (String alias : List.of("ANSWER", "response", "final", "finalanswer", "final response",
                "direct-answer", "capabilitysolution", "capability solution", "plan")) {
            assertThat(bool("answerLikeTypeAlias", new Class<?>[]{String.class}, alias)).isTrue();
        }
        assertThat(bool("answerLikeTypeAlias", new Class<?>[]{String.class}, (Object) null)).isFalse();
        assertThat(bool("answerLikeTypeAlias", new Class<?>[]{String.class}, "tool")).isFalse();
        assertThat((String) invoke("firstNonBlank", new Class<?>[]{String.class, String.class}, "", "second"))
                .isEqualTo("second");
        assertThat((String) invoke("firstNonBlank", new Class<?>[]{String.class, String.class}, "first", "second"))
                .isEqualTo("first");
    }

    @Test
    void textLanguageTemplateAndMarkerHelpersCoverAllBoundaryFamilies() {
        assertThat(bool("looksLikeContentPolicyBlock", new Class<?>[]{String.class}, (Object) null)).isFalse();
        for (String marker : List.of("content policy", "safety policy", "policy violation", "blocked by policy")) {
            assertThat(bool("looksLikeContentPolicyBlock", new Class<?>[]{String.class}, marker)).isTrue();
        }
        assertThat(bool("queryNeedsCyrillicAnswer", new Class<?>[]{String.class}, "plain english")).isFalse();
        assertThat(bool("queryNeedsCyrillicAnswer", new Class<?>[]{String.class}, "Ответь кратко")).isTrue();
        assertThat(bool("queryNeedsCyrillicAnswer", new Class<?>[]{String.class}, "Ответь in english")).isFalse();
        assertThat(bool("queryNeedsCyrillicAnswer", new Class<?>[]{String.class},
                "Переведи предыдущий ответ на английский, не меняя значения.")).isFalse();
        assertThat(bool("containsCyrillic", new Class<?>[]{String.class}, (Object) null)).isFalse();
        assertThat(bool("containsCyrillic", new Class<?>[]{String.class}, "English")).isFalse();
        assertThat(bool("containsCyrillic", new Class<?>[]{String.class}, "Русский")).isTrue();

        assertThat(bool("matchesExplicitAsciiOutputTemplate",
                new Class<?>[]{String.class, String.class}, "", "answer")).isFalse();
        assertThat(bool("matchesExplicitAsciiOutputTemplate",
                new Class<?>[]{String.class, String.class}, "no fields", "answer")).isFalse();
        assertThat(bool("matchesExplicitAsciiOutputTemplate",
                new Class<?>[]{String.class, String.class}, "MARKER=<id> OWNER=<name>", "MARKER=x"))
                .isFalse();
        assertThat(bool("matchesExplicitAsciiOutputTemplate",
                new Class<?>[]{String.class, String.class}, "MARKER=<id> OWNER=<name>",
                "MARKER=x\nOWNER=y")).isTrue();
        assertThat(bool("asksForOneSentence", new Class<?>[]{String.class}, "Answer in one sentence")).isTrue();
        assertThat(bool("asksForOneSentence", new Class<?>[]{String.class}, "Answer freely")).isFalse();
        assertThat((Integer) invoke("sentenceCount", new Class<?>[]{String.class}, (Object) null)).isZero();
        assertThat((Integer) invoke("sentenceCount", new Class<?>[]{String.class}, "One. Two! Three?"))
                .isEqualTo(3);

        assertThat((String) invoke("firstRequiredLatinPhrase", new Class<?>[]{String.class}, (Object) null)).isEmpty();
        assertThat((String) invoke("firstRequiredLatinPhrase", new Class<?>[]{String.class}, "English QA Agent"))
                .isEmpty();
        assertThat((String) invoke("firstRequiredLatinPhrase", new Class<?>[]{String.class},
                "Расскажи про QA Agent Platform кратко")).isEqualTo("QA Agent Platform");
        assertThat(bool("distinctiveLatinToken", new Class<?>[]{String.class}, (Object) null)).isFalse();
        assertThat(bool("distinctiveLatinToken", new Class<?>[]{String.class}, "qa")).isFalse();
        assertThat(bool("distinctiveLatinToken", new Class<?>[]{String.class}, "QA")).isTrue();
        assertThat(bool("distinctiveLatinToken", new Class<?>[]{String.class}, "qa-2")).isTrue();
        assertThat(bool("distinctiveLatinToken", new Class<?>[]{String.class}, "Platform")).isTrue();
        assertThat(bool("containsAllLatinSubjectTokens",
                new Class<?>[]{String.class, String.class}, "", "QA Agent")).isTrue();
        assertThat(bool("containsAllLatinSubjectTokens",
                new Class<?>[]{String.class, String.class}, "QA only", "QA Agent")).isFalse();
        assertThat(bool("containsAllLatinSubjectTokens",
                new Class<?>[]{String.class, String.class}, "The QA Agent works", "QA Agent")).isTrue();
        assertThat(this.<List<String>>invoke("latinTokens", new Class<?>[]{String.class}, (Object) null)).isEmpty();
        assertThat(this.<List<String>>invoke("latinTokens", new Class<?>[]{String.class}, "(QA) Agent,"))
                .containsExactly("QA", "Agent");

        assertThat((String) invoke("normalizePlainAnswer", new Class<?>[]{String.class}, (Object) null)).isEmpty();
        assertThat((String) invoke("normalizePlainAnswer", new Class<?>[]{String.class},
                "```text\nanswer body\n```" )).isEqualTo("answer body");
        assertThat((String) invoke("normalizePlainAnswer", new Class<?>[]{String.class},
                "```C++\nanswer body\n```" )).isEqualTo("C++\nanswer body");
        assertThat((String) invoke("normalizePlainAnswer", new Class<?>[]{String.class}, "```answer```"))
                .isEqualTo("answer");
        assertThat(bool("looksLikePlainFinalAnswer", new Class<?>[]{String.class}, "short")).isFalse();
        assertThat(bool("looksLikePlainFinalAnswer", new Class<?>[]{String.class},
                "This {structured} payload has several ordinary words")).isFalse();
        assertThat(bool("looksLikePlainFinalAnswer", new Class<?>[]{String.class},
                "1234 5678 9012 3456 7890")).isFalse();
        assertThat(bool("looksLikePlainFinalAnswer", new Class<?>[]{String.class},
                "This response contains enough ordinary words to pass")).isTrue();

        for (String marker : List.of("{", "}", "[", "]", "\"type\"", "final_answer",
                "capability_search", "capability_describe", "session_search", "skill_view", "memory_propose",
                "skill_update_propose", "call_agent", "delegate_task", "call_pipeline", "deterministic_command",
                "call_rag", "fallback_to_workflow")) {
            assertThat(bool("containsStructuredPayloadMarker",
                    new Class<?>[]{String.class, String.class}, marker, marker.toLowerCase())).isTrue();
        }
        assertThat(bool("containsStructuredPayloadMarker",
                new Class<?>[]{String.class, String.class}, "plain", "plain")).isFalse();
        for (String marker : List.of("runtime_planner_repair", "planner decision", "planner returned",
                "planner repair", "previous planner output is invalid", "fresh valid planner json object",
                "not a planner decision", "invalid json", "malformed json", "repairable")) {
            assertThat(bool("containsRepairMarker", new Class<?>[]{String.class}, marker)).isTrue();
        }
        assertThat(bool("containsRepairMarker", new Class<?>[]{String.class}, "plain")).isFalse();
        assertThat(bool("containsLetter", new Class<?>[]{String.class}, "123")).isFalse();
        assertThat(bool("containsLetter", new Class<?>[]{String.class}, "a1")).isTrue();
        assertThat((Integer) invoke("wordCount", new Class<?>[]{String.class}, " ")).isZero();
        assertThat((Integer) invoke("wordCount", new Class<?>[]{String.class}, "one two")).isEqualTo(2);
        assertThat((String) invoke("abbreviate", new Class<?>[]{String.class}, (Object) null)).isEmpty();
        assertThat((String) invoke("abbreviate", new Class<?>[]{String.class}, " value ")).isEqualTo("value");
        assertThat((String) invoke("abbreviate", new Class<?>[]{String.class}, "x".repeat(501)))
                .hasSize(503).endsWith("...");
    }

    @Test
    void acceptsEnglishTranslationRequestedWithRussianAccusativeTargetLanguage() {
        String query = "Переведи предыдущий ответ на английский, не меняя значения.";
        String answer = "Allowed upper limit: 37; value 38 must be rejected; "
                + "internal requirement code: REQ-AE2E-20260726-140726-ACAAF5.";

        AgentRuntimeDecision decision = service.parseDecision(
                """
                {"type":"FINAL_ANSWER","arguments":{"answer":"%s"},"rationale":"translated"}
                """.formatted(answer),
                state(query, catalog())
        );

        assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
        assertThat(AgentRuntimeFinalAnswerArguments.answerOrEmptyFrom(decision)).isEqualTo(answer);
    }

    @Test
    void contextAndEvidenceHelpersCoverTypedRawUnreadableDuplicateAndObservationBranches() {
        assertThat(this.<List<String>>invoke("contextReferenceTypes",
                new Class<?>[]{AgentRuntimeState.class}, (Object) null)).isEmpty();
        assertThat(bool("isReadableContextReference", new Class<?>[]{AgentContextReference.class}, (Object) null))
                .isFalse();
        for (String unreadable : List.of("", "SESSION", "INLINE_CONTEXT")) {
            assertThat(bool("isReadableContextReferenceType", new Class<?>[]{String.class}, unreadable)).isFalse();
        }
        assertThat(bool("isReadableContextReferenceType", new Class<?>[]{String.class}, " file ")).isTrue();

        AgentContextReference sessionRef = new AgentContextReference(
                "s", AgentContextReferenceType.SESSION, null, null, null, null, null, null, null, Map.of());
        AgentContextReference fileRef = new AgentContextReference(
                "f", AgentContextReferenceType.FILE, null, null, null, null, null, null, null, Map.of());
        assertThat(bool("isReadableContextReference", new Class<?>[]{AgentContextReference.class}, sessionRef)).isFalse();
        assertThat(bool("isReadableContextReference", new Class<?>[]{AgentContextReference.class}, fileRef)).isTrue();

        AgentRuntimeState base = state(catalog());
        Map<String, Object> typedPayload = new LinkedHashMap<>();
        typedPayload.put(AgentTurnContextBuilder.CONTEXT_REFERENCES_KEY,
                new AgentContextReferences(List.of(sessionRef, fileRef), 2, false, "hash"));
        AgentRuntimeState typed = new AgentRuntimeState(base.request(),
                new AgentContext(base.request().sessionId(), "", typedPayload), base.catalog(), List.of(), 0);
        assertThat(this.<List<String>>invoke("contextReferenceTypes",
                new Class<?>[]{AgentRuntimeState.class}, typed)).containsExactly("FILE");

        Map<String, Object> rawPayload = new LinkedHashMap<>();
        rawPayload.put(AgentTurnContextBuilder.CONTEXT_REFERENCES_KEY, Map.of("references", List.of(
                Map.of("type", "FILE"), Map.of("type", "SESSION"), Map.of("type", "FILE"), Map.of("x", "y"))));
        AgentRuntimeState raw = new AgentRuntimeState(base.request(),
                new AgentContext(base.request().sessionId(), "", rawPayload), base.catalog(), List.of(), 0);
        assertThat(this.<List<String>>invoke("contextReferenceTypes",
                new Class<?>[]{AgentRuntimeState.class}, raw)).containsExactly("FILE");
        rawPayload.put(AgentTurnContextBuilder.CONTEXT_REFERENCES_KEY, Map.of("references", "bad"));
        raw = new AgentRuntimeState(base.request(),
                new AgentContext(base.request().sessionId(), "", rawPayload), base.catalog(), List.of(), 0);
        assertThat(this.<List<String>>invoke("contextReferenceTypes",
                new Class<?>[]{AgentRuntimeState.class}, raw)).isEmpty();

        assertThat((String) invoke("firstNonBlankString", new Class<?>[]{Object.class}, (Object) null)).isEmpty();
        assertThat((String) invoke("firstNonBlankString", new Class<?>[]{Object.class}, " x ")).isEqualTo("x");
        assertThat((Object) invoke("mapValue", new Class<?>[]{Object.class, String.class}, "bad", "key")).isNull();
        assertThat((Object) invoke("mapValue", new Class<?>[]{Object.class, String.class}, Map.of("key", 1), null))
                .isNull();
        assertThat((Object) invoke("mapValue", new Class<?>[]{Object.class, String.class}, Map.of("key", 1), "key"))
                .isEqualTo(1);

        assertThat(bool("hasReferencedSourceEvidenceObservation",
                new Class<?>[]{AgentRuntimeState.class}, (Object) null)).isFalse();
        assertThat(bool("isReferencedSourceEvidenceObservation",
                new Class<?>[]{AgentRuntimeObservation.class}, (Object) null)).isFalse();
        AgentRuntimeObservation failed = new AgentRuntimeObservation(
                "CALL_RAG", AgentRuntimeObservation.Status.FAILURE, "failed", Map.of());
        assertThat(bool("isReferencedSourceEvidenceObservation",
                new Class<?>[]{AgentRuntimeObservation.class}, failed)).isFalse();
        AgentRuntimeObservation rag = new AgentRuntimeObservation(
                "CALL_RAG", AgentRuntimeObservation.Status.SUCCESS, "ok", Map.of());
        assertThat(bool("isReferencedSourceEvidenceObservation",
                new Class<?>[]{AgentRuntimeObservation.class}, rag)).isTrue();
        AgentRuntimeObservation plain = new AgentRuntimeObservation(
                "SOURCE_READ", AgentRuntimeObservation.Status.SUCCESS, "ok", Map.of());
        assertThat(bool("isReferencedSourceEvidenceObservation",
                new Class<?>[]{AgentRuntimeObservation.class}, plain)).isFalse();
        for (String evidenceKey : List.of("evidenceType", "sources", "sourceCount")) {
            AgentRuntimeObservation evidence = new AgentRuntimeObservation(
                    "SOURCE_READ", AgentRuntimeObservation.Status.SUCCESS, "ok", Map.of(evidenceKey, "value"));
            assertThat(bool("isReferencedSourceEvidenceObservation",
                    new Class<?>[]{AgentRuntimeObservation.class}, evidence)).isTrue();
        }
        AgentRuntimeState observed = new AgentRuntimeState(base.request(), base.context(), base.catalog(),
                List.of(failed, rag), 0);
        assertThat(bool("hasReferencedSourceEvidenceObservation",
                new Class<?>[]{AgentRuntimeState.class}, observed)).isTrue();

        assertThat((String) invoke("repairCodeForFinalAnswerIssue", new Class<?>[]{String.class},
                "MISSING_CONTEXT_EVIDENCE")).isEqualTo("FINAL_ANSWER_MISSING_CONTEXT_EVIDENCE");
        assertThat((String) invoke("repairCodeForFinalAnswerIssue", new Class<?>[]{String.class}, "OTHER"))
                .isEqualTo("FINAL_ANSWER_OFF_QUERY");
        for (String query : List.of("http://x", "https://x", "content", "details", "read", "show")) {
            assertThat(bool("asksForReferencedSourceContent", new Class<?>[]{String.class}, query)).isTrue();
        }
        assertThat(bool("asksForReferencedSourceContent", new Class<?>[]{String.class}, (Object) null)).isFalse();
    }

    private AgentRuntimeState state(AgentCapabilityCatalog catalog) {
        return state("Build regression tests", catalog);
    }

    private boolean bool(String method, Class<?>[] types, Object... arguments) {
        return invoke(method, types, arguments);
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(String methodName, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = AgentRuntimeDecisionRepairService.class.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return (T) method.invoke(service, arguments);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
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

