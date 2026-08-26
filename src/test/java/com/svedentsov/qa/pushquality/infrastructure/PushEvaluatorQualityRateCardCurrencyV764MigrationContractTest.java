package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorQualityRateCardCurrencyV764MigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V764__Reject_evaluator_quality_rate_card_currency_bypass.sql"
    );

    @Test
    void resolvesRateCardBeforeValidatingCallerCurrency() throws Exception {
        String sql = Files.readString(MIGRATION);
        String normalized = sql.replaceAll("\\s+", " ");

        assertThat(normalized)
            .contains("card.provider = NEW.provider")
            .contains("card.model = NEW.model")
            .contains("card.effective_from <= attempt_started_at")
            .contains("authoritative_rate_card_id IS NOT NULL")
            .contains("btrim(NEW.currency) <> btrim(authoritative_currency)")
            .contains("ELSIF authoritative_rate_card_id IS NULL THEN expected_status := 'NOT_CONFIGURED'")
            .doesNotContain("card.currency = NEW.currency");
    }
}
