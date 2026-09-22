package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportStagingPort.DatasetContext;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetItemCanonicalizationService.CanonicalItem;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetItemCanonicalizationService.ValidationRequest;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.CsvTokenRow;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Explicit v1 dataset CSV mapper applied strictly after shared CSV
 * tokenization.  It owns no parser and intentionally has no legacy candidate
 * field aliases.
 */
@Service
public final class PushDatasetCsvV1Mapper {

    private static final Set<String> APPROVED_HEADERS = Set.of(
        "itemKey",
        "title",
        "body",
        "insightTitle",
        "insightDescription",
        "oracle"
    );

    private final ObjectMapper mapper;
    private final PushDatasetItemCanonicalizationService canonicalizer;

    public PushDatasetCsvV1Mapper(
        ObjectMapper mapper,
        PushDatasetItemCanonicalizationService canonicalizer
    ) {
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.canonicalizer = Objects.requireNonNull(
            canonicalizer,
            "canonicalizer"
        );
    }

    public HeaderMapping resolveHeaders(List<String> headers) {
        Objects.requireNonNull(headers, "headers");
        Map<String, Integer> indexes = new LinkedHashMap<>();
        for (int index = 0; index < headers.size(); index++) {
            String header = headers.get(index);
            if (!APPROVED_HEADERS.contains(header)) {
                throw new MappingException(
                    "PUSH_DATASET_IMPORT_HEADER_UNKNOWN",
                    "header"
                );
            }
            if (indexes.putIfAbsent(header, index) != null) {
                throw new MappingException(
                    "PUSH_DATASET_IMPORT_HEADER_DUPLICATE",
                    "header"
                );
            }
        }
        for (String required : List.of("title", "body", "oracle")) {
            if (!indexes.containsKey(required)) {
                throw new MappingException(
                    "PUSH_DATASET_IMPORT_HEADER_REQUIRED",
                    required
                );
            }
        }
        return new HeaderMapping(
            indexes.get("itemKey"),
            indexes.get("title"),
            indexes.get("body"),
            indexes.get("insightTitle"),
            indexes.get("insightDescription"),
            indexes.get("oracle"),
            headers
        );
    }

