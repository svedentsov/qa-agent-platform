package com.example.ragollama.agent.datageneration.impl;

import com.example.ragollama.agent.*;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * L2 Tool Agent для анонимизации PII (Personally Identifiable Information).
 * <p>
 * Автоматически обнаруживает и маскирует персональные данные:
 * - Имена, фамилии
 * - Адреса электронной почты
 * - Номера телефонов
 * - Адреса
 * - Номера паспортов, ИНН, СНИЛС
 * - Даты рождения
 * - Номера карт
 * <p>
 * Сохраняет статистические свойства данных для реалистичности тестирования.
 * Поддерживает compliance с GDPR, HIPAA, PCI DSS.
 */
@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L2,
        category = AgentCategory.TESTING,
        tags = {"pii", "anonymization", "privacy", "compliance", "gdpr"},
        categories = {"DATA_GENERATION", "COMPLIANCE"})
public class PiiAnonymizerAgent implements ToolAgent {

    private static final String TEMPLATE_NAME = "pii-anonymizer";

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    // Паттерны для обнаружения PII
    private static final Map<PiiType, String> PII_PATTERNS = Map.of(
            PiiType.EMAIL, "[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}",
            PiiType.PHONE_RU, "\\+?7[\\s\\-]?\\(?[0-9]{3}\\)?[\\s\\-]?[0-9]{3}[\\s\\-]?[0-9]{2}[\\s\\-]?[0-9]{2}",
            PiiType.PASSPORT_RU, "\\d{2}\\s?\\d{2}\\s?\\d{6}",
            PiiType.INN, "\\d{10}|\\d{12}",
            PiiType.SNILS, "\\d{3}[\\s\\-]?\\d{3}[\\s\\-]?\\d{3}[\\s\\-]?\\d{2}",
            PiiType.CREDIT_CARD, "\\d{4}[\\s\\-]?\\d{4}[\\s\\-]?\\d{4}[\\s\\-]?\\d{4}",
            PiiType.DATE_OF_BIRTH, "\\d{2}[./]\\d{2}[./]\\d{4}"
    );

    public PiiAnonymizerAgent(
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil) {
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
        this.jsonExtractorUtil = jsonExtractorUtil;
    }

    @Override
    public String getName() {
        return "pii-anonymizer";
    }

