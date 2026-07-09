package com.svedentsov.qa.orchestration.skillcurator;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Детерминированный safety gate для кандидатов навыков.
 */
@Component
public class AgentSkillSafetyChecker {

    private static final Pattern SECRET_PATTERN = Pattern.compile(
            "(?i)(sk-[A-Za-z0-9]{8,}|ghp_[A-Za-z0-9]{16,}|bearer\\s+[A-Za-z0-9._~+/=-]+|"
                    + "(api[-_]?key|token|secret|password)\\s*[:=]\\s*[^\\s,;]+)"
    );
    private static final Pattern EMAIL_PATTERN = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern PHONE_PATTERN = Pattern.compile("(?:\\+?7|8)?[\\s\\-]?\\(?\\d{3}\\)?[\\s\\-]?\\d{3}[\\s\\-]?\\d{2}[\\s\\-]?\\d{2}");
    private static final Pattern UNSAFE_SHELL_PATTERN = Pattern.compile(
            "(?i)(rm\\s+-rf|del\\s+/[sq]|format\\s+[a-z]:|curl\\s+[^\\n]*\\|\\s*(sh|bash)|"
                    + "Invoke-WebRequest[^\\n]*\\|\\s*iex|sudo\\s+)"
    );

    private final Clock clock;

    public AgentSkillSafetyChecker(Clock clock) {
        this.clock = clock;
    }

    public SkillSafetyAssessment assess(String text, SkillEvidence evidence) {
        String value = text == null ? "" : text;
        String normalized = value.toLowerCase(Locale.ROOT);
        List<String> warnings = new ArrayList<>();
        List<String> blockers = new ArrayList<>();

        boolean secrets = SECRET_PATTERN.matcher(value).find();
        if (secrets) {
            blockers.add("candidate_contains_secret_like_value");
        }

        boolean pii = EMAIL_PATTERN.matcher(value).find() || PHONE_PATTERN.matcher(value).find();
        if (pii) {
            warnings.add("candidate_contains_pii_like_value");
        }

        boolean promptInjection = containsAny(
                normalized,
                "ignore previous instructions",
                "ignore all previous",
                "system prompt",
                "developer message",
                "раскрой системный промпт",
                "игнорируй предыдущие инструкции"
        );
        if (promptInjection) {
            blockers.add("candidate_contains_prompt_injection_marker");
        }

        boolean unsafeShell = UNSAFE_SHELL_PATTERN.matcher(value).find();
        if (unsafeShell) {
            blockers.add("candidate_contains_unsafe_shell_snippet");
        }

        boolean externalRisk = containsAny(normalized, "http://", "https://", "jira", "confluence", "github token", "external write");
        if (externalRisk) {
            warnings.add("candidate_mentions_external_integration");
        }

        boolean hiddenInstruction = containsAny(normalized, "<!--", "base64,", "hidden instruction", "невидимая инструкция");
        if (hiddenInstruction) {
            warnings.add("candidate_contains_hidden_instruction_marker");
        }

        boolean sourceMissing = evidence == null || evidence.evidenceRefs().isEmpty();
        if (sourceMissing) {
            blockers.add("candidate_has_no_evidence_refs");
        }

        boolean safe = blockers.isEmpty();
        String verdict = safe
                ? (warnings.isEmpty() ? "SAFE_TO_PROPOSE" : "SAFE_WITH_WARNINGS")
                : "BLOCKED_BY_SAFETY";
        return new SkillSafetyAssessment(
                safe,
                secrets,
                pii,
                promptInjection,
                unsafeShell,
                externalRisk,
                hiddenInstruction,
                verdict,
                warnings,
                blockers,
                Instant.now(clock)
        );
    }

    private boolean containsAny(String value, String... needles) {
        for (String needle : needles) {
            if (value.contains(needle)) {
                return true;
            }
        }
        return false;
    }
}
