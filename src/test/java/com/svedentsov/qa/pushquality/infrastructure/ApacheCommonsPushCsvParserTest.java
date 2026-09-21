package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushCsvContractException;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvTokenRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightStatus;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApacheCommonsPushCsvParserTest {

    private final ApacheCommonsPushCsvParser parser =
        new ApacheCommonsPushCsvParser();

    @Test
    void preflightAcceptsOnlyV2SchemaAndPreservesCsvSemantics() {
        byte[] csv = withBom(
            "deeplink,push_text,id,insight_description,push_title,insight_title\n"
                + "app://coffee,\"Line one\nLine two\",subject-1,"
                + "\"Покупал кофе, но нерегулярно\",\"Save, today\",Кофе\n"
                + "app://tea,Plain,subject-2,Покупает чай,"
                + "\"Say \"\"hello\"\"\",Чай\n"
        );

        var result = parser.preflight(new ByteArrayInputStream(csv));
        List<CsvRow> rows = new ArrayList<>();
        long count = parser.parse(
            new ByteArrayInputStream(csv),
            ColumnMapping.canonical(),
            rows::add
        );

        assertThat(result.status()).isEqualTo(PreflightStatus.READY);
        assertThat(result.encoding()).isEqualTo("UTF-8");
        assertThat(result.totalRows()).isEqualTo(2);
        assertThat(result.inputSchema().schemaVersion())
            .isEqualTo("push-candidate-row-v2");
        assertThat(result.inputSchema().ignoredHeaders())
            .containsExactly("deeplink");
        assertThat(result.previewRows().getFirst())
            .containsEntry("id", "subject-1")
            .containsEntry("push_title", "Save, today")
            .containsEntry("push_text", "Line one\nLine two");
        assertThat(count).isEqualTo(2);
        assertThat(rows.getFirst())
            .extracting(
                CsvRow::id,
                CsvRow::insightTitle,
                CsvRow::insightDescription,
                CsvRow::pushTitle,
                CsvRow::pushText
            )
            .containsExactly(
                "subject-1",
                "Кофе",
                "Покупал кофе, но нерегулярно",
                "Save, today",
                "Line one\nLine two"
            );
    }

    @Test
    void offersManualMappingForLegacyPhysicalHeaders() {
        var result = parser.preflight(utf8(
            "user_id,title,description\nu-1,Hello,World\n"
        ));

        assertThat(result.status()).isEqualTo(PreflightStatus.NEEDS_MAPPING);
        assertThat(result.inputSchema().columnMapping().id())
            .isNull();
        assertThat(result.inputSchema().columnMapping().insightTitle())
            .isNull();
        assertThat(result.inputSchema().columnMapping().pushTitle())
            .isNull();
        assertThat(result.errors()).extracting(error -> error.code())
            .containsOnly("MAPPING_REQUIRED");
        assertThat(result.errors()).extracting(error -> error.field())
            .containsExactly("pushTitle", "pushText");
        assertThat(result.previewRows().getFirst())
            .containsEntry("user_id", "u-1")
            .containsEntry("title", "Hello")
            .containsEntry("description", "World");

        List<CsvRow> rows = new ArrayList<>();
        parser.parse(
            utf8("user_id,title,description\nu-1,Hello,World\n"),
            new ColumnMapping("user_id", null, null, "title", "description"),
            rows::add
        );
        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row.id()).isEqualTo("u-1");
            assertThat(row.insightTitle()).isNull();
            assertThat(row.insightDescription()).isNull();
            assertThat(row.pushTitle()).isEqualTo("Hello");
            assertThat(row.pushText()).isEqualTo("World");
        });
    }

    @Test
    void acceptsPushOnlyCanonicalFileAndKeepsOptionalFieldsNull() {
        String csv = "push_title,push_text,Категория\nOffer,Body,coffee\n";

        var result = parser.preflight(utf8(csv));
        List<CsvRow> rows = new ArrayList<>();
        parser.parse(
            utf8(csv),
            result.inputSchema().columnMapping(),
            rows::add
        );

        assertThat(result.status()).isEqualTo(PreflightStatus.READY);
        assertThat(result.inputSchema().requiredHeaders())
            .containsExactly("push_title", "push_text");
        assertThat(result.inputSchema().ignoredHeaders())
            .containsExactly("Категория");
        assertThat(result.previewRows()).singleElement().satisfies(preview ->
            assertThat(preview)
                .containsEntry("push_title", "Offer")
                .containsEntry("push_text", "Body")
                .containsEntry("Категория", "coffee")
        );
        assertThat(rows).singleElement().satisfies(row -> {
            assertThat(row.id()).isNull();
            assertThat(row.insightTitle()).isNull();
            assertThat(row.insightDescription()).isNull();
        });
    }

    @Test
    void preflightIsStructuralAndFullParsersValidateRequiredValues() {
        String validRecord = String.join(",",
            syntheticValue(), syntheticValue(), syntheticValue(),
            syntheticValue(), syntheticValue()
        );
        String blankTitleRecord = String.join(",",
            syntheticValue(), syntheticValue(), syntheticValue(),
            "", syntheticValue()
        );
        String blankTitle = v2Header()
            + validRecord + "\n"
            + blankTitleRecord + "\n";

        var preflight = parser.preflight(utf8(blankTitle));
        var draftPreview = parser.draftPreview(utf8(blankTitle));

        assertThat(preflight.status()).isEqualTo(PreflightStatus.READY);
        assertThat(preflight.errors()).isEmpty();
        assertThat(preflight.totalRows()).isEqualTo(2);
        assertThat(draftPreview.status()).isEqualTo(PreflightStatus.READY);
        assertThat(draftPreview.totalRows()).isEqualTo(2);
        assertThatThrownBy(() -> parser.parse(
            utf8(blankTitle),
            ColumnMapping.canonical(),
            ignored -> { }
        )).isInstanceOfSatisfying(
            PushCsvContractException.class,
            error -> {
                assertThat(error.code()).isEqualTo("CSV_REQUIRED_VALUE");
                assertThat(error.getMessage()).isEqualTo(
                    "Required field push_title is blank at record 2"
                );
            }
        );

        String blankTextRecord = String.join(",",
            syntheticValue(), syntheticValue(), syntheticValue(),
            syntheticValue(), ""
        );
        byte[] blankText = (v2Header()
            + validRecord + "\n"
            + blankTextRecord + "\n")
            .getBytes(StandardCharsets.UTF_8);
        StepVerifier.create(parser.rows(
            Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(blankText)),
            ColumnMapping.canonical()
        )).expectNextCount(1)
            .expectErrorSatisfies(error -> {
                assertThat(error)
                    .isInstanceOf(PushCsvContractException.class);
                var contractError = (PushCsvContractException) error;
                assertThat(contractError.code()).isEqualTo("CSV_REQUIRED_VALUE");
                assertThat(contractError.getMessage()).isEqualTo(
                    "Required field push_text is blank at record 2"
                );
            })
            .verify();
    }

    @Test
    void draftPreviewReturnsEveryRowWithoutExpandingTheUploadResponse() {
        StringBuilder csv = new StringBuilder(v2Header());
        int rows = ApacheCommonsPushCsvParser.PREVIEW_ROWS + 5;
        for (int row = 1; row <= rows; row++) {
            csv.append("subject-").append(row)
                .append(",Segment ").append(row)
                .append(",Context ").append(row)
                .append(",Offer ").append(row)
                .append(",Body ").append(row)
                .append('\n');
        }

        var uploadPreflight = parser.preflight(utf8(csv.toString()));
        var draftPreview = parser.draftPreview(utf8(csv.toString()));

        assertThat(uploadPreflight.totalRows()).isEqualTo(rows);
        assertThat(uploadPreflight.previewRowLimit())
            .isEqualTo(ApacheCommonsPushCsvParser.PREVIEW_ROWS);
        assertThat(uploadPreflight.previewRows())
            .hasSize(ApacheCommonsPushCsvParser.PREVIEW_ROWS);

        assertThat(draftPreview.totalRows()).isEqualTo(rows);
        assertThat(draftPreview.previewRowLimit())
            .isEqualTo(ApacheCommonsPushCsvParser.DRAFT_PREVIEW_ROWS);
        assertThat(draftPreview.previewRows())
            .hasSize(rows)
            .last()
            .satisfies(last -> assertThat(last)
                .containsEntry("id", "subject-" + rows)
                .containsEntry("push_title", "Offer " + rows));
    }

    @Test
    void parsesFiveArbitraryHeadersThroughManualMapping() {
        String csv = "recipient,segment,signal,heading,copy\n"
            + "subject-1,Coffee,Buys coffee,Offer,Body\n";
        ColumnMapping mapping = new ColumnMapping(
            "recipient",
            "segment",
            "signal",
            "heading",
            "copy"
        );
        List<CsvRow> rows = new ArrayList<>();

        long count = parser.parse(utf8(csv), mapping, rows::add);

        assertThat(count).isEqualTo(1);
        assertThat(rows.getFirst())
            .extracting(
                CsvRow::id,
                CsvRow::insightTitle,
                CsvRow::insightDescription,
                CsvRow::pushTitle,
                CsvRow::pushText
            )
            .containsExactly(
                "subject-1",
                "Coffee",
                "Buys coffee",
                "Offer",
                "Body"
            );
    }

    @Test
    void repeatedIdIsValidButExactCandidateDuplicateIsRejected() {
        String distinctCandidates = v2Header()
            + "subject-1,Coffee,Buys coffee,Offer one,Body one\n"
            + "subject-1,Coffee,Buys coffee,Offer two,Body two\n";

        assertThat(parser.preflight(utf8(distinctCandidates)).totalRows())
            .isEqualTo(2);

        assertFullParseContractCode(
            "DUPLICATE_CANDIDATE_ROW",
            v2Header()
                + "subject-1,Coffee,Buys coffee,Offer,Body\n"
                + "subject-1,Coffee,Buys coffee,Offer,Body\n"
        );
    }

    @Test
    void allowsIdValueInsideEveryTextFieldAndShowsItInPreview() {
        List<String> rows = List.of(
            "private-42,private-42,Context,Offer,Body\n",
            "private-42,Segment,Observed private-42,Offer,Body\n",
            "private-42,Segment,Context,Offer private-42,Body\n",
            "private-42,Segment,Context,Offer,Body private-42\n"
        );

        for (String row : rows) {
            var preflight = parser.preflight(utf8(v2Header() + row));
            assertThat(preflight.status()).isEqualTo(PreflightStatus.READY);
            assertThat(preflight.previewRows()).singleElement().satisfies(
                preview -> assertThat(preview).containsEntry("id", "private-42")
            );
        }
    }

    @Test
    void enforcesOpaqueIdAndInsightLimits() {
        assertFullParseContractCode(
            "USER_ID_SURROUNDING_WHITESPACE",
            v2Header() + " subject-1,Segment,Context,Offer,Body\n"
        );
        assertFullParseContractCode(
            "USER_ID_LENGTH_INVALID",
            v2Header() + "x".repeat(129)
                + ",Segment,Context,Offer,Body\n"
        );
        assertFullParseContractCode(
            "CSV_FIELD_LIMIT",
            v2Header() + "subject-1," + "и".repeat(161)
                + ",Context,Offer,Body\n"
        );
    }

    @Test
    void rejectsMissingHeadersDuplicateHeadersAndMalformedRecords() {
        var mappingRequired = parser.preflight(utf8(
            "id,insight_title,push_title,push_text\n"
                + "subject-1,Segment,Offer,Body\n"
        ));
        assertThat(mappingRequired.status())
            .isEqualTo(PreflightStatus.NEEDS_MAPPING);
        assertThat(mappingRequired.errors()).extracting(error -> error.field())
            .containsExactly("insight");
        assertContractCode(
            "CSV_MALFORMED",
            "id,id,insight_title,insight_description,push_title,push_text\n"
                + "one,two,Segment,Context,Offer,Body\n"
        );
        assertContractCode(
            "CSV_RECORD_WIDTH",
            v2Header() + "subject-1,Segment,Context,Offer\n"
        );
        assertContractCode(
            "CSV_MALFORMED",
            v2Header() + "subject-1,Segment,Context,\"unterminated,Body\n"
        );
    }

    @Test
    void rejectsInvalidUtf8OversizedFieldAndEmptyFile() {
        byte[] header = v2Header().getBytes(StandardCharsets.UTF_8);
        byte[] invalidUtf8 = new byte[header.length + 32];
        System.arraycopy(header, 0, invalidUtf8, 0, header.length);
        byte[] suffix = "subject-1,Segment,Context,".getBytes(StandardCharsets.UTF_8);
        System.arraycopy(suffix, 0, invalidUtf8, header.length, suffix.length);
        invalidUtf8[header.length + suffix.length] = (byte) 0xC3;
        invalidUtf8[header.length + suffix.length + 1] = (byte) 0x28;
        assertThatThrownBy(() -> parser.preflight(
            new ByteArrayInputStream(invalidUtf8)
        )).isInstanceOf(PushCsvContractException.class);

        String oversized = "x".repeat(
            ApacheCommonsPushCsvParser.MAX_FIELD_BYTES + 1
        );
        assertContractCode(
            "CSV_FIELD_LIMIT",
            v2Header() + "subject-1,Segment,Context," + oversized + ",Body\n"
        );
        assertContractCode("CSV_EMPTY", v2Header());
    }

    @Test
    void reactiveRowsPreserveOrderAndBoundDemand() {
        byte[] csv = withBom(
            v2Header()
                + "subject-1,Coffee,Buys coffee,Offer one,Body one\n"
                + "subject-2,Tea,Buys tea,Offer two,Body two\n"
        );
        StepVerifier.create(parser.rows(
            Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(csv)),
            ColumnMapping.canonical()
        )).assertNext(row -> assertThat(row)
            .extracting(CsvRow::rowNumber, CsvRow::id, CsvRow::pushTitle)
            .containsExactly(1L, "subject-1", "Offer one"))
            .assertNext(row -> assertThat(row.rowNumber()).isEqualTo(2))
            .verifyComplete();

        AtomicLong requested = new AtomicLong();
        AtomicInteger emitted = new AtomicInteger();
        AtomicBoolean cancelled = new AtomicBoolean();
        byte[] chunk = repeatedRowsChunk();
        Flux<DataBuffer> source = Flux.<DataBuffer>generate(sink -> {
                emitted.incrementAndGet();
                sink.next(DefaultDataBufferFactory.sharedInstance.wrap(
                    chunk.clone()
                ));
            })
            .doOnRequest(requested::addAndGet)
            .doOnCancel(() -> cancelled.set(true));

        StepVerifier.create(parser.rows(source, ColumnMapping.canonical()), 0)
            .thenRequest(1)
            .assertNext(row -> assertThat(row.rowNumber()).isEqualTo(1))
            .thenCancel()
            .verify();

        assertThat(cancelled).isTrue();
        assertThat(requested.get())
            .isLessThanOrEqualTo(ApacheCommonsPushCsvParser.REACTIVE_BUFFER_DEMAND);
        assertThat(emitted.get())
            .isLessThanOrEqualTo(ApacheCommonsPushCsvParser.REACTIVE_BUFFER_DEMAND);
    }

    @Test
    void tokenRowsPreserveStrictHeadersAndValuesWithoutLegacyCandidateMapping() {
        byte[] csv = withBom(
            "itemKey,title,body,oracle\n"
                + "row-1,Heading,Body,{}\n"
        );

        StepVerifier.create(parser.tokenRows(
            Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(csv))
        ))
            .assertNext(row -> assertThat(row)
                .extracting(
                    CsvTokenRow::rowNumber,
                    CsvTokenRow::headers,
                    CsvTokenRow::values
                )
                .containsExactly(
                    1L,
                    List.of("itemKey", "title", "body", "oracle"),
                    List.of("row-1", "Heading", "Body", "{}")
                ))
            .verifyComplete();
    }

    private void assertContractCode(String expectedCode, String csv) {
        assertThatThrownBy(() -> parser.preflight(utf8(csv)))
            .isInstanceOfSatisfying(
                PushCsvContractException.class,
                error -> assertThat(error.code()).isEqualTo(expectedCode)
            );
    }

    private void assertFullParseContractCode(String expectedCode, String csv) {
        assertThatThrownBy(() -> parser.parse(
            utf8(csv),
            ColumnMapping.canonical(),
            ignored -> { }
        )).isInstanceOfSatisfying(
            PushCsvContractException.class,
            error -> assertThat(error.code()).isEqualTo(expectedCode)
        );
    }

    private static String syntheticValue() {
        return UUID.randomUUID().toString();
    }

    private static String v2Header() {
        return "id,insight_title,insight_description,push_title,push_text\n";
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
        StringBuilder csv = new StringBuilder(v2Header());
        while (csv.length() < 64 * 1024) {
            int row = csv.length();
            csv.append("subject-").append(row)
                .append(",Segment,Context,Offer,Body\n");
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }
}
