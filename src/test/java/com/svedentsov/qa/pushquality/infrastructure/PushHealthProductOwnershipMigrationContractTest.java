package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-migration-contract")
class PushHealthProductOwnershipMigrationContractTest {

    @Test
    void noDeceptionDelegatesHealthAndProductUnits() throws IOException {
        String sql = migration(
            "V644__Exclude_health_and_product_units_from_no_deception.sql"
        );

        assertThat(sql)
            .contains(
                "TOV_NO_DECEPTION",
                "Лечебная вода, чтобы выпить с утра",
                "полностью исключается здесь и получает score=1",
                "TOV_HEALTH_PROMISE",
                "No-deception ownership scope publication failed"
            )
            .doesNotContain("UPDATE push_evaluator_template_versions");
    }

    @Test
    void healthPromiseRequiresAnActualEffectPredicate() throws IOException {
        String sql = migration(
            "V645__Distinguish_product_designation_from_health_promise.sql"
        );

        assertThat(sql)
            .contains(
                "TOV_HEALTH_PROMISE",
                "отдельный предикат о медицинском или физиологическом эффекте",
                "лечебно-столовая вода",
                "не обещает лечение: score=1",
                "Health-promise product-designation publication failed"
            )
            .doesNotContain("UPDATE push_evaluator_template_versions");
    }

    private static String migration(String name) throws IOException {
        return Files.readString(Path.of(
            "src/main/resources/db/migration/" + name
        ));
    }
}
