package com.example.ragollama.tms.application.service.agents.tools;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/**
 * Инструмент для извлечения и парсинга JSON из ответов LLM.
 * <p>
 * Функции:
 * - Извлечение JSON из markdown-блоков
 * - Парсинг JSON в Map или POJO
 * - Валидация JSON структуры
 * - Извлечение конкретных полей
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JsonExtractionTool implements AgentTool<JsonExtractionTool.Input, JsonExtractionTool.Output> {

    public static final String NAME = "json-extraction";

    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Извлекает и парсит JSON из текстовых ответов LLM";
    }

    @Override
    public Mono<Output> execute(Input input) {
        return Mono.fromCallable(() -> {
            try {
                String json = extractJson(input.text(), input.extractFromMarkdown());

                if (json == null || json.isBlank()) {
                    return Output.error("No JSON found in input text");
                }

                JsonNode rootNode = objectMapper.readTree(json);

                // Если нужно извлечь конкретное поле
                if (input.fieldPath() != null && !input.fieldPath().isEmpty()) {
                    JsonNode fieldNode = navigateToField(rootNode, input.fieldPath());
                    if (fieldNode == null) {
                        return Output.error("Field not found: " + input.fieldPath());
                    }
                    json = fieldNode.toString();
                }

                // Парсим в Map если нужно
                Map<String, Object> map = null;
                if (input.parseToMap()) {
                    map = objectMapper.readValue(json, new TypeReference<>() {
                    });
                }

                return new Output(true, null, json, map, rootNode);

            } catch (JsonProcessingException e) {
                log.warn("Failed to parse JSON: {}", e.getMessage());
                return Output.error("JSON parse error: " + e.getMessage());
            } catch (Exception e) {
                log.warn("JSON extraction failed", e);
                return Output.error("Extraction failed: " + e.getMessage());
            }
        });
    }

    /**
     * Извлекает JSON из текста.
     */
    private String extractJson(String text, boolean extractFromMarkdown) {
        if (text == null || text.isBlank()) {
            return null;
        }

        String trimmed = text.trim();

        // Если текст уже является JSON
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            return trimmed;
        }

        // Извлечение из markdown-блоков
        if (extractFromMarkdown) {
            // Пробуем ```json блок
            if (trimmed.contains("```json")) {
                int start = trimmed.indexOf("```json") + 7;
                int end = trimmed.indexOf("```", start);
                if (end > start) {
                    return trimmed.substring(start, end).trim();
                }
            }

            // Пробуем обычный ``` блок
            if (trimmed.contains("```")) {
                int start = trimmed.indexOf("```") + 3;
                // Пропускаем возможный идентификатор языка
                while (start < trimmed.length() && trimmed.charAt(start) != '\n' && trimmed.charAt(start) != '{' && trimmed.charAt(start) != '[') {
                    start++;
                }
                if (start < trimmed.length() && (trimmed.charAt(start) == '\n')) {
                    start++;
                }
                int end = trimmed.indexOf("```", start);
                if (end > start) {
                    return trimmed.substring(start, end).trim();
                }
            }
        }

        // Пытаемся найти JSON объект или массив в тексте
        int objectStart = trimmed.indexOf('{');
        int arrayStart = trimmed.indexOf('[');

        if (objectStart >= 0 && (arrayStart < 0 || objectStart < arrayStart)) {
            return extractJsonObject(trimmed, objectStart);
        } else if (arrayStart >= 0) {
            return extractJsonArray(trimmed, arrayStart);
        }

        return null;
    }

    /**
     * Извлекает JSON объект из текста.
     */
    private String extractJsonObject(String text, int start) {
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;

        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);

            if (escaped) {
                escaped = false;
                continue;
            }

            if (c == '\\' && inString) {
                escaped = true;
                continue;
            }

            if (c == '"') {
                inString = !inString;
                continue;
            }

            if (!inString) {
                if (c == '{') depth++;
                else if (c == '}') {
                    depth--;
                    if (depth == 0) {
                        return text.substring(start, i + 1);
                    }
                }
            }
        }

        return null;
    }

    /**
     * Извлекает JSON массив из текста.
     */
    private String extractJsonArray(String text, int start) {
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;

        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);

            if (escaped) {
                escaped = false;
                continue;
            }

            if (c == '\\' && inString) {
                escaped = true;
                continue;
            }

            if (c == '"') {
                inString = !inString;
                continue;
            }

            if (!inString) {
                if (c == '[') depth++;
                else if (c == ']') {
                    depth--;
                    if (depth == 0) {
                        return text.substring(start, i + 1);
                    }
                }
            }
        }

        return null;
    }

    /**
     * Навигирует к полю по пути (например, "data.items[0].name").
     */
    private JsonNode navigateToField(JsonNode root, String path) {
        String[] parts = path.split("\\.");
        JsonNode current = root;

        for (String part : parts) {
            if (current == null || current.isMissingNode()) {
                return null;
            }

            // Обработка индексов массива
            if (part.contains("[")) {
                String fieldName = part.substring(0, part.indexOf("["));
                int index = Integer.parseInt(part.substring(part.indexOf("[") + 1, part.indexOf("]")));

                if (!fieldName.isEmpty()) {
                    current = current.get(fieldName);
                }
                if (current != null && current.isArray()) {
                    current = current.get(index);
                }
            } else {
                current = current.get(part);
            }
        }

        return current;
    }

    // ==================== Input & Output ====================

    /**
     * Входные данные для извлечения JSON.
     */
    public record Input(
            String text,
            boolean extractFromMarkdown,
            boolean parseToMap,
            String fieldPath
    ) {
        /**
         * Извлекает JSON из текста с markdown.
         */
        public static Input fromMarkdown(String text) {
            return new Input(text, true, false, null);
        }

        /**
         * Извлекает JSON и парсит в Map.
         */
        public static Input parseToMap(String text) {
            return new Input(text, true, true, null);
        }

        /**
         * Извлекает конкретное поле из JSON.
         */
        public static Input extractField(String text, String fieldPath) {
            return new Input(text, true, false, fieldPath);
        }

        /**
         * Полный парсинг с извлечением поля в Map.
         */
        public static Input fullParse(String text, String fieldPath) {
            return new Input(text, true, true, fieldPath);
        }
    }

    /**
     * Результат извлечения JSON.
     */
    public record Output(
            boolean success,
            String error,
            String json,
            Map<String, Object> map,
            JsonNode node
    ) {
        public static Output error(String error) {
            return new Output(false, error, null, null, null);
        }

        /**
         * Получает строковое поле.
         */
        public String getString(String field) {
            if (map == null) return null;
            Object value = map.get(field);
            return value != null ? value.toString() : null;
        }

        /**
         * Получает числовое поле.
         */
        public Integer getInteger(String field) {
            if (map == null) return null;
            Object value = map.get(field);
            if (value instanceof Number num) {
                return num.intValue();
            }
            return null;
        }

        /**
         * Получает булево поле.
         */
        public Boolean getBoolean(String field) {
            if (map == null) return null;
            Object value = map.get(field);
            if (value instanceof Boolean bool) {
                return bool;
            }
            return null;
        }

        /**
         * Получает вложенный объект.
         */
        @SuppressWarnings("unchecked")
        public Map<String, Object> getObject(String field) {
            if (map == null) return null;
            Object value = map.get(field);
            if (value instanceof Map) {
                return (Map<String, Object>) value;
            }
            return null;
        }

        /**
         * Получает список.
         */
        @SuppressWarnings("unchecked")
        public List<Object> getList(String field) {
            if (map == null) return null;
            Object value = map.get(field);
            if (value instanceof List) {
                return (List<Object>) value;
            }
            return null;
        }
    }
}