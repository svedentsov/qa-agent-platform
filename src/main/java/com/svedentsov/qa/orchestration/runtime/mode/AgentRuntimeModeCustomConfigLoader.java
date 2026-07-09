package com.svedentsov.qa.orchestration.runtime.mode;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import org.springframework.beans.factory.config.YamlMapFactoryBean;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Загружает пользовательские runtime modes из YAML как безопасные overlay над built-in режимами.
 *
 * <p>Custom mode не считается новым источником прав. Он должен наследоваться от существующего
 * режима и по умолчанию может только сужать allowed decisions/capabilities или добавлять deny-list.
 * Попытка расширить write/external/admin scope блокируется на старте, если это явно не разрешено
 * rollout-флагом.</p>
 */
final class AgentRuntimeModeCustomConfigLoader {

    private AgentRuntimeModeCustomConfigLoader() {
    }

    static Map<String, AgentRuntimeModeSpec> load(
        AgentWorkflowProperties properties,
        ResourceLoader resourceLoader,
        Map<String, AgentRuntimeModeSpec> builtIns
    ) {
        AgentWorkflowProperties effectiveProperties = properties == null ? new AgentWorkflowProperties() : properties;
        if (!effectiveProperties.isRuntimeModesCustomConfigEnabled()
            || !hasText(effectiveProperties.getRuntimeModesConfigLocation())) {
            return Map.of();
        }
        Map<String, Object> root = yaml(
            resourceLoader == null ? new DefaultResourceLoader() : resourceLoader,
            effectiveProperties.getRuntimeModesConfigLocation()
        );
        List<Map<String, Object>> modeConfigs = modeConfigs(root.get("modes"));
        Map<String, AgentRuntimeModeSpec> loaded = new LinkedHashMap<>();
        for (Map<String, Object> config : modeConfigs) {
            AgentRuntimeModeSpec spec = mode(config, effectiveProperties, builtIns, loaded);
            loaded.put(spec.id(), spec);
        }
        return Map.copyOf(loaded);
    }

    private static AgentRuntimeModeSpec mode(
        Map<String, Object> config,
        AgentWorkflowProperties properties,
        Map<String, AgentRuntimeModeSpec> builtIns,
        Map<String, AgentRuntimeModeSpec> loaded
    ) {
        String id = normalize(text(config.get("id"), ""));
        if (!hasText(id)) {
            throw invalid("У custom runtime mode должен быть id");
        }
        if (builtIns.containsKey(id) || loaded.containsKey(id)) {
            throw invalid("Custom runtime mode не может переопределять существующий id: " + id);
        }
        if (AgentRuntimeModeRegistry.isInternalReservedModeId(id)) {
            throw invalid("Custom runtime mode не может использовать системный reserved id: " + id);
        }
        String basedOn = normalize(text(first(config, "basedOn", "baseMode", "extends"), AgentRuntimeModeRegistry.AGENT_DEFAULT));
        AgentRuntimeModeSpec base = builtIns.get(basedOn);
        if (base == null) {
            throw invalid("Custom runtime mode " + id + " ссылается на неизвестный basedOn: " + basedOn);
        }

        CapabilityProfile compatibilityProfile = compatibilityProfile(config.get("compatibilityProfile"), base, properties);
        ModePersona persona = persona(config, base, properties);
        ModeDecisionPolicy decisions = decisions(config, base, properties);
        ModeCapabilityPolicy capabilities = capabilities(map(config.get("capabilities")), base, properties);
        Map<String, Object> metadata = metadata(config.get("metadata"), base, basedOn);

        return new AgentRuntimeModeSpec(
            id,
            text(config.get("displayName"), id),
            text(config.get("description"), base.description()),
            compatibilityProfile,
            persona,
            decisions,
            capabilities,
            approval(map(config.get("approval")), base),
            base.delegation(),
            base.mutations(),
            base.taskBoard(),
            base.trace(),
            metadata
        );
    }

    private static Map<String, Object> yaml(ResourceLoader resourceLoader, String location) {
        Resource resource = resourceLoader.getResource(location);
        if (!resource.exists()) {
            throw invalid("YAML custom modes не найден: " + location);
        }
        YamlMapFactoryBean factory = new YamlMapFactoryBean();
        factory.setResources(resource);
        factory.afterPropertiesSet();
        Map<String, Object> object = factory.getObject();
        return object == null ? Map.of() : object;
    }

    private static List<Map<String, Object>> modeConfigs(Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (raw instanceof Iterable<?> iterable) {
            List<Map<String, Object>> result = new ArrayList<>();
            for (Object item : iterable) {
                result.add(map(item));
            }
            return result;
        }
        if (raw instanceof Map<?, ?> modesMap) {
            List<Map<String, Object>> result = new ArrayList<>();
            for (Map.Entry<?, ?> entry : modesMap.entrySet()) {
                Map<String, Object> config = new LinkedHashMap<>(map(entry.getValue()));
                config.putIfAbsent("id", entry.getKey());
                result.add(config);
            }
            return result;
        }
        throw invalid("Поле modes должно быть list или map");
    }

