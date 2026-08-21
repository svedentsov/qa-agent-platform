package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.domain.PushCandidateInputContract;
import com.svedentsov.qa.pushquality.domain.PushCsvContractException;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;

/**
 * Bounded OOXML reader for flat Push Quality workbooks.
 *
 * <p>The application deliberately does not embed a general document parser.
 * This reader understands only the small XLSX surface required to turn the
 * first visible worksheet into the canonical CSV stream. Formulas are never
 * evaluated. Trailing Excel-generated header-only columns are ignored so a
 * styled or accidentally expanded used range does not become 16,384 input
 * columns.</p>
 */
final class PushXlsxToCsvConverter {

    private static final String CONTENT_TYPES = "[Content_Types].xml";
    private static final String WORKBOOK = "xl/workbook.xml";
    private static final String WORKBOOK_RELATIONSHIPS =
        "xl/_rels/workbook.xml.rels";
    private static final String SHARED_STRINGS = "xl/sharedStrings.xml";
    private static final String OFFICE_RELATIONSHIP_NAMESPACE =
        "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final int MAX_ZIP_ENTRIES = 2_048;
    private static final int MAX_ENTRY_BYTES = 32 * 1024 * 1024;
    private static final int MAX_TOTAL_UNCOMPRESSED_BYTES = 64 * 1024 * 1024;
    private static final int MAX_SHARED_STRINGS = 200_000;
    private static final int MAX_EXCEL_COLUMNS = 16_384;
    private static final int MIN_GENERATED_HEADER_TAIL = 32;
    private static final Pattern GENERATED_HEADER = Pattern.compile(
        "(?i)^Column[0-9]+$"
    );
    private static final CSVFormat OUTPUT_FORMAT = CSVFormat.DEFAULT.builder()
        .setDelimiter(',')
        .setRecordSeparator("\r\n")
        .get();
    private static final Set<String> RECOGNIZED_HEADERS = recognizedHeaders();

    byte[] convert(byte[] xlsx) {
        if (xlsx == null || xlsx.length == 0) {
            throw contract("XLSX_EMPTY", "XLSX file must not be empty");
        }
        if (xlsx.length > PushQualityStorageProperties.MAX_UPLOAD_BYTES) {
            throw contract(
                "XLSX_FILE_LIMIT",
                "XLSX file exceeds the 10 MiB upload limit"
            );
        }
        try {
            Map<String, byte[]> entries = entries(xlsx);
            if (!entries.containsKey(CONTENT_TYPES)
                || !entries.containsKey(WORKBOOK)
                || !entries.containsKey(WORKBOOK_RELATIONSHIPS)) {
                throw contract(
                    "XLSX_INVALID",
                    "File is not a supported XLSX workbook"
                );
            }
            String relationshipId = firstVisibleSheetRelationship(
                entries.get(WORKBOOK)
            );
            String worksheetPath = worksheetPath(
                entries.get(WORKBOOK_RELATIONSHIPS),
                relationshipId
            );
            byte[] worksheet = entries.get(worksheetPath);
            if (worksheet == null) {
                throw contract(
                    "XLSX_WORKSHEET_MISSING",
                    "First visible XLSX worksheet is missing"
                );
            }
            List<String> sharedStrings = entries.containsKey(SHARED_STRINGS)
                ? sharedStrings(entries.get(SHARED_STRINGS))
                : List.of();
            SheetTable table = sheetTable(worksheet, sharedStrings);
            return csv(table);
        } catch (PushCsvContractException exception) {
            throw exception;
        } catch (ZipException exception) {
            throw contract(
                "XLSX_INVALID",
                "XLSX ZIP structure is invalid",
                exception
            );
        } catch (IOException | XMLStreamException exception) {
            throw contract(
                "XLSX_INVALID",
                "XLSX structure is invalid",
                exception
            );
        }
    }

