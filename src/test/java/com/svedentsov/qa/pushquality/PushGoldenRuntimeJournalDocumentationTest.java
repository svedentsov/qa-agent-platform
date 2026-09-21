package com.svedentsov.qa.pushquality;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class PushGoldenRuntimeJournalDocumentationTest {

    private static final Path REPOSITORY_ROOT = Path.of("")
            .toAbsolutePath()
            .normalize();
    private static final Path HISTORICAL_INDEX_DIRECTORY = REPOSITORY_ROOT.resolve(
            "docs/research/golden-dataset-stabilization"
    );
    private static final Path GOLDEN_PLAN = REPOSITORY_ROOT.resolve(
            "docs/plans/push-content-quality-gate/66a-autonomous-golden-pipeline-stabilization.md"
    );
    private static final Path GOLDEN_RUNBOOK = REPOSITORY_ROOT.resolve(
            "docs/runbooks/golden-pipeline.md"
    );
    private static final List<String> RETIRED_LIVE_JOURNAL_MARKERS = List.of(
            "IN_PROGRESS",
            "TODO",
            "BLOCKED",
            "Execution ID",
            "Общий статус",
            "Текущее состояние",
            "Append-only"
    );

    @Test
    void goldenHistoricalMarkdownIsNotALiveRuntimeJournal() throws IOException {
        List<Path> documents;
        try (Stream<Path> files = Files.list(HISTORICAL_INDEX_DIRECTORY)) {
            documents = files
                    .filter(path -> path.getFileName().toString().endsWith(".md"))
                    .toList();
        }

        assertThat(documents).isNotEmpty();
        for (Path document : documents) {
            String source = Files.readString(document);
            assertThat(source)
                    .contains("NON_OPERATIONAL_HISTORICAL_INDEX")
                    .contains("PostgreSQL/API/UI");
            for (String marker : RETIRED_LIVE_JOURNAL_MARKERS) {
                assertThat(source)
                        .as("historical document %s must not restore a live journal", document)
                        .doesNotContain(marker);
            }
        }
    }

    @Test
    void canonicalGoldenPlanAndRunbookRouteLiveEvidenceToThePlatform() throws IOException {
        assertThat(Files.readString(GOLDEN_PLAN))
                .contains("P0 DB/API/UI cutover")
                .contains("PostgreSQL/API/UI");
        assertThat(Files.readString(GOLDEN_RUNBOOK))
                .contains("статическая справка; не источник runtime-состояния")
                .contains("PostgreSQL/API/UI")
                .doesNotContain("Последний run:");
    }
}
