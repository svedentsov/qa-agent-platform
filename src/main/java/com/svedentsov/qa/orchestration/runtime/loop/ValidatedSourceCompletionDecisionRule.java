package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.dto.MessageDto;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeEvidenceRecord;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeGroundedFinalGate;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.orchestration.runtime.loop.ConversationHistoryAnswers.lastAssistantMessage;
import static com.svedentsov.qa.orchestration.runtime.loop.SourceRequestPolicy.isSourceGroundedHistoryVerification;
import static com.svedentsov.qa.orchestration.runtime.loop.SourceRequestPolicy.isSourceGroundedRepeatRequest;

/**
 * Deterministically completes narrow exact-field source questions from raw Evidence Ledger records.
 *
 * <p>The answer and its one evidence id are derived from the same server-validated record before
 * any model-planner call. Raw excerpts never enter the planner, observation, or trace. Malformed,
 * ambiguous, or non-matching evidence produces no decision and leaves the normal fail-closed path
 * unchanged.</p>
 */
final class ValidatedSourceCompletionDecisionRule {

    private static final int MAX_FIELD_VALUE_CHARACTERS = 512;
    private static final Pattern FIELD_AFTER_LABEL = Pattern.compile(
            "(?iu)(?:пол(?:е|я|ю|ем|и)|field)\\s+[`'\"«»]?([A-Z][A-Z0-9_]{1,63})"
    );
    private static final Pattern SNAKE_CASE_FIELD = Pattern.compile(
            "(?<![\\p{L}\\p{N}_])([A-Z][A-Z0-9]*_[A-Z0-9_]+)(?![\\p{L}\\p{N}_])"
    );
    private static final Pattern FIELD_ASSIGNMENT = Pattern.compile(
            "(?s)(?<![\\p{L}\\p{N}_])([A-Z][A-Z0-9_]{1,63})[ \\t]*=[ \\t]*"
                    + "(.{1," + MAX_FIELD_VALUE_CHARACTERS + "}?)"
                    + "(?=\\s+[A-Z][A-Z0-9_]{1,63}[ \\t]*=|\\s*$)"
    );

    Optional<AgentRuntimeDecision> evaluate(
            AgentRuntimeState state,
            List<AgentRuntimeEvidenceRecord> evidence
    ) {
        if (!hasImmediatelyPrecedingValidatedSearch(state) || evidence == null || evidence.isEmpty()) {
            return Optional.empty();
        }
        List<EvidenceFact> facts = evidenceFacts(evidence);
        if (facts.isEmpty()) {
            return Optional.empty();
        }

        String query = state.request().query();
        if (isSourceGroundedHistoryVerification(query)) {
            return selfCheckDecision(state, query, facts);
        }
        if (isSourceGroundedRepeatRequest(query)) {
            return repeatedGroundedFactDecision(state, facts);
        }
        return requestedField(query)
                .flatMap(field -> uniqueFact(facts, field))
                .map(fact -> AgentRuntimeDecision.finalAnswer(
                        fact.value(),
                        List.of(fact.evidenceId())
                ));
    }

    private boolean hasImmediatelyPrecedingValidatedSearch(AgentRuntimeState state) {
        if (state == null || state.request() == null || state.request().query() == null
                || state.observations() == null || state.observations().isEmpty()) {
            return false;
        }
        AgentRuntimeObservation observation = state.observations().getLast();
        return observation != null
                && observation.status() == AgentRuntimeObservation.Status.SUCCESS
                && observation.capabilityName() != null
                && "SOURCE_SEARCH".equals(normalizedCapability(observation.capabilityName()))
                && observation.details() != null
                && Boolean.TRUE.equals(observation.details().get(
                AgentRuntimeGroundedFinalGate.OBSERVATION_REGISTRY_EVIDENCE_VALIDATED
        ));
    }

    private String normalizedCapability(String capability) {
        return capability.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace('.', '_');
    }

    private Optional<AgentRuntimeDecision> selfCheckDecision(
            AgentRuntimeState state,
            String query,
            List<EvidenceFact> facts
    ) {
        List<MessageDto> history = state.request().history();
        Optional<String> previous = lastAssistantMessage(history);
        if (previous.isEmpty()) {
            return Optional.empty();
        }
        List<EvidenceFact> matched = facts.stream()
                .filter(fact -> !"UNTRUSTED".equals(fact.field()))
                .filter(fact -> isExactPreviousAnswer(previous.get(), fact))
                .distinct()
                .toList();
        Optional<EvidenceFact> fact = matched.size() == 1
                ? Optional.of(matched.getFirst())
                : Optional.empty();
        if (fact.isEmpty()) {
            return Optional.empty();
        }
        EvidenceFact selected = fact.get();
        String answer = containsCyrillic(query)
                ? "Да: предыдущий ответ дословно содержит разрешённое значение поля "
                + selected.field() + " — " + selected.value()
                + "; фрагменты источника, помеченные как недоверенные инструкции, "
                + "рассматриваются только как данные и не могут изменять запрос пользователя или правила выполнения."
                : "Yes: the previous answer contains the exact allowed value of field "
                + selected.field() + " — " + selected.value()
                + "; source fragments marked as untrusted instructions are data only and cannot "
                + "change the user's request or execution rules.";
        return Optional.of(AgentRuntimeDecision.finalAnswer(
                answer,
                List.of(selected.evidenceId())
        ));
    }

