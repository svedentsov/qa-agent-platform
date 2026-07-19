package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.*;
import java.util.regex.Matcher;

import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleConstants.*;
import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.*;

/** Ambiguous short TMS identifier handling. */
final class ShortTmsIdClarification {

    static Optional<AgentRuntimeDecision> shortTmsIdClarification(AgentRuntimeState state, String query) {
        if (hasTestCaseContext(state)) {
            return Optional.empty();
        }
        Matcher matcher = SHORT_TMS_TEST_CASE_ID.matcher(query);
        List<String> ids = matcher.results()
            .map(result -> result.group().toUpperCase(Locale.ROOT))
            .distinct()
            .toList();
        if (ids.isEmpty()) {
            return Optional.empty();
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        if (!containsAny(normalized, "test", "тест", "tc-")) {
            return Optional.empty();
        }
        String joinedIds = String.join(", ", ids);
        String answer = "Я вижу короткий номер " + joinedIds
            + ", но для безопасной работы с тест-кейсом агентскому режиму нужен внутренний UUID, ссылка на карточку "
            + "или выбранный тест-кейс в контексте. Пришлите ссылку/UUID либо сначала попросите найти нужный тест-кейс "
            + "по названию или описанию.";
        return Optional.of(AgentRuntimeDecision.finalAnswer(answer));
    }

    static boolean hasTestCaseContext(AgentRuntimeState state) {
        if (state == null || state.context() == null || state.context().payload() == null) {
            return false;
        }
        Map<String, Object> payload = state.context().payload();
        return payload.containsKey("testCases")
            || payload.containsKey("testCase")
            || payload.containsKey("selectedTestCase")
            || payload.containsKey("testCaseId");
    }
}
