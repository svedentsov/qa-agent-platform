package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .FailureAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
    .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
    .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticDeterministicSourceContradictionProjectorTest {

    private static final String HASH = "b".repeat(64);
    private static final EvaluatorRuleGroup GROUP =
        EvaluatorRuleGroup.valueOf("STYLE_GUIDE");
    private final PushSemanticDeterministicSourceContradictionProjector
        projector = new PushSemanticDeterministicSourceContradictionProjector();

    @Test
    void contributesVersionToConfigurableEvaluatorFingerprint() {
        assertThat(PushSemanticOutputValidator.fingerprintVersion(
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        )).contains(
            PushSemanticDeterministicSourceContradictionProjector.VERSION
        );
    }

    @Test
    void removesPenaltyWhenClaimedMissingPastryIsPresent() {
        ConfigurableEvaluatorScoreResult result = project(
            "TOV_INSIGHT_UTILIZATION",
            "Без готовки",
            "Куриные блюда и выпечка к обеду",
            new BigDecimal("0.5"),
            "Пуш упоминает курицу, но не упоминает выпечку, поэтому "
                + "передаёт только часть смысла инсайта."
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.evidence()).isEmpty();
        assertThat(result.reason()).contains("опровергнуто");
    }

    @Test
    void removesPenaltyWhenClaimedMissingPhraseIsPresent() {
        ConfigurableEvaluatorScoreResult result = project(
            "TOV_INSIGHT_UTILIZATION",
            "После еды",
            "Жевательная резинка без сахара — в приложении",
            new BigDecimal("0.1"),
            "Пуш не содержит упоминания жевательной резинки без сахара, "
                + "а лишь общий призыв."
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    void keepsPenaltyWhenOneClaimedSignalIsActuallyMissing() {
        ConfigurableEvaluatorScoreResult result = project(
            "TOV_INSIGHT_UTILIZATION",
            "После еды",
            "Жевательная резинка — в приложении",
            new BigDecimal("0.5"),
            "Пуш не содержит жевательной резинки без сахара, поэтому "
                + "передаёт только часть смысла."
        );

        assertThat(result.score()).isEqualByComparingTo("0.5");
    }

    @Test
    void doesNotApplyAbsenceProjectionToAnotherEvaluator() {
        ConfigurableEvaluatorScoreResult result = project(
            "TOV_USER_BENEFIT",
            "После еды",
            "Жевательная резинка без сахара — в приложении",
            new BigDecimal("0.1"),
            "Пуш не содержит упоминания жевательной резинки без сахара, "
                + "а лишь общий призыв."
        );

        assertThat(result.score()).isEqualByComparingTo("0.1");
    }

    private ConfigurableEvaluatorScoreResult project(
        String ruleCode,
        String title,
        String description,
        BigDecimal score,
        String reason
    ) {
        EvaluatorRuleCode rule = EvaluatorRuleCode.of(ruleCode, GROUP);
        SemanticContentItem content = new SemanticContentItem(
            "item-1",
            HASH,
            title,
            description,
            List.of(),
            List.of(),
            null,
            "Инсайт",
            "Описание инсайта"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
            content.itemRef(),
            content.contentHash(),
            rule,
            content,
            PushSemanticEvidenceIndex.configurableEvaluatorWindows(content)
        );
        RuntimeConfiguration runtime = new RuntimeConfiguration(
            RuntimeConfiguration.NUMERIC_VERSION,
            ExecutionMechanism.LLM,
            RuntimeConfiguration.DEFAULT_LLM.inputs(),
            RuntimeConfiguration.DEFAULT_DETERMINISTIC.output(),
            FailureAction.MARK_FAILED,
            null,
            null
        );
        ConfigurableEvaluatorTaskInput input =
            new ConfigurableEvaluatorTaskInput(
                GROUP,
                "evaluator-version:test:source-contradiction",
                List.of(item),
                null,
                runtime
            );
        ConfigurableEvaluatorScoreOutput output =
            new ConfigurableEvaluatorScoreOutput(
                "configurable-evaluator-score-v2",
                GROUP,
                "evaluator-version:test:source-contradiction",
                List.of(new ConfigurableEvaluatorScoreResult(
                    content.itemRef(),
                    content.contentHash(),
                    rule,
                    score,
                    reason,
                    List.of()
                ))
            );
        return ((ConfigurableEvaluatorScoreOutput) projector.project(
            input,
            output
        )).results().getFirst();
    }
}