    private static CapabilityProfile compatibilityProfile(
        Object raw,
        AgentRuntimeModeSpec base,
        AgentWorkflowProperties properties
    ) {
        if (raw == null || raw.toString().isBlank()) {
            return base.compatibilityProfile();
        }
        CapabilityProfile profile = enumValue(CapabilityProfile.class, raw.toString(), "compatibilityProfile");
        if (profile == CapabilityProfile.TASK_WORKER || profile == CapabilityProfile.WEBHOOK_SAFE) {
            throw invalid("Custom runtime mode не может использовать reserved compatibilityProfile: " + profile);
        }
        if (profile == CapabilityProfile.ADMIN && !properties.isRuntimeModesCustomConfigAllowScopeExpansion()) {
            throw invalid("Custom runtime mode не может расширять compatibilityProfile до ADMIN без явного флага");
        }
        if (profile != base.compatibilityProfile() && !properties.isRuntimeModesCustomConfigAllowScopeExpansion()) {
            throw invalid("Custom runtime mode не может менять compatibilityProfile без явного флага");
        }
        return profile;
    }

    private static ModePersona persona(
        Map<String, Object> config,
        AgentRuntimeModeSpec base,
        AgentWorkflowProperties properties
    ) {
        boolean readOnly = bool(first(config, "readOnlyByDefault", "readOnly"), base.persona().readOnlyByDefault());
        if (base.persona().readOnlyByDefault() && !readOnly && !properties.isRuntimeModesCustomConfigAllowScopeExpansion()) {
            throw invalid("Custom runtime mode не может выключить readOnlyByDefault базового режима без явного флага");
        }
        return ModePersona.of(
            text(first(config, "personaRole", "personaName", "persona"), base.persona().role()),
            text(first(config, "personaPrompt", "personaDescription"), base.persona().behaviorPrompt()),
            readOnly
        );
    }

    private static ModeDecisionPolicy decisions(
        Map<String, Object> config,
        AgentRuntimeModeSpec base,
        AgentWorkflowProperties properties
    ) {
        Set<AgentRuntimeDecisionType> requestedAllowed = enumSet(
            AgentRuntimeDecisionType.class,
            first(config, "allowedDecisions", "allowedDecisionTypes")
        );
        Set<AgentRuntimeDecisionType> allowed = requestedAllowed.isEmpty()
            ? base.decisions().allowedDecisionTypes()
            : requestedAllowed;
        if (!properties.isRuntimeModesCustomConfigAllowScopeExpansion()
            && !base.decisions().allowedDecisionTypes().containsAll(allowed)) {
            throw invalid("Custom runtime mode не может расширять allowed decisions относительно basedOn");
        }
        Set<AgentRuntimeDecisionType> denied = union(
            base.decisions().deniedDecisionTypes(),
            enumSet(AgentRuntimeDecisionType.class, first(config, "deniedDecisions", "deniedDecisionTypes"))
        );
        return new ModeDecisionPolicy(allowed, denied);
    }

    private static ModeCapabilityPolicy capabilities(
        Map<String, Object> config,
        AgentRuntimeModeSpec base,
        AgentWorkflowProperties properties
    ) {
        ModeCapabilityPolicy source = base.capabilities();
        return new ModeCapabilityPolicy(
            narrowedEnumSet(
                "allowedTypes",
                source.allowedTypes(),
                enumSet(AgentCapabilityType.class, config.get("allowedTypes")),
                properties
            ),
            narrowedStringSet("allowedLevels", source.allowedLevels(), stringSet(config.get("allowedLevels")), properties),
            narrowedStringSet("allowedCategories", source.allowedCategories(), stringSet(config.get("allowedCategories")), properties),
            narrowedStringSet("allowedTags", source.allowedTags(), stringSet(config.get("allowedTags")), properties),
            union(source.deniedTags(), stringSet(config.get("deniedTags"))),
            union(source.deniedNames(), stringSet(config.get("deniedNames"))),
            permission("allowCustomAgents", source.allowCustomAgents(), config.get("allowCustomAgents"), properties),
            permission("allowPipelines", source.allowPipelines(), config.get("allowPipelines"), properties),
            permission("allowExternalIntegrations", source.allowExternalIntegrations(), config.get("allowExternalIntegrations"), properties),
            permission("allowWriteScopes", source.allowWriteScopes(), config.get("allowWriteScopes"), properties),
            permission("allowAdminRisk", source.allowAdminRisk(), config.get("allowAdminRisk"), properties)
        );
    }

    private static ModeApprovalPolicy approval(Map<String, Object> config, AgentRuntimeModeSpec base) {
        ModeApprovalPolicy source = base.approval();
        if (config.isEmpty()) {
            return source;
        }
        return new ModeApprovalPolicy(
            bool(config.get("requireApprovalForAnySideEffect"), source.requireApprovalForAnySideEffect()),
            bool(config.get("requireApprovalForExternalIntegration"), source.requireApprovalForExternalIntegration()),
            bool(config.get("requireApprovalForWriteScope"), source.requireApprovalForWriteScope()),
            bool(config.get("requireApprovalForHighRisk"), source.requireApprovalForHighRisk()),
            source.allowApprovalBypassOnResume() && bool(config.get("allowApprovalBypassOnResume"), source.allowApprovalBypassOnResume())
        );
    }

