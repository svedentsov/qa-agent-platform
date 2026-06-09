package com.svedentsov.qa.knowledge.decomposition.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionCategory;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

@Service
@RequiredArgsConstructor
public class KnowledgeDecompositionCategoryCatalogService {

    public static final String CONFIG_KEY = "decompositionCategories";
    private static final int DEFAULT_MAX_CATEGORIES_FOR_PROMPT = 16;

    private final KnowledgeDecompositionCategoryService categoryService;
    private final ObjectMapper objectMapper;

    public Mono<Map<String, Object>> enrichConfig(UUID spaceId, Map<String, Object> config) {
        Map<String, Object> base = config == null ? new LinkedHashMap<>() : new LinkedHashMap<>(config);
        Object provided = base.get(CONFIG_KEY);
        if (provided instanceof List<?> list) {
            base.put("fragmentTypes", fragmentTypesFromSpecs(list));
            return Mono.just(base);
        }

        return categoryService.effectiveCategories(spaceId, null)
                .map(categories -> {
                    if (categories.isEmpty()) {
                        return base;
                    }
                    List<Map<String, Object>> specs = categories.stream()
                            .map(this::toAgentSpec)
                            .toList();
                    base.put(CONFIG_KEY, specs);
                    base.put("fragmentTypes", fragmentTypesFromSpecs(specs));
                    return base;
                });
    }

    public Map<String, Object> limitCategoriesForPrompt(Map<String, Object> config, String sourceText) {
        List<Map<String, Object>> specs = categorySpecs(config);
        if (specs.isEmpty()) {
            return config == null ? Map.of() : config;
        }

        int maxCategories = maxCategories(config);
        if (specs.size() <= maxCategories) {
            return config == null ? Map.of() : config;
        }

        List<ScoredCategorySpec> ranked = specs.stream()
                .map(spec -> new ScoredCategorySpec(spec, relevanceScore(spec, sourceText)))
                .sorted(Comparator
                        .comparingDouble(ScoredCategorySpec::score)
                        .reversed()
                        .thenComparing(item -> String.valueOf(item.spec().getOrDefault("sortOrder", "999999")))
                        .thenComparing(item -> String.valueOf(item.spec().getOrDefault("key", ""))))
                .limit(maxCategories)
                .toList();

        List<Map<String, Object>> selected = ranked.stream()
                .map(ScoredCategorySpec::spec)
                .toList();
        Map<String, Object> limited = config == null ? new LinkedHashMap<>() : new LinkedHashMap<>(config);
        limited.put(CONFIG_KEY, selected);
        limited.put("fragmentTypes", fragmentTypesFromSpecs(selected));
        limited.put("categoryPromptSelection", Map.of(
                "strategy", "keyword-pattern-relevance",
                "totalCategories", specs.size(),
                "selectedCategories", selected.size(),
                "maxCategories", maxCategories,
                "droppedCategories", Math.max(0, specs.size() - selected.size())
        ));
        return limited;
    }

