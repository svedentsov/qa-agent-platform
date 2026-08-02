package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PushCsvStreamingBoundaryTest {

    @Test
    void parserAndDependencyStayPinnedToTheApprovedStreamingContract() throws Exception {
        String parser = Files.readString(Path.of(
                "src/main/java/com/svedentsov/qa/pushquality/infrastructure/"
                        + "ApacheCommonsPushCsvParser.java"
        ));
        String build = Files.readString(Path.of("build.gradle"));
        String lock = Files.readString(Path.of("gradle.lockfile"));

        assertThat(build)
                .contains("commonsCsvVersion = '1.14.1'")
                .contains("org.apache.commons:commons-csv:${commonsCsvVersion}");
        assertThat(lock)
                .contains("org.apache.commons:commons-csv:1.14.1=");
        assertThat(parser)
                .contains("for (CSVRecord record : parser)")
                .contains(".setDuplicateHeaderMode(DuplicateHeaderMode.DISALLOW)")
                .contains("CodingErrorAction.REPORT")
                .contains("MAX_ROWS = 100_000")
                .contains("MAX_RECORD_BYTES = 65_536")
                .contains("MAX_FIELD_BYTES = 32_768")
                .contains("PREVIEW_ROWS = 20")
                .doesNotContain(
                        ".getRecords()",
                        ".readAllBytes()",
                        ".split(\"\\n\")",
                        ".split(\",\")"
                );
    }
}
