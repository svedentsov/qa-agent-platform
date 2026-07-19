package com.svedentsov.qa.orchestration.improvement.codec;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImprovementJsonCodecTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void readsTheThreeLegacyShapesAndReturnsImmutableValues() {
        Map<String, Object> object = ImprovementJsonCodec.readObject(
                "{\"scope\":{\"mode\":\"AGENT\"}}", objectMapper);
        List<Map<String, Object>> maps = ImprovementJsonCodec.readMapList(
                "[{\"kind\":\"trajectory\"}]", objectMapper);
        List<String> strings = ImprovementJsonCodec.readStringList("[\"a\",\"b\"]", objectMapper);

        assertThat(object).containsKey("scope");
        assertThat(maps).containsExactly(Map.of("kind", "trajectory"));
        assertThat(strings).containsExactly("a", "b");
        assertThatThrownBy(() -> object.put("new", "value")).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> maps.get(0).put("new", "value")).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void malformedOrEmptyJsonKeepsExistingFallbackSemantics() {
        assertThat(ImprovementJsonCodec.readObject("broken", objectMapper)).isEmpty();
        assertThat(ImprovementJsonCodec.readMapList("broken", objectMapper)).isEmpty();
        assertThat(ImprovementJsonCodec.readStringList("broken", objectMapper)).isEmpty();
        assertThat(ImprovementJsonCodec.read(
                "{}", new TypeReference<Map<String, Object>>() { }, Map.of("fallback", true), objectMapper))
                .containsEntry("fallback", true);
        assertThat(ImprovementJsonCodec.write(Map.of("status", "ok"), objectMapper))
                .isEqualTo("{\"status\":\"ok\"}");
    }
}
