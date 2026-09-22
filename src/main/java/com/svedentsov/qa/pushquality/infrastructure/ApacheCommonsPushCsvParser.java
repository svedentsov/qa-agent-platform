package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.domain.PushCandidateInputContract;
import com.svedentsov.qa.pushquality.domain.PushCsvContractException;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.*;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.commons.csv.DuplicateHeaderMode;
import org.reactivestreams.Publisher;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.SynchronousSink;
import reactor.core.scheduler.Schedulers;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;

@Component
public final class ApacheCommonsPushCsvParser implements PushCsvParserPort {

    public static final int MAX_ROWS = 100_000;
    public static final int MAX_COLUMNS = 128;
    public static final int MAX_RECORD_BYTES = 65_536;
    public static final int MAX_FIELD_BYTES = 32_768;
    public static final int PREVIEW_ROWS = 20;
    public static final int DRAFT_PREVIEW_ROWS = MAX_ROWS;
    private static final int BUFFER_BYTES = 64 * 1024;
    static final int REACTIVE_BUFFER_DEMAND = 2;

    private static final byte[] UTF8_BOM = {
        (byte) 0xEF,
        (byte) 0xBB,
        (byte) 0xBF
    };

    private static final CSVFormat FORMAT = CSVFormat.DEFAULT.builder()
        .setDelimiter(',')
        .setHeader()
        .setSkipHeaderRecord(true)
        .setIgnoreEmptyLines(false)
        .setAllowMissingColumnNames(false)
        .setDuplicateHeaderMode(DuplicateHeaderMode.DISALLOW)
        .setTrailingDelimiter(false)
        .setTrim(false)
        .get();

    @Override
    public Preflight preflight(InputStream input) {
        return preflight(input, PREVIEW_ROWS);
    }

    @Override
    public Preflight draftPreview(InputStream input) {
        return preflight(input, DRAFT_PREVIEW_ROWS);
    }

    private Preflight preflight(InputStream input, int previewRowLimit) {
        ParseSummary summary = parseInternal(
            input,
            null,
            ignored -> {
            },
            false,
            previewRowLimit
        );
        List<PreflightError> errors = mappingErrors(
            summary.headers(),
            summary.mapping()
        );
        return new Preflight(
            errors.isEmpty()
                ? PreflightStatus.READY
                : PreflightStatus.NEEDS_MAPPING,
            "UTF-8",
            ",",
            summary.headers(),
            summary.totalRows(),
            previewRowLimit,
            summary.previewRows(),
            InputSchemaSnapshot.fromHeaders(
                summary.headers(),
                summary.mapping()
            ),
            errors
        );
    }

    @Override
    public long parse(
        InputStream input,
        ColumnMapping mapping,
        Consumer<CsvRow> consumer
    ) {
        return parseInternal(input, mapping, consumer, true, 0).totalRows();
    }

    @Override
    public Flux<CsvRow> rows(
        Publisher<DataBuffer> input,
        ColumnMapping mapping
    ) {
        return rowsInternal(input, mapping);
    }

    @Override
    public Flux<CsvTokenRow> tokenRows(Publisher<DataBuffer> input) {
        if (input == null) {
            return Flux.error(new IllegalArgumentException(
                "CSV input is required"
            ));
        }
        return Flux.using(
                () -> new ReactiveCursor(
                    DataBufferUtils.subscriberInputStream(
                        input,
                        REACTIVE_BUFFER_DEMAND
                    ),
                    null,
                    true
                ),
                cursor -> Flux.<CsvTokenRow>generate(cursor::nextToken),
                ReactiveCursor::close
            )
            .subscribeOn(Schedulers.boundedElastic());
    }

