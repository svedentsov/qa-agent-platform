package com.svedentsov.qa.orchestration.runtime.contextpacket;

import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ContextScopePolicyBoundaryTest {
    private final ContextScopePolicy policy = new ContextScopePolicy(new ContextPacketCodec(null));

    @Test
    void constructorRequiresCodec() {
        assertThatThrownBy(() -> new ContextScopePolicy(null))
            .isInstanceOf(NullPointerException.class)
            .hasMessage("codec");
    }

    @Test
    void stringProjectionRejectsNonCollectionsAndNormalizesValues() {
        assertThat(stringList(null)).isEmpty();
        assertThat(stringList("value")).isEmpty();
        assertThat(stringList(List.of())).isEmpty();
        assertThat(stringList(java.util.Arrays.asList(null, " ", " one ", 2, "one")))
            .containsExactly("one", "2");
    }

    @Test
    void mapProjectionCopiesOnlyMapsAndStringifiesKeys() {
        assertThat(map(null)).isEmpty();
        assertThat(map(List.of("value"))).isEmpty();
        Map<Object, Object> raw = new LinkedHashMap<>();
        raw.put(1, "one");
        raw.put("two", 2);
        assertThat(map(raw)).containsEntry("1", "one").containsEntry("two", 2);
    }

    @Test
    void setRelationsHandleNullDuplicatesAndOrder() {
        assertThat(isSubset(null, null)).isTrue();
        assertThat(isSubset(List.of(), List.of("one"))).isTrue();
        assertThat(isSubset(List.of("one", "one"), List.of("one"))).isTrue();
        assertThat(isSubset(List.of("one", "two"), List.of("one"))).isFalse();

        assertThat(sameSet(null, null)).isTrue();
        assertThat(sameSet(List.of("one", "two", "one"), List.of("two", "one"))).isTrue();
        assertThat(sameSet(List.of("one"), List.of("two"))).isFalse();
    }

    @Test
    void subjectAndCollectionHelpersCoverEmptyAndPresentValues() {
        assertThat(sameSubject(null, " ")).isTrue();
        assertThat(sameSubject(" user ", "user")).isTrue();
        assertThat(sameSubject("user", null)).isFalse();

        assertThat(union(null, null)).isEmpty();
        assertThat(union(List.of("one", "two"), null)).containsExactly("one", "two");
        assertThat(union(null, List.of("two"))).containsExactly("two");
        assertThat(union(List.of("one", "two"), List.of("two", "three")))
            .containsExactly("one", "two", "three");

        assertThat(firstOrNull(null)).isNull();
        assertThat(firstOrNull(List.of())).isNull();
        assertThat(firstOrNull(List.of("one", "two"))).isEqualTo("one");
        assertThat(emptyToNull(null)).isNull();
        assertThat(emptyToNull(" ")).isNull();
        assertThat(emptyToNull(" value ")).isEqualTo(" value ");
    }

    @Test
    void optionalMapInsertionIgnoresNullAndBlankValues() {
        Map<String, Object> target = new LinkedHashMap<>();
        putIfPresent(target, "null", null);
        putIfPresent(target, "blank", " ");
        putIfPresent(target, "text", " value ");
        putIfPresent(target, "number", 0);
        assertThat(target)
            .containsEntry("text", " value ")
            .containsEntry("number", 0)
            .doesNotContainKeys("null", "blank");
    }

    @Test
    void sourceHandleProjectionReturnsImmutableEmptyListForNonCollections() {
        assertThat(sourceHandles(null)).isEmpty();
        assertThat(sourceHandles("not-a-collection")).isEmpty();
        assertThat(sourceHandles(new ArrayList<>())).isEmpty();
    }

    @SuppressWarnings("unchecked")
    private List<String> stringList(Object value) {
        return (List<String>) invoke("stringList", new Class<?>[]{Object.class}, value);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object value) {
        return (Map<String, Object>) invoke("map", new Class<?>[]{Object.class}, value);
    }

    @SuppressWarnings("unchecked")
    private List<Object> sourceHandles(Object value) {
        return (List<Object>) invoke("sourceHandles", new Class<?>[]{Object.class}, value);
    }

    private boolean isSubset(List<String> requested, List<String> allowed) {
        return (boolean) invoke("isSubset", new Class<?>[]{List.class, List.class}, requested, allowed);
    }

    private boolean sameSet(List<String> first, List<String> second) {
        return (boolean) invoke("sameSet", new Class<?>[]{List.class, List.class}, first, second);
    }

    private boolean sameSubject(String first, String second) {
        return (boolean) invoke("sameSubject", new Class<?>[]{String.class, String.class}, first, second);
    }

    @SuppressWarnings("unchecked")
    private List<String> union(List<String> first, List<String> second) {
        return (List<String>) invoke("union", new Class<?>[]{List.class, List.class}, first, second);
    }

    private void putIfPresent(Map<String, Object> target, String key, Object value) {
        invoke("putIfPresent", new Class<?>[]{Map.class, String.class, Object.class}, target, key, value);
    }

    private String firstOrNull(List<String> values) {
        return (String) invoke("firstOrNull", new Class<?>[]{List.class}, (Object) values);
    }

    private String emptyToNull(String value) {
        return (String) invoke("emptyToNull", new Class<?>[]{String.class}, value);
    }

    private Object invoke(String name, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = ContextScopePolicy.class.getDeclaredMethod(name, parameterTypes);
            method.setAccessible(true);
            return method.invoke(policy, arguments);
        } catch (InvocationTargetException error) {
            Throwable cause = error.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new AssertionError(cause);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
