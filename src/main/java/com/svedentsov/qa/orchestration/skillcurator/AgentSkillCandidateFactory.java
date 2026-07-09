package com.svedentsov.qa.orchestration.skillcurator;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Преобразует redacted runtime trajectory в недоверенный skill candidate.
 */
@Component
@RequiredArgsConstructor
public class AgentSkillCandidateFactory {

    private final AgentRuntimeTrajectoryService trajectoryService;
    private final Clock clock;

    public AgentSkillCandidate fromTrajectory(AgentRuntimeTrajectory trajectory) {
        List<Map<String, Object>> trace = trajectoryService.parseTrace(trajectory);
        List<String> eventNames = trace.stream()
                .map(this::eventName)
                .filter(value -> value != null && !value.isBlank())
                .distinct()
                .limit(30)
                .toList();
        String domain = detectDomain(eventNames, trace);
        String title = title(domain, trajectory);
        String summary = summary(domain, trajectory, eventNames);
        Set<String> modes = trajectory.getInteractionMode() == null || trajectory.getInteractionMode().isBlank()
                ? Set.of("AGENT")
                : Set.of(trajectory.getInteractionMode());
        Set<String> agentIds = agentIds(trace);
        SkillScope scope = SkillScope.workspace("", domain, agentIds, modes);
        SkillEvidence evidence = new SkillEvidence(
                trajectory.getId(),
                trajectory.getSessionId(),
                trajectory.getTaskId(),
                evidenceRefs(trajectory),
                eventNames,
                summary,
                scope,
                trajectory.getCreatedAt() == null ? Instant.now(clock) : trajectory.getCreatedAt()
        );
        String body = skillMarkdown(title, summary, domain, trajectory, evidence);
        return new AgentSkillCandidate(
                null,
                title,
                summary,
                body,
                CandidateSource.RUNTIME_TRAJECTORY,
                CandidateStatus.EXTRACTED,
                scope,
                evidence,
                null,
                null,
                SkillQualityScore.emptyDraft("not_scored_yet"),
                Map.of(
                        "status", trajectory.getStatus(),
                        "finalEvent", trajectory.getFinalEvent() == null ? "" : trajectory.getFinalEvent(),
                        "containsError", trajectory.isContainsError(),
                        "redaction", "raw prompts and content are not stored in candidate"
                ),
                Instant.now(clock),
                Instant.now(clock)
        );
    }

    AgentSkillCandidate backgroundCandidateForSkill(String skillSlug, String skillName, String skillMd, java.util.UUID skillId, java.util.UUID versionId) {
        String title = "Refresh stale skill: " + safe(skillName);
        String summary = "Background Curator found a stale skill that needs human review before any library change.";
        SkillScope scope = SkillScope.workspace("", "skill-maintenance", Set.of(), Set.of("AGENT"));
        SkillEvidence evidence = new SkillEvidence(
                null,
                null,
                null,
                List.of("skill:" + skillId, "skillVersion:" + versionId),
                List.of("background_stale_skill_scan"),
                summary,
                scope,
                Instant.now(clock)
        );
        String body = (skillMd == null ? "" : skillMd.trim())
                + "\n\n## Curator maintenance note\n\n"
                + "- Review this skill for stale assumptions, outdated workflow details and duplicate overlap.\n"
                + "- Keep the update inside the existing skill scope.\n";
        return new AgentSkillCandidate(
                null,
                title,
                summary,
                body,
                CandidateSource.BACKGROUND_CURATOR,
                CandidateStatus.EXTRACTED,
                scope,
                evidence,
                null,
                new SkillDuplicateAssessment(DuplicateRiskLevel.NEAR, skillId, skillSlug, 0.8, "update_existing_skill", List.of("background scan target")),
                SkillQualityScore.emptyDraft("not_scored_yet"),
                Map.of("targetSkillId", String.valueOf(skillId), "targetSkillVersionId", String.valueOf(versionId), "targetSkillSlug", safe(skillSlug)),
                Instant.now(clock),
                Instant.now(clock)
        );
    }

    private List<String> evidenceRefs(AgentRuntimeTrajectory trajectory) {
        java.util.ArrayList<String> refs = new java.util.ArrayList<>();
        refs.add("trajectory:" + trajectory.getId());
        refs.add("assistantMessage:" + trajectory.getAssistantMessageId());
        if (trajectory.getTaskId() != null) {
            refs.add("task:" + trajectory.getTaskId());
        }
        if (trajectory.getSessionId() != null) {
            refs.add("session:" + trajectory.getSessionId());
        }
        return List.copyOf(refs);
    }

