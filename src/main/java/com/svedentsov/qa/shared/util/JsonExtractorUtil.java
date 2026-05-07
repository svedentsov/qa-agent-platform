package com.svedentsov.qa.shared.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Component
@RequiredArgsConstructor
public class JsonExtractorUtil {

    @Qualifier("permissiveObjectMapper")
    private final ObjectMapper permissiveMapper;

    // ==================== JSON Extraction ====================

    public String extractJsonBlock(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }

        String sanitized = sanitizeRawLlmOutput(text);

        String fromMarkdown = extractFromMarkdown(sanitized);
        if (!fromMarkdown.isEmpty() && isValidJson(fromMarkdown)) {
            return fromMarkdown;
        }

        List<String> candidates = extractAllByBalancingBrackets(sanitized);
        for (String candidate : candidates) {
            if (isValidJson(candidate)) {
                return candidate;
            }
        }

        return "";
    }

    private String sanitizeRawLlmOutput(String text) {
        return text.replaceAll("(?i)json\\s*\\n", "")
                .replaceAll(",\\s*]", "]")
                .replaceAll(",\\s*}", "}")
                .trim();
    }

    private String extractFromMarkdown(String text) {
        String jsonBlock = StringUtils.substringBetween(text, "```json", "```");
        if (jsonBlock != null) return jsonBlock.trim();

        jsonBlock = StringUtils.substringBetween(text, "```", "```");
        if (jsonBlock != null) {
            String trimmed = jsonBlock.trim();
            if (trimmed.startsWith("{") || trimmed.startsWith("[")) return trimmed;
        }
        return "";
    }

    private List<String> extractAllByBalancingBrackets(String text) {
        List<String> result = new ArrayList<>();
        char[] chars = text.toCharArray();
        for (int i = 0; i < chars.length; i++) {
            if (chars[i] == '{' || chars[i] == '[') {
                String candidate = extractByBalancingFromIndex(text, i);
                if (!candidate.isEmpty()) {
                    result.add(candidate);
                    i += candidate.length() - 1;
                }
            }
        }
        return result;
    }

    private String extractByBalancingFromIndex(String text, int start) {
        char open = text.charAt(start);
        char close = open == '{' ? '}' : ']';
        int balance = 1;
        boolean inString = false;
        boolean escaping = false;
        for (int i = start + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (escaping) {
                    escaping = false;
                } else if (c == '\\') {
                    escaping = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }

            if (c == '"') {
                inString = true;
            } else if (c == open) {
                balance++;
            } else if (c == close) {
                balance--;
            }
            if (balance == 0) {
                return text.substring(start, i + 1).trim();
            }
        }
        return "";
    }

    private boolean isValidJson(String json) {
        try {
            permissiveMapper.readTree(json);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    // ==================== Value Extraction from JSON ====================

    /**
     * Извлекает строковое значение из JSON по ключу.
     */
    public String extractString(String json, String key, String defaultValue) {
        if (json == null || json.isBlank()) {
            return defaultValue;
        }
        try {
            Pattern pattern = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"");
            Matcher matcher = pattern.matcher(json);
            if (matcher.find()) {
                return matcher.group(1);
            }
            // Пробуем без кавычек (для null, boolean, чисел как строк)
            Pattern patternNoQuotes = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*([^,}\\]]+)");
            Matcher matcherNoQuotes = patternNoQuotes.matcher(json);
            if (matcherNoQuotes.find()) {
                String value = matcherNoQuotes.group(1).trim();
                if (!"null".equals(value)) {
                    return value;
                }
            }
        } catch (Exception e) {
            log.debug("Failed to extract string value for key '{}': {}", key, e.getMessage());
        }
        return defaultValue;
    }

    /**
     * Извлекает числовое значение (double) из JSON по ключу.
     */
    public double extractDouble(String json, String key, double defaultValue) {
        if (json == null || json.isBlank()) {
            return defaultValue;
        }
        try {
            Pattern pattern = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(-?[0-9]+\\.?[0-9]*)");
            Matcher matcher = pattern.matcher(json);
            if (matcher.find()) {
                return Double.parseDouble(matcher.group(1));
            }
        } catch (Exception e) {
            log.debug("Failed to extract double value for key '{}': {}", key, e.getMessage());
        }
        return defaultValue;
    }

    /**
     * Извлекает целочисленное значение из JSON по ключу.
     */
    public int extractInt(String json, String key, int defaultValue) {
        if (json == null || json.isBlank()) {
            return defaultValue;
        }
        try {
            Pattern pattern = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(-?[0-9]+)");
            Matcher matcher = pattern.matcher(json);
            if (matcher.find()) {
                return Integer.parseInt(matcher.group(1));
            }
        } catch (Exception e) {
            log.debug("Failed to extract int value for key '{}': {}", key, e.getMessage());
        }
        return defaultValue;
    }

    /**
     * Извлекает boolean значение из JSON по ключу.
     */
    public boolean extractBoolean(String json, String key, boolean defaultValue) {
        if (json == null || json.isBlank()) {
            return defaultValue;
        }
        try {
            Pattern pattern = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(true|false)");
            Matcher matcher = pattern.matcher(json);
            if (matcher.find()) {
                return Boolean.parseBoolean(matcher.group(1));
            }
        } catch (Exception e) {
            log.debug("Failed to extract boolean value for key '{}': {}", key, e.getMessage());
        }
        return defaultValue;
    }

    /**
     * Извлекает список строк из JSON массива по ключу.
     */
    public List<String> extractStringList(String json, String key) {
        if (json == null || json.isBlank()) {
            return Collections.emptyList();
        }
        try {
            Pattern arrayPattern = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\\[([^\\]]*)\\]");
            Matcher arrayMatcher = arrayPattern.matcher(json);
            if (arrayMatcher.find()) {
                String arrayContent = arrayMatcher.group(1);
                List<String> result = new ArrayList<>();
                Pattern stringPattern = Pattern.compile("\"([^\"]*)\"");
                Matcher stringMatcher = stringPattern.matcher(arrayContent);
                while (stringMatcher.find()) {
                    result.add(stringMatcher.group(1));
                }
                return result;
            }
        } catch (Exception e) {
            log.debug("Failed to extract string list for key '{}': {}", key, e.getMessage());
        }
        return Collections.emptyList();
    }

    /**
     * Извлекает вложенный JSON объект по ключу и возвращает его как Map.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> extractMap(String json, String key) {
        if (json == null || json.isBlank()) {
            return Collections.emptyMap();
        }
        try {
            // Находим начало вложенного объекта
            Pattern startPattern = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\\{");
            Matcher startMatcher = startPattern.matcher(json);
            if (startMatcher.find()) {
                int startIndex = startMatcher.end() - 1; // Позиция открывающей скобки
                String nestedJson = extractByBalancingFromIndex(json, startIndex);
                if (!nestedJson.isEmpty() && isValidJson(nestedJson)) {
                    return permissiveMapper.readValue(nestedJson, Map.class);
                }
            }
        } catch (Exception e) {
            log.debug("Failed to extract map for key '{}': {}", key, e.getMessage());
        }
        return Collections.emptyMap();
    }

    /**
     * Парсит JSON строку в Map.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> parseToMap(String json) {
        if (json == null || json.isBlank()) {
            return Collections.emptyMap();
        }
        try {
            String extracted = extractJsonBlock(json);
            if (!extracted.isEmpty()) {
                return permissiveMapper.readValue(extracted, Map.class);
            }
        } catch (Exception e) {
            log.debug("Failed to parse JSON to map: {}", e.getMessage());
        }
        return Collections.emptyMap();
    }

    /**
     * Парсит JSON строку в список Map.
     */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> parseToList(String json) {
        if (json == null || json.isBlank()) {
            return Collections.emptyList();
        }
        try {
            String extracted = extractJsonBlock(json);
            if (!extracted.isEmpty()) {
                return permissiveMapper.readValue(extracted, List.class);
            }
        } catch (Exception e) {
            log.debug("Failed to parse JSON to list: {}", e.getMessage());
        }
        return Collections.emptyList();
    }

    /**
     * Извлекает вложенный JSON объект по ключу как строку.
     */
    public String extractNestedJson(String json, String key) {
        if (json == null || json.isBlank()) {
            return "";
        }
        try {
            Pattern startPattern = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\\{");
            Matcher startMatcher = startPattern.matcher(json);
            if (startMatcher.find()) {
                int startIndex = startMatcher.end() - 1;
                return extractByBalancingFromIndex(json, startIndex);
            }
            // Пробуем для массива
            Pattern arrayStartPattern = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\\[");
            Matcher arrayStartMatcher = arrayStartPattern.matcher(json);
            if (arrayStartMatcher.find()) {
                int startIndex = arrayStartMatcher.end() - 1;
                return extractByBalancingFromIndex(json, startIndex);
            }
        } catch (Exception e) {
            log.debug("Failed to extract nested JSON for key '{}': {}", key, e.getMessage());
        }
        return "";
    }
}
