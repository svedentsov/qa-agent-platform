package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain
        .PushSemanticRulePromptCardContracts.RulePromptCardV1;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticRulePromptCardRegistryLocalizationTest {

    private static final Pattern ENGLISH_PROSE = Pattern.compile(
            "\\b[a-z]{2,}\\s+[a-z]{2,}\\b"
    );

    private final PushSemanticRulePromptCardRegistry registry = registry();

    @Test
    void dataCatalogExactlyCoversAllBootstrapEvaluatorCards() {
        ObjectMapper mapper = new ObjectMapper();
        PushEvaluatorSeedCatalog catalog = new PushEvaluatorSeedCatalog(
                mapper
        );
        PushEvaluatorPolicyRegistry policies =
                new PushEvaluatorPolicyRegistry(mapper);

        assertThat(catalog.codes())
                .hasSize(51)
                .containsExactlyInAnyOrderElementsOf(
                        policies.snapshot().rulesByCode().keySet()
                );
        assertThat(catalog.codes())
                .allSatisfy(code -> {
                    assertThat(catalog.require(code).label()).isNotBlank();
                    assertThat(catalog.require(code).description()).isNotBlank();
                });
    }

    @Test
    void exposesRussianInstructionalGuidanceWithNewCardLineage() {
        assertThat(PushSemanticRulePromptCardRegistry.CARD_VERSION)
                .isEqualTo("push-evaluator-rule-card-ru-v3");
        assertThat(PushSemanticRulePromptCardRegistry.REGISTRY_VERSION)
                .isEqualTo("push-evaluator-rule-card-registry-ru-v3");

        List<String> guidance = registry.all().stream()
                .flatMap(PushSemanticRulePromptCardRegistryLocalizationTest
                        ::guidance)
                .filter(value -> !value.startsWith(
                        "Нарушение фиксируется только при прямом текстовом "
                ))
                .filter(value -> !value.startsWith(
                        "COMPLIANT допустим, когда доступный текст"
                ))
                .toList();

        assertThat(guidance)
                .noneMatch(value -> ENGLISH_PROSE.matcher(value).find())
                .noneMatch(value -> value.contains("title/description"))
                .noneMatch(value -> value.contains("evidence span"));
        assertThat(registry.require("TOV_FRIENDLY_TONE")
                .violationCriteria())
                .anyMatch(value -> value.contains(
                        "Эта бинарная проверка должна "
                                + "возвращать COMPLIANT"
                ))
                .noneMatch(value -> value.contains(
                        "This binary Friendly Tone rule"
                ));
    }

    @Test
    void definesTitleLengthAsInclusiveUpperBoundsForBothOutcomes() {
        RulePromptCardV1 card = registry.require("TOV_TITLE_LENGTH");

        assertThat(card.objective())
                .contains(
                        "не более 21 символа без эмодзи",
                        "не более 23 символов с эмодзи"
                )
                .doesNotContain(
                        "Заголовок пуша: 21 символ без эмодзи, 23 символа "
                                + "с эмодзи."
                );
        assertThat(card.violationCriteria())
                .anyMatch(value -> value.contains(
                        "VIOLATION, если заголовок без эмодзи содержит более "
                                + "21 символа"
                ))
                .anyMatch(value -> value.contains(
                        "с эмодзи содержит более 23 символов"
                ))
                .anyMatch(value -> value.contains(
                        "evidenceIndex.title.codePointLength"
                ))
                .anyMatch(value -> value.contains(
                        "Запрещено возвращать VIOLATION"
                ));
        assertThat(card.compliantCriteria())
                .anyMatch(value -> value.contains(
                        "COMPLIANT, если заголовок без эмодзи содержит не "
                                + "более 21 символа"
                ))
                .anyMatch(value -> value.contains(
                        "с эмодзи содержит не более 23 символов"
                ));
        assertThat(card.examples())
                .extracting(example -> example.expectedOutcome().name())
                .containsExactly("COMPLIANT", "VIOLATION");
    }

    @Test
    void makesNeutralCallsToActionAndHostilityUnambiguousForWeakModels() {
        RulePromptCardV1 card = registry.require("TOV_FRIENDLY_TONE");

        assertThat(card.violationCriteria())
                .anyMatch(value -> value.contains(
                        "Повелительное наклонение и нейтральный призыв"
                ))
                .anyMatch(value -> value.contains(
                        "Заберите его в удобное время"
                ));
        assertThat(card.compliantCriteria())
                .anyMatch(value -> value.contains(
                        "обязательно верни COMPLIANT"
                ));
        assertThat(card.examples())
                .extracting(example -> example.expectedOutcome().name())
                .containsExactly("COMPLIANT", "VIOLATION");
    }

    private static Stream<String> guidance(RulePromptCardV1 card) {
        return Stream.of(
                card.violationCriteria(),
                card.compliantCriteria(),
                card.exclusions(),
                card.exceptions(),
                card.requiredContext()
        ).flatMap(List::stream);
    }

    private static PushSemanticRulePromptCardRegistry registry() {
        ObjectMapper mapper = new ObjectMapper();
        return new PushSemanticRulePromptCardRegistry(
                mapper,
                new PushEvaluatorSeedCatalog(mapper),
                new PushEvaluatorPolicyRegistry(mapper),
                new PushSemanticTaskContractRegistry(
                        new PushSemanticRubricRegistry(),
                        new PushSemanticOutputSchemaRegistry()
                )
        );
    }
}
