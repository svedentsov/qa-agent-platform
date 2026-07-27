package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.orchestration.security.WorkflowSecurityContext;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeContextKeys;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRequestPayloadDefaults;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Строит серверный контекст вызова возможности. Пользовательские аргументы добавляются только
 * после удаления зарезервированных полей безопасности; отраслевые значения по умолчанию
 * вычисляются здесь, а не в общем движке выполнения.
 */
final class AgentRuntimeExecutionContextFactory {

    private static final String UUID_REGEX =
            "[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}";
    private static final Pattern UUID_PATTERN = Pattern.compile(UUID_REGEX, Pattern.CASE_INSENSITIVE);
    private static final Pattern TEST_CASE_URL_ID = Pattern.compile(
            "(?i)(?:/api/v1/tms/test-cases|/tms)/(" + UUID_REGEX + ")(?:/(?:edit|view))?"
    );
    private static final Pattern TEST_CASE_TEXT_ID = Pattern.compile(
            "(?iU)(?:test\\s*[- ]?case|testcase|tms\\s+case|tc|тест[\\s\\-‑]*кейс\\S*|тест\\S*)"
                    + "[\\s\u00A0]*(?:#|id|№|номер)?[\\s\u00A0]*(" + UUID_REGEX + ")"
    );
    private static final Pattern PROJECT_TEXT_ID = Pattern.compile(
            "(?iU)(?:project(?:\\s+id)?|projectId|проект\\S*)"
                    + "[\\s\u00A0]*(?:#|id|№|:|=)?[\\s\u00A0]*(" + UUID_REGEX + ")"
    );
    private static final Pattern ARCHITECTURE_PRINCIPLES = Pattern.compile(
            "(?is)(?:architecturePrinciples|architecture\\s+principles)\\s*[:=]\\s*"
                    + "(?:\"([^\"]+)\"|'([^']+)'|([^\\r\\n]+?)(?=\\s*(?:;\\s*(?:changedFiles|newRef)|$)))"
    );
    private static final Pattern CHANGED_FILES = Pattern.compile(
            "(?is)(?:changedFiles|changed\\s+files)\\s*[:=]\\s*\\[(.*?)]"
    );
    private static final Pattern CHANGED_FILE_ITEM = Pattern.compile(
            "\"([^\"]+)\"|'([^']+)'|([^,\\]\\s][^,\\]]*)"
    );
    private static final Pattern NEW_REF = Pattern.compile(
            "(?is)(?:newRef|new\\s+ref|ref)\\s*[:=]\\s*(?:\"([^\"]+)\"|'([^']+)'|([^;\\s]+))"
    );
    private static final Pattern JURISDICTION = Pattern.compile(
            "(?is)(?:jurisdiction|legal\\s+jurisdiction)\\s*[:=]\\s*"
                    + "(?:\"([^\"]+)\"|'([^']+)'|([^\\r\\n;]+))"
    );

    AgentContext create(AgentContext context, AgentRuntimeDecision decision, UUID taskId) {
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        AgentRuntimeCorrelationIds correlationIds = AgentRuntimeCorrelationIds.from(context);
        Map<String, Object> payload = new LinkedHashMap<>(context == null ? Map.of() : context.payload());
        payload.put(AgentRuntimeContextKeys.AGENT_RUNTIME_DECISION,
                AgentRuntimeDecisionContextDetails.from(decision).toMap());
        payload.put(AgentRuntimeContextKeys.RUNTIME_ARGUMENTS, arguments.values());
        UUID authoritativeTaskId = correlationIds == null ? taskId : correlationIds.taskId();
        if (authoritativeTaskId != null) {
            payload.put(AgentRuntimeContextKeys.TASK_ID, authoritativeTaskId);
        }
        WorkflowSecurityContext.withoutReserved(arguments.values()).forEach(payload::putIfAbsent);
        AgentRuntimeRequestPayloadDefaults.applyTypedRequestDefaults(payload, decision);
        applyTmsDefaults(payload, decision);
        applyArchitectureDefaults(payload, decision);
        applyPerformanceDefaults(payload, decision);
        applyLegalDefaults(payload, decision);
        applySprintDefaults(payload, decision);
        if (context == null) {
            return new AgentContext(null, null, payload);
        }
        UUID sessionId = correlationIds == null ? context.sessionId() : correlationIds.sessionId();
        return new AgentContext(sessionId, context.traceId(), payload);
    }

