package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushRemainingV28SemanticBoundariesMigrationContractTest {

    @Test
    void scopesTheMigrationToTheFourConfirmedOwners() throws Exception {
        assertThat(sql())
            .contains("actual_count <> 4")
            .contains("'INSIGHT_RUSSIAN_COLLOCATION',")
            .contains("'TOV_PERSONALIZATION_CONFIDENCE',")
            .contains("'TOV_INSIGHT_UTILIZATION',")
            .contains("'TOV_SENSITIVE_INFERENCE_DISCLOSURE',")
            .doesNotContain("'INSIGHT_RUSSIAN_GOVERNMENT',")
            .doesNotContain("'TOV_HEALTH_FACT_GROUNDING'")
            .doesNotContain("'TOV_PRODUCT_PROPERTY_GROUNDING'")
            .doesNotContain("'TOV_HEALTH_CLAIM_GROUNDING'");
    }

    @Test
    void makesNormativePostpositionExplicitlyOutOfScope() throws Exception {
        assertThat(sql())
            .contains("«форель слабосоленая» нормативно")
            .contains("не владеет порядком слов")
            .contains("«форель слабосоленая» → «слабосоленая форель»")
            .contains("'expectedScore', 1");
    }

    @Test
    void distinguishesRepeatedSignalsFromNeutralFunctionalCopy()
            throws Exception {
        assertThat(sql())
            .contains("в 13 заказах")
            .contains("Нейтральная функциональная формулировка")
            .contains("'Единый аккаунт 🗺️'")
            .contains("'Ваш полезный выбор 🥗'");
    }

    @Test
    void protectsPrivacyPreservingInsightAbstraction() throws Exception {
        assertThat(sql())
            .contains("Запрещено снижать score только потому")
            .contains("score не должен быть ниже 0,75")
            .contains("'Премиум за 15 минут'")
            .contains("'expectedScore', 0.75");
    }

    @Test
    void treatsBothBabyThemesAsGenericMerchandising() throws Exception {
        assertThat(sql())
            .contains("«Забота о малыше» и «Всё для малыша»")
            .contains("явно связывает характеристику с получателем")
            .contains("'Забота о малыше 🍼'")
            .contains("'Всё для малыша 🍼'")
            .contains("'expectedEvidence', '[]'::jsonb")
            .contains("'expectedScore', 1");
    }

    @Test
    void publishesImmutableCodecBoundSuccessors() throws Exception {
        assertThat(sql())
            .contains("version_number + 1")
            .contains("'{rendererConfiguration,promptTemplate}'")
            .contains("'{sourceTrace,contributionOwner}'")
            .contains("octet_length(convert_to(")
            .contains(") + 9 > 16384")
            .contains("production_version_id = source.successor_version_id")
            .doesNotContain("UPDATE push_evaluator_template_versions");
    }

    private static String sql() throws Exception {
        return Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V723__Calibrate_remaining_v28_semantic_boundaries.sql"
        ));
    }
}
