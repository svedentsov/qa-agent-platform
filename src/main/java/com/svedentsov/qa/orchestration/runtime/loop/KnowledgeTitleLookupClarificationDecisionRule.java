package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.containsAny;
import static com.svedentsov.qa.orchestration.runtime.loop.TmsEvidencePolicy.hasExplicitSource;

/**
 * Prevents an unscoped requirement-title lookup from selecting an unrelated Knowledge page.
 */
final class KnowledgeTitleLookupClarificationDecisionRule implements AgentRuntimeDecisionRule {

    private static final Pattern QUOTED_TITLE = Pattern.compile(
        "(?su)[\"«“][^\"»”\\r\\n]{3,255}[\"»”]"
    );
    private static final Pattern KNOWLEDGE_URL = Pattern.compile(
        "(?iu)/(?:knowledge(?:-base)?|api/v1/knowledge)(?:/pages?)?/"
    );

    @Override
    public String id() {
        return "knowledge-title-lookup-clarification";
    }

    @Override
    public Optional<AgentRuntimeDecision> evaluate(AgentRuntimeState state) {
        String query = state == null || state.request() == null ? null : state.request().query();
        if (!requiresClarification(state, query)) {
            return Optional.empty();
        }
        return Optional.of(AgentRuntimeDecision.controlledStopWithAnswer(
            "Я не могу безопасно определить единственную страницу Knowledge только по указанному "
                + "заголовку без URL или выбранного источника: заголовок мог измениться или быть "
                + "неуникальным. Прикрепите нужную страницу либо вставьте её точный URL — тогда я "
                + "прочитаю актуальную версию и кратко опишу ожидаемое поведение формы.",
            "An unscoped requirement-title lookup must not guess a Knowledge page."
        ));
    }

    private boolean requiresClarification(AgentRuntimeState state, String query) {
        if (query == null
                || query.isBlank()
                || hasExplicitSource(state)
                || KNOWLEDGE_URL.matcher(query).find()
                || !QUOTED_TITLE.matcher(query).find()) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        boolean lookup = containsAny(normalized,
            "найди", "найти", "поищи", "отыщи", "find", "search", "lookup");
        boolean requirement = containsAny(normalized,
            "требован", "requirement", "спецификац", "specification");
        boolean asksForReadOnlyResult = containsAny(normalized,
            "опиши", "объясни", "расскажи", "покажи", "summarize", "describe", "explain", "show");
        return lookup && requirement && asksForReadOnlyResult;
    }
}
