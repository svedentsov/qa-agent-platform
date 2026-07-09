package com.svedentsov.qa.tms.agent;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.TESTING, tags = {"tms", "test-case", "migration"})
public class TestCaseMigrationAgent implements ToolAgent {

    @Override
    public String getName() {
        return "test-case-migration";
    }

    @Override
    public String getDescription() {
        return "Migrates test cases between TMS formats and validates the converted artifact set.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("testCases")
                && (context.payload().containsKey("sourceFormat") || context.payload().containsKey("targetFormat"));
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        List<Map<String, Object>> sourceCases = testCases(payload.get("testCases"));
        if (sourceCases.isEmpty()) {
            return Mono.just(AgentResult.failure(getName(), "testCases is required and cannot be empty."));
        }

        String sourceFormat = stringValueOrDefault(payload.get("sourceFormat"), "unknown");
        String targetFormat = stringValueOrDefault(payload.get("targetFormat"), "qa-agent-platform");
        boolean dryRun = isDryRun(payload);

        List<Map<String, Object>> migrated = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        int index = 0;
        for (Map<String, Object> sourceCase : sourceCases) {
            index++;
            migrated.add(migrateCase(sourceCase, index, sourceFormat, targetFormat, warnings));
        }

        Map<String, Object> migrationPlan = new LinkedHashMap<>();
        migrationPlan.put("sourceFormat", sourceFormat);
        migrationPlan.put("targetFormat", targetFormat);
        migrationPlan.put("testCaseCount", migrated.size());
        migrationPlan.put("dryRun", dryRun);
        migrationPlan.put("writeAction", dryRun ? "validate-only" : "return-converted-artifacts");
        migrationPlan.put("validationWarnings", warnings);

        String summary = "Migrated " + migrated.size() + " test cases from "
                + sourceFormat + " to " + targetFormat
                + "; dryRun=" + dryRun
                + "; writeAction=" + migrationPlan.get("writeAction")
                + "; cases=[" + compactCaseSummary(migrated) + "].";

        return Mono.just(new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                summary,
                Map.of(
                        "migrationPlan", migrationPlan,
                        "migratedTestCases", migrated,
                        "validationWarnings", warnings,
                        "dryRun", dryRun
                )
        ));
    }

    private Map<String, Object> migrateCase(
            Map<String, Object> sourceCase,
            int index,
            String sourceFormat,
            String targetFormat,
            List<String> warnings
    ) {
        String sourceId = firstNonBlank(sourceCase, "id", "key", "externalId", "sourceId");
        String title = firstNonBlank(sourceCase, "title", "name", "testName", "summary");
        String description = firstNonBlank(sourceCase, "description", "objective", "details");
        String expectedResult = firstNonBlank(sourceCase, "expectedResult", "expected", "expectedOutcome");
        String priority = stringValueOrDefault(sourceCase.get("priority"), "Medium");
        List<String> tags = stringList(sourceCase.get("tags"));
        List<String> preconditions = stringList(sourceCase.get("preconditions"));
        List<Map<String, Object>> steps = steps(sourceCase.get("steps"), warnings, index);

        if (title.isBlank()) {
            title = "Migrated test case " + index;
            warnings.add("TC-" + index + ": title was missing and a generated title was used.");
        }
        if (expectedResult.isBlank()) {
            warnings.add("TC-" + index + ": expected result is missing.");
        }
        if (steps.isEmpty()) {
            warnings.add("TC-" + index + ": steps are missing.");
        }

        Map<String, Object> migrated = new LinkedHashMap<>();
        migrated.put("id", sourceId.isBlank() ? "migrated-" + index : sourceId);
        migrated.put("title", title);
        migrated.put("description", description);
        migrated.put("preconditions", preconditions);
        migrated.put("steps", steps);
        migrated.put("expectedResult", expectedResult);
        migrated.put("priority", priority);
        migrated.put("tags", tags);
        migrated.put("sourceFormat", sourceFormat);
        migrated.put("targetFormat", targetFormat);
        return migrated;
    }

    private List<Map<String, Object>> testCases(Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> testCase = new LinkedHashMap<>();
                map.forEach((key, value) -> testCase.put(String.valueOf(key), value));
                result.add(testCase);
            }
        }
        return result;
    }

    private String compactCaseSummary(List<Map<String, Object>> migrated) {
        List<String> items = new ArrayList<>();
        int index = 0;
        for (Map<String, Object> testCase : migrated) {
            if (index >= 5) {
                items.add("+" + (migrated.size() - index) + " more");
                break;
            }
            index++;
            items.add(stringValueOrDefault(testCase.get("title"), "Untitled")
                    + "(id=" + stringValueOrDefault(testCase.get("id"), "unknown")
                    + ", steps=" + stepCount(testCase.get("steps")) + ")");
        }
        return String.join(", ", items);
    }

    private int stepCount(Object raw) {
        return raw instanceof List<?> list ? list.size() : 0;
    }

    private List<Map<String, Object>> steps(Object raw, List<String> warnings, int caseIndex) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        int order = 0;
        for (Object item : list) {
            order++;
            if (item instanceof Map<?, ?> map) {
                Map<String, Object> step = new LinkedHashMap<>();
                step.put("order", order);
                step.put("action", firstNonBlank(map, "action", "step", "description", "name"));
                step.put("expectedResult", firstNonBlank(map, "expectedResult", "expected", "outcome"));
                result.add(step);
                continue;
            }
            String action = stringValue(item);
            if (action.isBlank()) {
                warnings.add("TC-" + caseIndex + ": empty step " + order + " was skipped.");
                continue;
            }
            result.add(Map.of(
                    "order", order,
                    "action", action,
                    "expectedResult", ""
            ));
        }
        return result;
    }

    private String firstNonBlank(Map<?, ?> map, String... keys) {
        for (String key : keys) {
            String value = stringValue(map.get(key));
            if (!value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    private List<String> stringList(Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .map(this::stringValue)
                .filter(value -> !value.isBlank())
                .toList();
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }

    private String stringValueOrDefault(Object value, String defaultValue) {
        String text = stringValue(value);
        return text.isBlank() ? defaultValue : text;
    }

    private String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
