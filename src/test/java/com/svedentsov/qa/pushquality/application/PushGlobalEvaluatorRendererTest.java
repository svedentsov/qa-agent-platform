package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPolicyContracts
        .MissingContextOutcome;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
        .ExampleKind;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
        .MissingContextDecisions;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
        .NumericRubric;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
        .RendererConfiguration;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
        .GlobalEvaluatorContent;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
        .GlobalEvaluatorEvidence;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
        .GlobalEvaluatorExample;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorReasonCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .FailureAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .OutputConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ScoreAnchor;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ScoreDirection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ScoreScale;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ReferenceType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.math.BigDecimal;

import static com.svedentsov.qa.pushquality.domain
        .PushGlobalEvaluatorContracts.CONTENT_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushGlobalEvaluatorContracts.LEGACY_CONTENT_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushGlobalEvaluatorContracts.RENDERER_CONFIGURATION_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushGlobalEvaluatorContracts.NUMERIC_CONTENT_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushGlobalEvaluatorContracts.NUMERIC_RENDERER_CONFIGURATION_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushGlobalEvaluatorContracts.COMPOSED_NUMERIC_RENDERER_CONFIGURATION_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushGlobalEvaluatorContracts.NUMERIC_RUBRIC_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushProfilePromptContracts.MAX_PROMPT_UTF8_BYTES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushGlobalEvaluatorRendererTest {

    @Test
    void rendersStoredStructureContextAndEvidenceDeterministically() {
        var content = new GlobalEvaluatorContent(
                CONTENT_VERSION,
                "objective-value",
                List.of("applicability-value"),
                List.of("violation-value"),
                List.of("compliant-value"),
                List.of(),
                List.of(),
                List.of("required-context-value"),
                Set.of(),
                MissingContextOutcome.NOT_APPLICABLE,
                List.of(new GlobalEvaluatorExample(
                        ExampleKind.VIOLATION,
                        "title-value",
                        "description-value",
                        Map.of(
                                "referenceVersion", "editorial-v7",
                                "referenceEntry", "entry-value"
                        ),
                        EvaluatorOutcome.VIOLATION,
                        List.of(EvaluatorReasonCode
                                .RULE_VIOLATION_OBSERVED),
                        List.of(new GlobalEvaluatorEvidence(
                                SemanticContentField.TITLE,
                                "evidence-value"
                        ))
                )),
                rendererConfiguration(),
                null,
                null
        );

        String rendered = new PushGlobalEvaluatorRenderer().render(
                "QUALITY_TERM_EXPLANATION",
                content
        );

        assertThat(rendered).contains(
                "QUALITY_TERM_EXPLANATION",
                "objective-value",
                "referenceEntry=entry-value",
                "referenceVersion=editorial-v7",
                "RULE_VIOLATION_OBSERVED",
                "title=evidence-value"
        );
    }

    @Test
    void rendersOnlyStoredStructureAndRejectsLegacyContent() {
        RendererConfiguration base = rendererConfiguration();
        RendererConfiguration configured = new RendererConfiguration(
                base.configurationVersion(),
                "BEGIN {{evaluatorCode}}\n{{objective}}\n"
                        + "{{applicability}}\n{{violationCriteria}}\n"
                        + "{{compliantCriteria}}\n{{exclusions}}\n"
                        + "{{exceptions}}\n{{requiredContext}}\n"
                        + "{{missingContextDecision}}\n{{examples}}\nEND",
                base.listItemTemplate(),
                base.emptyListText(),
                base.exampleTemplate(),
                base.contextEntryTemplate(),
                base.evidenceTemplate(),
                base.missingContextDecisions()
        );

        assertThat(new PushGlobalEvaluatorRenderer().render(
                "QUALITY_VISIBLE_CONFIGURATION",
                content(CONTENT_VERSION, configured)
        )).startsWith("BEGIN QUALITY_VISIBLE_CONFIGURATION")
                .endsWith("END")
                .doesNotContain("built-in");

        assertThatThrownBy(() -> new PushGlobalEvaluatorRenderer().render(
                "QUALITY_VISIBLE_CONFIGURATION",
                content(LEGACY_CONTENT_VERSION, null)
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no stored renderer configuration");
    }

    @Test
    void rejectsMissingOrUnknownPlaceholders() {
        RendererConfiguration base = rendererConfiguration();
        assertThatThrownBy(() -> new RendererConfiguration(
                base.configurationVersion(),
                "{{evaluatorCode}} {{objective}} {{unknown}}",
                base.listItemTemplate(),
                base.emptyListText(),
                base.exampleTemplate(),
                base.contextEntryTemplate(),
                base.evidenceTemplate(),
                base.missingContextDecisions()
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("documented placeholders");
    }

    @Test
    void rendersACompleteLiteralPromptFromTheGlobalConfiguration() {
        RendererConfiguration base = rendererConfiguration();
        RendererConfiguration configured = new RendererConfiguration(
                base.configurationVersion(),
                "РџСЂРѕРІРµСЂСЊ С‚РѕР»СЊРєРѕ title Рё description. Р’РµСЂРЅРё СЃС‚СЂРѕРіРёР№ JSON.",
                base.listItemTemplate(),
                base.emptyListText(),
                base.exampleTemplate(),
                base.contextEntryTemplate(),
                base.evidenceTemplate(),
                base.missingContextDecisions()
        );

        assertThat(new PushGlobalEvaluatorRenderer().render(
                "QUALITY_LITERAL_PROMPT",
                content(CONTENT_VERSION, configured)
        )).isEqualTo(
                "РџСЂРѕРІРµСЂСЊ С‚РѕР»СЊРєРѕ title Рё description. Р’РµСЂРЅРё СЃС‚СЂРѕРіРёР№ JSON."
        );
    }

    @Test
    void appliesTheUnifiedUtf8LimitToLiteralAuthoring() {
        RendererConfiguration base = rendererConfiguration();
        String maximumPrompt = "a".repeat(MAX_PROMPT_UTF8_BYTES);

        RendererConfiguration configured = new RendererConfiguration(
                base.configurationVersion(),
                maximumPrompt,
                base.listItemTemplate(),
                base.emptyListText(),
                base.exampleTemplate(),
                base.contextEntryTemplate(),
                base.evidenceTemplate(),
                base.missingContextDecisions()
        );

        assertThat(new PushGlobalEvaluatorRenderer().render(
                "QUALITY_LITERAL_PROMPT",
                content(CONTENT_VERSION, configured)
        )).isEqualTo(maximumPrompt);
        assertThatThrownBy(() -> new RendererConfiguration(
                base.configurationVersion(),
                maximumPrompt + "a",
                base.listItemTemplate(),
                base.emptyListText(),
                base.exampleTemplate(),
                base.contextEntryTemplate(),
                base.evidenceTemplate(),
                base.missingContextDecisions()
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("promptTemplate");
    }

    @Test
    void rendersStoredNumericRubricAnchorsAndExamplesWithoutBusinessStatuses() {
        String rendered = new PushGlobalEvaluatorRenderer().render(
                "QUALITY_RELEVANCE",
                numericContent(),
                numericRuntime()
        );

        assertThat(rendered).contains(
                "Эксперт по релевантности",
                "Насколько push соответствует текущей цели",
                "Используй только title и description",
                "Коротко объясни наблюдаемыми признаками",
                "Цитируй только точный фрагмент",
                "0|Не соответствует|",
                "0.5|Частично соответствует|",
                "1|Соответствует|",
                "GOOD|Заказ готов|Откройте приложение|1|Текст релевантен",
                "BAD|Случайная тема|Прогноз погоды|0|Текст не относится к цели",
                "BOUNDARY|Новости заказа|Есть и посторонняя тема|0.5|Соответствие частичное"
        ).doesNotContain(
                "COMPLIANT",
                "VIOLATION",
                "REVIEW",
                "ABSTAIN"
        );
    }

    @Test
    void composedNumericRendererIncludesEveryEditableModelFacingSection() {
        GlobalEvaluatorContent base = numericContent();
        RendererConfiguration legacy = base.rendererConfiguration();
        RendererConfiguration composed = new RendererConfiguration(
                COMPOSED_NUMERIC_RENDERER_CONFIGURATION_VERSION,
                "{{additionalInstructions}}\n{{objective}}\n{{judgeRole}}\n"
                        + "{{metricDefinition}}\n{{allowedInputs}}\n"
                        + "{{applicability}}\n{{procedure}}\n"
                        + "{{highScoreCriteria}}\n{{lowScoreCriteria}}\n"
                        + "{{reasonPolicy}}\n{{evidencePolicy}}\n"
                        + "{{exclusions}}\n{{exceptions}}\n"
                        + "{{requiredContext}}\n{{anchors}}\n{{examples}}",
                legacy.listItemTemplate(),
                legacy.emptyListText(),
                legacy.exampleTemplate(),
                legacy.contextEntryTemplate(),
                legacy.evidenceTemplate(),
                legacy.missingContextDecisions(),
                legacy.anchorTemplate(),
                "Дополнительная закрытая таблица решений."
        );
        GlobalEvaluatorContent content = new GlobalEvaluatorContent(
                base.contentVersion(),
                base.objective(),
                base.applicability(),
                base.violationCriteria(),
                base.compliantCriteria(),
                base.exclusions(),
                base.exceptions(),
                base.requiredContext(),
                base.requiredReferenceTypes(),
                base.missingContextOutcome(),
                base.examples(),
                composed,
                base.numericRubric(),
                null
        );

        String rendered = new PushGlobalEvaluatorRenderer().render(
                "QUALITY_RELEVANCE",
                content,
                numericRuntime()
        );

        assertThat(rendered).contains(
                "Дополнительная закрытая таблица решений.",
                base.objective(),
                base.numericRubric().judgeRole(),
                base.numericRubric().metricDefinition(),
                base.numericRubric().allowedInputs().getFirst(),
                base.applicability().getFirst(),
                base.numericRubric().procedure().getFirst(),
                base.numericRubric().highScoreCriteria().getFirst(),
                base.numericRubric().lowScoreCriteria().getFirst(),
                base.numericRubric().reasonPolicy(),
                base.numericRubric().evidencePolicy(),
                base.exclusions().getFirst(),
                "0|Не соответствует|",
                "GOOD|Заказ готов|Откройте приложение|1|Текст релевантен"
        ).doesNotContain("QUALITY_RELEVANCE");
    }

    @Test
    void simpleNumericRendererUsesOnlyTheMarkdownInstruction() {
        GlobalEvaluatorContent base = numericContent();
        RendererConfiguration legacy = base.rendererConfiguration();
        String instruction = "\n# Проверка инклюзивности\n\n"
                + "Проверь формулировку с учётом "
                + "{{reference:EDITORIAL_LEXICON}}.\n";
        RendererConfiguration simple = new RendererConfiguration(
                COMPOSED_NUMERIC_RENDERER_CONFIGURATION_VERSION,
                "{{additionalInstructions}}",
                legacy.listItemTemplate(),
                legacy.emptyListText(),
                legacy.exampleTemplate(),
                legacy.contextEntryTemplate(),
                legacy.evidenceTemplate(),
                legacy.missingContextDecisions(),
                legacy.anchorTemplate(),
                instruction
        );
        GlobalEvaluatorContent content = new GlobalEvaluatorContent(
                base.contentVersion(),
                base.objective(),
                base.applicability(),
                base.violationCriteria(),
                base.compliantCriteria(),
                base.exclusions(),
                base.exceptions(),
                base.requiredContext(),
                Set.of(ReferenceType.EDITORIAL_LEXICON),
                base.missingContextOutcome(),
                base.examples(),
                simple,
                base.numericRubric(),
                null
        );

        assertThat(simple.linksEveryModelFacingField(true)).isTrue();
        assertThat(new PushGlobalEvaluatorRenderer().render(
                "QUALITY_INCLUSIVE_LANGUAGE",
                content,
                numericRuntime()
        )).isEqualTo(instruction);
    }

    @Test
    void simpleNumericRendererDoesNotInterpretConstructorMarkersInsideInstruction() {
        GlobalEvaluatorContent base = numericContent();
        RendererConfiguration legacy = base.rendererConfiguration();
        String instruction = """
            Сохраните литералы {{judgeRole}} и {{metricDefinition}}.
            Справочник: {{reference:EDITORIAL_LEXICON}}.
            """.trim();
        RendererConfiguration simple = new RendererConfiguration(
                COMPOSED_NUMERIC_RENDERER_CONFIGURATION_VERSION,
                "{{additionalInstructions}}",
                legacy.listItemTemplate(),
                legacy.emptyListText(),
                legacy.exampleTemplate(),
                legacy.contextEntryTemplate(),
                legacy.evidenceTemplate(),
                legacy.missingContextDecisions(),
                legacy.anchorTemplate(),
                instruction
        );
        GlobalEvaluatorContent content = new GlobalEvaluatorContent(
                base.contentVersion(),
                base.objective(),
                base.applicability(),
                base.violationCriteria(),
                base.compliantCriteria(),
                base.exclusions(),
                base.exceptions(),
                base.requiredContext(),
                Set.of(ReferenceType.EDITORIAL_LEXICON),
                base.missingContextOutcome(),
                base.examples(),
                simple,
                base.numericRubric(),
                null
        );

        assertThat(new PushGlobalEvaluatorRenderer().render(
                "QUALITY_LITERAL_CONSTRUCTOR_MARKERS",
                content,
                numericRuntime()
        )).isEqualTo(instruction);
    }

    @Test
    void composedNumericRendererRejectsMissingConstructorPlaceholders() {
        RendererConfiguration legacy = numericRendererConfiguration();
        assertThatThrownBy(() -> new RendererConfiguration(
                COMPOSED_NUMERIC_RENDERER_CONFIGURATION_VERSION,
                "{{additionalInstructions}} {{objective}} {{judgeRole}}",
                legacy.listItemTemplate(),
                legacy.emptyListText(),
                legacy.exampleTemplate(),
                legacy.contextEntryTemplate(),
                legacy.evidenceTemplate(),
                legacy.missingContextDecisions(),
                legacy.anchorTemplate(),
                "Таблица решений"
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("documented placeholders");
    }

    @Test
    void numericContentRequiresGoodBadAndBoundaryScoreExamples() {
        assertThatThrownBy(() -> new GlobalEvaluatorContent(
                NUMERIC_CONTENT_VERSION,
                "Числовая релевантность",
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Set.of(),
                MissingContextOutcome.NO_CONTEXT_REQUIRED,
                List.of(numericExample(ExampleKind.GOOD, "1", "Хорошо")),
                numericRendererConfiguration(),
                numericRubric(),
                null
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("good, bad and boundary");
    }

    private static GlobalEvaluatorContent content(
            String contentVersion,
            RendererConfiguration configuration
    ) {
        return new GlobalEvaluatorContent(
                contentVersion,
                "objective-value",
                List.of(),
                List.of("violation-value"),
                List.of("compliant-value"),
                List.of(),
                List.of(),
                List.of(),
                Set.of(),
                MissingContextOutcome.NO_CONTEXT_REQUIRED,
                List.of(),
                configuration,
                null,
                null
        );
    }

    private static RendererConfiguration rendererConfiguration() {
        return new RendererConfiguration(
                RENDERER_CONFIGURATION_VERSION,
                "{{evaluatorCode}}\n{{objective}}\n{{applicability}}\n"
                        + "{{violationCriteria}}\n{{compliantCriteria}}\n"
                        + "{{exclusions}}\n{{exceptions}}\n"
                        + "{{requiredContext}}\n{{missingContextDecision}}\n"
                        + "{{examples}}",
                "[{{item}}]",
                "<empty>",
                "{{kind}}|{{title}}|{{description}}|{{context}}|"
                        + "{{expectedOutcome}}|{{reasonCodes}}|{{evidence}}",
                "{{key}}={{value}}",
                "{{field}}={{exactExcerpt}}",
                new MissingContextDecisions(
                        "NO_CONTEXT_REQUIRED",
                        "NOT_APPLICABLE",
                        "REVIEW",
                        "REVIEW_FACT_CHECK",
                        "DEFERRED"
                )
        );
    }

    private static GlobalEvaluatorContent numericContent() {
        return new GlobalEvaluatorContent(
                NUMERIC_CONTENT_VERSION,
                "Оцени релевантность.",
                List.of("Проверка применима к любому непустому сообщению."),
                List.of(),
                List.of(),
                List.of("Не используй внешние знания."),
                List.of(),
                List.of(),
                Set.of(),
                MissingContextOutcome.NO_CONTEXT_REQUIRED,
                List.of(
                        numericExample(ExampleKind.GOOD, "1", "Текст релевантен"),
                        numericExample(ExampleKind.BAD, "0", "Текст не относится к цели"),
                        numericExample(ExampleKind.BOUNDARY, "0.5", "Соответствие частичное")
                ),
                numericRendererConfiguration(),
                numericRubric(),
                null
        );
    }

    private static NumericRubric numericRubric() {
        return new NumericRubric(
                NUMERIC_RUBRIC_VERSION,
                "Эксперт по релевантности",
                "Насколько push соответствует текущей цели",
                List.of("title", "description"),
                List.of("Используй только title и description"),
                List.of("Текст прямо поддерживает цель"),
                List.of("Текст не относится к цели"),
                "Коротко объясни наблюдаемыми признаками",
                "Цитируй только точный фрагмент"
        );
    }

    private static GlobalEvaluatorExample numericExample(
            ExampleKind kind,
            String score,
            String reason
    ) {
        String title = switch (kind) {
            case GOOD -> "Заказ готов";
            case BAD -> "Случайная тема";
            default -> "Новости заказа";
        };
        String description = switch (kind) {
            case GOOD -> "Откройте приложение";
            case BAD -> "Прогноз погоды";
            default -> "Есть и посторонняя тема";
        };
        return new GlobalEvaluatorExample(
                kind,
                title,
                description,
                Map.of(),
                null,
                List.of(),
                List.of(),
                new BigDecimal(score),
                reason
        );
    }

    private static RendererConfiguration numericRendererConfiguration() {
        return new RendererConfiguration(
                NUMERIC_RENDERER_CONFIGURATION_VERSION,
                "{{evaluatorCode}}\n{{judgeRole}}\n{{metricDefinition}}\n"
                        + "{{allowedInputs}}\n{{applicability}}\n{{procedure}}\n"
                        + "{{highScoreCriteria}}\n{{lowScoreCriteria}}\n"
                        + "{{reasonPolicy}}\n{{evidencePolicy}}\n{{exclusions}}\n"
                        + "{{exceptions}}\n{{requiredContext}}\n{{anchors}}\n{{examples}}",
                "{{item}}",
                "<empty>",
                "{{kind}}|{{title}}|{{description}}|{{expectedScore}}|{{expectedReason}}{{context}}{{evidence}}",
                "{{key}}={{value}}",
                "{{field}}={{exactExcerpt}}",
                new MissingContextDecisions("none", "n/a", "review", "fact", "deferred"),
                "{{value}}|{{label}}|{{description}}"
        );
    }

    private static RuntimeConfiguration numericRuntime() {
        return new RuntimeConfiguration(
                RuntimeConfiguration.NUMERIC_VERSION,
                ExecutionMechanism.LLM,
                RuntimeConfiguration.DEFAULT_LLM.inputs(),
                new OutputConfiguration(
                        OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                        Set.of(),
                        true,
                        new ScoreScale(
                                ScoreScale.LEGACY_VERSION,
                                ScoreDirection.HIGHER_IS_BETTER,
                                null,
                                List.of(
                                        BigDecimal.ZERO,
                                        new BigDecimal("0.5"),
                                        BigDecimal.ONE
                                ),
                                List.of(
                                        new ScoreAnchor(BigDecimal.ZERO, "Не соответствует", "Описание нулевого уровня"),
                                        new ScoreAnchor(new BigDecimal("0.5"), "Частично соответствует", "Описание среднего уровня"),
                                        new ScoreAnchor(BigDecimal.ONE, "Соответствует", "Описание высокого уровня")
                                )
                        )
                ),
                FailureAction.MARK_FAILED,
                null,
                null
        );
    }
}