    public Mono<MappedRow> map(
        DatasetContext context,
        HeaderMapping headers,
        CsvTokenRow row
    ) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(headers, "headers");
        Objects.requireNonNull(row, "row");
        try {
            if (!headers.headers().equals(row.headers())) {
                throw new MappingException(
                    "PUSH_DATASET_IMPORT_HEADER_CHANGED",
                    "header"
                );
            }
            ObjectNode input = input(headers, row.values());
            JsonNode oracle = oracle(value(headers.oracleIndex(), row.values()));
            String itemKey = optionalItemKey(
                value(headers.itemKeyIndex(), row.values())
            );
            ArrayNode rawRecord = mapper.createArrayNode();
            row.values().forEach(rawRecord::add);
            return canonicalizer.validateAndCanonicalize(new ValidationRequest(
                PushDatasetItemCanonicalizationService.DatasetPurpose.valueOf(
                    context.purpose().name()
                ),
                context.targetEvaluatorCode(),
                context.subjectType(),
                context.adapterVersion(),
                context.inputSchema(),
                context.expectedOutputSchema(),
                context.oracleSchema(),
                context.metricSet(),
                input,
                oracle
            )).map(result -> result.valid()
                ? MappedRow.valid(rawRecord, itemKey, result.canonicalItem())
                : MappedRow.invalid(
                    rawRecord,
                    itemKey,
                    result.violations().getFirst().code(),
                    result.violations().getFirst().field()
                ));
        } catch (MappingException error) {
            return Mono.just(MappedRow.invalid(
                rawRecord(row.values()),
                optionalItemKeySafely(headers.itemKeyIndex(), row.values()),
                error.code(),
                error.path()
            ));
        }
    }

    private ObjectNode input(HeaderMapping headers, List<String> values) {
        ObjectNode input = mapper.createObjectNode();
        input.put("title", value(headers.titleIndex(), values));
        input.put("body", value(headers.bodyIndex(), values));
        putOptional(input, "insightTitle", value(headers.insightTitleIndex(), values));
        putOptional(
            input,
            "insightDescription",
            value(headers.insightDescriptionIndex(), values)
        );
        return input;
    }

    private JsonNode oracle(String source) {
        if (source == null || source.isBlank()) {
            throw new MappingException(
                "PUSH_DATASET_IMPORT_ORACLE_JSON_INVALID",
                "oracle"
            );
        }
        try {
            JsonNode value = mapper.readTree(source);
            if (value == null || !value.isObject()) {
                throw new MappingException(
                    "PUSH_DATASET_IMPORT_ORACLE_JSON_INVALID",
                    "oracle"
                );
            }
            return value;
        } catch (JsonProcessingException error) {
            throw new MappingException(
                "PUSH_DATASET_IMPORT_ORACLE_JSON_INVALID",
                "oracle",
                error
            );
        }
    }

    private static void putOptional(
        ObjectNode target,
        String field,
        String value
    ) {
        if (value != null && !value.isBlank()) {
            target.put(field, value);
        }
    }

    private static String optionalItemKey(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (value.length() > 160
            || value.chars().anyMatch(Character::isISOControl)) {
            throw new MappingException(
                "PUSH_DATASET_IMPORT_ITEM_KEY_INVALID",
                "itemKey"
            );
        }
        return value;
    }

    private static String optionalItemKeySafely(
        Integer index,
        List<String> values
    ) {
        try {
            return optionalItemKey(value(index, values));
        } catch (MappingException ignored) {
            return null;
        }
    }

    private ArrayNode rawRecord(List<String> values) {
        ArrayNode rawRecord = mapper.createArrayNode();
        values.forEach(rawRecord::add);
        return rawRecord;
    }

    private static String value(Integer index, List<String> values) {
        return index == null ? null : values.get(index);
    }

    public record HeaderMapping(
        Integer itemKeyIndex,
        int titleIndex,
        int bodyIndex,
        Integer insightTitleIndex,
        Integer insightDescriptionIndex,
        int oracleIndex,
        List<String> headers
    ) {
        public HeaderMapping {
            if (titleIndex < 0 || bodyIndex < 0 || oracleIndex < 0) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_IMPORT_HEADER_MAPPING_INVALID"
                );
            }
            headers = List.copyOf(Objects.requireNonNull(headers, "headers"));
        }
    }

    public record MappedRow(
        ArrayNode rawRecord,
        String itemKey,
        CanonicalItem canonicalItem,
        String failureCode,
        String failurePath
    ) {
        public MappedRow {
            Objects.requireNonNull(rawRecord, "rawRecord");
            if (canonicalItem == null
                && (failureCode == null || failurePath == null)
                || canonicalItem != null
                    && (failureCode != null || failurePath != null)) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_IMPORT_MAPPING_RESULT_INVALID"
                );
            }
        }

        public boolean valid() {
            return canonicalItem != null;
        }

        private static MappedRow valid(
            ArrayNode rawRecord,
            String itemKey,
            CanonicalItem canonicalItem
        ) {
            return new MappedRow(rawRecord, itemKey, canonicalItem, null, null);
        }

        private static MappedRow invalid(
            ArrayNode rawRecord,
            String itemKey,
            String failureCode,
            String failurePath
        ) {
            return new MappedRow(
                rawRecord,
                itemKey,
                null,
                failureCode,
                failurePath
            );
        }
    }

    public static final class MappingException extends RuntimeException {
        private final String code;
        private final String path;

        public MappingException(String code, String path) {
            this(code, path, null);
        }

        public MappingException(String code, String path, Throwable cause) {
            super(code, cause);
            this.code = code;
            this.path = path;
        }

        public String code() {
            return code;
        }

        public String path() {
            return path;
        }
    }
}
