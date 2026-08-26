package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PushProfilePublicationCatalogLockContractTest {

    private static final Path REPOSITORY = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/infrastructure/"
            + "PostgresPushProfilePublicationLifecycleRepository.java"
    );

    @Test
    void freezesEffectiveCatalogWithoutRequiringVersionMutationPrivilege()
        throws Exception {
        String source = Files.readString(REPOSITORY);

        assertThat(source)
            .contains("LOCK TABLE push_evaluator_template_definitions "
                + "IN SHARE MODE")
            .contains("FOR SHARE OF profile, binding")
            .contains("FOR SHARE OF definition")
            .doesNotContain("FOR SHARE OF profile, binding, snapshot")
            .doesNotContain("FOR SHARE OF definition, version")
            .doesNotContain(
                "push_evaluator_template_versions IN SHARE MODE"
            );
    }
}
