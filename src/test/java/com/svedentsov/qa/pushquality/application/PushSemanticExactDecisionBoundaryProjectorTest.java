package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.FailureAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputVariable;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.OutputConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreAnchor;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreDirection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScale;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScaleMode;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.ExampleKind;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorEvidence;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts.GlobalEvaluatorExample;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticExactDecisionBoundaryProjectorTest {

    private static final String HASH = "a".repeat(64);
    private static final EvaluatorRuleGroup FAMILY =
        EvaluatorRuleGroup.valueOf("LANGUAGE");
    private static final EvaluatorRuleCode CODE = EvaluatorRuleCode.of(
        "INSIGHT_RUSSIAN_AGREEMENT",
        FAMILY
    );
    private final PushSemanticExactDecisionBoundaryProjector projector =
        new PushSemanticExactDecisionBoundaryProjector();

    @Test
    void projectsOneExactCompleteInsightInputToTheReviewedDecision() {
        GlobalEvaluatorExample boundary = boundary(
            "Регулярная категория",
            "Отрубы: часть туши повторяются в заказах",
            new BigDecimal("0.58"),
            "Формы «часть» и «повторяются» не согласованы по числу; "
                + "нормативная замена — «часть туши повторяется».",
            List.of(new GlobalEvaluatorEvidence(
                SemanticContentField.INSIGHT_DESCRIPTION,
                "часть туши повторяются"
            ))
        );
        ConfigurableEvaluatorTaskInput input = input(
            "Регулярная категория",
            "Отрубы: часть туши повторяются в заказах",
            List.of(boundary),
            false
        );

        ConfigurableEvaluatorScoreOutput projected =
            (ConfigurableEvaluatorScoreOutput) projector.project(
                input,
                providerOutput(input)
            );

        ConfigurableEvaluatorScoreResult result =
            projected.results().getFirst();
        assertThat(result.score()).isEqualByComparingTo("0.58");
        assertThat(result.reason()).isEqualTo(boundary.expectedReason());
        assertThat(result.evidence()).singleElement().satisfies(evidence -> {
            assertThat(evidence.field()).isEqualTo(
                SemanticContentField.INSIGHT_DESCRIPTION
            );
            assertThat(evidence.quote()).isEqualTo(
                "часть туши повторяются"
            );
            assertThat(evidence.occurrence()).isEqualTo(1);
        });
    }

    @Test
    void doesNotProjectAPartialOrDifferentlyCasedInput() {
        GlobalEvaluatorExample boundary = boundary(
            "Регулярная категория",
            "часть туши повторяются",
            BigDecimal.ZERO,
            "Точная граница требует полного совпадения обоих полей.",
            List.of()
        );
        ConfigurableEvaluatorTaskInput input = input(
            "регулярная категория",
            "Отрубы: часть туши повторяются в заказах",
            List.of(boundary),
            false
        );
        ConfigurableEvaluatorScoreOutput provider = providerOutput(input);

        assertThat(projector.project(input, provider)).isSameAs(provider);
    }

    @Test
    void requiresEveryDeclaredCampaignContextValue() {
        GlobalEvaluatorExample missingContext = boundary(
            "Регулярная категория",
            "Описание без ошибки",
            BigDecimal.ONE,
            "Нарушений согласования в полях инсайта не обнаружено.",
            List.of()
        );
        GlobalEvaluatorExample exactContext = new GlobalEvaluatorExample(
            missingContext.kind(),
            missingContext.title(),
            missingContext.description(),
            Map.of("campaign_context", "{\"segment\":\"test\"}"),
            null,
            List.of(),
            List.of(),
            BigDecimal.ONE,
            missingContext.expectedReason(),
            true
        );
        ConfigurableEvaluatorTaskInput input = input(
            "Регулярная категория",
            "Описание без ошибки",
            List.of(missingContext, exactContext),
            true
        );
        ConfigurableEvaluatorScoreOutput provider = providerOutput(input);

        ConfigurableEvaluatorScoreOutput projected =
            (ConfigurableEvaluatorScoreOutput) projector.project(
                input,
                provider
            );

        assertThat(projected).isNotSameAs(provider);
        assertThat(projected.results().getFirst().reason()).isEqualTo(
            exactContext.expectedReason()
        );
    }

    @Test
    void rejectsAmbiguousDuplicateExactBoundaries() {
        GlobalEvaluatorExample first = boundary(
            "Регулярная категория",
            "Описание без ошибки",
            BigDecimal.ONE,
            "Нарушений согласования в полях инсайта не обнаружено.",
            List.of()
        );
        GlobalEvaluatorExample second = boundary(
            first.title(),
            first.description(),
            new BigDecimal("0.58"),
            "Опубликовано противоречащее точное решение ревьюера.",
            List.of()
        );
        ConfigurableEvaluatorTaskInput input = input(
            first.title(),
            first.description(),
            List.of(first, second),
            false
        );

        assertThatThrownBy(() -> projector.project(
            input,
            providerOutput(input)
        )).isInstanceOf(
            PushSemanticExactDecisionBoundaryProjector
                .InvalidExactDecisionBoundaryException.class
        ).hasMessage(
            "CONFIGURABLE_EVALUATOR_EXACT_BOUNDARY_AMBIGUOUS"
        );
    }

    @Test
    void keepsExactDecisionBoundariesBoundedAtSixteen() {
        List<GlobalEvaluatorExample> boundaries = new ArrayList<>();
        for (int index = 0; index < 17; index++) {
            boundaries.add(boundary(
                "Граница " + index,
                "Описание границы " + index,
                BigDecimal.ONE,
                "Опубликованное точное решение номер " + index + ".",
                List.of()
            ));
        }

        assertThat(input(
            "Граница 0",
            "Описание границы 0",
            boundaries.subList(0, 16),
            false
        ).items().getFirst().exactDecisionBoundaries()).hasSize(16);
        assertThatThrownBy(() -> input(
            "Граница 0",
            "Описание границы 0",
            boundaries,
            false
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Exact evaluator decision boundaries");
    }

    private static GlobalEvaluatorExample boundary(
        String title,
        String description,
        BigDecimal score,
        String reason,
        List<GlobalEvaluatorEvidence> evidence
    ) {
        return new GlobalEvaluatorExample(
            ExampleKind.BOUNDARY,
            title,
            description,
            Map.of(),
            null,
            List.of(),
            evidence,
            score,
            reason,
            true
        );
    }

    private static ConfigurableEvaluatorTaskInput input(
        String insightTitle,
        String insightDescription,
        List<GlobalEvaluatorExample> boundaries,
        boolean campaignContext
    ) {
        SemanticContentItem content = new SemanticContentItem(
            "content-1",
            HASH,
            "Push title",
            "Push description",
            List.of(),
            List.of(),
            campaignContext ? "{\"segment\":\"test\"}" : null,
            insightTitle,
            insightDescription
        );
        List<InputVariable> inputs = new ArrayList<>(List.of(
            new InputVariable(
                "insight_title",
                InputSource.INSIGHT_TITLE,
                true
            ),
            new InputVariable(
                "insight_description",
                InputSource.INSIGHT_DESCRIPTION,
                true
            )
        ));
        if (campaignContext) {
            inputs.add(new InputVariable(
                "campaign_context",
                InputSource.CAMPAIGN_CONTEXT,
                true
            ));
        }
        RuntimeConfiguration runtime = new RuntimeConfiguration(
            RuntimeConfiguration.NUMERIC_VERSION,
            ExecutionMechanism.LLM,
            inputs,
            new OutputConfiguration(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                Set.of(),
                true,
                new ScoreScale(
                    ScoreScale.CURRENT_VERSION,
                    ScoreDirection.HIGHER_IS_BETTER,
                    ScoreScaleMode.CONTINUOUS,
                    List.of(),
                    List.of(
                        new ScoreAnchor(
                            BigDecimal.ZERO,
                            "Ошибка",
                            "Критерий нарушен."
                        ),
                        new ScoreAnchor(
                            BigDecimal.ONE,
                            "Норма",
                            "Критерий соблюдён."
                        )
                    )
                )
            ),
            FailureAction.MARK_FAILED,
            null,
            null
        );
        return new ConfigurableEvaluatorTaskInput(
            FAMILY,
            "evaluator-version:test:exact-v1",
            List.of(new ConfigurableEvaluatorItem(
                "evaluator:item-1",
                HASH,
                CODE,
                content,
                List.of(new EvidenceSpan(
                    SemanticContentField.INSIGHT_DESCRIPTION,
                    0,
                    insightDescription.codePointCount(
                        0,
                        insightDescription.length()
                    ),
                    insightDescription
                )),
                List.of(),
                boundaries
            )),
            "b".repeat(64),
            runtime
        );
    }

    private static ConfigurableEvaluatorScoreOutput providerOutput(
        ConfigurableEvaluatorTaskInput input
    ) {
        ConfigurableEvaluatorItem item = input.items().getFirst();
        return new ConfigurableEvaluatorScoreOutput(
            OutputConfiguration.NUMERIC_SCHEMA_VERSION,
            FAMILY,
            input.evaluatorVersion(),
            List.of(new ConfigurableEvaluatorScoreResult(
                item.itemRef(),
                item.contentHash(),
                item.ruleCode(),
                BigDecimal.ONE,
                "Модель не обнаружила нарушения в проверяемых полях.",
                List.of()
            ))
        );
    }
}