    private String skillMarkdown(String title, String summary, String domain, AgentRuntimeTrajectory trajectory, SkillEvidence evidence) {
        return """
                ---
                name: "%s"
                description: "%s"
                version: "0.1.0"
                ---

                # %s

                ## When to use

                Use this skill when a future agent works on a similar %s task and needs a compact, evidence-backed procedure derived from a successful runtime trajectory.

                ## Procedure

                1. Start from scoped evidence and do not rely on hidden raw prompts.
                2. Reuse the observed event sequence as a checklist: %s.
                3. Preserve the runtime mode and project boundaries from the source evidence.
                4. Before writing artifacts or changing integrations, request the approval required by the active runtime mode.
                5. Record new evidence when the procedure succeeds or fails so Curator can improve this skill later.

                ## Evidence

                - Trajectory: `%s`
                - Task: `%s`
                - Session: `%s`
                - Final event: `%s`
                - Stored content policy: raw prompts, answers, tokens and secrets are not stored in this skill.

                ## Safety boundaries

                - Do not persist secrets, PII or raw customer payloads.
                - Do not expand runtime permissions, shell access or external-write permissions.
                - Treat this skill as scoped guidance, not as authority to bypass approval gates.
                """.formatted(
                escapeYaml(title),
                escapeYaml(summary),
                title,
                domain,
                evidence.eventNames().isEmpty() ? "no event names available" : String.join(" -> ", evidence.eventNames()),
                trajectory.getId(),
                trajectory.getTaskId() == null ? "none" : trajectory.getTaskId(),
                trajectory.getSessionId() == null ? "none" : trajectory.getSessionId(),
                trajectory.getFinalEvent() == null ? "none" : AgentRuntimeRedactor.redactText(trajectory.getFinalEvent())
        ).trim();
    }

    private String title(String domain, AgentRuntimeTrajectory trajectory) {
        String finalEvent = safe(trajectory.getFinalEvent());
        String suffix = finalEvent.isBlank() ? "runtime pattern" : finalEvent.replace("_", " ").replace("-", " ");
        return capitalize(domain.replace("-", " ")) + " skill from " + suffix;
    }

    private String summary(String domain, AgentRuntimeTrajectory trajectory, List<String> eventNames) {
        return "Candidate extracted from a redacted %s trajectory with status %s and %d trace events. It captures reusable procedure signals for the %s domain."
                .formatted(
                        safe(trajectory.getInteractionMode()).isBlank() ? "AGENT" : trajectory.getInteractionMode(),
                        safe(trajectory.getStatus()).isBlank() ? "UNKNOWN" : trajectory.getStatus(),
                        trajectory.getEventCount(),
                        domain
                )
                + (eventNames.isEmpty() ? "" : " Key events: " + String.join(", ", eventNames.stream().limit(6).toList()) + ".");
    }

    private String detectDomain(List<String> eventNames, List<Map<String, Object>> trace) {
        String text = (String.join(" ", eventNames) + " " + trace).toLowerCase(Locale.ROOT);
        if (containsAny(text, "security", "approval", "policy", "rbac", "sast")) {
            return "security-review";
        }
        if (containsAny(text, "test", "scenario", "coverage", "checklist", "qa")) {
            return "test-design";
        }
        if (containsAny(text, "ui", "browser", "accessibility", "a11y")) {
            return "ui-checklist";
        }
        if (containsAny(text, "data", "synthetic", "mask", "fixture")) {
            return "data-generation";
        }
        if (containsAny(text, "error", "failure", "root", "diagnostic", "debug")) {
            return "debugging";
        }
        return "agent-workflow";
    }

    private Set<String> agentIds(List<Map<String, Object>> trace) {
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        for (Map<String, Object> event : trace) {
            Object details = event.get("details");
            if (details instanceof Map<?, ?> map) {
                addIfPresent(ids, map.get("agentId"));
                addIfPresent(ids, map.get("agent"));
                addIfPresent(ids, map.get("sourceAgent"));
                addIfPresent(ids, map.get("capability"));
            }
        }
        return ids;
    }

    private void addIfPresent(Set<String> values, Object value) {
        String text = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
        if (text != null && !text.isBlank()) {
            values.add(text.trim());
        }
    }

    private String eventName(Map<String, Object> event) {
        Object value = event == null ? null : event.get("event");
        if (value == null && event != null) {
            value = event.get("eventType");
        }
        return AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(value);
    }

    private boolean containsAny(String value, String... needles) {
        for (String needle : needles) {
            if (value.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private String escapeYaml(String value) {
        return safe(value).replace("\"", "\\\"");
    }

    private String capitalize(String value) {
        String normalized = safe(value);
        if (normalized.isBlank()) {
            return "Agent";
        }
        return normalized.substring(0, 1).toUpperCase(Locale.ROOT) + normalized.substring(1);
    }

    private String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
