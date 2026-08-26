package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("push-quality-live")
class PushXlsxToCsvConverterLiveTest {

    @Test
    void convertsConfiguredRealWorkbookThroughCanonicalPreflight()
        throws Exception {
        String fixture = System.getenv("PUSH_QUALITY_XLSX_FIXTURE");
        Assumptions.assumeTrue(
            fixture != null && !fixture.isBlank(),
            "PUSH_QUALITY_XLSX_FIXTURE is not configured"
        );

        byte[] csv = new PushXlsxToCsvConverter().convert(
            Files.readAllBytes(Path.of(fixture))
        );
        Preflight preflight = new ApacheCommonsPushCsvParser().preflight(
            new ByteArrayInputStream(csv)
        );

        assertThat(preflight.totalRows()).isEqualTo(358);
        assertThat(preflight.headers()).containsExactly(
            "id",
            "insight_title",
            "insight_description",
            "push_title",
            "push_text",
            "Категория",
            "deeplink"
        );
    }
}
