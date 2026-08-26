package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushPackagedEvaluatorRegistry;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushEvaluatorCatalogLocalizationMigrationContractTest {

    private static final Path MIGRATION = Path.of(
        "src/main/resources/db/migration/"
            + "V594__Localize_push_evaluator_catalog_ru.sql"
    );
    private static final Pattern EVALUATOR_ROW = Pattern.compile(
        "\\(\\s*'([A-Z][A-Z0-9_]+)'\\s*,"
    );

    @Test
    void localizesEveryPackagedSystemEvaluatorAndLegacyLabels()
        throws IOException {
        String ddl = Files.readString(MIGRATION);
        var expectedCodes = Stream.concat(
            PushPackagedEvaluatorRegistry.systemDefinitions().stream()
                .map(PushPackagedEvaluatorRegistry.SystemDefinition
                    ::evaluatorCode),
            Stream.of(
                "TOV_KEYCAP_DIGIT",
                "DUPLICATE_RECIPIENT",
                "RECIPIENT_ID_EXPOSED"
            )
        ).toList();
        var localizedCodes = EVALUATOR_ROW.matcher(ddl).results()
            .map(result -> result.group(1))
            .filter(code -> !"PROVIDER_HARD_LIMIT_EXCEEDED".equals(code))
            .filter(code -> !"PROVIDER_SAFE_ZONE_EXCEEDED".equals(code))
            .toList();

        assertThat(localizedCodes)
            .containsExactlyInAnyOrderElementsOf(expectedCodes)
            .doesNotHaveDuplicates();
        assertThat(ddl)
            .contains("'Незаполненный плейсхолдер'")
            .contains("'Подтверждённые персональные данные'")
            .contains("'Запрещённая фраза по бренд-гайду'")
            .contains("'Цифровой эмодзи'");
    }

    @Test
    void preservesProjectCopyAndAdvancesOnlyChangedPackagedDefinitions()
        throws IOException {
        String ddl = Files.readString(MIGRATION);

        assertThat(ddl)
            .contains("definition.ownership_kind = 'PACKAGED'")
            .contains("definition.label = localized.legacy_label")
            .contains("definition.description = localized.legacy_description")
            .contains(
                "definition_revision = definition.definition_revision + 1"
            )
            .contains("updated_by = 'flyway-v594'")
            .doesNotContain("SET evaluator_code =")
            .doesNotContain("SET family_code =");
    }
}
