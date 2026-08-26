package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightStatus;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PostgresPushEvaluationRunRepositoryLegacyContractTest {

    @Test
    void mapsLegacyMetadataToANonStartableAuthorizationPlaceholder() {
        Preflight preflight = PostgresPushEvaluationRunRepository
            .readStoredPreflight(
                new ObjectMapper().findAndRegisterModules(),
                """
                    {
                      "status":"READY",
                      "encoding":"UTF-8",
                      "delimiter":",",
                      "headers":["id","short_title","short_text"],
                      "totalRows":1,
                      "previewRowLimit":20,
                      "previewRows":[{"id":"private-user"}],
                      "proposedColumnMapping":{
                        "userId":"id",
                        "title":"short_title",
                        "description":"short_text"
                      },
                      "errors":[]
                    }
                    """
            );

        assertThat(preflight.status())
            .isEqualTo(PreflightStatus.INVALID_SCHEMA);
        assertThat(preflight.startAllowed()).isFalse();
        assertThat(preflight.previewRows()).isEmpty();
        assertThat(preflight.headers())
            .containsExactly("id", "short_title", "short_text");
        assertThat(preflight.errors())
            .singleElement()
            .extracting(error -> error.code())
            .isEqualTo("LEGACY_PUSH_RUN_UNSUPPORTED");
    }
}
