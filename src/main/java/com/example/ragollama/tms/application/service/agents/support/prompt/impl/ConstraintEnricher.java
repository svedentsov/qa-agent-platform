package com.example.ragollama.tms.application.service.agents.support.prompt.impl;

import com.example.ragollama.tms.application.service.agents.support.prompt.AbstractPromptEnricher;
import com.example.ragollama.tms.application.service.agents.support.prompt.EnrichmentContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * Обогатитель промпта ограничениями и правилами.
 * <p>
 * Добавляет в промпт:
 * - Ограничения по форматированию
 * - Правила валидации
 * - Бизнес-правила
 * - Требования к качеству
 */
@Slf4j
@Component
public class ConstraintEnricher extends AbstractPromptEnricher {

    @Value("${tms.prompt.constraints.max-response-length:2000}")
    private int maxResponseLength;

    @Value("${tms.prompt.constraints.format-json:true}")
    private boolean preferJsonFormat;

    @Value("${tms.prompt.constraints.quality-threshold:0.8}")
    private double qualityThreshold;

    public ConstraintEnricher() {
        super();
    }

    @Override
    public int getPriority() {
        return CONSTRAINT_PRIORITY;
    }

    @Override
    public boolean canEnrich(EnrichmentContext context) {
        return hasValidContext(context);
    }

    @Override
    public Mono<String> enrich(String prompt, EnrichmentContext context) {
        if (!canEnrich(context)) {
            return Mono.just(prompt);
        }

        StringBuilder constraints = new StringBuilder();

        constraints.append("\n\n## Ограничения и правила\n");

        // Ограничения по форматированию
        constraints.append("### Форматирование ответа\n");
        
        if (preferJsonFormat) {
            constraints.append("- Предпочтительный формат ответа: JSON\n");
        }
        
        constraints.append("- Максимальная длина ответа: ")
                   .append(maxResponseLength)
                   .append(" символов\n");
        
        constraints.append("- Используй четкую структуру: заголовки, маркированные списки, кодовые блоки\n");

        // Требования к качеству
        constraints.append("\n### Требования к качеству\n");
        
        constraints.append("- Минимальный уровень достоверности: ")
                   .append(String.format("%.0f%%", qualityThreshold * 100))
                   .append("\n");
        
        constraints.append("- Все утверждения должны быть обоснованы\n");
        constraints.append("- Избегай спекуляций и непроверенной информации\n");

        // Правила валидации
        constraints.append("\n### Правила валидации\n");
        
        if (context.getOperationType() != null) {
            constraints.append("- Тип операции: ")
                       .append(context.getOperationType())
                       .append(" - учитывай специфику этого типа операции\n");
        }
        
        constraints.append("- Проверяй корректность всех данных перед генерацией\n");
        constraints.append("- Сообщай об ошибках в данных, если они обнаружены\n");

        // Доменные правила (в зависимости от типа операции)
        if (context.getSkillName() != null) {
            constraints.append("\n### Специфичные правила для: ")
                       .append(context.getSkillName())
                       .append("\n");
            
            // Добавляем специфичные правила в зависимости от скилла
            constraints.append(getSkillSpecificConstraints(context.getSkillName()));
        }

        log.debug("Enriching prompt with constraints for skill: {}", context.getSkillName());

        return Mono.just(prompt + constraints);
    }

    /**
     * Возвращает специфичные ограничения для различных скиллов.
     */
    private String getSkillSpecificConstraints(String skillName) {
        if (skillName == null) {
            return "";
        }

        // Специфичные правила для разных типов операций
        List<String> generationSkills = List.of(
                "TestCaseGenerationSkill", "TestDesignSkill", "TestCaseGeneration"
        );
        
        List<String> analysisSkills = List.of(
                "TextSimilaritySkill", "SimilarityDetectionSkill", "Analysis"
        );
        
        List<String> reviewSkills = List.of(
                "ReviewSkill", "QualityGateSkill", "Review"
        );

        StringBuilder rules = new StringBuilder();

        if (generationSkills.stream().anyMatch(s -> skillName.contains(s))) {
            rules.append("- Генерируй только валидные и полные тест-кейсы\n");
            rules.append("- Покрывай основной сценарий и граничные случаи\n");
            rules.append("- Используй понятные и однозначные формулировки\n");
        }

        if (analysisSkills.stream().anyMatch(s -> skillName.contains(s))) {
            rules.append("- Предоставляй точные значения схожести\n");
            rules.append("- Объясняй причины выводов\n");
            rules.append("- Учитывай семантическую, а не только синтаксическую схожесть\n");
        }

        if (reviewSkills.stream().anyMatch(s -> skillName.contains(s))) {
            rules.append("- Давай конструктивную обратную связь\n");
            rules.append("- Предлагай конкретные улучшения\n");
            rules.append("- Оценивай по установленным критериям качества\n");
        }

        return rules.toString();
    }

    // Setters for testing
    public void setMaxResponseLength(int maxResponseLength) {
        this.maxResponseLength = maxResponseLength;
    }

    public void setPreferJsonFormat(boolean preferJsonFormat) {
        this.preferJsonFormat = preferJsonFormat;
    }

    public void setQualityThreshold(double qualityThreshold) {
        this.qualityThreshold = qualityThreshold;
    }
}
