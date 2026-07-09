package com.svedentsov.qa.agent.registry.model;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class AgentContractCatalog {

    private static final Map<String, List<FieldSpec>> INPUT_OVERLAYS = Map.ofEntries(
            entry("accessibility-auditor", requiredString("htmlContent")),
            entry("ux-heuristics-evaluator", requiredString("htmlContent")),
            entry("documentation-analyzer", requiredString("documentContent")),
            entry("knowledge-to-test", requiredString("documentContent")),
            entry("test-scenario-extractor", requiredString("documentContent")),
            entry("explainer", fields(requiredStringSpec("question"), requiredAny("context"))),
            entry("read-only-checklist", fields(requiredStringSpec("question"), requiredAny("context"))),
            entry("bug-report-summarizer", requiredString("rawReportText")),
            entry("bug-duplicate-detector", requiredObject("bugReportSummary")),
            entry("bug-report-enhancer", fields(requiredObjectSpec("bugReportSummary"), requiredBoolean("isDuplicate"))),
            entry("data-summarizer", fields(requiredObjectSpec("data"), requiredStringSpec("instruction"))),
            entry("chart-generator", fields(requiredObjectSpec("summarizedData"), requiredStringSpec("chartType"))),
            entry("mermaid-diagram-generator", fields(requiredObjectSpec("data"), optionalString("diagramType"), optionalString("title"))),
            entry("adversarial-tester", fields(requiredStringSpec("requirementsText"), requiredObjectSpec("initialTestCase"))),
            entry("test-mentor", fields(requiredStringSpec("requirementsText"), requiredStringSpec("testCode"))),
            entry("checklist-generator", fields(requiredStringSpec("functionality"), optionalString("description"), optionalString("testType"))),
            entry("hierarchical-checklist-builder", fields(requiredStringSpec("feature"), optionalString("context"))),
            entry("self-improving-test-designer", fields(requiredStringSpec("classCode"), requiredStringSpec("methodName"))),
            entry("test-report-generator", requiredArray("testResults")),
            entry("test-verifier", fields(requiredStringSpec("requirementsText"), requiredStringSpec("testCode"))),
            entry("root-cause-analyzer", fields(requiredArraySpec("flakyTests"), requiredStringSpec("gitDiffContent"), requiredStringSpec("applicationLogs"))),
            entry("synthetic-data-builder", fields(requiredStringSpec("classDefinition"), requiredInteger("count"))),
            entry("data-generator", fields(requiredStringSpec("sourceSqlQuery"), requiredInteger("recordCount"))),
            entry("dp-synthetic-data-generator", fields(requiredStringSpec("sourceSqlQuery"), optionalInteger("recordCount"), optionalNumber("epsilon"))),
            entry("rag-test-data-generator", fields(requiredStringSpec("generationType"), optionalString("domain"), optionalInteger("count"), optionalString("language"))),
            entry("canary-analyzer", requiredObject("metricsData")),
            entry("risk-matrix-generator", fields(requiredObjectSpec("qualityImpactReport"), requiredObjectSpec("customerImpactReport"))),
            entry("regression-predictor", requiredArray("coverageRisks")),
            entry("release-readiness-assessor", fields(requiredArraySpec("coverageRisks"), requiredObjectSpec("qualityImpactReport"), requiredObjectSpec("flakinessReport"))),
            entry("knowledge-gap-clusterer", requiredArray("gapQueries")),
            entry("user-feedback-clusterer", requiredArray("feedbackItems")),
            entry("feedback-to-test-converter", requiredArray("feedbackItems")),
            entry("feedback-to-golden-record", requiredString("feedbackId")),
            entry("file-system", fields(requiredStringSpec("operation"), requiredStringSpec("path"), optionalString("content"), optionalString("source"), optionalString("destination"))),
            entry("sprint-planner", requiredObject("bugPatternReport")),
            entry("simulation-analysis", requiredObject("simulationResults")),
            entry("self-modification", fields(optionalString("diff"), optionalString("patch"), optionalString("changeRequest"), optionalArray("targetFiles"))),
            entry("test-case-migration", fields(requiredStringSpec("sourceFormat"), requiredStringSpec("targetFormat"), requiredArraySpec("testCases"))),
            entry("test-metrics-analyzer", requiredIntegerOnly("days")),
            entry("flakiness-tracker", requiredIntegerOnly("days"))
    );

    private AgentContractCatalog() {
    }

    public static AgentContract enrich(String agentName, AgentContract fallback) {
        List<FieldSpec> fields = INPUT_OVERLAYS.get(agentName);
        if (fields == null || fields.isEmpty()) {
            return fallback;
        }
        return new AgentContract(
                fallback.contractId(),
                fallback.schemaVersion(),
                inputSchema(agentName, fields),
                fallback.outputSchema()
        );
    }

    public static Set<String> overlayAgentNames() {
        return INPUT_OVERLAYS.keySet();
    }

    private static Map.Entry<String, List<FieldSpec>> entry(String agentName, List<FieldSpec> fields) {
        return Map.entry(agentName, fields);
    }

    private static List<FieldSpec> requiredString(String name) {
        return fields(requiredStringSpec(name));
    }

    private static List<FieldSpec> requiredObject(String name) {
        return fields(requiredObjectSpec(name));
    }

    private static List<FieldSpec> requiredArray(String name) {
        return fields(requiredArraySpec(name));
    }

    private static List<FieldSpec> requiredIntegerOnly(String name) {
        return fields(requiredInteger(name));
    }

    private static List<FieldSpec> fields(FieldSpec... fields) {
        return List.of(fields);
    }

    private static FieldSpec requiredStringSpec(String name) {
        return new FieldSpec(name, "string", true);
    }

    private static FieldSpec requiredObjectSpec(String name) {
        return new FieldSpec(name, "object", true);
    }

    private static FieldSpec requiredArraySpec(String name) {
        return new FieldSpec(name, "array", true);
    }

    private static FieldSpec requiredInteger(String name) {
        return new FieldSpec(name, "integer", true);
    }

    private static FieldSpec requiredBoolean(String name) {
        return new FieldSpec(name, "boolean", true);
    }

    private static FieldSpec requiredAny(String name) {
        return new FieldSpec(name, null, true);
    }

    private static FieldSpec optionalString(String name) {
        return new FieldSpec(name, "string", false);
    }

    private static FieldSpec optionalInteger(String name) {
        return new FieldSpec(name, "integer", false);
    }

    private static FieldSpec optionalArray(String name) {
        return new FieldSpec(name, "array", false);
    }

    private static FieldSpec optionalNumber(String name) {
        return new FieldSpec(name, "number", false);
    }

    private static Map<String, Object> inputSchema(String agentName, List<FieldSpec> fields) {
        Map<String, Object> properties = new LinkedHashMap<>();
        List<String> required = fields.stream()
                .filter(FieldSpec::required)
                .map(FieldSpec::name)
                .toList();

        for (FieldSpec field : fields) {
            Map<String, Object> fieldSchema = new LinkedHashMap<>();
            if (field.type() != null) {
                fieldSchema.put("type", field.type());
            }
            fieldSchema.put("description", "Входное поле workflow `" + field.name() + "` для агента `" + agentName + "`.");
            properties.put(field.name(), fieldSchema);
        }

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("additionalProperties", true);
        schema.put("required", required);
        schema.put("properties", properties);
        return schema;
    }

    private record FieldSpec(String name, String type, boolean required) {
    }
}
