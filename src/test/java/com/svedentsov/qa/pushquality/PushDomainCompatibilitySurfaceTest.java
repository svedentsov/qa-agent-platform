package com.svedentsov.qa.pushquality;

import com.svedentsov.qa.pushquality.application.PushEvaluationPorts;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts;
import com.svedentsov.qa.pushquality.domain.PushPersonalizationContracts;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PushDomainCompatibilitySurfaceTest {

    private static final Map<Class<?>, String> GOLDEN = Map.of(
            PushPersonalizationContracts.class,
            "a0c1eae25e7bb63e4de86281c8b6c33fdac2975537b80aeec44d06b131e6f7a8",
            PushMetricContracts.class,
            "07545250ab9ef96690bb9234471f1b5de2c0185bea3c2553cf36212bef5f3eec",
            PushRowEvaluationContracts.class,
            "b499875a6016f25bda526f2eeb7adc05a18214574b17f525f76f29d0e4616787",
            PushReferenceContracts.class,
            "35c2f5e6ebb9cac1845d4e4905278cf12dfacff9825d6556ba3f038beb3e9b34",
            PushEvaluationPorts.class,
            "fe7c27d92bf4ffaf8938bc9ce664a359b7e53f8e25bf2229f17610b34487c786",
            PushQualityAuditPort.class,
            "31123493c7696617c681f8784dbf61df67f75d1d3d3e4e6cec63545c35b721b9"
    );

    @Test
    void facadesRetainTheirApprovedPostRolloutPublicSurface() {
        Map<Class<?>, String> actual = new LinkedHashMap<>();
        GOLDEN.keySet().stream()
                .sorted(java.util.Comparator.comparing(Class::getName))
                .forEach(type -> actual.put(type, digest(type)));

        assertThat(actual).isEqualTo(GOLDEN);
    }

    private static String digest(Class<?> facade) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(
                    surface(facade).getBytes(StandardCharsets.UTF_8)
            ));
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private static String surface(Class<?> facade) {
        List<String> lines = new ArrayList<>();
        describeType(facade, lines);
        Arrays.stream(facade.getDeclaredClasses())
                .filter(type -> Modifier.isPublic(type.getModifiers()))
                .sorted(java.util.Comparator.comparing(Class::getName))
                .forEach(type -> describeType(type, lines));
        return String.join("\n", lines);
    }

    private static void describeType(Class<?> type, List<String> lines) {
        lines.add("TYPE " + type.getName() + " " + kind(type));
        if (type.isEnum()) {
            lines.add("ENUM " + Arrays.toString(type.getEnumConstants()));
        }
        if (type.isRecord()) {
            Arrays.stream(type.getRecordComponents())
                    .map(PushDomainCompatibilitySurfaceTest::component)
                    .forEach(value -> lines.add("COMPONENT " + value));
        }
        Arrays.stream(type.getDeclaredFields())
                .filter(field -> Modifier.isPublic(field.getModifiers()))
                .filter(field -> !field.isSynthetic())
                .map(PushDomainCompatibilitySurfaceTest::field)
                .sorted()
                .forEach(value -> lines.add("FIELD " + value));
        Arrays.stream(type.getDeclaredConstructors())
                .filter(constructor ->
                        Modifier.isPublic(constructor.getModifiers()))
                .map(PushDomainCompatibilitySurfaceTest::constructor)
                .sorted()
                .forEach(value -> lines.add("CTOR " + value));
        Method[] methods = type.isInterface()
                ? type.getMethods()
                : type.getDeclaredMethods();
        Arrays.stream(methods)
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                .filter(method -> !method.isSynthetic() && !method.isBridge())
                .map(PushDomainCompatibilitySurfaceTest::method)
                .distinct()
                .sorted()
                .forEach(value -> lines.add("METHOD " + value));
    }

    private static String kind(Class<?> type) {
        if (type.isRecord()) {
            return "record";
        }
        if (type.isEnum()) {
            return "enum";
        }
        if (type.isInterface()) {
            return "interface";
        }
        return "class";
    }

    private static String component(RecordComponent component) {
        return component.getName() + ":" + component.getType().getTypeName();
    }

    private static String field(Field field) {
        String value = "";
        if (Modifier.isStatic(field.getModifiers())
                && Modifier.isFinal(field.getModifiers())
                && (field.getType().isPrimitive()
                || field.getType() == String.class)) {
            try {
                value = "=" + field.get(null);
            } catch (IllegalAccessException error) {
                throw new IllegalStateException(error);
            }
        }
        return field.getName() + ":" + field.getType().getTypeName() + value;
    }

    private static String constructor(Constructor<?> constructor) {
        return constructor.getDeclaringClass().getName()
                + parameters(constructor.getParameterTypes());
    }

    private static String method(Method method) {
        return method.getName() + parameters(method.getParameterTypes())
                + ":" + method.getReturnType().getTypeName();
    }

    private static String parameters(Class<?>[] parameters) {
        return Arrays.stream(parameters)
                .map(Class::getTypeName)
                .collect(java.util.stream.Collectors.joining(",", "(", ")"));
    }
}