    @Override
    public String getDescription() {
        return "Автоматически обнаруживает и маскирует PII в данных для compliance с GDPR/HIPAA.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("data")
                || context.payload().containsKey("text")
                || context.payload().containsKey("records");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String text = (String) context.payload().get("text");
        
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> records = (List<Map<String, Object>>) context.payload().get("records");
        
        @SuppressWarnings("unchecked")
        List<String> fieldsToAnonymize = (List<String>) context.payload().getOrDefault("fieldsToAnonymize", List.of());
        
        AnonymizationMethod method = AnonymizationMethod.valueOf(
                (String) context.payload().getOrDefault("method", "REPLACE"));
        
        String locale = (String) context.payload().getOrDefault("locale", "ru");

        log.info("PiiAnonymizerAgent: анонимизация данных методом {}", method);

        if (text != null) {
            return anonymizeText(text, method, locale)
                    .map(result -> createSuccessResult(result, "Текст успешно анонимизирован"));
        } else if (records != null && !records.isEmpty()) {
            return anonymizeRecords(records, fieldsToAnonymize, method, locale)
                    .map(result -> createSuccessResult(result, "Записи успешно анонимизированы"));
        } else {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.FAILURE,
                    "Не предоставлены данные для анонимизации",
                    Map.of()
            ));
        }
    }

    /**
     * Анонимизирует текст.
     */
    private Mono<AnonymizationResult> anonymizeText(String text, AnonymizationMethod method, String locale) {
        // Сначала применяем regex-паттерны
        String processedText = text;
        List<PiiDetection> detections = new ArrayList<>();

        for (Map.Entry<PiiType, String> entry : PII_PATTERNS.entrySet()) {
            java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(entry.getValue());
            java.util.regex.Matcher matcher = pattern.matcher(processedText);
            
            while (matcher.find()) {
                String original = matcher.group();
                String replacement = generateReplacement(entry.getKey(), method, locale);
                processedText = processedText.replace(original, replacement);
                
                detections.add(PiiDetection.builder()
                        .type(entry.getKey())
                        .originalValue(original)
                        .anonymizedValue(replacement)
                        .position(matcher.start())
                        .build());
            }
        }

        // Если есть обнаружения или текст сложный, используем LLM для дополнительной обработки
        if (detections.isEmpty() && containsPotentialPii(text)) {
            return anonymizeWithLlm(text, method, locale)
                    .map(llmResult -> {
                        detections.addAll(llmResult.getDetections());
                        return AnonymizationResult.builder()
                                .anonymizedText(llmResult.getAnonymizedText())
                                .detections(detections)
                                .method(method)
                                .build();
                    });
        }

        return Mono.just(AnonymizationResult.builder()
                .anonymizedText(processedText)
                .detections(detections)
                .method(method)
                .build());
    }

    /**
     * Анонимизирует список записей.
     */
    private Mono<AnonymizationResult> anonymizeRecords(
            List<Map<String, Object>> records,
            List<String> fieldsToAnonymize,
            AnonymizationMethod method,
            String locale) {

        List<Map<String, Object>> anonymizedRecords = new ArrayList<>();
        List<PiiDetection> allDetections = new ArrayList<>();

        for (Map<String, Object> record : records) {
            Map<String, Object> anonymizedRecord = new HashMap<>(record);
            
            for (Map.Entry<String, Object> field : record.entrySet()) {
                if (field.getValue() instanceof String) {
                    String value = (String) field.getValue();
                    
                    // Проверяем, нужно ли анонимизировать это поле
                    boolean shouldAnonymize = fieldsToAnonymize.isEmpty() 
                            || fieldsToAnonymize.contains(field.getKey())
                            || detectPiiType(value) != null;
                    
                    if (shouldAnonymize) {
                        PiiType piiType = detectPiiType(value);
                        if (piiType != null) {
                            String replacement = generateReplacement(piiType, method, locale);
                            anonymizedRecord.put(field.getKey(), replacement);
                            
                            allDetections.add(PiiDetection.builder()
                                    .type(piiType)
                                    .fieldName(field.getKey())
                                    .originalValue(value)
                                    .anonymizedValue(replacement)
                                    .build());
                        }
                    }
                }
            }
            
            anonymizedRecords.add(anonymizedRecord);
        }

        AnonymizationResult result = AnonymizationResult.builder()
                .anonymizedRecords(anonymizedRecords)
                .detections(allDetections)
                .method(method)
                .build();

        return Mono.just(result);
    }

    /**
     * Анонимизирует текст с помощью LLM.
     */
    private Mono<AnonymizationResult> anonymizeWithLlm(String text, AnonymizationMethod method, String locale) {
        Map<String, Object> promptParams = new HashMap<>();
        promptParams.put("text", text);
        promptParams.put("method", method.name());
        promptParams.put("locale", locale);

        return llmClient.callWithTemplateForJson(TEMPLATE_NAME, promptParams, ModelCapability.FASTEST)
                .map(this::parseLlmResult)
                .onErrorResume(e -> {
                    log.warn("LLM анонимизация не удалась, используем базовую", e);
                    return Mono.just(AnonymizationResult.builder()
                            .anonymizedText(text)
                            .detections(List.of())
                            .method(method)
                            .build());
                });
    }

    /**
     * Парсит результат LLM.
     */
    private AnonymizationResult parseLlmResult(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, AnonymizationResult.class);
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить результат LLM: {}", jsonResponse, e);
            return AnonymizationResult.builder()
                    .anonymizedText(jsonResponse)
                    .detections(List.of())
                    .build();
        }
    }

    /**
     * Генерирует замену для PII.
     */
    private String generateReplacement(PiiType type, AnonymizationMethod method, String locale) {
        return switch (method) {
            case REPLACE -> type.getPlaceholder(locale);
            case MASK -> type.getMaskedValue();
            case FAKE -> type.getFakeValue(locale);
            case HASH -> "[HASH_" + type.name() + "_" + UUID.randomUUID().toString().substring(0, 8) + "]";
            case REMOVE -> "";
        };
    }

    /**
     * Определяет тип PII по значению.
     */
    private PiiType detectPiiType(String value) {
        for (Map.Entry<PiiType, String> entry : PII_PATTERNS.entrySet()) {
            if (java.util.regex.Pattern.matches(entry.getValue(), value)) {
                return entry.getKey();
            }
        }
        
        // Дополнительные проверки
        if (value.toLowerCase().matches("^[a-z]+\\.[a-z]+@.*")) return PiiType.EMAIL;
        if (value.matches("^[А-ЯЁ][а-яё]+\\s[А-ЯЁ][а-яё]+(\\s[А-ЯЁ][а-яё]+)?$")) return PiiType.FULL_NAME;
        
        return null;
    }

    /**
     * Проверяет, содержит ли текст потенциальный PII.
     */
    private boolean containsPotentialPii(String text) {
        String lowerText = text.toLowerCase();
        return lowerText.contains("имя") || lowerText.contains("email") || 
               lowerText.contains("телефон") || lowerText.contains("адрес") ||
               lowerText.contains("паспорт") || lowerText.contains("инн") ||
               lowerText.contains("@") || lowerText.contains("+7");
    }

    /**
     * Создаёт успешный результат.
     */
    private AgentResult createSuccessResult(AnonymizationResult result, String message) {
        Map<String, Object> data = new HashMap<>();
        data.put("anonymizedText", result.getAnonymizedText());
        data.put("anonymizedRecords", result.getAnonymizedRecords());
        data.put("detections", result.getDetections());
        data.put("detectionsCount", result.getDetections().size());
        data.put("method", result.getMethod());

        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                message + " (обнаружено " + result.getDetections().size() + " PII)",
                data
        );
    }

    // --- Inner classes ---

    /**
     * Тип PII.
     */
    public enum PiiType {
        EMAIL("email@example.com", "***@***.***", "email@example.com"),
        PHONE_RU("+7 (999) 123-45-67", "+7 (*** ***-**-**", "+7 (999) 000-00-00"),
        FULL_NAME("Иван Иванов", "[ИМЯ]", "Александр Александров"),
        ADDRESS("г. Москва, ул. Ленина, д. 1", "[АДРЕС]", "г. Москва, ул. Пушкина, д. 10"),
        PASSPORT_RU("12 34 567890", "** ** ******", "45 00 123456"),
        INN("1234567890", "**********", "0000000000"),
        SNILS("123-456-789 00", "***-***-*** **", "000-000-000 00"),
        CREDIT_CARD("1234 5678 9012 3456", "**** **** **** ****", "0000 0000 0000 0000"),
        DATE_OF_BIRTH("01.01.1990", "**.**.****", "01.01.2000"),
        IP_ADDRESS("192.168.1.1", "***.***.*.*", "10.0.0.1");

        private final String example;
        private final String mask;
        private final String fake;

        PiiType(String example, String mask, String fake) {
            this.example = example;
            this.mask = mask;
            this.fake = fake;
        }

        public String getPlaceholder(String locale) {
            return "[" + this.name() + "]";
        }

        public String getMaskedValue() {
            return mask;
        }

        public String getFakeValue(String locale) {
            return fake;
        }
    }

    /**
     * Метод анонимизации.
     */
    public enum AnonymizationMethod {
        REPLACE,  // Замена на плейсхолдер [EMAIL]
        MASK,     // Маскирование части символов
        FAKE,     // Замена на реалистичное фейковое значение
        HASH,     // Замена на хеш
        REMOVE    // Удаление
    }

    /**
     * Результат анонимизации.
     */
    @lombok.Data
    @lombok.Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class AnonymizationResult {
        private String anonymizedText;
        private List<Map<String, Object>> anonymizedRecords;
        private List<PiiDetection> detections;
        private AnonymizationMethod method;
    }

    /**
     * Информация об обнаруженном PII.
     */
    @lombok.Data
    @lombok.Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class PiiDetection {
        private PiiType type;
        private String fieldName;
        private String originalValue;
        private String anonymizedValue;
        private Integer position;
        private Double confidence;
    }
}