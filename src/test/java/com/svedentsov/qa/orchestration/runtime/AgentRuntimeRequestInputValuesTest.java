package com.svedentsov.qa.orchestration.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeRequestInputValuesTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void parsesSharedRequestInputValues() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();

        assertThat(AgentRuntimeRequestInputValues.firstNonBlank(null, " ", "  value  ")).isEqualTo("value");
        assertThat(AgentRuntimeRequestInputValues.ragOptions(
                Map.of("topK", "7", "similarityThreshold", 0.62),
                true
        ))
                .satisfies(options -> {
                    assertThat(options.topK()).isEqualTo(7);
                    assertThat(options.similarityThreshold()).isEqualTo(0.62);
                });
        List<UUID> ids = AgentRuntimeRequestInputValues.uuidList(List.of(first.toString(), second), true);
        assertThat(ids).containsExactly(first, second);
        assertThatThrownBy(() -> ids.add(UUID.randomUUID()))
                .isInstanceOf(UnsupportedOperationException.class);

        List<AgentInvocationDto> mentions = AgentRuntimeRequestInputValues.agentMentions(
                List.of(Map.of("id", "root-cause-analyzer", "name", "Root cause")),
                objectMapper
        );
        assertThat(mentions).hasSize(1);
        assertThatThrownBy(() -> mentions.add(new AgentInvocationDto(
                "impact-analyzer",
                "Impact",
                null,
                null,
                null,
                List.of(),
                List.of(),
                false
        ))).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void lenientModeIgnoresMalformedNumbersAndUuids() {
        UUID valid = UUID.randomUUID();

        assertThat(AgentRuntimeRequestInputValues.ragOptions(
                Map.of("topK", "bad", "similarityThreshold", "also-bad"),
                false
        )).isNull();
        assertThat(AgentRuntimeRequestInputValues.uuidList(List.of("bad", valid.toString(), ""), false))
                .containsExactly(valid);
        assertThat(AgentRuntimeRequestInputValues.uuidValue("bad", false)).isNull();
    }

    @Test
    void strictModePreservesExistingFailureBehavior() {
        assertThatThrownBy(() -> AgentRuntimeRequestInputValues.ragOptions(
                Map.of("topK", "bad"),
                true
        )).isInstanceOf(NumberFormatException.class);
        assertThatThrownBy(() -> AgentRuntimeRequestInputValues.uuidValue("bad", true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AgentRuntimeRequestInputValues.uuidList(List.of("bad"), true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void returnsEmptyAgentMentionListWhenMapperCannotConvert() {
        assertThat(AgentRuntimeRequestInputValues.agentMentions("not-a-list", objectMapper)).isEmpty();
        assertThat(AgentRuntimeRequestInputValues.agentMentions("not-a-list", null)).isEmpty();
        assertThat(AgentRuntimeRequestInputValues.agentMentions(null, objectMapper)).isNull();
    }

    @Test
    void strictModeRejectsMalformedAgentMentions() {
        assertThatThrownBy(() -> AgentRuntimeRequestInputValues.agentMentions("not-a-list", objectMapper, true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AgentRuntimeRequestInputValues.agentMentions("not-a-list", null, true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("компонент чтения JSON")
                .hasMessageNotContaining("ObjectMapper");
    }
}
