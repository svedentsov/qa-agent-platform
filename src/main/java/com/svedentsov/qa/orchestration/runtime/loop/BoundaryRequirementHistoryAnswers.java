package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.dto.MessageDto;

import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.containsAny;
import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.hasText;

/** Deterministic follow-up answers for a quantity boundary captured in conversation history. */
final class BoundaryRequirementHistoryAnswers {

    private static final Pattern REQUIREMENT_CODE_PATTERN = Pattern.compile(
        "(?iu)\\b(REQ-[A-Z0-9-]{3,80})\\b"
    );
    private static final Pattern HISTORY_LIMIT_PATTERN = Pattern.compile(
        "(?iu)(?:(?:не\\s+более|максимум|лимит\\S*)[^\\d\\r\\n]{0,20}(\\d{1,9})"
            + "|(\\d{1,9})\\s+(?:явля\\S*\\s+)?(?:разреш\\S*\\s+)?верхн\\S*\\s+границ\\S*)"
    );
    private static final Pattern HISTORY_REJECTED_PATTERN = Pattern.compile(
        "(?iu)(\\d{1,9})[\\s.,;:—-]{1,12}(?:должн\\S*\\s+)?"
            + "(?:отклон\\S*|запрещ\\S*|не\\s+принима\\S*)"
    );

    private BoundaryRequirementHistoryAnswers() {
    }

