package com.svedentsov.qa.orchestration.retirement;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Exact executable bindings between an ORCH-603 runtime entrypoint and the observation hook
 * that sees its real calls. The catalog contains names only, so retirement support does not
 * acquire compile-time dependencies on the implementations being retired.
 */
public final class LegacyRuntimeProbeCatalog {

    public static final String PROBE_VERSION = "orch-603-observation-v2";
    private static final LegacyRuntimeProbeCatalog CURRENT = new LegacyRuntimeProbeCatalog(
        productionBindings());

    private final List<ProbeBinding> bindings;

    LegacyRuntimeProbeCatalog(List<ProbeBinding> bindings) {
        List<ProbeBinding> ordered = new ArrayList<>(Objects.requireNonNull(bindings, "bindings"));
        ordered.sort(Comparator.comparing(ProbeBinding::entrypointId));
        if (ordered.isEmpty()) {
            throw new IllegalArgumentException("Runtime probe bindings must not be empty");
        }
        Set<String> entrypointIds = new HashSet<>();
        Set<String> probeIds = new HashSet<>();
        for (ProbeBinding binding : ordered) {
            if (!entrypointIds.add(binding.entrypointId())) {
                throw new IllegalArgumentException(
                    "Runtime entrypoint has more than one probe binding: " + binding.entrypointId());
            }
            if (!probeIds.add(binding.probeId())) {
                throw new IllegalArgumentException("Runtime probe id is not unique: " + binding.probeId());
            }
        }
        this.bindings = List.copyOf(ordered);
    }

    public static LegacyRuntimeProbeCatalog current() {
        return CURRENT;
    }

    public List<ProbeBinding> bindings() {
        return bindings;
    }