    public List<Map<String, Object>> categorySpecs(Map<String, Object> config) {
        Object raw = config == null ? null : config.get(CONFIG_KEY);
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> specs = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> spec = new LinkedHashMap<>();
                map.forEach((key, value) -> spec.put(String.valueOf(key), value));
                specs.add(spec);
            }
        }
        return specs;
    }

    public Map<String, Object> findCategorySpec(Map<String, Object> config, String categoryKey) {
        if (categoryKey == null || categoryKey.isBlank()) {
            return Map.of();
        }
        return categorySpecs(config).stream()
                .filter(spec -> categoryKey.equalsIgnoreCase(String.valueOf(spec.getOrDefault("key", ""))))
                .findFirst()
                .orElse(Map.of());
    }

    private List<String> fragmentTypesFromSpecs(List<?> specs) {
        LinkedHashSet<String> types = new LinkedHashSet<>();
        for (Object item : specs) {
            if (item instanceof Map<?, ?> map) {
                Object fragmentType = map.get("defaultFragmentType");
                if (fragmentType instanceof String value && !value.isBlank()) {
                    types.add(value.trim().toUpperCase(java.util.Locale.ROOT));
                }
            }
        }
        return types.isEmpty() ? List.of() : new ArrayList<>(types);
    }

    private Map<String, Object> toAgentSpec(KnowledgeDecompositionCategory category) {
        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("id", category.getId() == null ? null : category.getId().toString());
        spec.put("key", category.getKey());
        spec.put("name", category.getName());
        spec.put("description", category.getDescription());
        spec.put("formationRules", category.getFormationRules());
        spec.put("outputTemplate", objectFromJson(category.getOutputTemplateJson(), Map.of()));
        spec.put("validationRules", objectFromJson(category.getValidationRulesJson(), Map.of()));
        spec.put("matchingHints", objectFromJson(category.getMatchingHintsJson(), Map.of()));
        spec.put("examples", objectFromJson(category.getExamplesJson(), List.of()));
        spec.put("defaultFragmentType", category.getDefaultFragmentType());
        spec.put("defaultRequirementType", category.getDefaultRequirementType());
        spec.put("defaultPriority", category.getDefaultPriority());
        spec.put("sortOrder", category.getSortOrder());
        spec.put("scopeType", category.getScopeType());
        spec.put("specVersion", category.getUpdatedAt() == null
                ? null
                : DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(category.getUpdatedAt()));
        spec.put("specHash", specHash(spec));
        return spec;
    }

    private int maxCategories(Map<String, Object> config) {
        Object promptConfig = config == null ? null : config.get("categoryPrompt");
        if (promptConfig instanceof Map<?, ?> map) {
            Object maxCategories = map.get("maxCategories");
            if (maxCategories instanceof Number number) {
                return Math.max(1, Math.min(64, number.intValue()));
            }
            Object maxPromptTokens = map.get("maxPromptTokens");
            if (maxPromptTokens instanceof Number number) {
                return Math.max(4, Math.min(64, number.intValue() / 420));
            }
        }
        return DEFAULT_MAX_CATEGORIES_FOR_PROMPT;
    }

    private double relevanceScore(Map<String, Object> spec, String sourceText) {
        String source = sourceText == null ? "" : sourceText.toLowerCase(Locale.ROOT);
        if (source.isBlank()) {
            return 0.0;
        }
        double score = 0.0;
        String key = String.valueOf(spec.getOrDefault("key", "")).toLowerCase(Locale.ROOT);
        String name = String.valueOf(spec.getOrDefault("name", "")).toLowerCase(Locale.ROOT);
        if (!key.isBlank() && source.contains(key.toLowerCase(Locale.ROOT).replace('_', ' '))) {
            score += 2.0;
        }
        if (!name.isBlank() && source.contains(name)) {
            score += 2.0;
        }
        Map<String, Object> hints = mapValue(spec.get("matchingHints"));
        for (String keyword : stringList(hints.get("keywords"))) {
            if (!keyword.isBlank() && source.contains(keyword.toLowerCase(Locale.ROOT))) {
                score += keyword.length() <= 3 ? 0.4 : 1.0;
            }
        }
        for (String pattern : stringList(hints.get("patterns"))) {
            try {
                if (!pattern.isBlank() && Pattern.compile(pattern, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(sourceText == null ? "" : sourceText).find()) {
                    score += 2.5;
                }
            } catch (PatternSyntaxException ignored) {
                score -= 0.2;
            }
        }
        return score;
    }

    private Map<String, Object> mapValue(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, item) -> result.put(String.valueOf(key), item));
        return result;
    }

    private List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .map(String::valueOf)
                .map(String::trim)
                .filter(item -> !item.isBlank())
                .toList();
    }

    private String specHash(Map<String, Object> spec) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String material = objectMapper.writeValueAsString(spec);
            byte[] hash = digest.digest(material.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder();
            for (int i = 0; i < Math.min(hash.length, 8); i += 1) {
                result.append(String.format("%02x", hash[i]));
            }
            return result.toString();
        } catch (Exception ignored) {
            return Integer.toHexString(spec.hashCode());
        }
    }

    private Object objectFromJson(Json json, Object fallback) {
        if (json == null || json.asString() == null || json.asString().isBlank()) {
            return fallback;
        }
        try {
            return objectMapper.readValue(json.asString(), new TypeReference<>() {
            });
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private record ScoredCategorySpec(Map<String, Object> spec, double score) {
    }
}