    private Flux<CsvRow> rowsInternal(
        Publisher<DataBuffer> input,
        ColumnMapping mapping
    ) {
        if (input == null) {
            return Flux.error(new IllegalArgumentException(
                "CSV input is required"
            ));
        }
        if (mapping != null && !mapping.complete()) {
            return Flux.error(new IllegalArgumentException(
                "Push title/text mapping and a complete optional insight pair are required"
            ));
        }
        return Flux.using(
                () -> new ReactiveCursor(
                    DataBufferUtils.subscriberInputStream(
                        input,
                        REACTIVE_BUFFER_DEMAND
                    ),
                    mapping,
                    false
                ),
                cursor -> Flux.<CsvRow>generate(cursor::next),
                ReactiveCursor::close
            )
            .subscribeOn(Schedulers.boundedElastic());
    }

    private ParseSummary parseInternal(
        InputStream input,
        ColumnMapping requestedMapping,
        Consumer<CsvRow> consumer,
        boolean requireCompleteMapping,
        int previewRowLimit
    ) {
        if (input == null) {
            throw new IllegalArgumentException("CSV input is required");
        }
        try (Reader reader = strictUtf8Reader(input);
             CSVParser parser = FORMAT.parse(reader)) {
            List<String> headers = List.copyOf(parser.getHeaderNames());
            validateHeaders(headers);
            ColumnMapping mapping = requestedMapping == null
                ? propose(headers)
                : requestedMapping;
            if (requireCompleteMapping) {
                validateMapping(headers, mapping);
            }
            boolean validateCandidates = requireCompleteMapping;
            ResolvedHeaders resolvedHeaders = validateCandidates
                ? resolveHeaders(mapping)
                : null;

            int rowCount = 0;
            List<Map<String, String>> previewRows = new ArrayList<>(
                Math.min(previewRowLimit, 1_024)
            );
            Map<String, Long> duplicateRows = new HashMap<>();
            for (CSVRecord record : parser) {
                rowCount++;
                if (rowCount > MAX_ROWS) {
                    throw contract("CSV_ROW_LIMIT", "CSV contains more than " + MAX_ROWS + " records");
                }
                validateRecord(record, headers.size());
                if (previewRows.size() < previewRowLimit) {
                    previewRows.add(preview(record, headers, mapping));
                }
                if (validateCandidates) {
                    CsvRow row = candidate(
                        record,
                        rowCount,
                        resolvedHeaders,
                        duplicateRows
                    );
                    if (requireCompleteMapping) {
                        consumer.accept(row);
                    }
                }
            }
            if (rowCount == 0) {
                throw contract("CSV_EMPTY", "CSV must contain at least one data record");
            }
            return new ParseSummary(
                headers,
                rowCount,
                List.copyOf(previewRows),
                mapping
            );
        } catch (PushCsvContractException exception) {
            throw exception;
        } catch (CharacterCodingException exception) {
            throw contract("CSV_ENCODING", "CSV must be valid UTF-8", exception);
        } catch (UncheckedIOException exception) {
            throw contract("CSV_MALFORMED", "CSV structure is invalid", exception);
        } catch (IOException | IllegalArgumentException exception) {
            throw contract("CSV_MALFORMED", "CSV structure is invalid", exception);
        }
    }

    private static Reader strictUtf8Reader(InputStream source) throws IOException {
        PushbackInputStream input = new PushbackInputStream(
            new BufferedInputStream(source, BUFFER_BYTES),
            UTF8_BOM.length
        );
        byte[] prefix = input.readNBytes(UTF8_BOM.length);
        if (!java.util.Arrays.equals(prefix, UTF8_BOM)) {
            input.unread(prefix);
        }
        return new InputStreamReader(
            input,
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
        );
    }

    private static void validateHeaders(List<String> headers) {
        if (headers.isEmpty()) {
            throw contract("CSV_HEADER_MISSING", "CSV header is required");
        }
        if (headers.size() > MAX_COLUMNS) {
            throw contract("CSV_COLUMN_LIMIT", "CSV contains more than " + MAX_COLUMNS + " columns");
        }
        Set<String> normalized = new HashSet<>();
        for (String header : headers) {
            if (header == null || header.isBlank()) {
                throw contract("CSV_HEADER_MISSING", "CSV contains a blank header");
            }
            if (!normalized.add(header.trim().toLowerCase(Locale.ROOT))) {
                throw contract("CSV_HEADER_DUPLICATE", "CSV contains duplicate headers");
            }
            validateFieldBytes(header, 0, "header");
        }
    }

