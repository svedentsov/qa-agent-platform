package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceExecutionCodecBoundaryTest {

    @Test
    void canonicalInputSupportsEveryJsonShapeAndStableOrdering() {
        WorkspaceExecutionCodec codec = new WorkspaceExecutionCodec(null);
        UUID uuid = UUID.randomUUID();
        Instant instant = Instant.parse("2026-07-14T00:00:00Z");
        Map<String, Object> first = new LinkedHashMap<>();
        first.put("z", new Object[]{uuid, instant, AgentCapabilityType.SYSTEM_AGENT});
        first.put("a", List.of(1, true, "text"));
        first.put("nested", Map.of("value", 2));
        Map<String, Object> second = new LinkedHashMap<>();
        second.put("nested", Map.of("value", 2));
        second.put("a", List.of(1, true, "text"));
        second.put("z", new Object[]{uuid, instant, AgentCapabilityType.SYSTEM_AGENT});

        String firstJson = codec.inputJson(first);
        String secondJson = codec.inputJson(second);

        assertThat(firstJson).isEqualTo(secondJson);
        assertThat(firstJson).contains(uuid.toString(), instant.toString(), "SYSTEM_AGENT");
        assertThat(codec.inputJson(null)).isEqualTo("{}");
        assertThat(codec.sha256(firstJson)).hasSize(64);
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void rejectsWideNonTextCyclicDeepAndUnsupportedShapes() {
        WorkspaceExecutionCodec codec = new WorkspaceExecutionCodec(new ObjectMapper());
        Map tooWide = new LinkedHashMap();
        for (int i = 0; i < 257; i++) {
            tooWide.put("k" + i, i);
        }
        Map nonTextKey = Map.of(1, "value");
        List<Integer> wideList = new ArrayList<>();
        for (int i = 0; i < 257; i++) {
            wideList.add(i);
        }
        Object[] wideArray = new Object[257];
        Map<String, Object> cycle = new LinkedHashMap<>();
        cycle.put("self", cycle);
        Object deep = "leaf";
        for (int i = 0; i < 34; i++) {
            deep = List.of(deep);
        }

        assertInvalid(codec, (Map<String, Object>) tooWide, "too wide");
        assertInvalid(codec, (Map<String, Object>) nonTextKey, "non-text key");
        assertInvalid(codec, Map.of("list", wideList), "collection is too wide");
        assertInvalid(codec, Map.of("array", wideArray), "array is too wide");
        assertInvalid(codec, cycle, "contains a cycle");
        assertInvalid(codec, Map.of("deep", deep), "structural limits");
        assertInvalid(codec, Map.of("unsupported", new Object()), "unsupported type");
        assertInvalid(codec, Map.of("text", "x".repeat(262_145)), "string exceeds");
    }

    @Test
    void encodedByteLimitIsCheckedAfterShapeValidation() {
        WorkspaceExecutionCodec codec = new WorkspaceExecutionCodec(new ObjectMapper());

        assertThatThrownBy(() -> codec.inputJson(Map.of("text", "x".repeat(262_144))))
                .isInstanceOf(WorkspaceExecutionException.class)
                .hasMessageContaining("cannot be encoded canonically");
    }

    @Test
    void uuidListAcceptsNullAndBoundedArraysAndRejectsEveryMalformedForm() {
        WorkspaceExecutionCodec codec = new WorkspaceExecutionCodec(new ObjectMapper());
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();

        assertThat(codec.uuidList(null)).isEmpty();
        assertThat(codec.uuidList("[\"" + first + "\",\"" + second + "\"]"))
                .containsExactly(first, second);
        for (Object invalid : List.of(
                "{}",
                "[\"not-a-uuid\"]",
                "not-json",
                "[" + java.util.stream.IntStream.range(0, 257)
                        .mapToObj(i -> "\"" + UUID.randomUUID() + "\"")
                        .collect(java.util.stream.Collectors.joining(",")) + "]")) {
            assertThatThrownBy(() -> codec.uuidList(invalid))
                    .isInstanceOf(WorkspaceExecutionException.class)
                    .hasMessageContaining("invalid UUID list");
        }
    }

    private void assertInvalid(WorkspaceExecutionCodec codec, Map<String, Object> value, String message) {
        assertThatThrownBy(() -> codec.inputJson(value))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(message);
    }
}