    private static Map<String, byte[]> entries(byte[] xlsx) throws IOException {
        Map<String, byte[]> result = new HashMap<>();
        int entryCount = 0;
        int totalBytes = 0;
        try (ZipInputStream input = new ZipInputStream(
            new ByteArrayInputStream(xlsx),
            StandardCharsets.UTF_8
        )) {
            ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                entryCount++;
                if (entryCount > MAX_ZIP_ENTRIES) {
                    throw contract(
                        "XLSX_ZIP_LIMIT",
                        "XLSX contains too many ZIP entries"
                    );
                }
                String name = safeEntryName(entry.getName());
                if (entry.getSize() > MAX_ENTRY_BYTES) {
                    throw contract(
                        "XLSX_ZIP_LIMIT",
                        "XLSX ZIP entry is too large"
                    );
                }
                boolean keep = requiredEntry(name);
                EntryBytes read = readEntry(input, keep);
                totalBytes += read.uncompressedBytes();
                if (totalBytes > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                    throw contract(
                        "XLSX_ZIP_LIMIT",
                        "XLSX expands beyond the safe processing limit"
                    );
                }
                if (keep) {
                    if (result.containsKey(name)) {
                        throw contract(
                            "XLSX_INVALID",
                            "XLSX contains a duplicate ZIP entry"
                        );
                    }
                    result.put(name, read.content());
                }
                input.closeEntry();
            }
        }
        return result;
    }

    private static EntryBytes readEntry(
        ZipInputStream input,
        boolean keep
    ) throws IOException {
        ByteArrayOutputStream output = keep ? new ByteArrayOutputStream() : null;
        byte[] buffer = new byte[16 * 1024];
        int total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            if (read > MAX_ENTRY_BYTES - total) {
                throw contract(
                    "XLSX_ZIP_LIMIT",
                    "XLSX ZIP entry expands beyond the safe processing limit"
                );
            }
            total += read;
            if (output != null) {
                output.write(buffer, 0, read);
            }
        }
        return new EntryBytes(
            output == null ? null : output.toByteArray(),
            total
        );
    }

    private static String safeEntryName(String raw) {
        if (raw == null || raw.isBlank() || raw.indexOf('\\') >= 0
            || raw.startsWith("/") || raw.matches("^[A-Za-z]:.*")) {
            throw contract("XLSX_INVALID", "XLSX contains an unsafe ZIP path");
        }
        Path normalized;
        try {
            normalized = Path.of(raw).normalize();
        } catch (InvalidPathException exception) {
            throw contract("XLSX_INVALID", "XLSX contains an unsafe ZIP path");
        }
        String value = normalized.toString().replace('\\', '/');
        if (value.equals("..") || value.startsWith("../")) {
            throw contract("XLSX_INVALID", "XLSX contains an unsafe ZIP path");
        }
        return value;
    }

    private static boolean requiredEntry(String name) {
        return CONTENT_TYPES.equals(name)
            || WORKBOOK.equals(name)
            || WORKBOOK_RELATIONSHIPS.equals(name)
            || SHARED_STRINGS.equals(name)
            || name.startsWith("xl/worksheets/")
            && name.endsWith(".xml")
            && !name.contains("/_rels/");
    }

    private static String firstVisibleSheetRelationship(byte[] workbook)
        throws XMLStreamException {
        XMLStreamReader reader = xml(workbook);
        try {
            while (reader.hasNext()) {
                if (reader.next() != XMLStreamConstants.START_ELEMENT
                    || !"sheet".equals(reader.getLocalName())) {
                    continue;
                }
                String state = attribute(reader, null, "state");
                if ("hidden".equalsIgnoreCase(state)
                    || "veryHidden".equalsIgnoreCase(state)) {
                    continue;
                }
                String relationshipId = attribute(
                    reader,
                    OFFICE_RELATIONSHIP_NAMESPACE,
                    "id"
                );
                if (relationshipId == null) {
                    relationshipId = attribute(reader, null, "id");
                }
                if (relationshipId != null && !relationshipId.isBlank()) {
                    return relationshipId;
                }
            }
        } finally {
            reader.close();
        }
        throw contract(
            "XLSX_WORKSHEET_MISSING",
            "XLSX has no visible worksheet"
        );
    }

    private static String worksheetPath(
        byte[] relationships,
        String relationshipId
    ) throws XMLStreamException {
        XMLStreamReader reader = xml(relationships);
        try {
            while (reader.hasNext()) {
                if (reader.next() != XMLStreamConstants.START_ELEMENT
                    || !"Relationship".equals(reader.getLocalName())
                    || !relationshipId.equals(attribute(reader, null, "Id"))) {
                    continue;
                }
                String target = attribute(reader, null, "Target");
                if (target == null || target.isBlank()) {
                    break;
                }
                String normalized;
                try {
                    normalized = target.startsWith("/")
                        ? Path.of(target.substring(1)).normalize().toString()
                        : Path.of("xl").resolve(target).normalize().toString();
                } catch (InvalidPathException exception) {
                    throw contract(
                        "XLSX_WORKSHEET_MISSING",
                        "XLSX worksheet relationship is invalid"
                    );
                }
                normalized = normalized.replace('\\', '/');
                if (!normalized.startsWith("xl/worksheets/")
                    || !normalized.endsWith(".xml")) {
                    throw contract(
                        "XLSX_WORKSHEET_MISSING",
                        "XLSX worksheet relationship is invalid"
                    );
                }
                return normalized;
            }
        } finally {
            reader.close();
        }
        throw contract(
            "XLSX_WORKSHEET_MISSING",
            "XLSX worksheet relationship is missing"
        );
    }

    private static List<String> sharedStrings(byte[] xml)
        throws XMLStreamException {
        List<String> result = new ArrayList<>();
        XMLStreamReader reader = xml(xml);
        StringBuilder current = null;
        int phoneticDepth = 0;
        try {
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    if ("si".equals(reader.getLocalName())) {
                        current = new StringBuilder();
                    } else if ("rPh".equals(reader.getLocalName())) {
                        phoneticDepth++;
                    } else if ("t".equals(reader.getLocalName())
                        && current != null && phoneticDepth == 0) {
                        current.append(reader.getElementText());
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    if ("rPh".equals(reader.getLocalName())
                        && phoneticDepth > 0) {
                        phoneticDepth--;
                    } else if ("si".equals(reader.getLocalName())
                        && current != null) {
                        result.add(current.toString());
                        if (result.size() > MAX_SHARED_STRINGS) {
                            throw contract(
                                "XLSX_SHARED_STRING_LIMIT",
                                "XLSX contains too many shared strings"
                            );
                        }
                        current = null;
                    }
                }
            }
        } finally {
            reader.close();
        }
        return List.copyOf(result);
    }

    private static SheetTable sheetTable(
        byte[] worksheet,
        List<String> sharedStrings
    ) throws XMLStreamException {
        XMLStreamReader reader = xml(worksheet);
        RowValues header = null;
        List<RowValues> dataRows = new ArrayList<>();
        try {
            while (reader.hasNext()) {
                if (reader.next() != XMLStreamConstants.START_ELEMENT
                    || !"row".equals(reader.getLocalName())) {
                    continue;
                }
                RowValues row = row(reader, sharedStrings);
                if (!row.hasNonEmptyValue()) {
                    continue;
                }
                if (header == null) {
                    header = row;
                } else {
                    dataRows.add(row);
                    if (dataRows.size() > ApacheCommonsPushCsvParser.MAX_ROWS) {
                        throw contract(
                            "CSV_ROW_LIMIT",
                            "XLSX contains more than "
                                + ApacheCommonsPushCsvParser.MAX_ROWS
                                + " data records"
                        );
                    }
                }
            }
        } finally {
            reader.close();
        }
        if (header == null || dataRows.isEmpty()) {
            throw contract(
                "XLSX_EMPTY",
                "XLSX must contain a header and at least one data row"
            );
        }
        int lastColumn = meaningfulLastColumn(header, dataRows);
        if (lastColumn < 0) {
            throw contract("XLSX_EMPTY", "XLSX has no meaningful columns");
        }
        if (lastColumn + 1 > ApacheCommonsPushCsvParser.MAX_COLUMNS) {
            throw contract(
                "CSV_COLUMN_LIMIT",
                "XLSX contains more than "
                    + ApacheCommonsPushCsvParser.MAX_COLUMNS
                    + " meaningful columns"
            );
        }
        return new SheetTable(
            values(header, lastColumn),
            dataRows.stream()
                .map(row -> values(row, lastColumn))
                .toList()
        );
    }

    private static RowValues row(
        XMLStreamReader reader,
        List<String> sharedStrings
    ) throws XMLStreamException {
        Map<Integer, String> values = new LinkedHashMap<>();
        int nextColumn = 0;
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.END_ELEMENT
                && "row".equals(reader.getLocalName())) {
                break;
            }
            if (event != XMLStreamConstants.START_ELEMENT
                || !"c".equals(reader.getLocalName())) {
                continue;
            }
            String reference = attribute(reader, null, "r");
            int column = reference == null || reference.isBlank()
                ? nextColumn
                : columnIndex(reference);
            if (column < 0 || column >= MAX_EXCEL_COLUMNS) {
                throw contract(
                    "XLSX_CELL_REFERENCE_INVALID",
                    "XLSX contains an invalid cell reference"
                );
            }
            String type = attribute(reader, null, "t");
            String value = cellValue(
                reader,
                type,
                reference == null ? "column " + (column + 1) : reference,
                sharedStrings
            );
            if (value != null && !value.isEmpty()) {
                values.put(column, value);
            }
            nextColumn = column + 1;
        }
        return new RowValues(Map.copyOf(values));
    }

    private static String cellValue(
        XMLStreamReader reader,
        String type,
        String reference,
        List<String> sharedStrings
    ) throws XMLStreamException {
        String raw = null;
        StringBuilder inline = new StringBuilder();
        boolean formula = false;
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.END_ELEMENT
                && "c".equals(reader.getLocalName())) {
                break;
            }
            if (event != XMLStreamConstants.START_ELEMENT) {
                continue;
            }
            if ("f".equals(reader.getLocalName())) {
                formula = true;
                reader.getElementText();
            } else if ("v".equals(reader.getLocalName())) {
                raw = reader.getElementText();
            } else if ("t".equals(reader.getLocalName())) {
                inline.append(reader.getElementText());
            }
        }
        if (formula) {
            throw contract(
                "XLSX_FORMULA_UNSUPPORTED",
                "XLSX formula cells are not supported: " + reference
            );
        }
        if ("e".equals(type)) {
            throw contract(
                "XLSX_CELL_ERROR",
                "XLSX contains an error cell: " + reference
            );
        }
        if ("inlineStr".equals(type)) {
            return inline.toString();
        }
        if ("s".equals(type)) {
            int index;
            try {
                index = Integer.parseInt(raw == null ? "" : raw.trim());
            } catch (NumberFormatException exception) {
                throw contract(
                    "XLSX_SHARED_STRING_INVALID",
                    "XLSX shared-string reference is invalid: " + reference,
                    exception
                );
            }
            if (index < 0 || index >= sharedStrings.size()) {
                throw contract(
                    "XLSX_SHARED_STRING_INVALID",
                    "XLSX shared-string reference is out of range: "
                        + reference
                );
            }
            return sharedStrings.get(index);
        }
        if ("b".equals(type)) {
            return "1".equals(raw) ? "true" : "0".equals(raw) ? "false" : raw;
        }
        return raw == null ? inline.toString() : raw;
    }

    private static int meaningfulLastColumn(
        RowValues header,
        List<RowValues> rows
    ) {
        int lastDataColumn = rows.stream()
            .mapToInt(RowValues::lastNonEmptyColumn)
            .max()
            .orElse(-1);
        int lastMeaningfulHeader = header.values().entrySet().stream()
            .filter(entry -> !generatedHeader(entry.getValue()))
            .mapToInt(Map.Entry::getKey)
            .max()
            .orElse(-1);
        int baseline = Math.max(lastDataColumn, lastMeaningfulHeader);
        int lastHeader = header.lastNonEmptyColumn();
        if (lastHeader <= baseline) {
            return baseline;
        }
        List<Map.Entry<Integer, String>> tail = header.values().entrySet()
            .stream()
            .filter(entry -> entry.getKey() > baseline)
            .toList();
        boolean generatedTail = tail.stream()
            .allMatch(entry -> generatedHeader(entry.getValue()));
        int tailSpan = lastHeader - baseline;
        if (generatedTail && (tailSpan >= MIN_GENERATED_HEADER_TAIL
            || tail.size() >= MIN_GENERATED_HEADER_TAIL)) {
            return baseline;
        }
        return Math.max(lastDataColumn, lastHeader);
    }

    private static boolean generatedHeader(String value) {
        return value != null && GENERATED_HEADER.matcher(value.trim()).matches()
            && !RECOGNIZED_HEADERS.contains(
                PushCandidateInputContract.canonicalHeader(value)
            );
    }

    private static List<String> values(RowValues row, int lastColumn) {
        List<String> result = new ArrayList<>(lastColumn + 1);
        for (int column = 0; column <= lastColumn; column++) {
            result.add(row.values().getOrDefault(column, ""));
        }
        return List.copyOf(result);
    }

    private static byte[] csv(SheetTable table) throws IOException {
        LimitedByteArrayOutputStream output =
            new LimitedByteArrayOutputStream(
                Math.toIntExact(PushQualityStorageProperties.MAX_UPLOAD_BYTES)
            );
        try (OutputStreamWriter writer = new OutputStreamWriter(
            output,
            StandardCharsets.UTF_8
        ); CSVPrinter printer = new CSVPrinter(writer, OUTPUT_FORMAT)) {
            printer.printRecord(table.headers());
            for (List<String> row : table.rows()) {
                printer.printRecord(row);
            }
        }
        return output.toByteArray();
    }

    private static int columnIndex(String reference) {
        int column = 0;
        int letters = 0;
        for (int index = 0; index < reference.length(); index++) {
            char current = reference.charAt(index);
            if (current >= 'a' && current <= 'z') {
                current = Character.toUpperCase(current);
            }
            if (current < 'A' || current > 'Z') {
                break;
            }
            column = column * 26 + current - 'A' + 1;
            letters++;
        }
        return letters == 0 ? -1 : column - 1;
    }

    private static XMLStreamReader xml(byte[] content)
        throws XMLStreamException {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        set(factory, XMLInputFactory.SUPPORT_DTD, false);
        set(factory, "javax.xml.stream.isSupportingExternalEntities", false);
        set(factory, XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES, false);
        factory.setXMLResolver((publicId, systemId, baseUri, namespace) -> {
            throw new XMLStreamException("External XML entities are disabled");
        });
        return factory.createXMLStreamReader(
            new ByteArrayInputStream(content),
            StandardCharsets.UTF_8.name()
        );
    }

    private static void set(
        XMLInputFactory factory,
        String property,
        Object value
    ) {
        try {
            factory.setProperty(property, value);
        } catch (IllegalArgumentException ignored) {
            // The mandatory resolver still fails closed for external entities.
        }
    }

    private static String attribute(
        XMLStreamReader reader,
        String namespace,
        String localName
    ) {
        String direct = reader.getAttributeValue(namespace, localName);
        if (direct != null || namespace != null) {
            return direct;
        }
        for (int index = 0; index < reader.getAttributeCount(); index++) {
            if (localName.equals(reader.getAttributeLocalName(index))) {
                return reader.getAttributeValue(index);
            }
        }
        return null;
    }

    private static Set<String> recognizedHeaders() {
        Set<String> result = new HashSet<>();
        PushCandidateInputContract.CANONICAL_HEADERS.stream()
            .map(PushCandidateInputContract::canonicalHeader)
            .forEach(result::add);
        PushCandidateInputContract.LEGACY_HEADERS.stream()
            .map(PushCandidateInputContract::canonicalHeader)
            .forEach(result::add);
        return Set.copyOf(result);
    }

    private static PushCsvContractException contract(
        String code,
        String message
    ) {
        return new PushCsvContractException(code, message);
    }

    private static PushCsvContractException contract(
        String code,
        String message,
        Throwable cause
    ) {
        return new PushCsvContractException(code, message, cause);
    }

    private record EntryBytes(byte[] content, int uncompressedBytes) {
    }

    private record SheetTable(
        List<String> headers,
        List<List<String>> rows
    ) {
    }

    private record RowValues(Map<Integer, String> values) {

        private boolean hasNonEmptyValue() {
            return !values.isEmpty();
        }

        private int lastNonEmptyColumn() {
            return values.keySet().stream().mapToInt(Integer::intValue)
                .max().orElse(-1);
        }
    }

    private static final class LimitedByteArrayOutputStream
        extends ByteArrayOutputStream {

        private final int maximum;

        private LimitedByteArrayOutputStream(int maximum) {
            this.maximum = maximum;
        }

        @Override
        public synchronized void write(int value) {
            requireCapacity(1);
            super.write(value);
        }

        @Override
        public synchronized void write(byte[] value, int offset, int length) {
            requireCapacity(length);
            super.write(value, offset, length);
        }

        private void requireCapacity(int increment) {
            if (increment < 0 || count > maximum - increment) {
                throw contract(
                    "XLSX_OUTPUT_LIMIT",
                    "Normalized XLSX content exceeds the 10 MiB upload limit"
                );
            }
        }
    }
}