    public ProbeBinding requireBinding(String entrypointId) {
        return bindings.stream()
            .filter(binding -> binding.entrypointId().equals(entrypointId))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException(
                "No executable runtime probe binding for " + entrypointId));
    }

    public Set<String> requiredProbeIds(String entrypointId) {
        return Set.of(requireBinding(entrypointId).probeId());
    }

    public Set<String> entrypointIds() {
        return bindings.stream()
            .map(ProbeBinding::entrypointId)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    public boolean hasJavaTarget(Class<?> targetType) {
        return bindings.stream()
            .filter(binding -> binding.mechanism() == ProbeMechanism.SPRING_AOP)
            .anyMatch(binding -> binding.matchesTarget(targetType));
    }

    public Optional<ProbeBinding> matchJava(Class<?> targetType, Method method) {
        List<ProbeBinding> matches = bindings.stream()
            .filter(binding -> binding.mechanism() == ProbeMechanism.SPRING_AOP)
            .filter(binding -> binding.matchesJava(targetType, method))
            .toList();
        if (matches.size() > 1) {
            throw new IllegalStateException(
                "A Java call matches several legacy probes: " + targetType.getName() + "#" + method.getName());
        }
        return matches.stream().findFirst();
    }

    public Optional<ProbeBinding> matchHttp(
        String method,
        String path,
        Function<String, String> headerLookup
    ) {
        Objects.requireNonNull(headerLookup, "headerLookup");
        List<ProbeBinding> matches = bindings.stream()
            .filter(binding -> binding.mechanism() == ProbeMechanism.HTTP_FILTER)
            .filter(binding -> binding.httpRule().matches(method, path, headerLookup))
            .toList();
        if (matches.size() > 1) {
            throw new IllegalStateException("An HTTP call matches several legacy probes: " + method + " " + path);
        }
        return matches.stream().findFirst();
    }

    private static List<ProbeBinding> productionBindings() {
        List<ProbeBinding> result = new ArrayList<>();
        result.add(http(
            "legacy.http.universal.ask",
            "POST",
            "/api/v1/orchestrator/ask",
            "",
            ""));
        result.add(http(
            "legacy.http.universal.stream",
            "POST",
            "/api/v1/orchestrator/ask-stream",
            "X-Assistant-Event-Version",
            "legacy"));

        result.add(java(
            "legacy.runtime.async-delegation-fallback",
            "com.svedentsov.qa.orchestration.runtime.AgentAsyncDelegationRegistry",
            overloads("find", "listByParent", "cancel", "interruptAll")));
        result.add(java(
            "legacy.runtime.context-packet-readers",
            "com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService",
            List.of(
                exact(
                    "issueForApproval",
                    "com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision",
                    "com.svedentsov.qa.orchestration.runtime.AgentRuntimeState",
                    "java.util.UUID"),
                exact(
                    "issueForApproval",
                    "com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision",
                    "com.svedentsov.qa.orchestration.runtime.AgentRuntimeState",
                    "java.util.UUID",
                    "java.lang.String"),
                exact(
                    "verifyApproval",
                    "java.lang.Object",
                    "com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision",
                    "java.util.UUID",
                    "java.util.UUID"),
                exact(
                    "verifyApproval",
                    "java.lang.Object",
                    "com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision",
                    "java.util.UUID",
                    "java.util.UUID",
                    "java.lang.String"),
                exact(
                    "verifyApproval",
                    "java.lang.Object",
                    "com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision",
                    "java.util.UUID",
                    "java.util.UUID",
                    "java.lang.String",
                    "java.lang.String"))));

        return List.copyOf(result);
    }

    private static ProbeBinding http(
        String entrypointId,
        String method,
        String path,
        String headerName,
        String headerValue
    ) {
        return new ProbeBinding(
            entrypointId,
            probeId(entrypointId, ProbeMechanism.HTTP_FILTER),
            ProbeMechanism.HTTP_FILTER,
            "",
            List.of(),
            new HttpRule(method, path, headerName, headerValue));
    }

    private static ProbeBinding java(
        String entrypointId,
        String targetTypeName,
        List<JavaMethodRule> methodRules
    ) {
        return new ProbeBinding(
            entrypointId,
            probeId(entrypointId, ProbeMechanism.SPRING_AOP),
            ProbeMechanism.SPRING_AOP,
            targetTypeName,
            methodRules,
            HttpRule.none());
    }

    private static String probeId(String entrypointId, ProbeMechanism mechanism) {
        return "orch603:" + mechanism.name().toLowerCase(Locale.ROOT) + ":" + entrypointId;
    }

    private static List<JavaMethodRule> overloads(String... methodNames) {
        return java.util.Arrays.stream(methodNames)
            .map(JavaMethodRule::allOverloads)
            .toList();
    }

    private static JavaMethodRule exact(String methodName, String... parameterTypeNames) {
        return new JavaMethodRule(methodName, List.of(parameterTypeNames), false);
    }

    public enum ProbeMechanism {
        HTTP_FILTER,
        SPRING_AOP
    }

    public record ProbeBinding(
        String entrypointId,
        String probeId,
        ProbeMechanism mechanism,
        String targetTypeName,
        List<JavaMethodRule> javaMethodRules,
        HttpRule httpRule
    ) {
        public ProbeBinding {
            entrypointId = text(entrypointId, "entrypointId");
            probeId = text(probeId, "probeId");
            mechanism = Objects.requireNonNull(mechanism, "mechanism");
            targetTypeName = targetTypeName == null ? "" : targetTypeName.trim();
            javaMethodRules = List.copyOf(Objects.requireNonNull(javaMethodRules, "javaMethodRules"));
            httpRule = Objects.requireNonNull(httpRule, "httpRule");
            if (mechanism == ProbeMechanism.SPRING_AOP
                && (targetTypeName.isBlank() || javaMethodRules.isEmpty())) {
                throw new IllegalArgumentException("A Java probe requires a target and exact methods");
            }
            if (mechanism == ProbeMechanism.HTTP_FILTER && !targetTypeName.isBlank()) {
                throw new IllegalArgumentException("An HTTP probe cannot declare a Java target");
            }
            if (mechanism == ProbeMechanism.HTTP_FILTER && !httpRule.enabled()) {
                throw new IllegalArgumentException("An HTTP probe requires an exact route rule");
            }
        }

        boolean matchesTarget(Class<?> targetType) {
            for (Class<?> current = targetType; current != null; current = current.getSuperclass()) {
                if (targetTypeName.equals(current.getName())) {
                    return true;
                }
            }
            return false;
        }

        boolean matchesJava(Class<?> targetType, Method method) {
            return matchesTarget(targetType)
                && javaMethodRules.stream().anyMatch(rule -> rule.matches(method));
        }
    }

    public record JavaMethodRule(
        String methodName,
        List<String> parameterTypeNames,
        boolean allOverloads
    ) {
        public JavaMethodRule {
            methodName = text(methodName, "methodName");
            parameterTypeNames = List.copyOf(
                Objects.requireNonNull(parameterTypeNames, "parameterTypeNames"));
            if (allOverloads && !parameterTypeNames.isEmpty()) {
                throw new IllegalArgumentException("An all-overloads rule cannot declare parameters");
            }
        }

        static JavaMethodRule allOverloads(String methodName) {
            return new JavaMethodRule(methodName, List.of(), true);
        }

        boolean matches(Method method) {
            if (!methodName.equals(method.getName())) {
                return false;
            }
            if (allOverloads) {
                return true;
            }
            List<String> actual = java.util.Arrays.stream(method.getParameterTypes())
                .map(Class::getName)
                .toList();
            return parameterTypeNames.equals(actual);
        }
    }

    public record HttpRule(
        String method,
        String path,
        String requiredHeaderName,
        String requiredHeaderValue
    ) {
        public HttpRule {
            method = method == null ? "" : method.trim().toUpperCase(Locale.ROOT);
            path = path == null ? "" : path.trim();
            requiredHeaderName = requiredHeaderName == null ? "" : requiredHeaderName.trim();
            requiredHeaderValue = requiredHeaderValue == null ? "" : requiredHeaderValue.trim();
            if (method.isBlank() != path.isBlank()) {
                throw new IllegalArgumentException("An HTTP rule must declare both method and path");
            }
            if (requiredHeaderName.isBlank() != requiredHeaderValue.isBlank()) {
                throw new IllegalArgumentException("An HTTP header rule must declare name and value");
            }
        }

        static HttpRule none() {
            return new HttpRule("", "", "", "");
        }

        boolean enabled() {
            return !method.isBlank();
        }

        boolean matches(
            String actualMethod,
            String actualPath,
            Function<String, String> headerLookup
        ) {
            if (!enabled()
                || !method.equalsIgnoreCase(actualMethod == null ? "" : actualMethod.trim())
                || !path.equals(actualPath)) {
                return false;
            }
            if (requiredHeaderName.isBlank()) {
                return true;
            }
            String actual = headerLookup.apply(requiredHeaderName);
            return actual != null && requiredHeaderValue.equalsIgnoreCase(actual.trim());
        }
    }

    private static String text(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value.trim();
    }
}