    private static Map<String, Object> metadata(Object raw, AgentRuntimeModeSpec base, String basedOn) {
        Map<String, Object> result = new LinkedHashMap<>(base.metadata());
        result.putAll(map(raw));
        result.put("builtIn", false);
        result.put("customMode", true);
        result.put("basedOn", basedOn);
        return Map.copyOf(result);
    }

    private static <E extends Enum<E>> Set<E> narrowedEnumSet(
        String field,
        Set<E> base,
        Set<E> requested,
        AgentWorkflowProperties properties
    ) {
        if (requested.isEmpty()) {
            return base;
        }
        if (!properties.isRuntimeModesCustomConfigAllowScopeExpansion() && !base.containsAll(requested)) {
            throw invalid("Custom runtime mode не может расширять " + field + " относительно basedOn");
        }
        return requested;
    }

    private static Set<String> narrowedStringSet(
        String field,
        Set<String> base,
        Set<String> requested,
        AgentWorkflowProperties properties
    ) {
        if (requested.isEmpty()) {
            return base;
        }
        if (!base.isEmpty() && !properties.isRuntimeModesCustomConfigAllowScopeExpansion()) {
            Set<String> normalizedBase = normalizedSet(base);
            if (!normalizedBase.containsAll(normalizedSet(requested))) {
                throw invalid("Custom runtime mode не может расширять " + field + " относительно basedOn");
            }
        }
        return requested;
    }

    private static boolean permission(
        String field,
        boolean base,
        Object raw,
        AgentWorkflowProperties properties
    ) {
        if (raw == null) {
            return base;
        }
        boolean requested = bool(raw, base);
        if (requested && !base && !properties.isRuntimeModesCustomConfigAllowScopeExpansion()) {
            throw invalid("Custom runtime mode не может включить " + field + " относительно basedOn без явного флага");
        }
        return requested;
    }

    private static Map<String, Object> map(Object raw) {
        if (raw == null) {
            return Map.of();
        }
        if (raw instanceof Map<?, ?> rawMap) {
            Map<String, Object> result = new LinkedHashMap<>();
            rawMap.forEach((key, value) -> result.put(key == null ? "" : key.toString(), value));
            return result;
        }
        throw invalid("Ожидался YAML object/map, получено: " + raw.getClass().getSimpleName());
    }

    private static Object first(Map<String, Object> source, String... keys) {
        for (String key : keys) {
            if (source.containsKey(key)) {
                return source.get(key);
            }
        }
        return null;
    }

    private static String text(Object raw, String fallback) {
        if (raw == null || raw.toString().isBlank()) {
            return fallback;
        }
        return raw.toString().trim();
    }

    private static boolean bool(Object raw, boolean fallback) {
        if (raw == null || raw.toString().isBlank()) {
            return fallback;
        }
        if (raw instanceof Boolean value) {
            return value;
        }
        return Boolean.parseBoolean(raw.toString().trim());
    }

    private static Set<String> stringSet(Object raw) {
        if (raw == null) {
            return Set.of();
        }
        if (raw instanceof Iterable<?> iterable) {
            List<String> values = new ArrayList<>();
            for (Object item : iterable) {
                if (item != null && !item.toString().isBlank()) {
                    values.add(item.toString().trim());
                }
            }
            return Set.copyOf(values);
        }
        return java.util.Arrays.stream(raw.toString().split(","))
            .map(String::trim)
            .filter(AgentRuntimeModeCustomConfigLoader::hasText)
            .collect(Collectors.toUnmodifiableSet());
    }

    private static <E extends Enum<E>> Set<E> enumSet(Class<E> type, Object raw) {
        Set<String> values = stringSet(raw);
        if (values.isEmpty()) {
            return Set.of();
        }
        EnumSet<E> result = EnumSet.noneOf(type);
        for (String value : values) {
            result.add(enumValue(type, value, type.getSimpleName()));
        }
        return Set.copyOf(result);
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String raw, String field) {
        try {
            return Enum.valueOf(type, normalize(raw));
        } catch (IllegalArgumentException error) {
            throw invalid("Неизвестное значение " + field + ": " + raw);
        }
    }

    private static <T> Set<T> union(Set<T> left, Set<T> right) {
        if ((left == null || left.isEmpty()) && (right == null || right.isEmpty())) {
            return Set.of();
        }
        java.util.LinkedHashSet<T> result = new java.util.LinkedHashSet<>();
        if (left != null) {
            result.addAll(left);
        }
        if (right != null) {
            result.addAll(right);
        }
        return Set.copyOf(result);
    }

    private static Set<String> normalizedSet(Set<String> values) {
        return values.stream()
            .filter(AgentRuntimeModeCustomConfigLoader::hasText)
            .map(AgentRuntimeModeCustomConfigLoader::normalize)
            .collect(Collectors.toUnmodifiableSet());
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static IllegalStateException invalid(String message) {
        return new IllegalStateException(message);
    }
}
