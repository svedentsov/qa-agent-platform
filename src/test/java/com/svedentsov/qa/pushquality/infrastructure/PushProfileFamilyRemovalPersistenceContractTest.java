package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PushProfileFamilyRemovalPersistenceContractTest {

    private static final Path REPOSITORY = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/infrastructure/"
            + "PostgresPushProfilePublicationCommandRepository.java"
    );

    @Test
    void bindsNullableCommandTargetsExplicitly() throws Exception {
        String source = Files.readString(REPOSITORY);
        int methodStart = source.indexOf(
            "    private Mono<Void> insertCommand("
        );
        int methodEnd = source.indexOf(
            "    private Mono<VersionRow> versionByProfile(",
            methodStart
        );
        String insertCommand = source.substring(methodStart, methodEnd);

        assertThat(insertCommand)
            .doesNotContain(".bind(\"profileId\", profileId)")
            .contains(
                "statement = bindNullable(\n"
                    + "            statement,\n"
                    + "            \"profileId\",\n"
                    + "            profileId,\n"
                    + "            UUID.class\n"
                    + "        );"
            );
    }
}
