package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.MessageDto;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeSessionSearchExecutorTest {

    private final AgentRuntimeSessionSearchExecutor executor = new AgentRuntimeSessionSearchExecutor(null, null);

    @Test
    void executeSearchesRequestHistoryWhenPersistenceIsUnavailableAndKeepsTraceRedacted() {
        AgentRuntimeState state = state(List.of(
                new MessageDto("USER", "Please remember payment retry marker RETRY-42 for this session."),
                new MessageDto("ASSISTANT", "Saved the note for the current turn."),
                new MessageDto("USER", "Unrelated question about release notes.")
        ));

        StepVerifier.create(executor.execute(
                        AgentRuntimeDecision.sessionSearch(Map.of(
                                "query", "payment retry",
                                "role", "USER",
                                "limit", 1
                        ), "search request-local history"),
                        state
                ))
                .assertNext(observation -> {
                    assertThat(observation.capabilityName()).isEqualTo("SESSION_SEARCH");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.details())
                            .containsEntry("query", "payment retry")
                            .containsEntry("limit", 1)
                            .containsEntry("count", 1)
                            .containsEntry("totalMessages", 3)
                            .containsEntry("source", "requestHistory")
                            .containsEntry("dbBacked", false)
                            .containsEntry("contentRedacted", true);
                    Map<String, Object> match = matches(observation).get(0);
                    assertThat(match)
                            .containsEntry("index", 0)
                            .containsEntry("contentRedacted", true)
                            .doesNotContainKey("content");
                    assertThat(match.get("role").toString()).isEqualToIgnoringCase("user");
                    assertThat(observation.messageContent()).doesNotContain("RETRY-42");
                    assertThat(observation.plannerMessageContent())
                            .contains("payment retry marker RETRY-42")
                            .contains("Проверено сообщений: 3")
                            .contains("Совпадений: 1");
                })
                .verifyComplete();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> matches(AgentRuntimeObservation observation) {
        return (List<Map<String, Object>>) observation.details().get("matches");
    }

    private AgentRuntimeState state(List<MessageDto> history) {
        UniversalRequest request = new UniversalRequest(
                "session search",
                UUID.randomUUID(),
                null,
                null,
                history,
                null,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                InteractionMode.AGENT
        );
        return new AgentRuntimeState(request, null, null, List.of(), 0);
    }
}
