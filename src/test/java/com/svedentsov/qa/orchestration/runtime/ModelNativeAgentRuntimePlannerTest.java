package com.svedentsov.qa.orchestration.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.SkillInvocationDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import com.svedentsov.qa.shared.llm.LlmProvider;
import com.svedentsov.qa.shared.llm.LlmRequestOptions;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ModelNativeAgentRuntimePlannerTest {

    @Test
    void delegatesToHeuristicPlannerWhenModelPlannerIsDisabled() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of(new AgentInvocationDto(
                "root-cause-analyzer",
                "Root cause analyzer",
                null,
                null,
                null,
                null,
                false
        )));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
                    assertThat(decision.target()).isEqualTo("root-cause-analyzer");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void parsesModelJsonDecisionWhenEnabled() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        properties.setRuntimePlannerCapability(ModelCapability.FAST_RELIABLE);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"type":"CALL_AGENT","target":"root-cause-analyzer","arguments":{"query":"Find RCA"},"rationale":"best match"}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
                    assertThat(decision.target()).isEqualTo("root-cause-analyzer");
                    assertThat(decision.arguments()).containsEntry("query", "Find RCA");
                })
                .verifyComplete();
    }

    @Test
    void safelyRepairsHyphenatedDecisionTypeWhenItMatchesKnownType() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"type":"call-agent","target":"root-cause-analyzer","arguments":{"query":"Find RCA"},"rationale":"safe fuzzy type"}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
                    assertThat(decision.target()).isEqualTo("root-cause-analyzer");
                })
                .verifyComplete();
    }

    @Test
    void delegatedRuntimeWithSingleAgentMentionCallsAgentWithoutLlmPlanner() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(
                "используй вызов целевого агента read-only-checklist\n\nЗадача: compare child results for COMPLEX_E2E_PARALLEL_FIX",
                List.of(new AgentInvocationDto(
                        "read-only-checklist",
                        "read-only-checklist",
                        "Делегированный специализированный подагент",
                        null,
                        null,
                        null,
                        List.of(),
                        false
                ))
        );

        StepVerifier.create(planner.decide(state(
                        request,
                        catalog(agent("read-only-checklist")),
                        List.of(),
                        0,
                        Map.of(AgentSubtaskService.DELEGATED_RUNTIME_KEY, true)
                )))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
                    assertThat(decision.target()).isEqualTo("read-only-checklist");
                    assertThat(decision.arguments())
                            .containsEntry("delegatedRuntime", true)
                            .containsEntry("explicitAgentMention", true);
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void delegatedRuntimeUsesSubagentTargetWhenMentionIsFilteredFromCatalog() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        String subtask = "compare child results for COMPLEX_E2E_PARALLEL_FIX";
        UniversalRequest request = request(
                "используй вызов целевого агента read-only-checklist\n\nЗадача: " + subtask,
                List.of(new AgentInvocationDto(
                        "read-only-checklist",
                        "read-only-checklist",
                        "Делегированный специализированный подагент",
                        null,
                        null,
                        null,
                        List.of(),
                        false
                ))
        );

        StepVerifier.create(planner.decide(state(
                        request,
                        catalog(),
                        List.of(),
                        0,
                        Map.of(
                                AgentSubtaskService.DELEGATED_RUNTIME_KEY, true,
                                "subagentTarget", "read-only-checklist",
                                "subtask", subtask
                        )
                )))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
                    assertThat(decision.target()).isEqualTo("read-only-checklist");
                    assertThat(decision.arguments())
                            .containsEntry("delegatedRuntime", true)
                            .containsEntry("explicitAgentMention", true)
                            .containsEntry("subtask", subtask);
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void delegatedRuntimeFinalizesSuccessfulAgentObservationWithoutLlmPlanner() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        String checklist = "### Read-only agent checklist\n\nСтатус: read-only маршрут выполнен.";
        UniversalRequest request = request(
                "используй вызов целевого агента read-only-checklist\n\nЗадача: compare child results",
                List.of(new AgentInvocationDto(
                        "read-only-checklist",
                        "read-only-checklist",
                        "Делегированный специализированный подагент",
                        null,
                        null,
                        null,
                        List.of(),
                        false
                ))
        );

        StepVerifier.create(planner.decide(state(
                        request,
                        catalog(agent("read-only-checklist")),
                        List.of(new AgentRuntimeObservation(
                                "read-only-checklist",
                                AgentRuntimeObservation.Status.SUCCESS,
                                checklist,
                                Map.of()
                        )),
                        1,
                        Map.of(
                                AgentSubtaskService.DELEGATED_RUNTIME_KEY, true,
                                "subagentTarget", "read-only-checklist"
                        )
                )))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
                    assertThat(decision.arguments()).containsEntry("answer", checklist);
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void returnsDeterministicRepairForContentPolicyBlock() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("The request was blocked by policy due to content policy restrictions."));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimePlannerRepairException.class);
                    AgentRuntimePlannerRepairException repair = (AgentRuntimePlannerRepairException) error;
                    assertThat(repair.observation().details())
                            .containsEntry("repairCode", "CONTENT_POLICY_BLOCK")
                            .containsEntry("deterministicFailure", true);
                })
                .verify();
    }

    @Test
    void routesDocumentContentLookupToRagWithoutModelCall() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request("что содержит файл RAG_FAST_INDEX_MARKER_20260624235844?", List.of());

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_RAG);
                    assertThat(decision.arguments()).containsEntry("query", request.query());
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void returnsRagObservationForDocumentContentLookupWithoutModelCall() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request("что содержит файл RAG_FAST_INDEX_MARKER_20260624235844?", List.of());
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.SUCCESS,
                "Bronze plan: SLA 12 hours, owner Support A.",
                Map.of("sourceCount", 1)
        );

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")), List.of(observation), 1)))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
                    assertThat(decision.arguments().get("answer")).asString().contains("Bronze plan");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void returnsUnsupportedRagObservationForDocumentContentLookupWithoutModelCall() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request("что содержит файл RAG_FAST_INDEX_MARKER_20260624235844?", List.of());
        AgentRuntimeObservation observation = AgentRuntimeObservation.unsupported(
                "CALL_RAG",
                "Локальная проверка базы знаний выполнена, но подходящих источников для ответа не найдено. "
                        + "Выберите файл или страницу знаний, добавьте источник в базу знаний или уточните запрос."
        );

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")), List.of(observation), 1)))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
                    assertThat(decision.arguments().get("answer")).asString()
                            .contains("Локальная проверка базы знаний выполнена")
                            .doesNotContain("не найден быстрый RAG-ответ")
                            .doesNotContain("Я не нашел информации");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void slashCustomAgentMentionRoutesWithoutModelPlannerCall() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        properties.setRuntimePlannerCapability(ModelCapability.FAST_RELIABLE);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        AgentInvocationDto customAgent = new AgentInvocationDto(
                "custom-beta",
                "Custom Beta",
                "UI-selected custom agent",
                "Answer as beta",
                null,
                List.of(),
                List.of(),
                true
        );
        UniversalRequest request = request("/Custom Beta run the selected custom agent", List.of(customAgent));

        StepVerifier.create(planner.decide(state(request, catalog(customAgent("custom-beta")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
                    assertThat(decision.target()).isEqualTo("custom-beta");
                    assertThat(decision.rationale()).contains("косую черту");
                    assertThat(decision.arguments())
                            .containsEntry("query", request.query())
                            .containsEntry("explicitAgentMention", true);
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void slashCustomAgentObservationFinalizesWithoutModelPlannerCall() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        properties.setRuntimePlannerCapability(ModelCapability.FAST_RELIABLE);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        AgentInvocationDto customAgent = new AgentInvocationDto(
                "custom-beta",
                "Custom Beta",
                "UI-selected custom agent",
                "Answer as beta",
                null,
                List.of(),
                List.of(),
                true
        );
        UniversalRequest request = request("/Custom Beta run the selected custom agent", List.of(customAgent));
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "custom-beta",
                AgentRuntimeObservation.Status.SUCCESS,
                "CUSTOM_BETA_DONE",
                Map.of("customAgentId", "custom-beta")
        );

        StepVerifier.create(planner.decide(state(
                        request,
                        catalog(customAgent("custom-beta")),
                        List.of(observation),
                        1
                )))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
                    assertThat(decision.arguments()).containsEntry("answer", "CUSTOM_BETA_DONE");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void slashSystemAgentInvocationRoutesWithoutModelPlannerCall() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        properties.setRuntimePlannerCapability(ModelCapability.FAST_RELIABLE);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request("/read-only-checklist build a runtime checklist", List.of());

        StepVerifier.create(planner.decide(state(request, catalog(agent("read-only-checklist")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
                    assertThat(decision.target()).isEqualTo("read-only-checklist");
                    assertThat(decision.rationale()).contains("косую черту");
                    assertThat(decision.arguments())
                            .containsEntry("query", request.query())
                            .containsEntry("explicitAgentMention", true);
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void slashSystemAgentObservationFinalizesWithoutModelPlannerCall() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        properties.setRuntimePlannerCapability(ModelCapability.FAST_RELIABLE);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request("/read-only-checklist build a runtime checklist", List.of());
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "read-only-checklist",
                AgentRuntimeObservation.Status.SUCCESS,
                "READ_ONLY_SLASH_DONE",
                Map.of()
        );

        StepVerifier.create(planner.decide(state(
                        request,
                        catalog(agent("read-only-checklist")),
                        List.of(observation),
                        1
                )))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
                    assertThat(decision.arguments()).containsEntry("answer", "READ_ONLY_SLASH_DONE");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void attachesProviderUsageToModelDecisionWhenAvailable() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        properties.setRuntimePlannerCapability(ModelCapability.FAST_RELIABLE);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse("""
                        {"type":"CALL_AGENT","target":"root-cause-analyzer","arguments":{"query":"Find RCA"},"rationale":"best match"}
                        """, 120, 34)));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
                    assertThat(decision.providerUsage()).isNotNull();
                    assertThat(decision.providerUsage().promptTokens()).isEqualTo(120);
                    assertThat(decision.providerUsage().completionTokens()).isEqualTo(34);
                    assertThat(decision.providerUsage().source()).isEqualTo("runtime-planner");
                })
                .verifyComplete();
    }

    @Test
    void explicitSessionSearchRequestReturnsSessionSearchDecisionWithoutLlm() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request("use session_search query livevectorindex1782611048482 limit 2", List.of());

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.SESSION_SEARCH);
                    assertThat(decision.target()).isEqualTo("SESSION_SEARCH");
                    assertThat(decision.arguments())
                            .containsEntry("query", "livevectorindex1782611048482")
                            .containsEntry("limit", 2)
                            .containsEntry("explicitSessionSearch", true);
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void explicitSessionSearchObservationFinalizesFromPlannerOnlyContentWithoutLlm() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request("use session_search query livevectorindex1782611048482 limit 2", List.of());
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "SESSION_SEARCH",
                AgentRuntimeObservation.Status.SUCCESS,
                "Векторный поиск по сессии нашел 1 подходящих сообщений.",
                Map.of("source", "databaseVector", "contentRedacted", true),
                "tool",
                "SESSION_SEARCH",
                "Векторный поиск по сессии нашел 1 подходящих сообщений. Содержимое скрыто из трассы.",
                "Результаты поиска по сессии для запроса livevectorindex1782611048482:\n1. USER livevectorindex1782611048482"
        );

        StepVerifier.create(planner.decide(state(
                        request,
                        catalog(agent("root-cause-analyzer")),
                        List.of(observation),
                        1
                )))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
                    assertThat(decision.arguments().get("answer").toString())
                            .contains("Результат поиска по сессии")
                            .contains("livevectorindex1782611048482");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void explicitSkillViewRequestReturnsSkillViewDecisionWithoutLlm() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request("use skill_view target skill:api-e2e", List.of());

        StepVerifier.create(planner.decide(state(request, catalog(skill("api-e2e", "API E2E skill")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.SKILL_VIEW);
                    assertThat(decision.target()).isEqualTo("skill:api-e2e");
                    assertThat(decision.arguments())
                            .containsEntry("explicitSkillView", true)
                            .containsEntry("requestedTarget", "skill:api-e2e");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void explicitSkillViewRequestForUnknownTargetReturnsTypedRepairWithoutLlm() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request("use skill_view target skill:missing", List.of());

        assertThatThrownBy(() -> planner.decide(state(request, catalog(skill("api-e2e", "API E2E skill")))))
                .isInstanceOf(AgentRuntimePlannerRepairException.class)
                .satisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimePlannerRepairException.class);
                    AgentRuntimePlannerRepairException repair = (AgentRuntimePlannerRepairException) error;
                    assertThat(repair.observation().summary())
                            .contains("недоступный навык агентского режима")
                            .contains("skill:missing");
                    assertThat(repair.observation().details())
                            .containsEntry("decisionType", "SKILL_VIEW")
                            .containsEntry("target", "skill:missing")
                            .containsEntry("allowedTargets", List.of("skill:api-e2e"))
                            .containsEntry("repairable", true);
                });

        verifyNoInteractions(llmClient);
    }

    @Test
    void explicitSkillViewObservationFinalizesFromRedactedTraceContentWithoutLlm() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request("use skill_view target skill:api-e2e", List.of());
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "SKILL_VIEW",
                AgentRuntimeObservation.Status.SUCCESS,
                "Навык API E2E skill загружен для планировщика.",
                Map.of("contentRedacted", true, "skillUsage", Map.of("eventType", "SKILL_VIEW")),
                "tool",
                "skill:api-e2e",
                "Навык API E2E skill загружен для планировщика. Содержимое скрыто из трассы.",
                "SECRET_SKILL_MD_CONTENT"
        );

        StepVerifier.create(planner.decide(state(
                        request,
                        catalog(skill("api-e2e", "API E2E skill")),
                        List.of(observation),
                        1
                )))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
                    assertThat(decision.arguments().get("answer").toString())
                            .contains("Результат просмотра навыка")
                            .contains("Содержимое скрыто из трассы")
                            .doesNotContain("SECRET_SKILL_MD_CONTENT");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void usesOpenAiProviderToolsWhenEnabled() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        properties.setRuntimePlannerCapability(ModelCapability.FAST_RELIABLE);
        properties.setRuntimePlannerProvider(LlmProvider.OPENAI);
        properties.setRuntimePlannerModelName("gpt-4.1-mini");
        properties.setRuntimePlannerProviderToolsEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(
                anyString(),
                eq(ModelCapability.FAST_RELIABLE),
                any(LlmRequestOptions.class)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse("""
                        {"response_id":"resp_provider_000","tool_calls":[{"id":"call_provider_123","responseItemId":"fc_provider_123","type":"function","function":{"name":"CALL_AGENT","arguments":"{\\\"target\\\":\\\"root-cause-analyzer\\\",\\\"query\\\":\\\"Find RCA\\\"}"}}]}
                        """, 200, 40, "resp_provider_000")));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
                    assertThat(decision.target()).isEqualTo("root-cause-analyzer");
                    assertThat(decision.arguments())
                            .containsEntry("providerNativeToolCall", true)
                            .containsEntry("providerToolCallId", "call_provider_123")
                            .containsEntry("providerToolName", "CALL_AGENT")
                            .containsEntry("providerResponseId", "resp_provider_000")
                            .containsEntry("providerResponseItemId", "fc_provider_123");
                    assertThat(decision.providerUsage()).isNotNull();
                    assertThat(decision.providerUsage().promptTokens()).isEqualTo(200);
                    assertThat(decision.providerUsage().completionTokens()).isEqualTo(40);
                })
                .verifyComplete();

        ArgumentCaptor<LlmRequestOptions> optionsCaptor = ArgumentCaptor.forClass(LlmRequestOptions.class);
        verify(llmClient).callForJsonWithTokenUsage(
                anyString(),
                eq(ModelCapability.FAST_RELIABLE),
                optionsCaptor.capture());
        LlmRequestOptions options = optionsCaptor.getValue();
        assertThat(options.isOpenAi()).isTrue();
        assertThat(options.modelName()).isEqualTo("gpt-4.1-mini");
        assertThat(options.json()).isFalse();
        assertThat(options.hasTools()).isTrue();
        assertThat(options.toolChoice()).isEqualTo("required");
        assertThat(options.tools())
                .extracting(tool -> tool.get("name"))
                .contains("CALL_AGENT", "FINAL_ANSWER", "CALL_RAG");
    }

    @Test
    @SuppressWarnings("unchecked")
    void enrichesProviderToolSchemasFromFrozenCatalogTargets() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        properties.setRuntimePlannerCapability(ModelCapability.FAST_RELIABLE);
        properties.setRuntimePlannerProvider(LlmProvider.OPENAI);
        properties.setRuntimePlannerModelName("gpt-4.1-mini");
        properties.setRuntimePlannerProviderToolsEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        AgentCapability unavailableAgent = new AgentCapability(
                "jira-ticket-creator",
                AgentCapabilityType.TOOL_AGENT,
                "Jira writer",
                CapabilityProfile.AGENT,
                false,
                true,
                true,
                CapabilityAvailability.requiresConfiguration("jira", "missing token"),
                Map.of(),
                List.of("jira")
        );

        when(llmClient.callForJsonWithTokenUsage(
                anyString(),
                eq(ModelCapability.FAST_RELIABLE),
                any(LlmRequestOptions.class)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse("""
                        {"tool_calls":[{"id":"call_final_001","type":"function","function":{"name":"FINAL_ANSWER","arguments":"{\\\"answer\\\":\\\"done\\\"}"}}]}
                        """, 12, 3)));

        AgentCapabilityCatalog catalog = catalog(
                agent("root-cause-analyzer"),
                unavailableAgent,
                pipeline("release-readiness-pipeline", false),
                skill("api-e2e", "API E2E skill")
        );

        StepVerifier.create(planner.decide(state(request(List.of()), catalog)))
                .assertNext(decision -> assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER))
                .verifyComplete();

        ArgumentCaptor<LlmRequestOptions> optionsCaptor = ArgumentCaptor.forClass(LlmRequestOptions.class);
        verify(llmClient).callForJsonWithTokenUsage(
                anyString(),
                eq(ModelCapability.FAST_RELIABLE),
                optionsCaptor.capture());

        List<Map<String, Object>> tools = optionsCaptor.getValue().tools();
        Map<String, Object> callAgentTarget = targetSchema(toolByName(tools, "CALL_AGENT"));
        Map<String, Object> pipelineTarget = targetSchema(toolByName(tools, "CALL_PIPELINE"));
        Map<String, Object> skillTarget = targetSchema(toolByName(tools, "SKILL_VIEW"));

        assertThat((List<String>) callAgentTarget.get("enum"))
                .containsExactly("root-cause-analyzer")
                .doesNotContain("jira-ticket-creator");
        assertThat((String) callAgentTarget.get("description"))
                .contains("toolsetFingerprint=" + catalog.toolsetFingerprint());
        assertThat((List<String>) pipelineTarget.get("enum"))
                .containsExactly("release-readiness-pipeline");
        assertThat((List<String>) skillTarget.get("enum"))
                .containsExactly("skill:api-e2e");
    }

    @Test
    @SuppressWarnings("unchecked")
    void usesOpenAiProviderToolResultContinuationWhenObservationHasProviderMetadata() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        properties.setRuntimePlannerCapability(ModelCapability.FAST_RELIABLE);
        properties.setRuntimePlannerProvider(LlmProvider.OPENAI);
        properties.setRuntimePlannerModelName("gpt-4.1-mini");
        properties.setRuntimePlannerProviderToolsEnabled(true);
        properties.setRuntimePlannerProviderStatefulContinuationEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "root-cause-analyzer",
                AgentRuntimeObservation.Status.SUCCESS,
                "RCA complete",
                Map.of(
                        "providerNativeToolCall", true,
                        "providerToolCallId", "call_provider_123",
                        "providerToolName", "CALL_AGENT",
                        "providerResponseId", "resp_provider_001",
                        "providerResponseItemId", "fc_001"
                ),
                "tool",
                "root-cause-analyzer",
                "RCA complete",
                "Root cause was a missing retry guard."
        );

        when(llmClient.callForJsonWithTokenUsage(
                anyString(),
                eq(ModelCapability.FAST_RELIABLE),
                any(LlmRequestOptions.class)))
                .thenReturn(Mono.just(new UnifiedLlmClient.TokenUsageResponse("""
                        {"tool_calls":[{"id":"call_final_001","type":"function","function":{"name":"FINAL_ANSWER","arguments":"{\\\"answer\\\":\\\"RCA complete\\\"}"}}]}
                        """, 150, 20, "resp_provider_002")));

        StepVerifier.create(planner.decide(state(
                        request,
                        catalog(agent("root-cause-analyzer")),
                        List.of(observation),
                        1
                )))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
                    assertThat(decision.arguments()).containsEntry("answer", "RCA complete");
                    assertThat(decision.providerUsage()).isNotNull();
                })
                .verifyComplete();

        ArgumentCaptor<LlmRequestOptions> optionsCaptor = ArgumentCaptor.forClass(LlmRequestOptions.class);
        verify(llmClient).callForJsonWithTokenUsage(
                anyString(),
                eq(ModelCapability.FAST_RELIABLE),
                optionsCaptor.capture());
        LlmRequestOptions options = optionsCaptor.getValue();
        assertThat(options.store()).isTrue();
        assertThat(options.previousResponseId()).isEqualTo("resp_provider_001");
        assertThat(options.inputItems()).hasSize(1);
        Map<String, Object> inputItem = options.inputItems().get(0);
        assertThat(inputItem)
                .containsEntry("type", "function_call_output")
                .containsEntry("call_id", "call_provider_123");
        assertThat((String) inputItem.get("output"))
                .contains("RCA complete")
                .contains("Root cause was a missing retry guard");
        assertThat(options.hasTools()).isTrue();
        assertThat(options.json()).isFalse();
    }

    @Test
    void parsesProviderNativeToolCallDecisionWhenEnabled() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"tool_calls":[{"id":"call_planner_001","type":"function","function":{"name":"CALL_AGENT","arguments":"{\\\"target\\\":\\\"root-cause-analyzer\\\",\\\"query\\\":\\\"Find RCA\\\"}"}}]}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
                    assertThat(decision.target()).isEqualTo("root-cause-analyzer");
                    assertThat(decision.rationale()).contains("call_planner_001");
                    assertThat(decision.arguments())
                            .containsEntry("query", "Find RCA")
                            .containsEntry("providerNativeToolCall", true)
                            .containsEntry("providerToolCallId", "call_planner_001")
                            .containsEntry("providerToolName", "CALL_AGENT");
                })
                .verifyComplete();
    }

    @Test
    void returnsRepairSignalWhenProviderNativeToolCallHasNoId() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"tool_calls":[{"type":"function","function":{"name":"CALL_AGENT","arguments":{"target":"root-cause-analyzer","query":"Find RCA"}}}]}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimePlannerRepairException.class);
                    AgentRuntimePlannerRepairException repair = (AgentRuntimePlannerRepairException) error;
                    assertThat(repair.observation().summary()).contains("без id");
                    assertThat(repair.observation().details())
                            .containsEntry("repairCode", "PROVIDER_TOOL_CALL_ID_REQUIRED")
                            .containsEntry("providerToolName", "CALL_AGENT");
                    assertThat(repair.observation().messageLike())
                            .containsEntry("role", "tool")
                            .containsEntry("name", "RUNTIME_PLANNER_REPAIR");
                })
                .verify();
    }

    @Test
    void returnsRepairSignalWhenProviderNativeToolCallArgumentsAreInvalid() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"tool_calls":[{"id":"call_bad_args","type":"function","function":{"name":"CALL_AGENT","arguments":"not-json"}}]}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimePlannerRepairException.class);
                    AgentRuntimePlannerRepairException repair = (AgentRuntimePlannerRepairException) error;
                    assertThat(repair.observation().summary()).contains("некорректным JSON аргументов");
                    assertThat(repair.observation().details())
                            .containsEntry("repairCode", "PROVIDER_TOOL_CALL_ARGUMENTS_INVALID")
                            .containsEntry("providerToolCallId", "call_bad_args")
                            .containsEntry("argumentsRedacted", true);
                })
                .verify();
    }

    @Test
    void returnsRepairSignalWhenProviderNativeToolCallHasNoFunctionName() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"tool_calls":[{"id":"call_missing_name","type":"function","function":{"arguments":{"target":"root-cause-analyzer"}}}]}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimePlannerRepairException.class);
                    AgentRuntimePlannerRepairException repair = (AgentRuntimePlannerRepairException) error;
                    assertThat(repair.observation().details())
                            .containsEntry("repairCode", "PROVIDER_TOOL_CALL_NAME_REQUIRED")
                            .containsEntry("providerToolCallId", "call_missing_name");
                })
                .verify();
    }

    @Test
    void returnsRepairSignalWhenProviderNativeToolCallArgumentsAreNotObject() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"tool_calls":[{"id":"call_array_args","type":"function","function":{"name":"CALL_AGENT","arguments":["root-cause-analyzer"]}}]}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimePlannerRepairException.class);
                    AgentRuntimePlannerRepairException repair = (AgentRuntimePlannerRepairException) error;
                    assertThat(repair.observation().details())
                            .containsEntry("repairCode", "PROVIDER_TOOL_CALL_ARGUMENTS_OBJECT_REQUIRED")
                            .containsEntry("argumentNodeType", "ARRAY")
                            .containsEntry("argumentsRedacted", true);
                })
                .verify();
    }

    @Test
    void returnsRepairSignalWhenProviderReturnsMultipleToolCalls() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"tool_calls":[
                  {"id":"call_1","type":"function","function":{"name":"CALL_AGENT","arguments":{"target":"root-cause-analyzer"}}},
                  {"id":"call_2","type":"function","function":{"name":"CALL_RAG","arguments":{"query":"context"}}}
                ]}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimePlannerRepairException.class);
                    AgentRuntimePlannerRepairException repair = (AgentRuntimePlannerRepairException) error;
                    assertThat(repair.observation().details())
                            .containsEntry("repairCode", "PROVIDER_SINGLE_TOOL_CALL_REQUIRED")
                            .containsEntry("toolCallCount", 2);
                })
                .verify();
    }

    @Test
    void returnsRepairSignalWhenModelSelectsUnavailableAgent() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"type":"CALL_AGENT","target":"unknown-agent","arguments":{},"rationale":"guess"}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimePlannerRepairException.class);
                    AgentRuntimePlannerRepairException repair = (AgentRuntimePlannerRepairException) error;
                    assertThat(repair.observation().summary())
                            .contains("недоступного или невыполнимого агента");
                    assertThat(repair.observation().messageLike())
                            .containsEntry("role", "tool")
                            .containsEntry("name", "RUNTIME_PLANNER_REPAIR");
                })
                .verify();
    }

    @Test
    void returnsRepairSignalForMalformedPlannerJson() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("I should call a tool, but no JSON is present."));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimePlannerRepairException.class);
                    AgentRuntimePlannerRepairException repair = (AgentRuntimePlannerRepairException) error;
                    assertThat(repair.observation().summary()).contains("некорректное JSON-решение");
                    assertThat(repair.observation().details()).containsEntry("repairable", true);
                })
                .verify();
    }

    @Test
    void returnsRepairSignalForEmptyFinalAnswer() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"type":"FINAL_ANSWER","arguments":{"answer":""},"rationale":"thinking only"}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimePlannerRepairException.class);
                    AgentRuntimePlannerRepairException repair = (AgentRuntimePlannerRepairException) error;
                    assertThat(repair.observation().details()).containsEntry("decisionType", "FINAL_ANSWER");
                    assertThat(repair.observation().messageContent()).isNotBlank();
                })
                .verify();
    }

    @Test
    void returnsRepairSignalForThinkingOnlyFinalAnswer() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"type":"FINAL_ANSWER","arguments":{"answer":"I need to use a tool first."},"rationale":"thinking"}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimePlannerRepairException.class);
                    AgentRuntimePlannerRepairException repair = (AgentRuntimePlannerRepairException) error;
                    assertThat(repair.observation().details()).containsEntry("decisionType", "FINAL_ANSWER");
                })
                .verify();
    }

    @Test
    void returnsRepairSignalWhenToolCallIsReturnedAsFinalAnswerText() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"type":"FINAL_ANSWER","arguments":{"answer":"{\\\"tool_calls\\\":[{\\\"id\\\":\\\"call_1\\\",\\\"function\\\":{\\\"name\\\":\\\"CALL_AGENT\\\",\\\"arguments\\\":{}}}]}"},"rationale":"tool call as data"}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimePlannerRepairException.class);
                    AgentRuntimePlannerRepairException repair = (AgentRuntimePlannerRepairException) error;
                    assertThat(repair.observation().summary()).contains("вызов инструмента как текст");
                    assertThat(repair.observation().details())
                            .containsEntry("repairCode", "TOOL_CALL_AS_DATA")
                            .containsEntry("answerRedacted", true);
                })
                .verify();
    }

    @Test
    void parsesExecutablePipelineDecisionWhenEnabled() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"type":"CALL_PIPELINE","target":"release-readiness-pipeline","arguments":{"query":"Check release"},"rationale":"pipeline match"}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(pipeline("release-readiness-pipeline", false)))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_PIPELINE);
                    assertThat(decision.target()).isEqualTo("release-readiness-pipeline");
                })
                .verifyComplete();
    }

    @Test
    void explicitPipelineTargetBypassesModelPlanner() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(
                "use call pipeline target knowledge-ci-cd-pipeline approval test",
                List.of()
        );

        StepVerifier.create(planner.decide(state(request, catalog(pipeline("knowledge-ci-cd-pipeline", true)))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_PIPELINE);
                    assertThat(decision.target()).isEqualTo("knowledge-ci-cd-pipeline");
                    assertThat(decision.rationale()).contains("явно указана цель-конвейер");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void namedPipelineInRussianRunPromptBypassesModelPlanner() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(
                "запусти knowledge-ci-cd-pipeline для проверки approval-flow",
                List.of()
        );

        StepVerifier.create(planner.decide(state(request, catalog(pipeline("knowledge-ci-cd-pipeline", true)))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_PIPELINE);
                    assertThat(decision.target()).isEqualTo("knowledge-ci-cd-pipeline");
                    assertThat(decision.arguments())
                            .containsEntry("query", "запусти knowledge-ci-cd-pipeline для проверки approval-flow");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void explicitPipelineTargetCarriesApprovalTtlSeconds() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(
                "use call pipeline target knowledge-ci-cd-pipeline approval ttl seconds 2",
                List.of()
        );

        StepVerifier.create(planner.decide(state(request, catalog(pipeline("knowledge-ci-cd-pipeline", true)))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_PIPELINE);
                    assertThat(decision.target()).isEqualTo("knowledge-ci-cd-pipeline");
                    assertThat(decision.arguments())
                            .containsEntry("query", "use call pipeline target knowledge-ci-cd-pipeline approval ttl seconds 2")
                            .containsEntry("approvalTtlSeconds", 2);
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void explicitPipelineTargetCarriesApprover() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(
                "use call pipeline target knowledge-ci-cd-pipeline approver qa-lead",
                List.of()
        );

        StepVerifier.create(planner.decide(state(request, catalog(pipeline("knowledge-ci-cd-pipeline", true)))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_PIPELINE);
                    assertThat(decision.target()).isEqualTo("knowledge-ci-cd-pipeline");
                    assertThat(decision.arguments())
                            .containsEntry("query", "use call pipeline target knowledge-ci-cd-pipeline approver qa-lead")
                            .containsEntry("approver", "qa-lead");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    @SuppressWarnings("unchecked")
    void explicitReadOnlyChecklistTargetCarriesTypedArgumentsAndRuntimeHold() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        String query = "use call agent target read-only-checklist runtime hold ms 2500 for steer consumption";
        UniversalRequest request = request(query, List.of());

        StepVerifier.create(planner.decide(state(request, catalog(agent("read-only-checklist")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
                    assertThat(decision.target()).isEqualTo("read-only-checklist");
                    assertThat(decision.arguments())
                            .containsEntry("query", query)
                            .containsEntry("runtimeHoldMs", 2500)
                            .doesNotContainKeys("userQuestion", "technicalContext");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void explicitAgentCallWithSelectedFileContextBypassesKnowledgeLookup() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        String query = "используй вызов целевого агента read-only-checklist. Задача: проверь файл и выбранный файловый контекст.";
        UniversalRequest request = requestWithFiles(query, List.of(UUID.randomUUID()));

        StepVerifier.create(planner.decide(state(request, catalog(agent("read-only-checklist")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
                    assertThat(decision.target()).isEqualTo("read-only-checklist");
                    assertThat(decision.arguments()).containsEntry("query", query);
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void explicitDelegateTaskTargetBypassesModelPlanner() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        String query = "use delegate_task target read-only-checklist for parent child live proof";
        UniversalRequest request = request(query, List.of());

        StepVerifier.create(planner.decide(state(request, catalog(agent("read-only-checklist")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.DELEGATE_TASK);
                    assertThat(decision.target()).isEqualTo("read-only-checklist");
                    assertThat(decision.rationale()).contains("делегирования подагенту");
                    assertThat(decision.arguments())
                            .containsEntry("query", query)
                            .containsEntry("subtask", query)
                            .containsEntry("explicitDelegation", true)
                            .doesNotContainKeys("userQuestion", "technicalContext");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void explicitParallelDelegationUsesTargetsListWithoutCallingModel() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(
                "use parallel delegation targets: read-only-checklist, root-cause-analyzer; compare the outputs",
                List.of()
        );

        StepVerifier.create(planner.decide(state(request, catalog(
                        agent("read-only-checklist"),
                        agent("root-cause-analyzer")
                ))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.DELEGATE_TASK);
                    assertThat(decision.target()).isEqualTo("read-only-checklist");
                    assertThat(decision.arguments())
                            .containsEntry("parallel", true)
                            .containsEntry("explicitDelegation", true);
                    assertThat(decision.arguments().get("targets"))
                            .isEqualTo(List.of("read-only-checklist", "root-cause-analyzer"));
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void explicitCallAgentTargetWinsWhenTaskTextMentionsDelegation() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        String query = """
                use call agent target read-only-checklist

                Task: use delegate task target read-only-checklist for parent child live proof
                """;
        UniversalRequest request = request(query, List.of());

        StepVerifier.create(planner.decide(state(request, catalog(agent("read-only-checklist")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
                    assertThat(decision.target()).isEqualTo("read-only-checklist");
                    assertThat(decision.arguments())
                            .containsEntry("query", query)
                            .doesNotContainKeys("userQuestion", "technicalContext", "explicitDelegation");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void russianExplicitCallAgentTargetWinsWhenTaskTextMentionsSessionSearch() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        String query = """
                используй вызов целевого агента read-only-checklist.

                Задача: опиши риск регрессии, связанный с поиском по сессии, но не запускай поиск.
                """;
        UniversalRequest request = request(query, List.of());

        StepVerifier.create(planner.decide(state(request, catalog(agent("read-only-checklist")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
                    assertThat(decision.target()).isEqualTo("read-only-checklist");
                    assertThat(decision.arguments()).containsEntry("query", query);
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void explicitDelegateTaskObservationFinalizesWithoutModelPlanner() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(
                "use delegate_task target read-only-checklist for parent child live proof",
                List.of()
        );
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "subagent:read-only-checklist",
                AgentRuntimeObservation.Status.SUCCESS,
                "Child checklist complete.",
                Map.of("childRuntime", true)
        );

        StepVerifier.create(planner.decide(state(
                        request,
                        catalog(agent("read-only-checklist")),
                        List.of(observation),
                        1
                )))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
                    assertThat(decision.arguments().get("answer").toString())
                            .contains("Результат делегированного подагента")
                            .contains("Child checklist complete.");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void explicitCallAgentObservationFinalizesWithoutDelegationWrapper() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request("""
                use call agent target read-only-checklist

                Task: use delegate task target read-only-checklist for parent child live proof
                """, List.of());
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "read-only-checklist",
                AgentRuntimeObservation.Status.SUCCESS,
                "Read-only checklist prepared.",
                Map.of()
        );

        StepVerifier.create(planner.decide(state(
                        request,
                        catalog(agent("read-only-checklist")),
                        List.of(observation),
                        1
                )))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
                    assertThat(decision.arguments().get("answer").toString())
                            .contains("Read-only checklist prepared.")
                            .doesNotContain("Результат делегированного подагента");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void explicitSteerFinalAnswerInstructionBypassesUnreliableModelPlanner() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request("use call agent target read-only-checklist", List.of());
        AgentRuntimeObservation checklist = new AgentRuntimeObservation(
                "read-only-checklist",
                AgentRuntimeObservation.Status.SUCCESS,
                "Read-only checklist prepared.",
                Map.of()
        );
        AgentRuntimeObservation steer = new AgentRuntimeObservation(
                "RUNTIME_CONTROL",
                AgentRuntimeObservation.Status.SUCCESS,
                "Управляющая команда STEER применена.",
                Map.of("type", "STEER"),
                "tool",
                "RUNTIME_CONTROL",
                "Управляющая команда STEER применена. Длина сообщения: 90.",
                "Управляющая команда STEER применена. Инструкция пользователя: final answer must include LIVE_STEER_APPLIED and say compact risk path."
        );

        StepVerifier.create(planner.decide(state(
                        request,
                        catalog(agent("read-only-checklist")),
                        List.of(checklist, steer),
                        2
                )))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
                    assertThat(decision.arguments().get("answer").toString())
                            .contains("LIVE_STEER_APPLIED")
                            .contains("compact risk path");
                })
                .verifyComplete();

        verifyNoInteractions(llmClient);
    }

    @Test
    void parsesCapabilitySearchDecisionWhenEnabled() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"type":"CAPABILITY_SEARCH","arguments":{"query":"release readiness","tag":"pipeline"},"rationale":"discover first"}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CAPABILITY_SEARCH);
                    assertThat(decision.arguments()).containsEntry("query", "release readiness");
                    assertThat(decision.arguments()).containsEntry("tag", "pipeline");
                })
                .verifyComplete();
    }

    @Test
    void parsesSessionSearchDecisionWhenEnabled() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"type":"SESSION_SEARCH","arguments":{"query":"payment retry","limit":3},"rationale":"need prior context"}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.SESSION_SEARCH);
                    assertThat(decision.arguments()).containsEntry("query", "payment retry");
                    assertThat(decision.arguments()).containsEntry("limit", 3);
                })
                .verifyComplete();
    }

    @Test
    void parsesMemoryProposeDecisionWhenEnabled() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"type":"MEMORY_PROPOSE","arguments":{"summary":"Prefer terse QA reports","content":"User prefers terse QA reports"},"rationale":"durable preference"}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.MEMORY_PROPOSE);
                    assertThat(decision.arguments()).containsEntry("summary", "Prefer terse QA reports");
                    assertThat(decision.rationale()).isEqualTo("durable preference");
                })
                .verifyComplete();
    }

    @Test
    void parsesSkillUpdateProposeDecisionWhenEnabled() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"type":"SKILL_UPDATE_PROPOSE","target":"skill:api-e2e","arguments":{"summary":"Add retry checklist","patch":"Add payment retry coverage"},"rationale":"reusable testing procedure"}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(agent("root-cause-analyzer")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.SKILL_UPDATE_PROPOSE);
                    assertThat(decision.target()).isEqualTo("skill:api-e2e");
                    assertThat(decision.arguments()).containsEntry("patch", "Add payment retry coverage");
                })
                .verifyComplete();
    }

    @Test
    void parsesCapabilityDescribeDecisionForKnownCapability() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"type":"CAPABILITY_DESCRIBE","target":"release-readiness-pipeline","arguments":{},"rationale":"confirm scope"}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(pipeline("release-readiness-pipeline", false)))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CAPABILITY_DESCRIBE);
                    assertThat(decision.target()).isEqualTo("release-readiness-pipeline");
                })
                .verifyComplete();
    }

    @Test
    void parsesSkillViewDecisionForSelectedRuntimeSkill() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"type":"SKILL_VIEW","target":"skill:skill-inline","arguments":{},"rationale":"need full skill"}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(skill("skill-inline", "Inline QA Skill")))))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.SKILL_VIEW);
                    assertThat(decision.target()).isEqualTo("skill:skill-inline");
                })
                .verifyComplete();
    }

    @Test
    void returnsRepairSignalWhenSkillViewTargetsUnselectedSkill() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"type":"SKILL_VIEW","target":"skill:unknown","arguments":{},"rationale":"guess"}
                """));

        StepVerifier.create(planner.decide(state(request, catalog(skill("skill-inline", "Inline QA Skill")))))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(AgentRuntimePlannerRepairException.class);
                    AgentRuntimePlannerRepairException repair = (AgentRuntimePlannerRepairException) error;
                    assertThat(repair.observation().summary()).contains("недоступный навык агентского режима");
                    assertThat(repair.observation().details().toString()).contains("skill:skill-inline");
                })
                .verify();
    }

    @Test
    void includesMessageLikeObservationHistoryInPlannerPrompt() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.SUCCESS,
                "Found PSP retry evidence",
                Map.of("sourceCount", 1),
                "tool",
                "CALL_RAG",
                "Use retry coverage for temporary PSP failures."
        );
        AgentConversationMemorySnapshot memorySnapshot = new AgentConversationMemorySnapshot(
                "USER: Prior user goal",
                1,
                false,
                List.of(new AgentRuntimeMessageSummary("USER", "Prior user goal", false)),
                List.of("Prior user goal")
        );
        AgentRuntimeContextCompression compression = new AgentRuntimeContextCompression(
                true,
                20,
                8,
                12,
                12_000,
                42,
                "Compressed old context",
                List.of(new AgentRuntimeMessageSummary("USER", "Recent retained goal", false))
        );
        AgentRuntimePromptBoundaryPolicy policy = new AgentRuntimePromptBoundaryPolicy(
                "turn:session:AGENT:h20:a0:p0:f0:k0",
                "session-turn",
                true,
                true,
                Map.of("historyMessageCount", 20, "capabilityProfile", "AGENT"),
                List.of(AgentTurnContextBuilder.MEMORY_SNAPSHOT_KEY, AgentTurnContextBuilder.SKILL_INDEX_KEY),
                List.of("pastMessages", "systemPrompt", "toolCatalog", "memorySnapshot", "skillIndex"),
                List.of(AgentTurnContextBuilder.CONTEXT_COMPRESSION_KEY, "runtimeObservations"),
                List.of("MEMORY_PROPOSE", "SKILL_UPDATE_PROPOSE"),
                "Frozen boundary for test"
        );

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"type":"FINAL_ANSWER","arguments":{"answer":"Use retry coverage."},"rationale":"observation is enough"}
                """));

        StepVerifier.create(planner.decide(state(
                        request,
                        catalog(agent("root-cause-analyzer")),
                        List.of(observation),
                        1,
                        Map.of(
                                AgentTurnContextBuilder.MEMORY_SNAPSHOT_KEY, memorySnapshot,
                                AgentTurnContextBuilder.CONTEXT_COMPRESSION_KEY, compression,
                                AgentTurnContextBuilder.PROMPT_BOUNDARY_POLICY_KEY, policy
                        )
                )))
                .assertNext(decision -> assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER))
                .verifyComplete();

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(llmClient).callForJsonWithTokenUsage(promptCaptor.capture(), eq(ModelCapability.FAST_RELIABLE));
        assertThat(promptCaptor.getValue())
                .contains("\"message\"")
                .contains("\"role\":\"tool\"")
                .contains("\"name\":\"CALL_RAG\"")
                .contains("Use retry coverage for temporary PSP failures.")
                .contains("\"memorySnapshot\"")
                .contains("Prior user goal")
                .contains("\"contextCompression\"")
                .contains("Compressed old context")
                .contains("\"promptBoundaryPolicy\"")
                .contains("Frozen boundary for test");
    }

    @Test
    void redactsPlannerOnlyObservationContentInPlannerPrompt() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        UniversalRequest request = request(List.of());
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "SKILL_VIEW",
                AgentRuntimeObservation.Status.SUCCESS,
                "Skill loaded",
                Map.of("contentRedacted", true),
                "tool",
                "skill:skill-inline",
                "TRACE_REDACTED_SKILL_CONTENT",
                "SECRET_SKILL_MD_CONTENT_FOR_PLANNER"
        );

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"type":"FINAL_ANSWER","arguments":{"answer":"Use loaded skill."},"rationale":"observation is enough"}
                """));

        StepVerifier.create(planner.decide(state(
                        request,
                        catalog(skill("skill-inline", "Inline QA Skill")),
                        List.of(observation),
                        1
                )))
                .assertNext(decision -> assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER))
                .verifyComplete();

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(llmClient).callForJsonWithTokenUsage(promptCaptor.capture(), eq(ModelCapability.FAST_RELIABLE));
        assertThat(promptCaptor.getValue())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain("SECRET_SKILL_MD_CONTENT_FOR_PLANNER")
                .doesNotContain("TRACE_REDACTED_SKILL_CONTENT");
    }

    @Test
    void includesRedactedSkillIndexWithoutPromptOrSkillContent() {
        UnifiedLlmClient llmClient = mock(UnifiedLlmClient.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModelPlannerEnabled(true);
        ModelNativeAgentRuntimePlanner planner = planner(llmClient, properties);
        SkillInvocationDto inlineSkill = new SkillInvocationDto(
                "skill-inline",
                "API E2E skill",
                "Use for API E2E design",
                "SECRET_SKILL_MD_CONTENT",
                "https://secret.example/skill.md",
                "v1"
        );
        AgentInvocationDto customAgent = new AgentInvocationDto(
                "custom-qa",
                "Custom QA",
                "QA custom agent",
                "SECRET_CUSTOM_AGENT_PROMPT",
                "qa-model",
                List.of(inlineSkill),
                List.of("persisted-skill"),
                true
        );
        UniversalRequest request = request(List.of(customAgent));
        AgentRuntimeSkillIndex skillIndex = new AgentRuntimeSkillIndexService().index(request);

        when(llmClient.callForJsonWithTokenUsage(anyString(), eq(ModelCapability.FAST_RELIABLE))).thenReturn(tokenUsage("""
                {"type":"FINAL_ANSWER","arguments":{"answer":"Use the indexed skill metadata."},"rationale":"metadata is enough"}
                """));

        StepVerifier.create(planner.decide(state(
                        request,
                        catalog(agent("custom-qa")),
                        List.of(),
                        0,
                        Map.of(AgentTurnContextBuilder.SKILL_INDEX_KEY, skillIndex)
                )))
                .assertNext(decision -> assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER))
                .verifyComplete();

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(llmClient).callForJsonWithTokenUsage(promptCaptor.capture(), eq(ModelCapability.FAST_RELIABLE));
        assertThat(promptCaptor.getValue())
                .contains("\"skillIndex\"")
                .contains("API E2E skill")
                .contains("promptRedacted")
                .contains("contentRedacted")
                .contains("persisted-skill")
                .doesNotContain("SECRET_SKILL_MD_CONTENT")
                .doesNotContain("https://secret.example/skill.md")
                .doesNotContain("SECRET_CUSTOM_AGENT_PROMPT");
    }

    private Mono<UnifiedLlmClient.TokenUsageResponse> tokenUsage(String text) {
        return Mono.just(new UnifiedLlmClient.TokenUsageResponse(text, 0, 0));
    }

    private ModelNativeAgentRuntimePlanner planner(UnifiedLlmClient llmClient, AgentWorkflowProperties properties) {
        ObjectMapper objectMapper = new ObjectMapper();
        return new ModelNativeAgentRuntimePlanner(
                llmClient,
                objectMapper,
                new JsonExtractorUtil(objectMapper),
                new DefaultAgentRuntimePlanner(),
                properties
        );
    }

    private AgentRuntimeState state(UniversalRequest request, AgentCapabilityCatalog catalog) {
        return state(request, catalog, List.of(), 0);
    }

    private AgentRuntimeState state(
            UniversalRequest request,
            AgentCapabilityCatalog catalog,
            List<AgentRuntimeObservation> observations,
            int iteration
    ) {
        return state(request, catalog, observations, iteration, Map.of());
    }

    private AgentRuntimeState state(
            UniversalRequest request,
            AgentCapabilityCatalog catalog,
            List<AgentRuntimeObservation> observations,
            int iteration,
            Map<String, Object> extraPayload
    ) {
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("query", request.query());
        payload.putAll(extraPayload);
        return new AgentRuntimeState(request, new AgentContext(payload), catalog, observations, iteration);
    }

    private UniversalRequest request(List<AgentInvocationDto> mentions) {
        return request("Build regression tests", mentions);
    }

    private UniversalRequest request(String query, List<AgentInvocationDto> mentions) {
        return new UniversalRequest(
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
                mentions,
                null,
                InteractionMode.AGENT
        );
    }

    private UniversalRequest requestWithFiles(String query, List<UUID> fileIds) {
        return new UniversalRequest(
                query,
                UUID.randomUUID(),
                null,
                null,
                null,
                null,
                null,
                fileIds,
                null,
                null,
                null,
                null,
                InteractionMode.AGENT
        );
    }

    private AgentCapabilityCatalog catalog(AgentCapability... capabilities) {
        List<AgentCapability> visible = Arrays.stream(capabilities)
                .filter(capability -> capability.type() != AgentCapabilityType.PIPELINE && capability.type() != AgentCapabilityType.SKILL)
                .toList();
        List<AgentCapability> deferrable = Arrays.stream(capabilities)
                .filter(capability -> capability.type() == AgentCapabilityType.PIPELINE || capability.type() == AgentCapabilityType.SKILL)
                .toList();
        return new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), visible, deferrable);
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

    private AgentCapability customAgent(String name) {
        return new AgentCapability(
                name,
                AgentCapabilityType.CUSTOM_AGENT,
                "Custom agent",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                CapabilityAvailability.available(),
                Map.of(),
                List.of("custom")
        );
    }

    private AgentCapability pipeline(String name, boolean requiresApproval) {
        return new AgentCapability(
                name,
                AgentCapabilityType.PIPELINE,
                "Pipeline",
                CapabilityProfile.AGENT,
                false,
                true,
                requiresApproval,
                CapabilityAvailability.available(),
                Map.of(),
                List.of("pipeline")
        );
    }

    private AgentCapability skill(String id, String name) {
        return new AgentCapability(
                "skill:" + id,
                AgentCapabilityType.SKILL,
                "Runtime skill",
                CapabilityProfile.AGENT,
                false,
                true,
                false,
                CapabilityAvailability.available(),
                Map.of("id", id, "name", name, "ownerAgent", "custom-qa"),
                List.of("skill")
        );
    }

    private Map<String, Object> toolByName(List<Map<String, Object>> tools, String name) {
        return tools.stream()
                .filter(tool -> name.equals(tool.get("name")))
                .findFirst()
                .orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> targetSchema(Map<String, Object> tool) {
        Map<String, Object> parameters = (Map<String, Object>) tool.get("parameters");
        Map<String, Object> properties = (Map<String, Object>) parameters.get("properties");
        return (Map<String, Object>) properties.get("target");
    }
}
