package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushSamokatSignalOwnerMigrationContractTest {

    private static final Pattern PROMPT = Pattern.compile(
        "\\$prompt_v683_(\\d+)\\$(.*?)\\$prompt_v683_\\1\\$",
        Pattern.DOTALL
    );

    @Test
    void migrationCalibratesFiveOwnersWithoutEmbeddingSourceRecords()
        throws Exception {
        String sql = Files.readString(Path.of(
            "src/main/resources/db/migration/"
                + "V683__Calibrate_samokat_signal_owners.sql"
        ));
        String prompts = PROMPT.matcher(sql)
            .results()
            .map(MatchResult::group)
            .reduce("", (left, right) -> left + "\n" + right);

        assertThat(PROMPT.matcher(sql).results()).hasSize(5);
        assertThat(sql)
            .contains("'TOV_PART_INDEPENDENCE'")
            .contains("'TOV_PART_COHERENCE'")
            .contains("'TOV_METAPHOR_NATURALNESS'")
            .contains("'TOV_SEMANTIC_REDUNDANCY'")
            .contains("'TOV_USER_BENEFIT'");
        assertThat(prompts)
            .contains("запрещено разрешать ссылку из description через title")
            .contains("Не объединяйте автоматически одинаковое «мы»")
            .contains("материальный/предметный признак")
            .contains("Два независимых повтора")
            .contains("ЗАПРЕТ НА ДОДУМЫВАНИЕ")
            .contains("score последним")
            .doesNotContain("Прохладный глоток")
            .doesNotContain("Домашняя полка")
            .doesNotContain("Восточное настроение")
            .doesNotContain("Мороженое на жаркий день")
            .doesNotContain("Овощи на плиту")
            .doesNotContain("Ледяная радость")
            .doesNotContain("Ещё и похрустеть")
            .doesNotContain("Сладость без лишнего")
            .doesNotContain("Чайная пауза")
            .doesNotContain("Смотрим кино")
            .doesNotContain("Сладкий перерыв")
            .doesNotContain("Пора готовить")
            .doesNotContain("Идеальный перекус")
            .doesNotContain("Диванный вечер")
            .doesNotContain("Сладкий повод")
            .doesNotContain("Стол накрыт")
            .doesNotContain("Батарейка садится")
            .doesNotContain("Бодрое начало");
    }
}
