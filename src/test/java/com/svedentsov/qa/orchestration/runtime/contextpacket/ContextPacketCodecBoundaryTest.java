package com.svedentsov.qa.orchestration.runtime.contextpacket;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ContextPacketCodecBoundaryTest {

    private final ContextPacketCodec codec = new ContextPacketCodec(null);

    @Test
    void canonicalizationCoversEveryScalarContainerAndArrayShape() {
        assertThat(codec.canonicalBytes(null)).isNotEmpty();
        assertThat(codec.canonicalBytes(7)).isNotEmpty();
        assertThat(codec.canonicalBytes(true)).isNotEmpty();
        assertThat(codec.canonicalBytes(Instant.parse("2026-07-14T00:00:00Z"))).isNotEmpty();
        assertThat(codec.canonicalBytes(UUID.randomUUID())).isNotEmpty();
        assertThat(codec.canonicalBytes(AgentContextPacketFailureCode.CONTEXT_PACKET_INVALID_PAYLOAD)).isNotEmpty();
        assertThat(codec.canonicalBytes("text")).isNotEmpty();
        assertThat(codec.canonicalBytes(List.of("a", 1))).isNotEmpty();
        assertThat(codec.canonicalBytes(new Object[]{"a", 1})).isNotEmpty();
        assertThat(codec.canonicalBytes(new int[]{1, 2})).isNotEmpty();

        Map<Object, Object> unsorted = new LinkedHashMap<>();
        unsorted.put(2, List.of("b"));
        unsorted.put("a", 1);
        assertThat(codec.canonicalize(unsorted).toString()).isEqualTo("{2=[b], a=1}");
        JsonNode node = new ObjectMapper().createObjectNode().put("b", 2).put("a", 1);
        assertThat(codec.canonicalize(node).toString()).isEqualTo("{a=1, b=2}");
        assertThat(codec.canonicalize(List.of(Map.of("b", 2)))).isEqualTo(List.of(Map.of("b", 2)));
        assertThat(codec.canonicalize("scalar")).isEqualTo("scalar");
    }

    @Test
    void strictShapeBudgetRejectsCyclesWidthDepthStringsAndBytesForEveryContainerKind() {
        Map<String, Object> cycle = new LinkedHashMap<>();
        cycle.put("self", cycle);
        assertInvalid(() -> codec.canonicalBytes(cycle));

        Map<String, Object> wideMap = new LinkedHashMap<>();
        List<Object> wideList = new ArrayList<>();
        Object[] wideArray = new Object[ContextPacketCodec.MAX_CONTAINER_WIDTH + 1];
        for (int index = 0; index <= ContextPacketCodec.MAX_CONTAINER_WIDTH; index++) {
            wideMap.put("k" + index, index);
            wideList.add(index);
            wideArray[index] = index;
        }
        assertInvalid(() -> codec.canonicalBytes(wideMap));
        assertInvalid(() -> codec.canonicalBytes(wideList));
        assertInvalid(() -> codec.canonicalBytes(wideArray));
        assertInvalid(() -> codec.canonicalBytes("x".repeat(ContextPacketCodec.MAX_STRING_CHARS + 1)));
        assertInvalid(() -> codec.canonicalBytes(List.of(
                "a".repeat(100_000), "b".repeat(100_000), "c".repeat(100_000))));

        Map<String, Object> root = new LinkedHashMap<>();
        Map<String, Object> cursor = root;
        for (int depth = 0; depth < ContextPacketCodec.MAX_DEPTH + 2; depth++) {
            Map<String, Object> child = new LinkedHashMap<>();
            cursor.put("nested", child);
            cursor = child;
        }
        assertInvalid(() -> codec.canonicalBytes(root));
        assertInvalid(() -> codec.canonicalBytes(new Object()));
    }

    @Test
    void parsingAndScalarHelpersCoverMalformedNonObjectDuplicateAndNullCoordinates() {
        assertThatThrownBy(() -> codec.parse(1)).isInstanceOf(AgentContextPacketException.class);
        assertThatThrownBy(() -> codec.parse("{"))
                .isInstanceOf(AgentContextPacketException.class);
        assertThatThrownBy(() -> codec.parse("{\"a\":1,\"a\":2}"))
                .isInstanceOf(AgentContextPacketException.class);
        assertThatThrownBy(() -> codec.parse("x".repeat(ContextPacketCodec.MAX_PACKET_BYTES + 1)))
                .isInstanceOf(AgentContextPacketException.class);

        assertThat(this.<Boolean>invoke(
                "constantTimeEquals", new Class<?>[]{String.class, String.class}, null, null)).isTrue();
        assertThat(this.<Boolean>invoke(
                "constantTimeEquals", new Class<?>[]{String.class, String.class}, null, "x")).isFalse();
        assertThat(this.<Boolean>invoke(
                "constantTimeEquals", new Class<?>[]{String.class, String.class}, "x", null)).isFalse();
        assertThat(this.<Boolean>invoke(
                "constantTimeEquals", new Class<?>[]{String.class, String.class}, "x", "x")).isTrue();

        String withoutContext = codec.approvalCheckpointDigest(null, "packet");
        String removedContext = codec.approvalCheckpointDigest(Map.of("packet", "value"), "packet");
        assertThat(withoutContext).isEqualTo(removedContext);
        assertThat(codec.sha256("value")).hasSize(64);
        assertThatThrownBy(() -> codec.sha256((String) null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> codec.convert("not-a-number", Integer.class))
                .isInstanceOf(AgentContextPacketException.class);
    }

    private void assertInvalid(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOf(AgentContextPacketException.class);
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(String methodName, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = ContextPacketCodec.class.getDeclaredMethod(methodName, parameterTypes);
            method.setAccessible(true);
            return (T) method.invoke(codec, arguments);
        } catch (InvocationTargetException exception) {
            if (exception.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new AssertionError(exception.getCause());
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }
}
