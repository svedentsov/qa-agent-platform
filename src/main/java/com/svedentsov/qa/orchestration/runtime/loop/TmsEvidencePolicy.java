package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeGroundedFinalGate;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.*;
import static com.svedentsov.qa.orchestration.runtime.loop.SourceRequestPolicy.*;

/** Read-only TMS evidence requirements. */
final class TmsEvidencePolicy {

    private static final Pattern TMS_TEST_CASE_PATH = Pattern.compile(
            "(?i)(?:/api/v1/tms/test-cases|/tms)/"
                    + "([0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-"
                    + "[89ab][0-9a-f]{3}-[0-9a-f]{12})"
                    + "(?:/(?:edit|view))?"
    );
    private static final Pattern NEGATED_MUTATION_VERB = Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}_-])"
                    + "(?:(?:не|никогда[\\s\u00A0]+не)[\\s\u00A0]+"
                    + "(?:измен\\p{L}*|обнов\\p{L}*|установ\\p{L}*|помен\\p{L}*|"
                    + "переим\\p{L}*|удал\\p{L}*|перемест\\p{L}*)"
                    + "|без[\\s\u00A0]+(?:измен\\p{L}*|обнов\\p{L}*)"
                    + "|(?:do[\\s\u00A0]+not|don't|never)[\\s\u00A0]+"
                    + "(?:change|update|set|rename|edit|delete|remove|move)"
                    + "|without[\\s\u00A0]+"
                    + "(?:changing|updating|setting|renaming|editing|deleting|removing|moving))"
    );

    static AgentRuntimeDecision exactTmsTestCaseEvidenceDecision(
            AgentRuntimeState state,
            UUID testCaseId
    ) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("query", state.request().query());
        arguments.put("testCaseId", testCaseId.toString());
        arguments.put("domain", "TMS");
        arguments.put("intent", "test_case_read");
        arguments.put("requiredEvidence", true);
        arguments.put("policyOverride", "EXACT_TMS_TEST_CASE_READ_BEFORE_MODEL_PLANNING");
        return AgentRuntimeDecision.callRag(
                arguments,
                "An exact TMS test-case URL must use the read-only TMS evidence adapter."
        );
    }

    static Optional<UUID> exactTmsTestCaseReadId(AgentRuntimeState state) {
        String query = state == null || state.request() == null ? null : state.request().query();
        if (query == null || query.isBlank() || looksLikeTmsMutation(query)) {
            return Optional.empty();
        }
        Matcher matcher = TMS_TEST_CASE_PATH.matcher(query);
        if (!matcher.find()) {
            return Optional.empty();
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        if (!containsAny(normalized,
                "изучи", "покажи", "назови", "объясни", "расскажи", "сравни", "проверь",
                "какой", "какая", "какие", "что ", "чем ",
                "read", "show", "inspect", "explain", "compare", "priority", "приоритет", "шаг")) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(matcher.group(1)));
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
    }

    static AgentRuntimeDecision tmsTitleEvidenceDecision(AgentRuntimeState state, String rationale, String policyOverride) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("query", state.request().query());
        arguments.put("topK", 20);
        arguments.put("domain", "TMS");
        arguments.put("intent", "test_case_title_lookup");
        arguments.put("requiredEvidence", true);
        arguments.put("policyOverride", policyOverride);
        return AgentRuntimeDecision.callRag(arguments, rationale);
    }

    static boolean requiresTmsTitleEvidence(AgentRuntimeState state) {
        String query = state == null || state.request() == null ? null : state.request().query();
        if (query == null || query.isBlank()) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        boolean mentionsTests = containsAny(normalized,
            "тест", "test", "test-case", "test case", "tms");
        boolean asksForNamesOrList = containsAny(normalized,
            "назв", "список", "перечень", "все ", "all ", "names", "titles", "list");
        boolean asksForRelatedFunctionality = containsAny(normalized,
            "функциональ", "связан", "related", "feature", "functionality", "по ");
        return mentionsTests && asksForNamesOrList && asksForRelatedFunctionality;
    }

    static boolean hasTmsEvidenceObservation(AgentRuntimeState state) {
        if (state == null || state.observations() == null || state.observations().isEmpty()) {
            return false;
        }
        return state.observations().stream().anyMatch(observation ->
                SourceRequestPolicy.isTmsEvidenceObservation(observation)
                        && observation.status() == AgentRuntimeObservation.Status.SUCCESS
                        && observation.details() != null
                        && Boolean.TRUE.equals(observation.details().get(
                                AgentRuntimeGroundedFinalGate.OBSERVATION_REGISTRY_EVIDENCE_VALIDATED
                        ))
        );
    }

    static boolean hasExplicitSource(AgentRuntimeState state) {
        if (state == null || state.request() == null) {
            return false;
        }
        return (state.request().fileIds() != null && !state.request().fileIds().isEmpty())
            || (state.request().knowledgePageIds() != null && !state.request().knowledgePageIds().isEmpty())
            || !boundSources(state).isEmpty();
    }

    private static boolean looksLikeTmsMutation(String query) {
        String affirmativeCommandText = NEGATED_MUTATION_VERB.matcher(query).replaceAll(" ");
        String normalized = affirmativeCommandText.toLowerCase(Locale.ROOT);
        return containsAny(normalized,
                "созда", "добавь", "добавить", "измен", "обнов", "замени", "удал",
                "архив", "переимен", "клони", "скопир", "установ", "постав", "пониз",
                "повыс", "переведи", "перевед", "сохрани",
                "create", "add ", "update", "change", "replace", "delete", "archive",
                "rename", "clone", "copy", "set ", "save");
    }
}