    private void applyTmsDefaults(Map<String, Object> payload, AgentRuntimeDecision decision) {
        String target = target(decision);
        if (!isTmsTestCaseAgent(target)) return;
        if (!hasText(payload.get("projectId"))) {
            firstProjectId(payload).ifPresent(value -> payload.put("projectId", value));
        }
        if (!hasText(payload.get("testCaseId")) && !isProjectScopedCreationAgent(target)) {
            firstTestCaseId(payload).ifPresent(value -> payload.put("testCaseId", value));
        }
    }

    private void applyArchitectureDefaults(Map<String, Object> payload, AgentRuntimeDecision decision) {
        if (!"arch-consistency-mapper".equalsIgnoreCase(target(decision))) return;
        if (!hasText(payload.get("architecturePrinciples"))) {
            firstMatch(ARCHITECTURE_PRINCIPLES, textCandidates(payload))
                    .ifPresent(value -> payload.put("architecturePrinciples", value));
        }
        applyChangedFilesAndRef(payload);
    }

    private void applyPerformanceDefaults(Map<String, Object> payload, AgentRuntimeDecision decision) {
        if ("performance-predictor".equalsIgnoreCase(target(decision))) {
            applyChangedFilesAndRef(payload);
        }
    }

    private void applyLegalDefaults(Map<String, Object> payload, AgentRuntimeDecision decision) {
        if (!"geo-legal-navigator".equalsIgnoreCase(target(decision))) return;
        if (!hasText(payload.get("jurisdiction"))) {
            firstMatch(JURISDICTION, textCandidates(payload))
                    .ifPresent(value -> payload.put("jurisdiction", value));
        }
        applyChangedFilesAndRef(payload);
    }

    private void applyChangedFilesAndRef(Map<String, Object> payload) {
        List<String> explicitFiles = stringList(payload.get("changedFiles"));
        if (!explicitFiles.isEmpty()) {
            payload.put("changedFiles", explicitFiles);
        } else {
            firstChangedFiles(payload).ifPresent(value -> payload.put("changedFiles", value));
        }
        if (!hasText(payload.get("newRef"))) {
            firstNewRef(payload).ifPresent(value -> payload.put("newRef", value));
        }
    }

    private void applySprintDefaults(Map<String, Object> payload, AgentRuntimeDecision decision) {
        if (!"sprint-planner".equalsIgnoreCase(target(decision))
                || payload.containsKey("bugPatternReport")) return;
        Map<String, Object> report = new LinkedHashMap<>();
        if (hasText(payload.get("summary"))) report.put("summary", String.valueOf(payload.get("summary")).trim());
        if (payload.get("clusters") instanceof List<?> clusters && !clusters.isEmpty()) {
            report.put("clusters", clusters);
        }
        if (payload.get("recommendedFocus") instanceof List<?> focus && !focus.isEmpty()) {
            report.put("recommendedFocus", focus);
        }
        if (!report.isEmpty()) payload.put("bugPatternReport", report);
    }

    private Optional<List<String>> firstChangedFiles(Map<String, Object> payload) {
        for (String text : textCandidates(payload)) {
            Matcher matcher = CHANGED_FILES.matcher(text);
            if (matcher.find()) {
                List<String> files = fileList(matcher.group(1));
                if (!files.isEmpty()) return Optional.of(files);
            }
        }
        return Optional.empty();
    }

    private Optional<String> firstNewRef(Map<String, Object> payload) {
        if (hasText(payload.get("ref"))) return Optional.of(String.valueOf(payload.get("ref")).trim());
        return firstMatch(NEW_REF, textCandidates(payload));
    }

    private Optional<String> firstTestCaseId(Map<String, Object> payload) {
        Optional<String> direct = uuid(payload.get("testCaseId")).or(() -> uuid(payload.get("tmsTestCaseId")));
        if (direct.isPresent()) return direct;
        List<String> candidates = textCandidates(payload);
        Optional<String> value = firstUuidMatch(TEST_CASE_URL_ID, candidates)
                .or(() -> firstUuidMatch(TEST_CASE_TEXT_ID, candidates));
        return value.isPresent() ? value : firstOnlyUuid(candidates);
    }

