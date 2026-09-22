package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetCsvV1Mapper.MappingException;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportStagingPort.DatasetContext;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.VersionedSubjectSchema;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvTokenRow;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class PushDatasetCsvV1MapperTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final PushDatasetItemCanonicalizationService canonicalizer = mock(
        PushDatasetItemCanonicalizationService.class
    );
    private final PushDatasetCsvV1Mapper csvMapper =
        new PushDatasetCsvV1Mapper(mapper, canonicalizer);

    @Test
    void rejectsLegacyOrUnapprovedColumnNamesBeforeMappingRows() {
        assertThatThrownBy(() -> csvMapper.resolveHeaders(List.of(
            "id",
            "title",
            "body",
            "oracle"
        )))
            .isInstanceOfSatisfying(
                MappingException.class,
                error -> {
                    assertThat(error.code()).isEqualTo(
                        "PUSH_DATASET_IMPORT_HEADER_UNKNOWN"
                    );
                    assertThat(error.path()).isEqualTo("header");
                }
            );
    }

    @Test
    void recordsMalformedOracleAsSafeRowFailureWithoutCallingCanonicalizer() {
        var headers = csvMapper.resolveHeaders(List.of(
            "itemKey",
            "title",
            "body",
            "oracle"
        ));
        CsvTokenRow row = new CsvTokenRow(
            1,
            headers.headers(),
            List.of("key-1", "Heading", "Body", "not-json")
        );

        var result = csvMapper.map(context(), headers, row).block();

        assertThat(result).isNotNull();
        assertThat(result.valid()).isFalse();
        assertThat(result.failureCode()).isEqualTo(
            "PUSH_DATASET_IMPORT_ORACLE_JSON_INVALID"
        );
        assertThat(result.failurePath()).isEqualTo("oracle");
        verifyNoInteractions(canonicalizer);
    }

    private static DatasetContext context() {
        VersionedSubjectSchema subject =
            new PushMessageEvaluatorDatasetSubjectAdapter().subjectSchema();
        return new DatasetContext(
            UUID.randomUUID(),
            UUID.randomUUID(),
            1,
            DatasetPurpose.REGRESSION,
            DatasetStatus.ACTIVE,
            subject.subjectType(),
            subject.adapterVersion(),
            subject.inputSchema(),
            subject.expectedOutputSchema(),
            subject.oracleSchema(),
            subject.metricSet(),
            null
        );
    }
}
