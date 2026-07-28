package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightStatus;
import com.svedentsov.qa.pushquality.domain.PushCsvContractException;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApacheCommonsPushCsvParserTest {

    private final ApacheCommonsPushCsvParser parser = new ApacheCommonsPushCsvParser();

    @Test
    void preflightHandlesBomQuotedCommasEscapedQuotesAndMultilineFields() {
        byte[] csv = withBom(
                "user_id,title,description\n"
                        + "u-1,\"Save, today\",\"Line one\nLine two\"\n"
                        + "u-2,\"Say \"\"hello\"\"\",Plain body\n"
        );

        var result = parser.preflight(new ByteArrayInputStream(csv));
        List<CsvRow> rows = new ArrayList<>();
        long count = parser.parse(
                new ByteArrayInputStream(csv),
                result.proposedColumnMapping(),
                rows::add
        );

        assertThat(result.status()).isEqualTo(PreflightStatus.READY);
        assertThat(result.encoding()).isEqualTo("UTF-8");
        assertThat(result.delimiter()).isEqualTo(",");
        assertThat(result.headers()).containsExactly("user_id", "title", "description");
        assertThat(result.totalRows()).isEqualTo(2);
        assertThat(result.previewRowLimit()).isEqualTo(20);
        assertThat(result.previewRows()).hasSize(2);
        assertThat(result.previewRows().getFirst())
                .containsEntry("user_id", "u***1")
                .containsEntry("title", "Save, today")
                .containsEntry("description", "Line one\nLine two");
        assertThat(count).isEqualTo(2);
        assertThat(rows)
                .extracting(CsvRow::title)
                .containsExactly("Save, today", "Say \"hello\"");
        assertThat(rows.getFirst().description()).isEqualTo("Line one\nLine two");
    }

    @Test
    void correctableHeaderMappingProblemKeepsBoundedPreflightResult() {
        var result = parser.preflight(utf8("""
                recipient,heading,text
                u-1,Hello,World
                """));

        assertThat(result.status()).isEqualTo(PreflightStatus.NEEDS_MAPPING);
        assertThat(result.totalRows()).isEqualTo(1);
        assertThat(result.errors())
                .extracting(error -> error.field())
                .containsExactly("userId", "title", "description");
    }

    @Test
    void postStartParserUsesExplicitMappingAndPreservesLogicalValues() {
        List<CsvRow> rows = new ArrayList<>();
        long count = parser.parse(
                utf8("""
                        recipient,heading,text
                        00042,  keep source spacing  ,"=not an export formula yet"
                        """),
                new ColumnMapping("recipient", "heading", "text"),
                rows::add
        );

        assertThat(count).isEqualTo(1);
        assertThat(rows.getFirst().userId()).isEqualTo("00042");
        assertThat(rows.getFirst().title()).isEqualTo("  keep source spacing  ");
        assertThat(rows.getFirst().description()).isEqualTo("=not an export formula yet");
    }

    @Test
    void parserRejectsDuplicateHeadersInconsistentWidthAndMalformedQuoting() {
        assertContractCode(
                "CSV_MALFORMED",
                "user_id,title,title\nu-1,Hello,World\n"
        );
        assertContractCode(
                "CSV_RECORD_WIDTH",
                "user_id,title,description\nu-1,Hello\n"
        );
        assertContractCode(
                "CSV_MALFORMED",
                "user_id,title,description\nu-1,\"unterminated,body\n"
        );
    }

    @Test
    void parserRejectsInvalidUtf8OversizedFieldAndEmptyFile() {
        byte[] invalidUtf8 = {
                'u', 's', 'e', 'r', '_', 'i', 'd', ',', 't', 'i', 't', 'l', 'e', ',',
                'd', 'e', 's', 'c', 'r', 'i', 'p', 't', 'i', 'o', 'n', '\n',
                'u', ',', (byte) 0xC3, (byte) 0x28, ',', 'b'
        };
        assertThatThrownBy(() -> parser.preflight(new ByteArrayInputStream(invalidUtf8)))
                .isInstanceOf(PushCsvContractException.class);

        String oversized = "x".repeat(ApacheCommonsPushCsvParser.MAX_FIELD_BYTES + 1);
        assertContractCode(
                "CSV_FIELD_LIMIT",
                "user_id,title,description\nu-1," + oversized + ",body\n"
        );
        assertContractCode("CSV_EMPTY", "user_id,title,description\n");
    }

    @Test
    void parserEnforcesOneHundredThousandRecordLimitWhileIterating() {
        StringBuilder csv = new StringBuilder("user_id,title,description\n");
        for (int index = 0; index <= ApacheCommonsPushCsvParser.MAX_ROWS; index++) {
            csv.append("u-").append(index).append(",t,d\n");
        }

        assertContractCode("CSV_ROW_LIMIT", csv.toString());
    }

    @Test
    void reactiveRowsPreserveCsvSemanticsAndLogicalOrder() {
        byte[] csv = withBom(
                "user_id,title,description\n"
                        + "u-1,\"Save, today\",\"Line one\nLine two\"\n"
                        + "u-2,Plain,Body\n"
        );
        Flux<DataBuffer> source = Flux.just(
                DefaultDataBufferFactory.sharedInstance.wrap(csv)
        );

        StepVerifier.create(parser.rows(
                        source,
                        new ColumnMapping(
                                "user_id",
                                "title",
                                "description"
                        )
                ))
                .assertNext(row -> assertThat(row)
                        .extracting(
                                CsvRow::rowNumber,
                                CsvRow::userId,
                                CsvRow::title,
                                CsvRow::description
                        )
                        .containsExactly(
                                1L,
                                "u-1",
                                "Save, today",
                                "Line one\nLine two"
                        ))
                .assertNext(row -> assertThat(row.rowNumber()).isEqualTo(2))
                .verifyComplete();
    }

    @Test
    void reactiveRowsKeepSourceDemandBoundedAndCancelPromptly() {
        byte[] chunk = repeatedRowsChunk();
        AtomicLong requested = new AtomicLong();
        AtomicInteger emitted = new AtomicInteger();
        AtomicBoolean cancelled = new AtomicBoolean();
        Flux<DataBuffer> source = Flux.<DataBuffer>generate(sink -> {
                    emitted.incrementAndGet();
                    sink.next(DefaultDataBufferFactory.sharedInstance.wrap(
                            chunk.clone()
                    ));
                })
                .doOnRequest(requested::addAndGet)
                .doOnCancel(() -> cancelled.set(true));

        StepVerifier.create(parser.rows(
                        source,
                        new ColumnMapping(
                                "user_id",
                                "title",
                                "description"
                        )
                ), 0)
                .thenRequest(1)
                .assertNext(row -> assertThat(row.rowNumber()).isEqualTo(1))
                .thenCancel()
                .verify();

        assertThat(cancelled).isTrue();
        assertThat(requested.get())
                .isLessThanOrEqualTo(
                        ApacheCommonsPushCsvParser.REACTIVE_BUFFER_DEMAND
                );
        assertThat(emitted.get())
                .isLessThanOrEqualTo(
                        ApacheCommonsPushCsvParser.REACTIVE_BUFFER_DEMAND
                );
    }

    @Test
    void reactiveRowsCloseSourceWhenHeaderSetupFails() {
        AtomicBoolean cancelled = new AtomicBoolean();
        byte[] invalid = ("user_id,title,title\n"
                + "u-1,first,description\n"
                + "x".repeat(128 * 1024))
                .getBytes(StandardCharsets.UTF_8);
        Flux<DataBuffer> source = Flux.create(sink -> {
            sink.onCancel(() -> cancelled.set(true));
            sink.next(DefaultDataBufferFactory.sharedInstance.wrap(invalid));
        });

        StepVerifier.create(parser.rows(
                        source,
                        new ColumnMapping(
                                "user_id",
                                "title",
                                "description"
                        )
                ))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOfSatisfying(
                                PushCsvContractException.class,
                                contract -> assertThat(contract.code())
                                        .isEqualTo("CSV_MALFORMED")
                        ))
                .verify();

        assertThat(cancelled).isTrue();
    }

    private void assertContractCode(String expectedCode, String csv) {
        assertThatThrownBy(() -> parser.preflight(utf8(csv)))
                .isInstanceOfSatisfying(
                        PushCsvContractException.class,
                        error -> assertThat(error.code()).isEqualTo(expectedCode)
                );
    }

    private static ByteArrayInputStream utf8(String value) {
        return new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] withBom(String value) {
        byte[] content = value.getBytes(StandardCharsets.UTF_8);
        byte[] result = new byte[content.length + 3];
        result[0] = (byte) 0xEF;
        result[1] = (byte) 0xBB;
        result[2] = (byte) 0xBF;
        System.arraycopy(content, 0, result, 3, content.length);
        return result;
    }

    private static byte[] repeatedRowsChunk() {
        StringBuilder csv = new StringBuilder(
                "user_id,title,description\n"
        );
        while (csv.length() < 64 * 1024) {
            int row = csv.length();
            csv.append("u-").append(row).append(",title,description\n");
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }
}
