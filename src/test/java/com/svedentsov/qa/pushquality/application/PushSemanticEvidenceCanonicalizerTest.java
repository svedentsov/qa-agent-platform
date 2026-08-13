package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimType;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RationaleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRationaleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorReasonCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorScoreEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticEvidenceCanonicalizerTest {

    private static final String HASH = "a".repeat(64);
    private static final EvaluatorRuleGroup STYLE_GROUP =
            EvaluatorRuleGroup.valueOf("STYLE");
    private static final EvaluatorRuleGroup INDEPENDENCE_GROUP =
            EvaluatorRuleGroup.valueOf("INDEPENDENCE");
    private static final EvaluatorRuleCode SIMPLE_LANGUAGE_RULE =
            EvaluatorRuleCode.of("TOV_SIMPLE_LANGUAGE", STYLE_GROUP);
    private static final EvaluatorRuleCode PART_INDEPENDENCE_RULE =
            EvaluatorRuleCode.of(
                    "TOV_PART_INDEPENDENCE",
                    INDEPENDENCE_GROUP
            );

    private final PushSemanticEvidenceCanonicalizer canonicalizer =
            new PushSemanticEvidenceCanonicalizer();

    @Test
    void restoresExactNumericQuotesAfterCaseAndOuterWhitespaceDrift() {
        SemanticContentItem content = item(
                "content-score",
                "Молоко кончилось? 🍮",
                "Привезём свежее молоко"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );
        ConfigurableEvaluatorScoreOutput output = scoreOutput(
                item,
                List.of(
                        new EvaluatorScoreEvidence(
                                SemanticContentField.TITLE,
                                "молоко",
                                1
                        ),
                        new EvaluatorScoreEvidence(
                                SemanticContentField.DESCRIPTION,
                                " привезём свежее ",
                                1
                        )
                )
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item)
                        ),
                        output
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(
                        new EvaluatorScoreEvidence(
                                SemanticContentField.TITLE,
                                "Молоко",
                                1
                        ),
                        new EvaluatorScoreEvidence(
                                SemanticContentField.DESCRIPTION,
                                "Привезём свежее",
                                1
                        )
                );
    }

    @Test
    void leavesReorderedNumericQuoteForFailClosedGrounding() {
        SemanticContentItem content = item(
                "content-score",
                "Ужин без плиты",
                "Блюда из раздела привезём"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );
        EvaluatorScoreEvidence reordered = new EvaluatorScoreEvidence(
                SemanticContentField.DESCRIPTION,
                "привезём блюда из раздела",
                1
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item)
                        ),
                        scoreOutput(item, List.of(reordered))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(reordered);
    }

    @Test
    void restoresExactNumericQuoteAfterTypographicDashDrift() {
        SemanticContentItem content = item(
                "content-dash",
                "Miau-signal accepted",
                "Cat food is ready"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item)
                        ),
                        scoreOutput(item, List.of(
                                new EvaluatorScoreEvidence(
                                        SemanticContentField.TITLE,
                                        "Miau\u2011signal accepted",
                                        1
                                )
                        ))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(new EvaluatorScoreEvidence(
                        SemanticContentField.TITLE,
                        "Miau-signal accepted",
                        1
                ));
    }

    @Test
    void restoresExactNumericQuoteAfterWhitespaceAdjacentToCommaDrift() {
        SemanticContentItem content = item(
                "content-punctuation-space",
                "Protein selection",
                "fat-free,protein drinks"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item)
                        ),
                        scoreOutput(item, List.of(
                                new EvaluatorScoreEvidence(
                                        SemanticContentField.DESCRIPTION,
                                        "fat-free, protein drinks",
                                        1
                                )
                        ))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(new EvaluatorScoreEvidence(
                        SemanticContentField.DESCRIPTION,
                        "fat-free,protein drinks",
                        1
                ));
    }

    @Test
    void leavesInflectedNumericQuoteForFailClosedGrounding() {
        SemanticContentItem content = item(
                "content-inflection",
                "\u041f\u0440\u043e\u0442\u0435\u0438\u043d \u043d\u0430 \u043d\u0443\u043b\u0435",
                "Description"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "score-item",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(fullTitleWindow(content))
        );
        EvaluatorScoreEvidence inflected = new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "\u043d\u043e\u043b\u044c",
                1
        );

        ConfigurableEvaluatorScoreOutput canonical =
                (ConfigurableEvaluatorScoreOutput) canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "evaluator-version:test:score-v2",
                                List.of(item)
                        ),
                        scoreOutput(item, List.of(inflected))
                );

        assertThat(canonical.results().getFirst().evidence())
                .containsExactly(inflected);
    }

    @Test
    void derivesUnicodeCodePointCoordinatesFromUniqueNfcExcerpt() {
        SemanticContentItem item = item(
                "item-1",
                "😀 Cafe\u0301!",
                "Описание"
        );
        ClaimExtractOutput output = output(
                item,
                new EvidenceSpan(
                        SemanticContentField.TITLE,
                        0,
                        1,
                        "Cafe\u0301"
                )
        );

        ClaimExtractOutput canonical = (ClaimExtractOutput)
                canonicalizer.canonicalize(
                        new ContentTaskInput(
                                SemanticTaskType.CLAIM_EXTRACT,
                                List.of(item)
                        ),
                        output
                );

        assertThat(canonical.results().getFirst().claimCandidates())
                .singleElement()
                .extracting(ClaimCandidate::evidence)
                .satisfies(span -> {
                    assertThat(span.startCodePoint()).isEqualTo(2);
                    assertThat(span.endCodePoint()).isEqualTo(6);
                    assertThat(span.excerpt()).isEqualTo("Café");
                });
    }

    @Test
    void leavesMissingAndRepeatedExcerptsForFailClosedGrounding() {
        SemanticContentItem repeated = item(
                "item-repeated",
                "скидка и скидка",
                "Описание"
        );
        EvidenceSpan ambiguous = new EvidenceSpan(
                SemanticContentField.TITLE,
                1,
                2,
                "скидка"
        );
        ClaimExtractOutput repeatedResult = canonicalize(
                repeated,
                output(repeated, ambiguous)
        );

        assertThat(repeatedResult.results().getFirst()
                .claimCandidates().getFirst().evidence())
                .isSameAs(ambiguous);

        SemanticContentItem missing = item(
                "item-missing",
                "другая строка",
                "Описание"
        );
        EvidenceSpan absent = new EvidenceSpan(
                SemanticContentField.TITLE,
                1,
                2,
                "скидка"
        );
        ClaimExtractOutput missingResult = canonicalize(
                missing,
                output(missing, absent)
        );

        assertThat(missingResult.results().getFirst()
                .claimCandidates().getFirst().evidence())
                .isSameAs(absent);
    }

    @Test
    void restoresToneOfVoiceExcerptFromExactServerWindowCoordinates() {
        SemanticContentItem content = item(
                "content-1",
                "Заказ готов",
                "Заберите его в ближайшем магазине"
        );
        EvidenceSpan serverWindow = new EvidenceSpan(
                SemanticContentField.TITLE,
                0,
                11,
                "Заказ готов"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "tov-item-1",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(serverWindow)
        );
        EvidenceSpan providerEvidence = new EvidenceSpan(
                SemanticContentField.TITLE,
                0,
                11,
                "Заказ готов\nЗаберите его в ближайшем магазине"
        );
        ConfigurableEvaluatorOutput output = new ConfigurableEvaluatorOutput(
                "configurable-evaluator-v1",
                STYLE_GROUP,
                "tov-policy-ru-RU-rollout-v1",
                List.of(new ConfigurableEvaluatorResult(
                        item.itemRef(),
                        HASH,
                        item.ruleCode(),
                        EvaluatorOutcome.VIOLATION,
                        EvaluatorReasonCode.RULE_VIOLATION_OBSERVED,
                        providerEvidence,
                        EvaluatorRationaleCode.DIRECT_RULE_EVIDENCE,
                        null
                ))
        );

        ConfigurableEvaluatorOutput canonical = (ConfigurableEvaluatorOutput)
                canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "tov-policy-ru-RU-rollout-v1",
                                List.of(item)
                        ),
                        output
                );

        assertThat(canonical.results().getFirst().evidence())
                .isEqualTo(serverWindow);
    }

    @Test
    void doesNotChangeToneOfVoiceEvidenceWithUnknownCoordinates() {
        SemanticContentItem content = item(
                "content-1",
                "Заказ готов",
                "Заберите его в ближайшем магазине"
        );
        EvidenceSpan serverWindow = new EvidenceSpan(
                SemanticContentField.TITLE,
                0,
                11,
                "Заказ готов"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "tov-item-1",
                HASH,
                SIMPLE_LANGUAGE_RULE,
                content,
                List.of(serverWindow)
        );
        EvidenceSpan providerEvidence = new EvidenceSpan(
                SemanticContentField.TITLE,
                1,
                11,
                "Неизвестный фрагмент"
        );
        ConfigurableEvaluatorOutput output = new ConfigurableEvaluatorOutput(
                "configurable-evaluator-v1",
                STYLE_GROUP,
                "tov-policy-ru-RU-rollout-v1",
                List.of(new ConfigurableEvaluatorResult(
                        item.itemRef(),
                        HASH,
                        item.ruleCode(),
                        EvaluatorOutcome.VIOLATION,
                        EvaluatorReasonCode.RULE_VIOLATION_OBSERVED,
                        providerEvidence,
                        EvaluatorRationaleCode.DIRECT_RULE_EVIDENCE,
                        null
                ))
        );

        ConfigurableEvaluatorOutput canonical = (ConfigurableEvaluatorOutput)
                canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                STYLE_GROUP,
                                "tov-policy-ru-RU-rollout-v1",
                                List.of(item)
                        ),
                        output
                );

        assertThat(canonical.results().getFirst().evidence())
                .isSameAs(providerEvidence);
    }

    @Test
    void restoresToneOfVoiceCoordinatesFromExactServerWindowText() {
        SemanticContentItem content = item(
                "content-1",
                "Сверхдлинный заголовок для пуша",
                "Описание"
        );
        EvidenceSpan serverWindow = new EvidenceSpan(
                SemanticContentField.TITLE,
                0,
                31,
                "Сверхдлинный заголовок для пуша"
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "tov-item-1",
                HASH,
                PART_INDEPENDENCE_RULE,
                content,
                List.of(serverWindow)
        );
        EvidenceSpan providerEvidence = new EvidenceSpan(
                SemanticContentField.TITLE,
                0,
                30,
                "Сверхдлинный заголовок для пуша"
        );
        ConfigurableEvaluatorOutput output = new ConfigurableEvaluatorOutput(
                "configurable-evaluator-v1",
                INDEPENDENCE_GROUP,
                "tov-policy-ru-RU-rollout-v1",
                List.of(new ConfigurableEvaluatorResult(
                        item.itemRef(),
                        HASH,
                        item.ruleCode(),
                        EvaluatorOutcome.VIOLATION,
                        EvaluatorReasonCode.RULE_VIOLATION_OBSERVED,
                        providerEvidence,
                        EvaluatorRationaleCode.DIRECT_RULE_EVIDENCE,
                        null
                ))
        );

        ConfigurableEvaluatorOutput canonical = (ConfigurableEvaluatorOutput)
                canonicalizer.canonicalize(
                        new ConfigurableEvaluatorTaskInput(
                                INDEPENDENCE_GROUP,
                                "tov-policy-ru-RU-rollout-v1",
                                List.of(item)
                        ),
                        output
                );

        assertThat(canonical.results().getFirst().evidence())
                .isEqualTo(serverWindow);
    }

    private ClaimExtractOutput canonicalize(
            SemanticContentItem item,
            ClaimExtractOutput output
    ) {
        return (ClaimExtractOutput) canonicalizer.canonicalize(
                new ContentTaskInput(
                        SemanticTaskType.CLAIM_EXTRACT,
                        List.of(item)
                ),
                output
        );
    }

    private static ConfigurableEvaluatorScoreOutput scoreOutput(
            ConfigurableEvaluatorItem item,
            List<EvaluatorScoreEvidence> evidence
    ) {
        return new ConfigurableEvaluatorScoreOutput(
                "configurable-evaluator-score-v2",
                STYLE_GROUP,
                "evaluator-version:test:score-v2",
                List.of(new ConfigurableEvaluatorScoreResult(
                        item.itemRef(),
                        item.contentHash(),
                        item.ruleCode(),
                        new BigDecimal("0.5"),
                        "Краткое объяснение оценки.",
                        evidence
                ))
        );
    }

    private static EvidenceSpan fullTitleWindow(SemanticContentItem item) {
        return new EvidenceSpan(
                SemanticContentField.TITLE,
                0,
                item.title().codePointCount(0, item.title().length()),
                item.title()
        );
    }

    private static ClaimExtractOutput output(
            SemanticContentItem item,
            EvidenceSpan evidence
    ) {
        return new ClaimExtractOutput(
                "claim-extract-v1",
                List.of(new ClaimItemResult(
                        item.itemRef(),
                        item.contentHash(),
                        ItemResultStatus.COMPLETED,
                        List.of(new ClaimCandidate(
                                ClaimType.ABSOLUTE_CLAIM,
                                evidence,
                                null,
                                RationaleCode.EXPLICIT_LITERAL
                        )),
                        null
                ))
        );
    }

    private static SemanticContentItem item(
            String itemRef,
            String title,
            String description
    ) {
        return new SemanticContentItem(
                itemRef,
                HASH,
                "ru-RU",
                "PROMO",
                "android-v1",
                title,
                description,
                List.of()
        );
    }
}
