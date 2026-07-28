package com.svedentsov.qa.pushquality.domain.metrics;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.MetricGrain;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.MetricResult;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.MetricValueType;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Restores the flattened public metric discriminated union. */
public final class PushMetricResultDeserializer
        extends StdDeserializer<MetricResult> {

    private static final Set<String> COMMON_FIELDS = Set.of(
            "schemaVersion",
            "metricKey",
            "definitionVersion",
            "valueType",
            "grain",
            "unit",
            "status",
            "totalPopulation",
            "eligiblePopulation",
            "evaluatedPopulation",
            "denominatorCode",
            "roundingMode",
            "precision",
            "reasonCounts",
            "reasonCode",
            "configFingerprint",
            "populationFingerprint"
    );

    public PushMetricResultDeserializer() {
        super(MetricResult.class);
    }

    @Override
    public MetricResult deserialize(
            JsonParser parser,
            com.fasterxml.jackson.databind.DeserializationContext context
    ) throws IOException {
        ObjectMapper mapper = (ObjectMapper) parser.getCodec();
        JsonNode node = mapper.readTree(parser);
        Map<String, Long> reasonCounts = new LinkedHashMap<>();
        JsonNode reasons = node.path("reasonCounts");
        if (reasons.isObject()) {
            reasons.properties().forEach(entry -> reasonCounts.put(
                    entry.getKey(),
                    entry.getValue().longValue()
            ));
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        node.properties().forEach(entry -> {
            if (!COMMON_FIELDS.contains(entry.getKey())) {
                payload.put(
                        entry.getKey(),
                        mapper.convertValue(entry.getValue(), Object.class)
                );
            }
        });
        return new MetricResult(
                requiredText(node, "schemaVersion"),
                requiredText(node, "metricKey"),
                requiredText(node, "definitionVersion"),
                MetricValueType.valueOf(requiredText(node, "valueType")),
                MetricGrain.valueOf(requiredText(node, "grain")),
                requiredText(node, "unit"),
                requiredText(node, "status"),
                node.path("totalPopulation").longValue(),
                node.path("eligiblePopulation").longValue(),
                node.path("evaluatedPopulation").longValue(),
                nullableText(node, "denominatorCode"),
                requiredText(node, "roundingMode"),
                node.path("precision").intValue(),
                reasonCounts,
                nullableText(node, "reasonCode"),
                requiredText(node, "configFingerprint"),
                requiredText(node, "populationFingerprint"),
                payload
        );
    }

    private static String requiredText(JsonNode node, String field)
            throws IOException {
        String value = nullableText(node, field);
        if (value == null) {
            throw new IOException("Push metric field is missing: " + field);
        }
        return value;
    }

    private static String nullableText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.textValue();
    }
}
