package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.port.evaluation.PushCsvParserPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightError;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightStatus;
import com.svedentsov.qa.pushquality.domain.PushCsvContractException;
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

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PushbackInputStream;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

@Component
public final class ApacheCommonsPushCsvParser implements PushCsvParserPort {

    public static final int MAX_ROWS = 100_000;
    public static final int MAX_COLUMNS = 128;
    public static final int MAX_RECORD_BYTES = 65_536;
    public static final int MAX_FIELD_BYTES = 32_768;
    public static final int PREVIEW_ROWS = 20;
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
        ParseSummary summary = parseInternal(input, null, ignored -> {
        }, false);
        ColumnMapping proposed = propose(summary.headers());
        List<PreflightError> errors = mappingErrors(proposed);
        return new Preflight(
                errors.isEmpty() ? PreflightStatus.READY : PreflightStatus.NEEDS_MAPPING,
                "UTF-8",
                ",",
                summary.headers(),
                summary.totalRows(),
                PREVIEW_ROWS,
                summary.previewRows(),
                proposed,
                errors
        );
    }

    @Override
    public long parse(InputStream input, ColumnMapping mapping, Consumer<CsvRow> consumer) {
        if (mapping == null || !mapping.complete()) {
            throw new IllegalArgumentException("Complete column mapping is required");
        }
        return parseInternal(input, mapping, consumer, true).totalRows();
    }

    @Override
    public Flux<CsvRow> rows(
            Publisher<DataBuffer> input,
            ColumnMapping mapping
    ) {
        return rowsInternal(input, mapping);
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
        if (mapping == null || !mapping.complete()) {
            return Flux.error(new IllegalArgumentException(
                    "Complete column mapping is required"
            ));
        }
        return Flux.using(
                        () -> new ReactiveCursor(
                                DataBufferUtils.subscriberInputStream(
                                        input,
                                        REACTIVE_BUFFER_DEMAND
                                ),
                                mapping
                        ),
                        cursor -> Flux.<CsvRow>generate(cursor::next),
                        ReactiveCursor::close
                )
                .subscribeOn(Schedulers.boundedElastic());
    }

    private ParseSummary parseInternal(
            InputStream input,
            ColumnMapping mapping,
            Consumer<CsvRow> consumer,
            boolean validateContract
    ) {
        if (input == null) {
            throw new IllegalArgumentException("CSV input is required");
        }
        try (Reader reader = strictUtf8Reader(input);
             CSVParser parser = FORMAT.parse(reader)) {
            List<String> headers = List.copyOf(parser.getHeaderNames());
            validateHeaders(headers);
            if (validateContract) {
                validateMapping(headers, mapping);
            }

            int rowCount = 0;
            List<Map<String, String>> previewRows = new ArrayList<>(PREVIEW_ROWS);
            for (CSVRecord record : parser) {
                rowCount++;
                if (rowCount > MAX_ROWS) {
                    throw contract("CSV_ROW_LIMIT", "CSV contains more than " + MAX_ROWS + " records");
                }
                validateRecord(record, headers.size());
                if (!validateContract && previewRows.size() < PREVIEW_ROWS) {
                    previewRows.add(preview(record, headers));
                }
                if (validateContract) {
                    String userId = record.get(mapping.userId());
                    String title = record.get(mapping.title());
                    String description = record.get(mapping.description());
                    requireNonBlank(userId, rowCount, "userId");
                    requireNonBlank(title, rowCount, "title");
                    requireNonBlank(description, rowCount, "description");
                    consumer.accept(new CsvRow(rowCount, userId, title, description));
                }
            }
            if (rowCount == 0) {
                throw contract("CSV_EMPTY", "CSV must contain at least one data record");
            }
            return new ParseSummary(headers, rowCount, List.copyOf(previewRows));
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

    private static void validateMapping(List<String> headers, ColumnMapping mapping) {
        Set<String> headerSet = new HashSet<>(headers);
        if (mapping == null || !mapping.complete() || !headerSet.containsAll(mapping.selectedHeaders())) {
            throw contract("CSV_MAPPING_INVALID", "Mapped headers are missing from CSV");
        }
        if (new HashSet<>(mapping.selectedHeaders()).size() != mapping.selectedHeaders().size()) {
            throw contract("CSV_MAPPING_DUPLICATE", "One CSV column cannot map to multiple required fields");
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

    private static ColumnMapping propose(List<String> headers) {
        return new ColumnMapping(
                match(headers, "user_id", "userid", "recipient_id"),
                match(headers, "title", "push_title"),
                match(headers, "description", "body", "message", "push_body")
        );
    }

    private static Map<String, String> preview(CSVRecord record, List<String> headers) {
        Map<String, String> preview = new LinkedHashMap<>();
        for (int index = 0; index < headers.size(); index++) {
            String header = headers.get(index);
            String value = record.get(index);
            preview.put(header, isRecipientHeader(header) ? maskRecipient(value) : value);
        }
        return Map.copyOf(preview);
    }

    private static boolean isRecipientHeader(String header) {
        String normalized = header.trim().toLowerCase(Locale.ROOT);
        return List.of("user_id", "userid", "recipient_id").contains(normalized);
    }

    private static String maskRecipient(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        int codePoints = value.codePointCount(0, value.length());
        if (codePoints == 1) {
            return "*";
        }
        int firstEnd = value.offsetByCodePoints(0, 1);
        int lastStart = value.offsetByCodePoints(0, codePoints - 1);
        return value.substring(0, firstEnd) + "***" + value.substring(lastStart);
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

    private static List<PreflightError> mappingErrors(ColumnMapping mapping) {
        List<PreflightError> errors = new ArrayList<>();
        if (mapping.userId() == null) {
            errors.add(new PreflightError(
                    "MAPPING_REQUIRED",
                    "userId",
                    "Select a CSV column for userId"
            ));
        }
        if (mapping.title() == null) {
            errors.add(new PreflightError(
                    "MAPPING_REQUIRED",
                    "title",
                    "Select a CSV column for title"
            ));
        }
        if (mapping.description() == null) {
            errors.add(new PreflightError(
                    "MAPPING_REQUIRED",
                    "description",
                    "Select a CSV column for description"
            ));
        }
        return List.copyOf(errors);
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
            List<Map<String, String>> previewRows
    ) {
    }

    private static final class ReactiveCursor implements AutoCloseable {

        private final Reader reader;
        private final CSVParser parser;
        private final Iterator<CSVRecord> records;
        private final ColumnMapping mapping;
        private final int expectedWidth;
        private int rowCount;
        private boolean terminal;

        private ReactiveCursor(
                InputStream input,
                ColumnMapping mapping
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
                validateMapping(headers, mapping);
                this.reader = openedReader;
                this.parser = openedParser;
                this.records = openedParser.iterator();
                this.mapping = mapping;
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
                    terminal = true;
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
                String userId = record.get(mapping.userId());
                String title = record.get(mapping.title());
                String description = record.get(mapping.description());
                requireNonBlank(userId, rowCount, "userId");
                requireNonBlank(title, rowCount, "title");
                requireNonBlank(description, rowCount, "description");
                sink.next(new CsvRow(
                        rowCount,
                        userId,
                        title,
                        description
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