    private static void validateMapping(
        List<String> headers,
        ColumnMapping mapping
    ) {
        if (mapping == null || !mapping.complete()) {
            throw contract(
                "CSV_MAPPING_INCOMPLETE",
                "push_title and push_text must be mapped; insight fields must be mapped together"
            );
        }
        if (!mapping.distinct()) {
            throw contract(
                "CSV_MAPPING_DUPLICATE",
                "One CSV column cannot map to multiple v2 fields"
            );
        }
        if (!new HashSet<>(headers).containsAll(mapping.selectedHeaders())) {
            throw contract(
                "CSV_MAPPING_INVALID",
                "Mapped headers are missing from CSV"
            );
        }
    }

    private static void validateRecord(CSVRecord record, int expectedWidth) {
        if (!record.isConsistent() || record.size() != expectedWidth) {
            throw contract(
                "CSV_RECORD_WIDTH",
                "CSV record " + record.getRecordNumber() + " has inconsistent width"
            );
        }
        int recordBytes = 0;
        for (String value : record) {
            int fieldBytes = utf8Bytes(value);
            if (fieldBytes > MAX_FIELD_BYTES) {
                throw contract(
                    "CSV_FIELD_LIMIT",
                    "CSV record " + record.getRecordNumber() + " contains an oversized field"
                );
            }
            recordBytes += fieldBytes;
            if (recordBytes > MAX_RECORD_BYTES) {
                throw contract(
                    "CSV_RECORD_LIMIT",
                    "CSV record " + record.getRecordNumber() + " is too large"
                );
            }
        }
    }

    private static void validateFieldBytes(String value, long row, String field) {
        if (utf8Bytes(value) > MAX_FIELD_BYTES) {
            throw contract(
                "CSV_FIELD_LIMIT",
                "CSV " + field + " at record " + row + " is too large"
            );
        }
    }

    private static int utf8Bytes(String value) {
        try {
            ByteBuffer bytes = StandardCharsets.UTF_8.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .encode(CharBuffer.wrap(value));
            return bytes.remaining();
        } catch (CharacterCodingException exception) {
            throw contract("CSV_ENCODING", "CSV contains invalid Unicode", exception);
        }
    }

    private static void requireNonBlank(String value, int row, String field) {
        if (value == null || value.isBlank()) {
            throw contract(
                "CSV_REQUIRED_VALUE",
                "Required field " + field + " is blank at record " + row
            );
        }
    }

    private static Map<String, String> preview(
        CSVRecord record,
        List<String> headers,
        ColumnMapping mapping
    ) {
        Map<String, String> preview = new LinkedHashMap<>();
        for (int index = 0; index < headers.size(); index++) {
            String header = headers.get(index);
            String value = record.get(index);
            preview.put(header, value);
        }
        return Map.copyOf(preview);
    }

    private static ResolvedHeaders resolveHeaders(ColumnMapping mapping) {
        return new ResolvedHeaders(
            mapping.id(),
            mapping.insightTitle(),
            mapping.insightDescription(),
            mapping.pushTitle(),
            mapping.pushText()
        );
    }

    private static ColumnMapping propose(List<String> headers) {
        return new ColumnMapping(
            match(headers, "id"),
            match(headers, "insight_title"),
            match(headers, "insight_description"),
            match(headers, "push_title"),
            match(headers, "push_text")
        );
    }

    private static String match(List<String> headers, String... aliases) {
        for (String alias : aliases) {
            for (String header : headers) {
                if (header.trim().equalsIgnoreCase(alias)) {
                    return header;
                }
            }
        }
        return null;
    }

    private static List<PreflightError> mappingErrors(
        List<String> headers,
        ColumnMapping mapping
    ) {
        List<PreflightError> errors = new ArrayList<>();
        addMappingError(errors, mapping.pushTitle(), "pushTitle");
        addMappingError(errors, mapping.pushText(), "pushText");
        if (!mapping.insightPairComplete()) {
            errors.add(new PreflightError(
                "INSIGHT_PAIR_INCOMPLETE",
                "insight",
                "Map both insight fields or leave both unused"
            ));
        }
        return List.copyOf(errors);
    }

