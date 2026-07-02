package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultAgentRuntimePlannerTest {

    private final DefaultAgentRuntimePlanner planner = new DefaultAgentRuntimePlanner();

    @Test
    void selectsExplicitNonCustomAvailableAgentMention() {
        UniversalRequest request = request(List.of(new AgentInvocationDto(
                "root-cause-analyzer",
                "Root cause analyzer",
                null,
                null,
                null,
                null,
                false
        )));
        AgentRuntimeState state = new AgentRuntimeState(
                request,
                new AgentContext(Map.of("query", request.query())),
                catalog(agent("root-cause-analyzer", AgentCapabilityType.SYSTEM_AGENT, false)),
                List.of(),
                0
        );

        StepVerifier.create(planner.decide(state))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
                    assertThat(decision.target()).isEqualTo("root-cause-analyzer");
                    assertThat(decision.arguments()).containsEntry("query", request.query());
                })
                .verifyComplete();
    }

    @Test
    void selectsExplicitCustomAgentMention() {
        UniversalRequest request = request(List.of(new AgentInvocationDto(
                "local-agent",
                "Local agent",
                null,
                "Use local instructions",
                null,
                null,
                true
        )));
        AgentRuntimeState state = new AgentRuntimeState(
                request,
                new AgentContext(Map.of("query", request.query())),
                catalog(agent("local-agent", AgentCapabilityType.CUSTOM_AGENT, false)),
                List.of(),
                0
        );

        StepVerifier.create(planner.decide(state))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
                    assertThat(decision.target()).isEqualTo("local-agent");
                })
                .verifyComplete();
    }

    @Test
    void selectsDelegatedTaskForExplicitSubagentMention() {
        UniversalRequest request = request("delegate task to selected subagent", List.of(new AgentInvocationDto(
                "root-cause-analyzer",
                "Root cause analyzer",
                null,
                null,
                null,
                null,
                false
        )));
        AgentRuntimeState state = new AgentRuntimeState(
                request,
                new AgentContext(Map.of("query", request.query())),
                catalog(agent("root-cause-analyzer", AgentCapabilityType.SYSTEM_AGENT, false)),
                List.of(),
                0
        );

        StepVerifier.create(planner.decide(state))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.DELEGATE_TASK);
                    assertThat(decision.target()).isEqualTo("root-cause-analyzer");
                    assertThat(decision.arguments())
                            .containsEntry("query", request.query())
                            .containsEntry("subtask", request.query())
                            .containsEntry("explicitDelegation", true);
                })
                .verifyComplete();
    }

    @Test
    void selectsParallelDelegatedTaskForMultipleExplicitSubagentMentions() {
        UniversalRequest request = request("use parallel delegation for selected subagents", List.of(
                new AgentInvocationDto(
                        "read-only-checklist",
                        "Read-only checklist",
                        null,
                        null,
                        null,
                        null,
                        false
                ),
                new AgentInvocationDto(
                        "root-cause-analyzer",
                        "Root cause analyzer",
                        null,
                        null,
                        null,
                        null,
                        false
                )
        ));
        AgentRuntimeState state = new AgentRuntimeState(
                request,
                new AgentContext(Map.of("query", request.query())),
                catalog(
                        agent("read-only-checklist", AgentCapabilityType.SYSTEM_AGENT, false),
                        agent("root-cause-analyzer", AgentCapabilityType.SYSTEM_AGENT, false)
                ),
                List.of(),
                0
        );

        StepVerifier.create(planner.decide(state))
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
    }

    @Test
    void selectsParallelDelegatedTaskFromTextTargetsWithoutMentions() {
        UniversalRequest request = request(
                "use parallel delegation targets: read-only-checklist, read-only-checklist; compare child results",
                List.of()
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request,
                new AgentContext(Map.of("query", request.query())),
                catalog(agent("read-only-checklist", AgentCapabilityType.SYSTEM_AGENT, false)),
                List.of(),
                0
        );

        StepVerifier.create(planner.decide(state))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.DELEGATE_TASK);
                    assertThat(decision.target()).isEqualTo("read-only-checklist");
                    assertThat(decision.arguments())
                            .containsEntry("parallel", true)
                            .containsEntry("explicitDelegation", true);
                    assertThat(decision.arguments().get("targets"))
                            .isEqualTo(List.of("read-only-checklist", "read-only-checklist"));
                })
                .verifyComplete();
    }

    @Test
    void callAgentMentionWinsWhenTaskTextMentionsDelegation() {
        UniversalRequest request = request("use call agent target root-cause-analyzer. Task: delegate task to selected subagent", List.of(new AgentInvocationDto(
                "root-cause-analyzer",
                "Root cause analyzer",
                null,
                null,
                null,
                null,
                false
        )));
        AgentRuntimeState state = new AgentRuntimeState(
                request,
                new AgentContext(Map.of("query", request.query())),
                catalog(agent("root-cause-analyzer", AgentCapabilityType.SYSTEM_AGENT, false)),
                List.of(),
                0
        );

        StepVerifier.create(planner.decide(state))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
                    assertThat(decision.target()).isEqualTo("root-cause-analyzer");
                    assertThat(decision.arguments())
                            .containsEntry("query", request.query())
                            .doesNotContainKey("explicitDelegation");
                })
                .verifyComplete();
    }

    @Test
    void russianExplicitCallAgentTargetWinsWhenTaskTextMentionsSessionSearch() {
        String query = """
                используй вызов целевого агента read-only-checklist.

                Задача: опиши риск регрессии, связанный с поиском по сессии, но не запускай поиск.
                """;
        UniversalRequest request = request(query, List.of());
        AgentRuntimeState state = new AgentRuntimeState(
                request,
                new AgentContext(Map.of("query", request.query())),
                catalog(agent("read-only-checklist", AgentCapabilityType.SYSTEM_AGENT, false)),
                List.of(),
                0
        );

        StepVerifier.create(planner.decide(state))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_AGENT);
                    assertThat(decision.target()).isEqualTo("read-only-checklist");
                    assertThat(decision.arguments()).containsEntry("query", query);
                })
                .verifyComplete();
    }

    @Test
    void explicitSessionSearchStillWinsWithoutExplicitAgentCall() {
        String query = "поиск по сессии query: COMPLEX_UI_SESSION_SEARCH_RETEST_1782768039324 limit 5";
        UniversalRequest request = request(query, List.of());
        AgentRuntimeState state = new AgentRuntimeState(
                request,
                new AgentContext(Map.of("query", request.query())),
                catalog(agent("read-only-checklist", AgentCapabilityType.SYSTEM_AGENT, false)),
                List.of(),
                0
        );

        StepVerifier.create(planner.decide(state))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.SESSION_SEARCH);
                    assertThat(decision.target()).isEqualTo("SESSION_SEARCH");
                    assertThat(decision.arguments())
                            .containsEntry("query", "COMPLEX_UI_SESSION_SEARCH_RETEST_1782768039324")
                            .containsEntry("limit", 5)
                            .containsEntry("explicitSessionSearch", true);
                })
                .verifyComplete();
    }

    @Test
    void selectsExplicitSkillViewFromFallbackPlanner() {
        String query = "use skill_view target skill:api-e2e";
        UniversalRequest request = request(query, List.of());
        AgentRuntimeState state = new AgentRuntimeState(
                request,
                new AgentContext(Map.of("query", request.query())),
                catalog(skill("skill:api-e2e", Map.of("id", "api-e2e", "name", "API E2E skill"))),
                List.of(),
                0
        );

        StepVerifier.create(planner.decide(state))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.SKILL_VIEW);
                    assertThat(decision.target()).isEqualTo("skill:api-e2e");
                    assertThat(decision.arguments())
                            .containsEntry("explicitSkillView", true)
                            .containsEntry("requestedTarget", "skill:api-e2e");
                })
                .verifyComplete();
    }

    @Test
    void selectsExplicitSkillViewByTrimmedLegacyMetadataId() {
        String query = "use skill_view target api-e2e";
        UniversalRequest request = request(query, List.of());
        AgentRuntimeState state = new AgentRuntimeState(
                request,
                new AgentContext(Map.of("query", request.query())),
                catalog(skill("skill:canonical-api-e2e", Map.of("id", " api-e2e ", "name", "API E2E skill"))),
                List.of(),
                0
        );
        DefaultAgentRuntimeTargetResolver resolver = new DefaultAgentRuntimeTargetResolver();

        assertThat(resolver.explicitSkillViewTarget(query)).isEqualTo("api-e2e");
        assertThat(resolver.explicitSkillTarget(state, query)).contains("skill:canonical-api-e2e");

        StepVerifier.create(planner.decide(state))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.SKILL_VIEW);
                    assertThat(decision.target()).isEqualTo("skill:canonical-api-e2e");
                    assertThat(decision.arguments())
                            .containsEntry("explicitSkillView", true)
                            .containsEntry("requestedTarget", "api-e2e");
                })
                .verifyComplete();
    }

    @Test
    void routesKnowledgeMarkerQuestionToRagInFallbackPlanner() {
        String query = "что содержит файл RAG_FAST_INDEX_MARKER_20260624235844?";
        UniversalRequest request = request(query, List.of());
        AgentRuntimeState state = new AgentRuntimeState(
                request,
                new AgentContext(Map.of("query", request.query())),
                catalog(),
                List.of(),
                0
        );

        StepVerifier.create(planner.decide(state))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.CALL_RAG);
                    assertThat(decision.arguments()).containsEntry("query", query);
                })
                .verifyComplete();
    }

    @Test
    void fallsBackForApprovalRequiredAgent() {
        UniversalRequest request = request(List.of(new AgentInvocationDto(
                "jira-bug-creator",
                "Jira bug creator",
                null,
                null,
                null,
                null,
                false
        )));
        AgentRuntimeState state = new AgentRuntimeState(
                request,
                new AgentContext(Map.of("query", request.query())),
                catalog(agent("jira-bug-creator", AgentCapabilityType.SYSTEM_AGENT, true)),
                List.of(),
                0
        );

        StepVerifier.create(planner.decide(state))
                .assertNext(decision -> assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FALLBACK_TO_WORKFLOW))
                .verifyComplete();
    }

    @Test
    void turnsLatestObservationIntoFinalAnswerOnNextIteration() {
        UniversalRequest request = request(List.of());
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "root-cause-analyzer",
                AgentRuntimeObservation.Status.SUCCESS,
                "Runtime observation summary",
                Map.of()
        );
        AgentRuntimeState state = new AgentRuntimeState(
                request,
                new AgentContext(Map.of("query", request.query())),
                catalog(agent("root-cause-analyzer", AgentCapabilityType.SYSTEM_AGENT, false)),
                List.of(observation),
                1
        );

        StepVerifier.create(planner.decide(state))
                .assertNext(decision -> {
                    assertThat(decision.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
                    assertThat(decision.arguments()).containsEntry("answer", "Runtime observation summary");
                })
                .verifyComplete();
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

    private AgentCapabilityCatalog catalog(AgentCapability... capability) {
        return new AgentCapabilityCatalog(
                0,
                CapabilityProfile.AGENT,
                Instant.now(),
                List.of(capability),
                List.of()
        );
    }

    private AgentCapability agent(String name, AgentCapabilityType type, boolean requiresApproval) {
        return new AgentCapability(
                name,
                type,
                "Agent",
                CapabilityProfile.AGENT,
                true,
                false,
                requiresApproval,
                CapabilityAvailability.available(),
                Map.of(),
                List.of()
        );
    }

    private AgentCapability skill(String name, Map<String, Object> metadata) {
        return new AgentCapability(
                name,
                AgentCapabilityType.SKILL,
                "Skill",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                CapabilityAvailability.available(),
                metadata,
                List.of()
        );
    }
}
