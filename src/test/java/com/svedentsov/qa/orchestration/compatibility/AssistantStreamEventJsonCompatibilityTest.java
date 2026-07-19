package com.svedentsov.qa.orchestration.compatibility;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.AssistantErrorCode;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class AssistantStreamEventJsonCompatibilityTest {

    private final ObjectMapper objectMapper = objectMapper();

    @Test
    void neutralStreamKeepsTheExistingJsonShapeForEveryPublicEventKind() throws Exception {
        List<UniversalResponse> legacyEvents = List.of(
                new UniversalResponse.TaskStarted(java.util.UUID.randomUUID()),
                new UniversalResponse.StatusUpdate("working"),
                new UniversalResponse.ThinkingThought("retrieval", UniversalResponse.ThoughtStatus.RUNNING),
                new UniversalResponse.Content("answer"),
                new UniversalResponse.WorkflowTrace("tool", null, "completed", Map.of("result", "ok")),
                new UniversalResponse.Code("class A {}", "java", "prompt"),
                new UniversalResponse.Done("done", AgentRuntimeStatus.COMPLETED),
                new UniversalResponse.Error("failed", AssistantErrorCode.TIMEOUT, true, "diag"),
                new UniversalResponse.Statistics("gpt", 10, 50L, 200.0d, true)
        );

        for (UniversalResponse legacy : legacyEvents) {
            AssistantStreamEvent neutral = UniversalAssistantContractMapper.toStreamEvent(legacy);
            assertThat(tree(neutral))
                    .as("JSON shape for %s", legacy.getClass().getSimpleName())
                    .isEqualTo(tree(legacy));
        }
    }

    @Test
    void neutralContractAndMixinCoverTheSameElevenEventKinds() {
        assertThat(AssistantStreamEvent.class.getPermittedSubclasses()).hasSize(11);
        assertThat(Stream.of(AssistantStreamEvent.class.getPermittedSubclasses())
                .map(Class::getSimpleName))
                .containsExactlyInAnyOrder(
                        "TaskStarted", "StatusUpdate", "ThinkingThought", "Content", "Sources",
                        "WorkflowTrace", "Code", "BugAnalysis", "Done", "Error", "Statistics");
    }

    private JsonNode tree(Object value) {
        return objectMapper.valueToTree(value);
    }

    private ObjectMapper objectMapper() {
        Jackson2ObjectMapperBuilder builder = Jackson2ObjectMapperBuilder.json();
        new AssistantStreamEventJacksonConfiguration()
                .assistantStreamEventJacksonCustomizer()
                .customize(builder);
        return builder.build();
    }
}