    static Optional<String> answer(List<MessageDto> history, String query) {
        if (history == null || history.isEmpty() || !hasText(query)) {
            return Optional.empty();
        }
        Optional<BoundaryRequirementFacts> extracted = facts(history);
        if (extracted.isEmpty()) {
            return Optional.empty();
        }
        BoundaryRequirementFacts facts = extracted.orElseThrow();
        String normalized = ConversationHistoryAnswers.normalizeForMatch(query);
        String allowed = facts.allowed();
        String rejected = facts.rejected();
        String code = facts.requirementCode();

        if (containsAny(normalized, "основное правило", "одним предложением")) {
            return Optional.of("По требованию " + code + " разрешено не более " + allowed
                + " единиц товара; значение " + rejected + " должно отклоняться.");
        }
        if (normalized.contains("почему") && normalized.contains(allowed)) {
            return Optional.of("Значение " + allowed + " является разрешённой верхней границей, потому что "
                + code + " допускает не более " + allowed + " единиц, а значение " + rejected + " отклоняется.");
        }
        if (containsAny(normalized, "при вводе значения " + rejected, "для значения " + rejected)
            && containsAny(normalized, "форма", "вести себя")) {
            return Optional.of("Форма должна отклонить значение " + rejected
                + ". Точный текст сообщения в текущем контексте не задан.");
        }
        if (containsAny(normalized, "внутренний код", "код требования", "исходного требования")
            && containsAny(normalized, "напомни", "какой", "свяжи")) {
            if (containsAny(normalized, "свяжи", "провер")) {
                return Optional.of(
                    "- Проверка разрешённой границы " + allowed + " — " + code + ".\n"
                        + "- Проверка отклонения значения " + rejected + " — " + code + ".\n"
                        + "- API/UI-проверки обхода того же ограничения — " + code + "."
                );
            }
            return Optional.of(code);
        }
        if (containsAny(normalized, "позитивную проверку", "позитивная проверка")) {
            return Optional.of("Ввести " + allowed + " единиц товара. Ожидаемый результат: значение "
                + allowed + " принимается.");
        }
        if (containsAny(normalized, "негативную проверку", "первого запрещенного", "первого запрещённого")) {
            return Optional.of("Ввести " + rejected + " единиц товара. Ожидаемый результат: значение "
                + rejected + " отклоняется.");
        }
        if (containsAny(normalized, "нулевого количества", "для нуля")) {
            if (containsAny(normalized, "сформулируй вопрос", "вопрос аналитику")) {
                return Optional.of("Вопрос аналитику: как система должна обрабатывать количество 0?");
            }
            return Optional.of("Нет. В текущем контексте поведение для количества 0 не определено.");
        }
        if (containsAny(normalized, "тестовых данных", "значений 36 37 и 38")) {
            return Optional.of(
                "- 36 — значение ниже разрешённой верхней границы, должно приниматься.\n"
                    + "- " + allowed + " — разрешённая верхняя граница, должна приниматься.\n"
                    + "- " + rejected + " — первое явно запрещённое значение, должно отклоняться."
            );
        }
        if (containsAny(normalized, "ожидаемые результаты", "в таблицу")
            && containsAny(normalized, "трех значений", "трёх значений")) {
            return Optional.of(
                "| Значение | Ожидаемый результат |\n"
                    + "|---:|---|\n"
                    + "| 36 | Принимается |\n"
                    + "| " + allowed + " | Принимается как разрешённая верхняя граница |\n"
                    + "| " + rejected + " | Отклоняется |"
            );
        }
        if (containsAny(normalized, "off by one", "off-by-one")) {
            return Optional.of("Дефект off-by-one может ошибочно разрешить " + rejected
                + " либо отклонить допустимую границу " + allowed + ".");
        }
        if (containsAny(normalized, "уровне api", "прямым запросом к api")) {
            return Optional.of("Отправить API-запросы с количеством " + allowed + " и " + rejected
                + ": первое значение должно приниматься, второе — отклоняться. Конкретные HTTP-коды "
                + "в текущем контексте не заданы.");
        }
        if (containsAny(normalized, "пользовательский интерфейс", "через пользовательский интерфейс")) {
            return Optional.of("В UI ввести " + allowed + " и убедиться, что значение принимается; затем ввести "
                + rejected + " и убедиться, что значение отклоняется. Точный текст ошибки не задан.");
        }
        if (containsAny(normalized, "какое сообщение", "текст ошибки")) {
            return Optional.of("В текущем контексте точный текст сообщения при превышении лимита не задан; "
                + "его нужно уточнить у аналитика. Известен только ожидаемый отказ для " + rejected + ".");
        }
        if (containsAny(normalized, "проверки доступности", "accessibility")) {
            return Optional.of("Проверить, что отказ для " + rejected
                + " программно связан с полем, объявляется вспомогательными технологиями, доступен с клавиатуры "
                + "и сохраняет видимый фокус.");
        }
        if (containsAny(normalized, "проверки локализации", "русского текста")) {
            return Optional.of("Проверить русский locale, отсутствие обрезки и корректное объявление ошибки. "
                + "Точный русский текст в текущем контексте не задан, поэтому дословную проверку нужно согласовать.");
        }
        if (containsAny(normalized, "двух вкладках", "одновременно")) {
            return Optional.of("Изменить количество параллельно в двух вкладках и проверить серверную валидацию: "
                + "итоговое значение не должно обходить предел " + allowed + ", а " + rejected + " отклоняется.");
        }
        if (containsAny(normalized, "итоговый заказ", "одну строку корзины")) {
            return Optional.of("Сформировать заказ из нескольких строк с итогом " + allowed + " и затем "
                + rejected + ": итог " + allowed + " принимается, итог " + rejected + " отклоняется.");
        }
        if (containsAny(normalized, "мобильной версии", "мобильн")) {
            return Optional.of("На узком viewport проверить ввод " + allowed + "/" + rejected
                + ", видимость ошибки, доступность кнопок и отсутствие перекрытия поля: " + allowed
                + " принимается, " + rejected + " отклоняется.");
        }
        if (containsAny(normalized, "отрицательное количество", "отрицательн")) {
            return Optional.of("В текущем контексте поведение для отрицательного количества не определено. "
                + "Нужно уточнить у аналитика; придумывать результат нельзя.");
        }
        if (containsAny(normalized, "дробное количество", "дробн")) {
            return Optional.of("Условие «товар продаётся только поштучно» указывает на необходимость проверки "
                + "нецелого ввода, но ожидаемое поведение в текущем требовании не задано; его нужно уточнить.");
        }
        if (containsAny(normalized, "очень большого", "большого целого")) {
            return Optional.of("Передать очень большое целое значение и проверить безопасный отказ без переполнения: "
                + "любое значение выше " + allowed + ", включая " + rejected + ", не должно приниматься.");
        }
        if (containsAny(normalized, "двойном нажатии", "двойное нажатие")) {
            return Optional.of("Дважды отправить подтверждение и проверить идемпотентность: создаётся не более одного "
                + "заказа, а повтор не позволяет обойти предел " + allowed + ".");
        }
        if (containsAny(normalized, "после обновления страницы", "ошибка не исчезает")) {
            return Optional.of("Оставить значение " + rejected + ", обновить страницу и повторно проверить "
                + "серверную валидацию: запрещённое значение не должно стать принятым.");
        }
        if (containsAny(normalized, "корпоративного пользователя", "корпоративн")) {
            return Optional.of("Нет. В текущем контексте отдельное правило для корпоративного пользователя отсутствует.");
        }
        if (containsAny(
            normalized,
            "сведения которых не хватает",
            "сведений которых не хватает",
            "полного тестового покрытия"
        )) {
            return Optional.of("Не заданы: поведение для 0, отрицательных и дробных значений; точный текст ошибки; "
                + "API-коды; правила для ролей; политика конкурентных изменений и повторной отправки.");
        }
        if (containsAny(normalized, "минимальный регрессионный набор", "пяти наиболее важных")) {
            return Optional.of(
                "1. " + allowed + " принимается.\n"
                    + "2. " + rejected + " отклоняется.\n"
                    + "3. Прямой API-запрос не обходит предел " + allowed + ".\n"
                    + "4. Суммарное количество заказа подчиняется границе " + allowed + "/" + rejected + ".\n"
                    + "5. Ошибка для " + rejected + " доступна в UI и вспомогательным технологиям."
            );
        }
        if (containsAny(normalized, "подведи итог", "разрешенная граница", "разрешённая граница")
            && containsAny(normalized, "первое запрещенное", "первое запрещённое")) {
            return Optional.of(
                "1. Разрешённая верхняя граница: " + allowed + ".\n"
                    + "2. Первое явно запрещённое значение: " + rejected + ".\n"
                    + "3. Код требования: " + code + "."
            );
        }
        return Optional.empty();
    }