    private static void addMappingError(
        List<PreflightError> errors,
        String header,
        String field
    ) {
        if (header == null) {
            errors.add(new PreflightError(
                "MAPPING_REQUIRED",
                field,
                "Select a CSV column for " + field
            ));
        }
    }

    private static CsvRow candidate(
        CSVRecord record,
        long rowNumber,
        ResolvedHeaders headers,
        Map<String, Long> duplicateRows
    ) {
        String id = optionalValue(record, headers.id());
        String insightTitle = optionalValue(record, headers.insightTitle());
        String insightDescription = optionalValue(
            record,
            headers.insightDescription()
        );
        String pushTitle = record.get(headers.pushTitle());
        String pushText = record.get(headers.pushText());
        PushCandidateInputContract.validateId(id, rowNumber);
        PushCandidateInputContract.validateInsightPair(
            insightTitle,
            insightDescription,
            rowNumber
        );
        PushCandidateInputContract.validatePushText(
            pushTitle,
            PushCandidateInputContract.PUSH_TITLE,
            rowNumber,
            MAX_FIELD_BYTES
        );
        PushCandidateInputContract.validatePushText(
            pushText,
            PushCandidateInputContract.PUSH_TEXT,
            rowNumber,
            MAX_FIELD_BYTES
        );
        String duplicateKey = PushCandidateInputContract.duplicateCandidateKey(
            id,
            insightTitle,
            insightDescription,
            pushTitle,
            pushText
        );
        Long firstRow = duplicateRows.putIfAbsent(duplicateKey, rowNumber);
        if (firstRow != null) {
            throw contract(
                "DUPLICATE_CANDIDATE_ROW",
                "CSV contains an exact duplicate candidate at records "
                    + firstRow + " and " + rowNumber
            );
        }
        return new CsvRow(
            rowNumber,
            id,
            insightTitle,
            insightDescription,
            pushTitle,
            pushText
        );
    }

    private static String optionalValue(CSVRecord record, String header) {
        if (header == null) {
            return null;
        }
        String value = record.get(header);
        return value == null || value.isBlank() ? null : value;
    }

    private static PushCsvContractException contract(String code, String message) {
        return new PushCsvContractException(code, message);
    }

    private static PushCsvContractException contract(String code, String message, Throwable cause) {
        return new PushCsvContractException(code, message, cause);
    }

    private record ParseSummary(
        List<String> headers,
        int totalRows,
        List<Map<String, String>> previewRows,
        ColumnMapping mapping
    ) {
    }

    private record ResolvedHeaders(
        String id,
        String insightTitle,
        String insightDescription,
        String pushTitle,
        String pushText
    ) {
    }

    private static final class ReactiveCursor implements AutoCloseable {

        private final Reader reader;
        private final CSVParser parser;
        private final Iterator<CSVRecord> records;
        private final ResolvedHeaders resolvedHeaders;
        private final List<String> headers;
        private final boolean tokenOnly;
        private final Map<String, Long> duplicateRows = new HashMap<>();
        private final int expectedWidth;
        private int rowCount;
        private boolean terminal;

