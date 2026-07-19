package com.svedentsov.qa.orchestration.runtime.planning;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Recoverable planner error that becomes a planner-visible observation for the next repair step.
 */
public class AgentRuntimePlannerRepairException extends RuntimeException {

    private final AgentRuntimeObservation observation;

    public AgentRuntimePlannerRepairException(String summary, Map<String, Object> details) {
        super(summary);
        this.observation = new AgentRuntimeObservation(
                "RUNTIME_PLANNER_REPAIR",
                AgentRuntimeObservation.Status.FAILURE,
                summary,
                safeDetails(details),
                "tool",
                "RUNTIME_PLANNER_REPAIR",
                repairMessage(summary, details)
        );
    }

    public AgentRuntimeObservation observation() {
        return observation;
    }

    private static Map<String, Object> safeDetails(Map<String, Object> raw) {
        Map<String, Object> details = new LinkedHashMap<>(AgentRuntimeImmutableMaps.copyNonNullValues(raw));
        details.put("repairable", true);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static String repairMessage(String summary, Map<String, Object> details) {
        StringBuilder message = new StringBuilder();
        message.append("Previous planner output is invalid and must be repaired. ");
        message.append("Return exactly one fresh valid planner JSON object for the user request. ");
        message.append("Do not quote this repair message. ");
        message.append("If the user request is a question, explanation, summary, or one-sentence answer request, repair with FINAL_ANSWER unless the query explicitly asks to run a listed capability or needs external evidence. ");
        message.append(summary == null || summary.isBlank() ? "Return a valid agent runtime decision." : summary);
        if (details != null && "TARGET_IN_TYPE_FIELD".equals(details.get("repairCode"))) {
            message.append(" The previous type value looks like a capability, agent, or pipeline name. ");
            message.append("Never put capability, agent, or pipeline names in type; use an allowed type value and put that name in target only when the selected type needs a target.");
        }
        if (details != null && "FINAL_ANSWER_OFF_QUERY".equals(details.get("repairCode"))) {
            message.append(" The previous FINAL_ANSWER did not answer the current user query. ");
            message.append("Rewrite FINAL_ANSWER for exactly the current query, put the user-facing text in arguments.answer, preserve the requested language and brevity, and ignore prior tasks, examples, memory snippets, and this repair text.");
            if (details.get("querySubject") != null) {
                message.append(" The answer must address these query terms: ").append(details.get("querySubject")).append(".");
            }
        }
        if (details != null && "FINAL_ANSWER_MISSING_CONTEXT_EVIDENCE".equals(details.get("repairCode"))) {
            message.append(" The current query asks for content or details of a referenced source, but no source evidence has been observed yet. ");
            message.append("Do not repair with FINAL_ANSWER. When agentRuntimeBoundSources contains SourceHandles, use SOURCE_LIST, SOURCE_RESOLVE, then SOURCE_SEARCH or SOURCE_READ with exact source/version/hash coordinates. Use CALL_RAG only for legacy/project/URL/TMS context that has no accepted SourceHandle.");
            if (details.get("contextReferenceTypes") != null) {
                message.append(" Available context reference types: ").append(details.get("contextReferenceTypes")).append(".");
            }
        }
        if (details != null && details.get("allowedTargets") != null) {
            message.append(" Allowed targets: ").append(details.get("allowedTargets"));
        }
        if (details != null && details.get("allowedTypes") != null) {
            message.append(" Allowed types: ").append(details.get("allowedTypes"));
        }
        return message.toString();
    }
}
