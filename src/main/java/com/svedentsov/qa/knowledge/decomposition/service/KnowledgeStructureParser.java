package com.svedentsov.qa.knowledge.decomposition.service;

import com.svedentsov.qa.knowledge.analysis.domain.KnowledgeAnalysisFragment;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class KnowledgeStructureParser {

    private static final Pattern HEADING_PATTERN = Pattern.compile("(?m)^(#{1,6})\\s+(.+?)\\s*$");
    private static final Pattern BLANK_LINES = Pattern.compile("\\n\\s*\\n");
    private static final int DEFAULT_MAX_SECTION_CHARS = 9000;

    public List<ParsedFragment> parse(String pageTitle, String content, Map<String, Object> config) {
        String source = normalize(content);
        if (source.isBlank()) {
            return List.of();
        }

        int maxSectionChars = maxSectionChars(config);
        List<Heading> headings = headings(source);
        if (headings.isEmpty()) {
            return paragraphFallback(pageTitle, source, maxSectionChars, config);
        }

        List<ParsedFragment> fragments = new ArrayList<>();
        Map<Integer, String> headingStack = new LinkedHashMap<>();
        for (int i = 0; i < headings.size(); i++) {
            Heading heading = headings.get(i);
            int contentEnd = i + 1 < headings.size() ? headings.get(i + 1).start() : source.length();
            String body = source.substring(heading.end(), contentEnd).trim();
            boolean hasChildHeading = i + 1 < headings.size() && headings.get(i + 1).level() > heading.level();

            headingStack.keySet().removeIf(level -> level >= heading.level());
            headingStack.put(heading.level(), heading.title());
            if (body.isBlank() && hasChildHeading) {
                continue;
            }

            String sectionContent = body.isBlank() ? heading.title() : body;
            String sourcePath = String.join(" / ", headingStack.values());

            fragments.addAll(splitSection(
                    heading.title(),
                    sectionContent,
                    sourcePath,
                    heading.level(),
                    fragments.size(),
                    maxSectionChars,
                    config
            ));
        }

        return fragments;
    }

    private List<ParsedFragment> splitSection(
            String title,
            String content,
            String sourcePath,
            int headingLevel,
            int currentSize,
            int maxSectionChars,
            Map<String, Object> config) {

        if (content.length() <= maxSectionChars) {
            return List.of(toFragment(title, content, sourcePath, headingLevel, currentSize + 1, null, config));
        }

        List<ParsedFragment> fragments = new ArrayList<>();
        List<String> chunks = chunkByParagraphs(content, maxSectionChars);
        for (int i = 0; i < chunks.size(); i++) {
            String chunkTitle = title + " / part " + (i + 1);
            fragments.add(toFragment(chunkTitle, chunks.get(i), sourcePath, headingLevel, currentSize + i + 1, i + 1, config));
        }
        return fragments;
    }

    private List<ParsedFragment> paragraphFallback(String pageTitle, String content, int maxSectionChars, Map<String, Object> config) {
        List<String> chunks = chunkByParagraphs(content, maxSectionChars);
        List<ParsedFragment> fragments = new ArrayList<>();
        String title = pageTitle == null || pageTitle.isBlank() ? "Knowledge page" : pageTitle.trim();
        for (int i = 0; i < chunks.size(); i++) {
            String chunkTitle = chunks.size() == 1 ? title : title + " / part " + (i + 1);
            fragments.add(toFragment(chunkTitle, chunks.get(i), chunkTitle, 0, i + 1, chunks.size() == 1 ? null : i + 1, config));
        }
        return fragments;
    }

    private ParsedFragment toFragment(
            String title,
            String content,
            String sourcePath,
            int headingLevel,
            int order,
            Integer chunkIndex,
            Map<String, Object> config) {

        String normalizedTitle = title == null || title.isBlank() ? "Fragment " + order : title.trim();
        String normalizedContent = content == null || content.isBlank() ? normalizedTitle : content.trim();
        String fragmentType = classify(normalizedTitle, normalizedContent);
        CategoryMatch category = classifyCategory(fragmentType, normalizedTitle, normalizedContent, config);
        double confidence = confidence(normalizedTitle, normalizedContent, headingLevel);
        double testability = testability(fragmentType, normalizedContent);
        double risk = risk(fragmentType, normalizedContent);
        boolean testModelSource = !List.of("OPEN_QUESTION", "REFERENCE", "OVERVIEW").contains(fragmentType);

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("parser", "deterministic-structure-parser/v1");
        metadata.put("headingLevel", headingLevel);
        metadata.put("chunkIndex", chunkIndex);
        metadata.put("contentLength", normalizedContent.length());
        metadata.put("classificationReason", classificationReason(fragmentType));
        metadata.put("categoryKey", category.categoryKey());
        metadata.put("categorySelectionReason", category.reason());

        String contentHash = sha256(normalizedTitle + "\n" + normalizedContent);
        String fragmentId = slug(sourcePath == null || sourcePath.isBlank() ? normalizedTitle : sourcePath)
                + "-" + order;

        return new ParsedFragment(
                fragmentId,
                category.categoryId(),
                category.categoryKey(),
                fragmentType,
                normalizedTitle,
                normalizedContent,
                sourcePath,
                order,
                snippet(normalizedContent),
                contentHash,
                testModelSource,
                priority(risk),
                confidence,
                testability,
                risk,
                metadata,
                Map.of()
        );
    }

    private List<Heading> headings(String source) {
        Matcher matcher = HEADING_PATTERN.matcher(source);
        List<Heading> headings = new ArrayList<>();
        while (matcher.find()) {
            headings.add(new Heading(
                    matcher.group(1).length(),
                    matcher.group(2).trim(),
                    matcher.start(),
                    matcher.end()
            ));
        }
        return headings;
    }

    private List<String> chunkByParagraphs(String content, int maxSectionChars) {
        if (content.length() <= maxSectionChars) {
            return List.of(content.trim());
        }

        String[] paragraphs = BLANK_LINES.split(content);
        List<String> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String paragraph : paragraphs) {
            String normalized = paragraph.trim();
            if (normalized.isBlank()) {
                continue;
            }
            if (current.length() > 0 && current.length() + normalized.length() + 2 > maxSectionChars) {
                chunks.add(current.toString().trim());
                current.setLength(0);
            }
            if (normalized.length() > maxSectionChars) {
                if (current.length() > 0) {
                    chunks.add(current.toString().trim());
                    current.setLength(0);
                }
                chunks.addAll(chunkLongText(normalized, maxSectionChars));
                continue;
            }
            if (current.length() > 0) {
                current.append("\n\n");
            }
            current.append(normalized);
        }
        if (current.length() > 0) {
            chunks.add(current.toString().trim());
        }
        return chunks.isEmpty() ? List.of(content.trim()) : chunks;
    }

    private List<String> chunkLongText(String content, int maxSectionChars) {
        if (content.length() <= maxSectionChars) {
            return List.of(content);
        }
        List<String> chunks = new ArrayList<>();
        int cursor = 0;
        while (cursor < content.length()) {
            int end = Math.min(content.length(), cursor + maxSectionChars);
            chunks.add(content.substring(cursor, end).trim());
            cursor = end;
        }
        return chunks;
    }

    private String classify(String title, String content) {
        String text = (title + "\n" + content).toLowerCase(Locale.ROOT);
        if (containsAny(text, "open question", "question", "вопрос", "неясно", "todo", "tbd")) {
            return "OPEN_QUESTION";
        }
        if (containsAny(text, "reference", "appendix", "glossary", "ссылка", "глоссар", "справочник")) {
            return "REFERENCE";
        }
        if (containsAny(text, "api", "endpoint", "request", "response", "rest", "graphql", "запрос", "ответ", "эндпоинт")) {
            return "API_CONTRACT";
        }
        if (containsAny(text, "contract", "schema", "payload", "dto", "json", "data model", "контракт", "схема")) {
            return "DATA_CONTRACT";
        }
        if (containsAny(text, "event", "topic", "queue", "kafka", "rabbit", "has_rolled_back", "is_rolling_back", "событ", "топик")) {
            return "INTEGRATION_EVENT";
        }
        if (containsAny(text, "integration", "интеграц", "sync", "асинхрон", "external system")) {
            return "INTEGRATION_FLOW";
        }
        if (containsAny(text, "scenario", "workflow", "flow", "user path", "сценар", "процесс", "флоу", "шаги")) {
            return "WORKFLOW";
        }
        if (containsAny(text, "config", "setting", "parameter", "feature flag", "конфиг", "настрой", "параметр")) {
            return "CONFIGURATION";
        }
        if (containsAny(text, "test data", "fixture", "sample", "тестовые данные", "пример данных")) {
            return "TEST_DATA";
        }
        if (containsAny(text, "sla", "latency", "performance", "security", "availability", "нагруз", "доступност", "безопасност")) {
            return "NON_FUNCTIONAL_REQUIREMENT";
        }
        if (containsAny(text, "rule", "condition", "validation", "business", "правило", "условие", "валидац")) {
            return "BUSINESS_RULE";
        }
        if (containsAny(text, "goal", "objective", "purpose", "цель", "назначение")) {
            return "FEATURE_GOAL";
        }
        return "REQUIREMENT";
    }

    private CategoryMatch classifyCategory(
            String fragmentType,
            String title,
            String content,
            Map<String, Object> config) {

        List<Map<String, Object>> specs = categorySpecs(config);
        if (specs.isEmpty()) {
            return new CategoryMatch(null, fragmentType, "Каталог категорий отсутствует в конфигурации; используется fragmentType.");
        }

        String text = (title + "\n" + content).toLowerCase(Locale.ROOT);
        Map<String, Object> best = null;
        int bestScore = 0;
        for (Map<String, Object> spec : specs) {
            int score = keywordScore(text, spec);
            if (fragmentType.equalsIgnoreCase(stringValue(spec.get("defaultFragmentType")))) {
                score += 2;
            }
            if (fragmentType.equalsIgnoreCase(stringValue(spec.get("key")))) {
                score += 2;
            }
            if (score > bestScore) {
                bestScore = score;
                best = spec;
            }
        }

        if (best != null) {
            return new CategoryMatch(
                    uuidValue(best.get("id")),
                    stringValue(best.get("key")),
                    "Выбрано детерминированным fallback с оценкой " + bestScore + ".");
        }

        for (Map<String, Object> spec : specs) {
            if (fragmentType.equalsIgnoreCase(stringValue(spec.get("defaultFragmentType")))
                    || fragmentType.equalsIgnoreCase(stringValue(spec.get("key")))) {
                return new CategoryMatch(
                        uuidValue(spec.get("id")),
                        stringValue(spec.get("key")),
                        "Категория сопоставлена по fragmentType.");
            }
        }

        return new CategoryMatch(null, fragmentType, "Категория не найдена; используется fragmentType.");
    }

    private List<Map<String, Object>> categorySpecs(Map<String, Object> config) {
        Object raw = config == null ? null : config.get(KnowledgeDecompositionCategoryCatalogService.CONFIG_KEY);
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

    private int keywordScore(String text, Map<String, Object> spec) {
        Object hints = spec.get("matchingHints");
        if (!(hints instanceof Map<?, ?> hintsMap)) {
            return 0;
        }
        Object keywords = hintsMap.get("keywords");
        if (!(keywords instanceof List<?> list)) {
            return 0;
        }
        int score = 0;
        for (Object keyword : list) {
            String value = String.valueOf(keyword).trim().toLowerCase(Locale.ROOT);
            if (!value.isBlank() && text.contains(value)) {
                score += 3;
            }
        }
        return score;
    }

    private String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private UUID uuidValue(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(String.valueOf(value));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private double confidence(String title, String content, int headingLevel) {
        double value = 0.62;
        if (headingLevel > 0) {
            value += 0.12;
        }
        if (title.length() >= 8) {
            value += 0.05;
        }
        if (content.length() >= 300) {
            value += 0.08;
        }
        if (content.length() >= 1500) {
            value += 0.05;
        }
        return clamp(value);
    }

    private double testability(String fragmentType, String content) {
        double base = switch (fragmentType) {
            case "WORKFLOW", "API_CONTRACT", "DATA_CONTRACT", "BUSINESS_RULE" -> 0.78;
            case "INTEGRATION_EVENT", "INTEGRATION_FLOW", "CONFIGURATION", "TEST_DATA" -> 0.70;
            case "NON_FUNCTIONAL_REQUIREMENT", "REQUIREMENT", "FEATURE_GOAL" -> 0.62;
            case "OPEN_QUESTION" -> 0.25;
            case "REFERENCE", "OVERVIEW" -> 0.35;
            default -> 0.55;
        };
        String lower = content.toLowerCase(Locale.ROOT);
        if (containsAny(lower, "given", "when", "then", "expected", "acceptance", "долж", "ожида", "услов", "результ")) {
            base += 0.12;
        }
        if (containsAny(lower, "unknown", "неизвест", "неясно", "tbd", "todo")) {
            base -= 0.18;
        }
        return clamp(base);
    }

    private double risk(String fragmentType, String content) {
        double base = switch (fragmentType) {
            case "API_CONTRACT", "DATA_CONTRACT", "INTEGRATION_EVENT", "INTEGRATION_FLOW" -> 0.60;
            case "BUSINESS_RULE", "WORKFLOW", "NON_FUNCTIONAL_REQUIREMENT" -> 0.52;
            case "CONFIGURATION" -> 0.45;
            default -> 0.35;
        };
        String lower = content.toLowerCase(Locale.ROOT);
        if (containsAny(lower, "rollback", "payment", "billing", "permission", "security", "critical",
                "delete", "migration", "race", "таймаут", "платеж", "доступ", "роль", "ошибк", "критич")) {
            base += 0.20;
        }
        if (containsAny(lower, "optional", "reference", "example", "пример", "справоч")) {
            base -= 0.12;
        }
        return clamp(base);
    }

    private String priority(double risk) {
        if (risk >= 0.82) {
            return "P0";
        }
        if (risk >= 0.65) {
            return "P1";
        }
        if (risk >= 0.45) {
            return "P2";
        }
        return "P3";
    }

    private String classificationReason(String fragmentType) {
        return switch (fragmentType) {
            case "WORKFLOW" -> "Detected scenario or process-flow language.";
            case "INTEGRATION_EVENT" -> "Detected event/topic or asynchronous contract language.";
            case "API_CONTRACT" -> "Detected API request/response or endpoint language.";
            case "DATA_CONTRACT" -> "Detected schema, DTO, payload, or data contract language.";
            case "CONFIGURATION" -> "Detected configuration, setting, or feature-flag language.";
            case "BUSINESS_RULE" -> "Detected rule, validation, or condition language.";
            case "OPEN_QUESTION" -> "Detected unresolved question or TBD language.";
            case "REFERENCE" -> "Detected reference, glossary, appendix, or support-only content.";
            default -> "Classified as a testable requirement fragment by structure.";
        };
    }

    private boolean containsAny(String text, String... candidates) {
        for (String candidate : candidates) {
            if (text.contains(candidate)) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private int maxSectionChars(Map<String, Object> config) {
        Object structure = config == null ? null : config.get("structure");
        if (structure instanceof Map<?, ?> map) {
            Object value = map.get("maxSectionChars");
            if (value instanceof Number number) {
                return Math.max(1500, number.intValue());
            }
            if (value instanceof String string && !string.isBlank()) {
                try {
                    return Math.max(1500, Integer.parseInt(string));
                } catch (NumberFormatException ignored) {
                    return DEFAULT_MAX_SECTION_CHARS;
                }
            }
        }
        return DEFAULT_MAX_SECTION_CHARS;
    }

    private String normalize(String content) {
        return content == null ? "" : content.replace("\r\n", "\n").replace('\r', '\n').trim();
    }

    private String slug(String value) {
        String slug = value == null ? "fragment" : value.toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{IsAlphabetic}\\p{IsDigit}]+", "-")
                .replaceAll("(^-|-$)", "");
        if (slug.isBlank()) {
            return "fragment";
        }
        return slug.length() > 160 ? slug.substring(0, 160).replaceAll("-$", "") : slug;
    }

    private String snippet(String value) {
        String normalized = value.replaceAll("\\s+", " ").trim();
        return normalized.length() <= 600 ? normalized : normalized.substring(0, 600);
    }

    private double clamp(double value) {
        return Math.max(0.0, Math.min(1.0, Math.round(value * 100.0) / 100.0));
    }

    private String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private record Heading(int level, String title, int start, int end) {
    }

    private record CategoryMatch(UUID categoryId, String categoryKey, String reason) {
    }

    public record ParsedFragment(
            String fragmentId,
            UUID categoryId,
            String categoryKey,
            String fragmentType,
            String title,
            String content,
            String sourcePath,
            Integer sourceOrder,
            String sourceSnippet,
            String contentHash,
            Boolean testModelSource,
            String priority,
            Double confidence,
            Double testabilityScore,
            Double riskScore,
            Map<String, Object> metadata,
            Map<String, Object> artifactPayload
    ) {
    }
}
