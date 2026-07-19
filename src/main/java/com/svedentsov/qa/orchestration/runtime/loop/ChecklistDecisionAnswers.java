package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.orchestration.runtime.loop.ConversationHistoryAnswers.*;
import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.*;

/** Checklist answers derived from the current request and history. */
final class ChecklistDecisionAnswers {

    static Optional<AgentRuntimeDecision> checklistAnswer(AgentRuntimeState state, String query) {
        String normalized = query.toLowerCase(Locale.ROOT);
        if (!containsAny(normalized, "чек-лист", "чеклист", "checklist", "check-list")) {
            return Optional.empty();
        }
        if (containsAny(normalized, "разверн", "преврат", "полноценные тест", "подробные тест")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(expandChecklistAnswer(state)));
        }
        boolean asksToCreate = containsAny(normalized,
            "сделай", "создай", "составь", "подготовь", "добавь",
            "create", "make", "prepare", "draft");
        if (!asksToCreate) {
            return Optional.empty();
        }
        return Optional.of(AgentRuntimeDecision.finalAnswer(shortChecklistAnswer(checklistTopic(query))));
    }

    static String shortChecklistAnswer(String topic) {
        String subject = hasText(topic) ? topic : "проверки";
        return "Короткий чек-лист для " + subject + ":\n"
            + "1. Открыть нужный экран и убедиться, что основные данные отображаются без ошибок.\n"
            + "2. Проверить обязательные поля, подсказки и сообщения валидации.\n"
            + "3. Изменить допустимые значения и убедиться, что сохранение проходит успешно.\n"
            + "4. Проверить негативный сценарий: некорректные или пустые данные не сохраняются.\n"
            + "5. Обновить страницу и убедиться, что сохраненные изменения не потерялись.";
    }

    static String expandChecklistAnswer(AgentRuntimeState state) {
        String previous = state == null || state.request() == null || state.request().history() == null
            ? ""
            : lastAssistantMessage(state.request().history()).orElse("");
        if (!hasText(previous) || !previous.toLowerCase(Locale.ROOT).contains("чек")) {
            return "Пришлите сам чек-лист или укажите, какие пункты нужно развернуть, и я превращу их в подробные тест-кейсы.";
        }
        List<String> items = previous.lines()
            .map(String::trim)
            .filter(line -> line.matches("^\\d+[.)].+"))
            .limit(3)
            .toList();
        if (items.isEmpty()) {
            return "Пришлите пункты чек-листа отдельными строками, и я разверну каждый пункт в тест-кейс с предусловиями, шагами и ожидаемым результатом.";
        }
        StringBuilder answer = new StringBuilder("Разворачиваю чек-лист в тест-кейсы:\n");
        int index = 1;
        for (String item : items) {
            String title = item.replaceFirst("^\\d+[.)]\\s*", "");
            answer.append('\n')
                .append(index).append(". ").append(title).append('\n')
                .append("   - Предусловие: пользователь находится в нужном разделе и имеет права на действие.\n")
                .append("   - Шаги: выполнить действие из пункта чек-листа, проверить видимые данные, сохранить или подтвердить результат.\n")
                .append("   - Ожидаемый результат: система ведет себя согласно пункту проверки, ошибки показаны понятно, данные не теряются.\n");
            index++;
        }
        return answer.toString().trim();
    }

    static String checklistTopic(String query) {
        Matcher matcher = Pattern.compile("(?iU)(?:для|по)\\s+([^.!?\\n]{3,120})").matcher(query);
        String value = "";
        while (matcher.find()) {
            value = matcher.group(1);
        }
        value = value == null ? "" : value.trim().replaceAll("[.,;:]+$", "");
        return value.isBlank() ? "" : value;
    }
}