        private ReactiveCursor(
            InputStream input,
            ColumnMapping mapping,
            boolean tokenOnly
        ) throws IOException {
            Reader openedReader = null;
            CSVParser openedParser = null;
            try {
                openedReader = strictUtf8Reader(input);
                openedParser = FORMAT.parse(openedReader);
                List<String> headers = List.copyOf(
                    openedParser.getHeaderNames()
                );
                validateHeaders(headers);
                this.reader = openedReader;
                this.parser = openedParser;
                this.records = openedParser.iterator();
                this.headers = headers;
                this.tokenOnly = tokenOnly;
                if (tokenOnly) {
                    this.resolvedHeaders = null;
                } else {
                    ColumnMapping effectiveMapping = mapping == null
                        ? propose(headers)
                        : mapping;
                    validateMapping(headers, effectiveMapping);
                    this.resolvedHeaders = resolveHeaders(effectiveMapping);
                }
                this.expectedWidth = headers.size();
            } catch (PushCsvContractException error) {
                closeSetup(openedParser, openedReader, input);
                throw error;
            } catch (UncheckedIOException error) {
                closeSetup(openedParser, openedReader, input);
                throw contract(
                    "CSV_MALFORMED",
                    "CSV structure is invalid",
                    error
                );
            } catch (IOException | IllegalArgumentException error) {
                closeSetup(openedParser, openedReader, input);
                throw contract(
                    "CSV_MALFORMED",
                    "CSV structure is invalid",
                    error
                );
            }
        }

        private static void closeSetup(AutoCloseable... resources) {
            for (AutoCloseable resource : resources) {
                if (resource == null) {
                    continue;
                }
                try {
                    resource.close();
                } catch (Exception ignored) {
                    // The parse/setup failure remains authoritative.
                }
            }
        }

        private void next(SynchronousSink<CsvRow> sink) {
            if (terminal) {
                sink.complete();
                return;
            }
            try {
                if (!records.hasNext()) {
                    if (rowCount == 0) {
                        sink.error(contract(
                            "CSV_EMPTY",
                            "CSV must contain at least one data record"
                        ));
                    } else {
                        sink.complete();
                    }
                    return;
                }
                CSVRecord record = records.next();
                rowCount++;
                if (rowCount > MAX_ROWS) {
                    throw contract(
                        "CSV_ROW_LIMIT",
                        "CSV contains more than " + MAX_ROWS + " records"
                    );
                }
                validateRecord(record, expectedWidth);
                sink.next(candidate(
                    record,
                    rowCount,
                    resolvedHeaders,
                    duplicateRows
                ));
            } catch (PushCsvContractException error) {
                terminal = true;
                sink.error(error);
            } catch (UncheckedIOException error) {
                terminal = true;
                sink.error(contract(
                    "CSV_MALFORMED",
                    "CSV structure is invalid",
                    error
                ));
            } catch (RuntimeException error) {
                terminal = true;
                sink.error(contract(
                    "CSV_MALFORMED",
                    "CSV structure is invalid",
                    error
                ));
            }
        }

        private void nextToken(SynchronousSink<CsvTokenRow> sink) {
            if (terminal) {
                sink.complete();
                return;
            }
            try {
                if (!records.hasNext()) {
                    if (rowCount == 0) {
                        sink.error(contract(
                            "CSV_EMPTY",
                            "CSV must contain at least one data record"
                        ));
                    } else {
                        sink.complete();
                    }
                    return;
                }
                CSVRecord record = records.next();
                rowCount++;
                if (rowCount > MAX_ROWS) {
                    throw contract(
                        "CSV_ROW_LIMIT",
                        "CSV contains more than " + MAX_ROWS + " records"
                    );
                }
                validateRecord(record, expectedWidth);
                List<String> values = new ArrayList<>(expectedWidth);
                for (int index = 0; index < expectedWidth; index++) {
                    values.add(record.get(index));
                }
                sink.next(new CsvTokenRow(rowCount, headers, values));
            } catch (PushCsvContractException error) {
                terminal = true;
                sink.error(error);
            } catch (UncheckedIOException error) {
                terminal = true;
                sink.error(contract(
                    "CSV_MALFORMED",
                    "CSV structure is invalid",
                    error
                ));
            } catch (RuntimeException error) {
                terminal = true;
                sink.error(contract(
                    "CSV_MALFORMED",
                    "CSV structure is invalid",
                    error
                ));
            }
        }

        @Override
        public void close() {
            try {
                parser.close();
            } catch (IOException ignored) {
                // The parse/cancel signal remains authoritative.
            }
            try {
                reader.close();
            } catch (IOException ignored) {
                // CSVParser normally closes the same reader.
            }
        }
    }

}