    private Optional<String> firstProjectId(Map<String, Object> payload) {
        Optional<String> direct = uuid(payload.get("projectId")).or(() -> uuid(payload.get("tmsProjectId")));
        return direct.isPresent() ? direct : firstUuidMatch(PROJECT_TEXT_ID, textCandidates(payload));
    }

    private Optional<String> firstMatch(Pattern pattern, List<String> candidates) {
        for (String text : candidates) {
            Matcher matcher = pattern.matcher(text);
            if (matcher.find()) {
                String value = firstGroup(matcher);
                if (hasText(value)) return Optional.of(value.trim());
            }
        }
        return Optional.empty();
    }

    private Optional<String> firstUuidMatch(Pattern pattern, List<String> candidates) {
        for (String text : candidates) {
            Matcher matcher = pattern.matcher(text);
            if (matcher.find()) {
                Optional<String> value = uuid(matcher.group(1));
                if (value.isPresent()) return value;
            }
        }
        return Optional.empty();
    }

    private Optional<String> firstOnlyUuid(List<String> candidates) {
        for (String text : candidates) {
            Matcher matcher = UUID_PATTERN.matcher(text);
            String found = null;
            int count = 0;
            while (matcher.find()) {
                found = matcher.group();
                count++;
            }
            if (count == 1) return uuid(found);
        }
        return Optional.empty();
    }

    private List<String> textCandidates(Map<String, Object> payload) {
        List<String> candidates = new ArrayList<>();
        addText(candidates, payload.get("query"));
        addText(candidates, payload.get("task"));
        addText(candidates, payload.get("userQuery"));
        addText(candidates, payload.get("question"));
        addNested(candidates, payload.get(AgentRuntimeContextKeys.RUNTIME_ARGUMENTS));
        addNested(candidates, payload.get("context"));
        return candidates;
    }

    private void addNested(List<String> candidates, Object value) {
        if (!(value instanceof Map<?, ?> map)) return;
        addText(candidates, map.get("query"));
        addText(candidates, map.get("task"));
        addText(candidates, map.get("userQuery"));
        addText(candidates, map.get("question"));
        addText(candidates, map.get("subtask"));
    }

    private void addText(List<String> candidates, Object value) {
        if (!hasText(value)) return;
        String text = String.valueOf(value).trim();
        if (!candidates.contains(text)) candidates.add(text);
    }

    private List<String> stringList(Object value) {
        if (value instanceof List<?> list) {
            return list.stream().filter(this::hasText).map(String::valueOf).map(String::trim).toList();
        }
        if (!hasText(value)) return List.of();
        String text = String.valueOf(value).trim();
        return text.startsWith("[") && text.endsWith("]")
                ? fileList(text.substring(1, text.length() - 1))
                : List.of(text);
    }

    private List<String> fileList(String text) {
        if (!hasText(text)) return List.of();
        List<String> files = new ArrayList<>();
        Matcher matcher = CHANGED_FILE_ITEM.matcher(text);
        while (matcher.find()) {
            String value = firstGroup(matcher);
            if (hasText(value) && !files.contains(value.trim())) files.add(value.trim());
        }
        return files;
    }

    private String firstGroup(Matcher matcher) {
        for (int group = 1; group <= matcher.groupCount(); group++) {
            if (hasText(matcher.group(group))) return matcher.group(group);
        }
        return null;
    }

    private Optional<String> uuid(Object value) {
        if (value instanceof UUID id) return Optional.of(id.toString());
        if (!hasText(value)) return Optional.empty();
        String text = String.valueOf(value).trim();
        if (!UUID_PATTERN.matcher(text).matches()) return Optional.empty();
        try {
            return Optional.of(UUID.fromString(text).toString());
        } catch (IllegalArgumentException ignored) {
            return Optional.empty();
        }
    }

    private String target(AgentRuntimeDecision decision) {
        return decision == null || decision.target() == null ? "" : decision.target().trim();
    }

    private boolean isTmsTestCaseAgent(String target) {
        String normalized = target.toLowerCase();
        return normalized.contains("test-case") || normalized.equals("tms-chat");
    }

    private boolean isProjectScopedCreationAgent(String target) {
        String normalized = target.toLowerCase();
        return normalized.contains("test-case-draft-generator")
                || normalized.contains("enhanced-test-case-generation")
                || normalized.equals("test-case-generator");
    }

    private boolean hasText(Object value) {
        return value != null && !String.valueOf(value).isBlank();
    }
}
