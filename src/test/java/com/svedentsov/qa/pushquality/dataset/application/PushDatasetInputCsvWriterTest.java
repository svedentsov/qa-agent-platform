package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.PushInput;
import com.svedentsov.qa.pushquality.domain.PushCandidateInputContract;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow;
import com.svedentsov.qa.pushquality.infrastructure.ApacheCommonsPushCsvParser;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushDatasetInputCsvWriterTest {
    @Test void preservesExactExecutionCsvColumnsQuotesOrderAndNullHandling() {
        var first = new PushInput("A, \"quote\"", "Line 1\nLine 2", "ru", "PUSH", "IGNORED_CAMPAIGN",
            "opaque-user", null, null, null, UUID.randomUUID(), "IGNORED_ARTIFACT");
        var second = new PushInput("B", "Text", "ru", "PUSH", "PROMOTION");
        String csv = new String(PushDatasetInputCsvWriter.write(List.of(first, second)), StandardCharsets.UTF_8);
        assertThat(csv).isEqualTo("id,insight_title,insight_description,push_title,push_text\r\n"
            + "\"opaque-user\",\"\",\"\",\"A, \"\"quote\"\"\",\"Line 1\nLine 2\"\r\n"
            + "\"\",\"\",\"\",\"B\",\"Text\"\r\n");
        assertThat(csv).doesNotContain("IGNORED_CAMPAIGN", "IGNORED_ARTIFACT", "oracle");
    }

    @Test void preservesSubjectFallbackAndUsesTheActualParserAndNormalization() {
        var input = new PushInput("Cafe\u0301", "Body", "ru", "PUSH", "PROMOTION",
            null, "Ide\u0301e", "  Exact reason  ", "same-group");
        byte[] csv = PushDatasetInputCsvWriter.write(List.of(input));
        List<CsvRow> rows = new ArrayList<>();
        new ApacheCommonsPushCsvParser().parse(
            new ByteArrayInputStream(csv), ColumnMapping.canonical(), rows::add
        );
        assertThat(rows).hasSize(1);
        var row = rows.getFirst();
        assertThat(row.id()).isEqualTo("dataset-" + UUID.nameUUIDFromBytes(
            "push-dataset-subject:same-group".getBytes(StandardCharsets.UTF_8)));
        var normalized = PushCandidateInputContract.normalizedContent(row);
        assertThat(normalized.title()).isEqualTo("Café");
        assertThat(normalized.insightTitle()).isEqualTo("Idée");
        assertThat(normalized.insightDescription()).isEqualTo("  Exact reason  ");
    }
}