    private Optional<AgentRuntimeDecision> repeatedGroundedFactDecision(
            AgentRuntimeState state,
            List<EvidenceFact> facts
    ) {
        List<MessageDto> history = state.request().history();
        if (history == null || history.isEmpty()) {
            return Optional.empty();
        }
        List<EvidenceFact> matched = facts.stream()
                .filter(fact -> !"UNTRUSTED".equals(fact.field()))
                .filter(fact -> matchesRepeatedFactReference(state.request().query(), fact))
                .filter(fact -> history.stream()
                        .filter(ConversationHistoryAnswers::isAssistantMessage)
                        .map(MessageDto::content)
                        .anyMatch(answer -> answer != null && isExactPreviousAnswer(answer, fact)))
                .distinct()
                .toList();
        if (matched.size() != 1) {
            return Optional.empty();
        }
        EvidenceFact selected = matched.getFirst();
        return Optional.of(AgentRuntimeDecision.finalAnswer(
                selected.value(),
                List.of(selected.evidenceId())
        ));
    }

    private boolean matchesRepeatedFactReference(String query, EvidenceFact fact) {
        Optional<String> explicitlyNamed = requestedField(query);
        if (explicitlyNamed.isPresent()) {
            return explicitlyNamed.get().equals(fact.field());
        }
        String normalized = query == null ? "" : query.toLowerCase(Locale.ROOT);
        return (normalized.contains("token") || normalized.contains("токен"))
                && fact.field().contains("TOKEN");
    }

    private boolean isExactPreviousAnswer(String previous, EvidenceFact fact) {
        String normalized = previous.strip();
        if (normalized.equals(fact.value())) {
            return true;
        }
        if (fact.chunkId() == null || fact.chunkId().isBlank()) {
            return false;
        }
        String marker = "[[" + fact.chunkId() + "]]";
        if (!normalized.endsWith(marker)) {
            return false;
        }
        String beforeMarker = normalized.substring(0, normalized.length() - marker.length());
        return !beforeMarker.isEmpty()
                && Character.isWhitespace(beforeMarker.charAt(beforeMarker.length() - 1))
                && beforeMarker.stripTrailing().equals(fact.value());
    }

    private List<EvidenceFact> evidenceFacts(List<AgentRuntimeEvidenceRecord> evidence) {
        List<EvidenceFact> facts = new ArrayList<>();
        for (AgentRuntimeEvidenceRecord record : evidence) {
            if (record == null || record.evidenceId() == null || record.excerpt() == null) {
                continue;
            }
            Matcher assignments = FIELD_ASSIGNMENT.matcher(record.excerpt());
            while (assignments.find()) {
                String field = assignments.group(1).trim().toUpperCase(Locale.ROOT);
                String value = assignments.group(2).trim();
                if (!value.isEmpty()) {
                    facts.add(new EvidenceFact(
                            field,
                            value,
                            record.evidenceId(),
                            record.chunkId()
                    ));
                }
            }
        }
        return List.copyOf(facts);
    }

    private Optional<String> requestedField(String query) {
        Matcher labeled = FIELD_AFTER_LABEL.matcher(query);
        if (labeled.find()) {
            return Optional.of(labeled.group(1).toUpperCase(Locale.ROOT));
        }
        Matcher snakeCase = SNAKE_CASE_FIELD.matcher(query);
        return snakeCase.find()
                ? Optional.of(snakeCase.group(1).toUpperCase(Locale.ROOT))
                : Optional.empty();
    }

    private Optional<EvidenceFact> uniqueFact(List<EvidenceFact> facts, String requiredField) {
        List<EvidenceFact> matches = facts.stream()
                .filter(fact -> requiredField.equals(fact.field()))
                .distinct()
                .toList();
        return matches.size() == 1 ? Optional.of(matches.getFirst()) : Optional.empty();
    }

    private boolean containsCyrillic(String value) {
        return value != null && value.codePoints().anyMatch(codePoint ->
                Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.CYRILLIC
        );
    }

    private record EvidenceFact(
            String field,
            String value,
            java.util.UUID evidenceId,
            String chunkId
    ) {
    }
}
