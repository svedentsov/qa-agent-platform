package com.svedentsov.qa.agent.autonomy;

import com.svedentsov.qa.agent.AgentCategory;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentLevel;
import com.svedentsov.qa.agent.AgentMetadata;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
@AgentMetadata(
        level = AgentLevel.L4,
        category = AgentCategory.ARCHITECTURE,
        tags = {"self-modification", "patch", "workspace", "approval"},
        requiresApproval = true,
        permissions = {"PROJECT_FILE_WRITE"},
        writeScopes = {"workspace:files"},
        riskLevel = "HIGH"
)
public class SelfModificationAgent implements ToolAgent {

    @Override
    public String getName() {
        return "self-modification";
    }

    @Override
    public String getDescription() {
        return "Validates a proposed code patch and prepares an approval-scoped self-modification plan without applying it.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        Map<String, Object> payload = context.payload();
        return payload.containsKey("diff")
                || payload.containsKey("patch")
                || payload.containsKey("changeRequest")
                || payload.containsKey("targetFiles");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        String diff = firstNonBlank(payload.get("diff"), payload.get("patch"));
        String changeRequest = stringValue(payload.get("changeRequest"));
        List<String> targetFiles = stringList(payload.get("targetFiles"));
        boolean dryRun = isDryRun(payload);

        if (diff.isBlank() && changeRequest.isBlank() && targetFiles.isEmpty()) {
            return Mono.just(AgentResult.failure(getName(), "diff, patch, changeRequest or targetFiles is required."));
        }

        Map<String, Object> plan = new LinkedHashMap<>();
        plan.put("dryRun", dryRun);
        plan.put("approvalRequired", true);
        plan.put("writeAction", "not-executed");
        plan.put("targetFiles", targetFiles);
        plan.put("diffLineCount", lineCount(diff));
        plan.put("changeRequest", changeRequest);
        plan.put("safetyChecks", List.of(
                "review target files",
                "run targeted tests",
                "require approval before workspace mutation",
                "record evidence and rollback notes"
        ));

        if (dryRun) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run: self-modification proposal validated without applying changes.",
                    Map.of("selfModificationPlan", plan, "dryRun", true)
            ));
        }

        return Mono.just(new AgentResult(
                getName(),
                AgentResult.Status.PENDING,
                "Self-modification requires approval before any file changes are applied.",
                Map.of("selfModificationPlan", plan, "approvalRequired", true)
        ));
    }

    private int lineCount(String value) {
        return value.isBlank() ? 0 : value.split("\\R", -1).length;
    }

    private String firstNonBlank(Object... values) {
        for (Object value : values) {
            String text = stringValue(value);
            if (!text.isBlank()) {
                return text;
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

    private String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