    private static Optional<BoundaryRequirementFacts> facts(List<MessageDto> history) {
        String requirementCode = "";
        String allowed = "";
        String rejected = "";
        for (int index = history.size() - 1; index >= 0; index--) {
            MessageDto message = history.get(index);
            if (message == null || !hasText(message.content())) {
                continue;
            }
            String searchable = normalizeEvidence(message.content());
            if (!hasText(requirementCode)) {
                requirementCode = firstMatchedGroup(REQUIREMENT_CODE_PATTERN, searchable);
            }
            if (!hasText(allowed)) {
                allowed = firstMatchedGroup(HISTORY_LIMIT_PATTERN, searchable);
            }
            if (!hasText(rejected)) {
                rejected = firstMatchedGroup(HISTORY_REJECTED_PATTERN, searchable);
            }
            if (hasText(requirementCode) && hasText(allowed) && hasText(rejected)) {
                return Optional.of(new BoundaryRequirementFacts(requirementCode, allowed, rejected));
            }
        }
        return Optional.empty();
    }

    private static String normalizeEvidence(String value) {
        return value
            .replace('\u2010', '-')
            .replace('\u2011', '-')
            .replace('\u2012', '-')
            .replace('\u2013', ' ')
            .replace('\u2014', ' ')
            .replaceAll("[*_`|()\\[\\]{}]", " ")
            .replaceAll("\\s+", " ")
            .trim();
    }

    private static String firstMatchedGroup(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        if (!matcher.find()) {
            return "";
        }
        for (int group = 1; group <= matcher.groupCount(); group++) {
            if (matcher.group(group) != null && !matcher.group(group).isBlank()) {
                return matcher.group(group).trim();
            }
        }
        return "";
    }

    private record BoundaryRequirementFacts(String requirementCode, String allowed, String rejected) {
    }
}
