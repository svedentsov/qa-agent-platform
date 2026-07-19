package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.*;
import java.util.regex.Matcher;

import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleConstants.*;
import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.*;

/** TMS analysis, documentation and impact clarifications. */
final class TmsAnalysisClarifications {

    static Optional<AgentRuntimeDecision> documentationImportExportClarification(String normalized) {
        if (containsAny(normalized, "скриншот", "screenshot", "изображен", "image", "макет")
            && containsAny(normalized, "тест-кейс", "test-case", "test case", "ui")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для создания UI тест-кейсов по макету нужен сам скриншот или изображение, а также проект/projectId, если результат нужно сохранить в TMS. "
                    + "Прикрепите файл с формой или пришлите ссылку на макет, и я сначала покажу черновик сценариев."
            ));
        }
        if (containsAny(normalized, "файл требований", "requirements file", "требован")
            && containsAny(normalized, "создай", "сгенер", "загрузи", "create", "generate", "load")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для генерации тест-кейсов из требований нужен файл требований и проект/projectId для сохранения. "
                    + "Прикрепите документ или вставьте текст требований, и я сначала покажу preview распознанных сценариев."
            ));
        }
        if (containsAny(normalized, "документац", "documentation", "документ")
            && containsAny(normalized, "тест-кейс", "test-case", "test case")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу подготовить документацию по тест-кейсам, но нужен проект, модуль или сохраненный набор, а также формат результата: Markdown, Confluence или CSV. "
                    + "Уточните область, например projectId и модуль Checkout, и я соберу структуру документа."
            ));
        }
        if (containsAny(normalized, "импорт", "import", "загрузи", "загруз", "load")
            && containsAny(normalized, "markdown", "csv", "таблиц", "файл")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для импорта тест-кейсов нужен сам файл и проект, куда их загрузить. "
                    + "Прикрепите Markdown/CSV-файл или пришлите его содержимое, затем укажите projectId; перед записью я покажу preview распознанных тест-кейсов."
            ));
        }
        if (containsAny(normalized, "экспорт", "export", "сохрани", "save", "выгрузи", "выгруз")
            && containsAny(normalized, "csv", "markdown", "md", "файл")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для экспорта тест-кейсов укажите проект или точный фильтр, например тег smoke, релиз или модуль. "
                    + "После этого я подготовлю файл в нужном формате и покажу, какие карточки попали в выгрузку."
            ));
        }
        return Optional.empty();
    }

    static Optional<AgentRuntimeDecision> suiteAndImpactClarification(String normalized) {
        if (containsAny(normalized, "сколько времени", "займет", "займёт", "duration", "how long")
            && containsAny(normalized, "smoke suite", "suite", "прогон", "набор")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы оценить длительность smoke suite, нужен проект или сам набор и история последних прогонов. "
                    + "Укажите projectId/релиз или пришлите список тест-кейсов, и я посчитаю ориентировочное время с запасом."
            ));
        }
        if (containsAny(normalized, "оптимиз", "optimize")
            && containsAny(normalized, "regression suite", "regression", "регресс")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для оптимизации regression suite нужен текущий набор, проект и цель: сократить время, убрать дубли или сохранить риск-покрытие. "
                    + "Уточните projectId/релиз и ограничение по времени, и я предложу кандидатов на исключение, разделение или приоритизацию."
            ));
        }
        if (containsAny(normalized, "diff")
            && containsAny(normalized, "регрессион", "regression", "test-case", "тест-кейс")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы подобрать регрессионные тест-кейсы по diff, пришлите сам diff, ссылку на Pull Request или пару веток/коммитов для сравнения. "
                    + "Еще лучше указать проект или модуль, чтобы я связал измененные файлы с релевантными тест-кейсами."
            ));
        }
        if (containsAny(normalized, "сгруппируй", "кластер", "cluster", "групп", "group")
            && containsAny(normalized, "тест-кейс", "test-case", "test case")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу сгруппировать тест-кейсы по функциональным областям, но нужен конкретный проект или сохраненный набор. "
                    + "Укажите projectId/название проекта или разрешите анализ всех тест-кейсов, и я верну группы с примерами карточек."
            ));
        }
        if (containsAny(normalized, "smoke suite", "smoke-набор", "smoke набор", "smoke")
            && containsAny(normalized, "билд", "build", "suite", "набор")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для сборки smoke suite нужен проект и ориентир по билду: версия, измененные области или критичные пользовательские потоки. "
                    + "Уточните проект/релиз, и я предложу короткий набор проверок с приоритетами."
            ));
        }
        return Optional.empty();
    }

    static boolean isTestDataSuggestionRequest(String normalized) {
        return containsAny(normalized, "тестовые данные", "test data")
            && containsAny(normalized, "подбери", "сгенер", "предлож", "добавь", "generate", "pick", "suggest");
    }

    static String testDataSuggestionAnswer() {
        return """
            Стартовый набор тестовых данных для проверки скидок по промокоду:
            1. Валидный активный промокод на процентную скидку, например PROMO10: скидка применена, итог пересчитан.
            2. Валидный промокод на фиксированную сумму: скидка не превышает стоимость заказа.
            3. Истекший промокод: система показывает понятную ошибку и не меняет сумму.
            4. Уже использованный промокод: повторное применение запрещено.
            5. Промокод для другого сегмента пользователя или региона: скидка не применяется.
            6. Некорректный код с пробелами/разным регистром: система нормализует ввод или возвращает валидацию.

            Если нужно сохранить это в конкретный тест-кейс, укажите проект или карточку тест-кейса.
            """.trim();
    }

    static Optional<AgentRuntimeDecision> requirementAnalyticsClarification(String query, String normalized) {
        boolean requirementMentioned = containsAny(normalized, "требован", "requirement", "req-");
        boolean coverageMentioned = containsAny(normalized, "покрыт", "coverage", "traceability", "трассируем");
        boolean traceabilityMatrix = containsAny(normalized, "traceability matrix", "матриц")
            && containsAny(normalized, "traceability", "трассируем", "покрыт");
        if (traceabilityMatrix) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу построить матрицу трассируемости, но нужен проект/версия и источник требований. "
                    + "Укажите проект, модуль или релиз, а также разрешите использовать все связанные тест-кейсы; после этого верну пары требование -> тест-кейсы и пробелы покрытия."
            ));
        }
        Matcher matcher = SHORT_TMS_REQUIREMENT_ID.matcher(query);
        List<String> ids = matcher.results()
            .map(result -> result.group().toUpperCase(Locale.ROOT))
            .distinct()
            .toList();
        if (!ids.isEmpty() && requirementMentioned && containsAny(normalized,
            "оцени", "оценить", "покрыт", "изменил", "изменилось", "обнови", "какие тест",
            "не хватает", "чего не хватает",
            "impact", "coverage", "estimate", "assess", "analyze", "analyse")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Вижу короткий номер требования " + String.join(", ", ids)
                    + ". Для надежного анализа покрытия нужен внутренний UUID/ссылка на требование или проект, где этот номер уникален. "
                    + "Пришлите ссылку/UUID либо укажите проект, и я проверю связанные тест-кейсы и пробелы покрытия."
            ));
        }
        if (requirementMentioned && coverageMentioned && containsAny(normalized,
            "какие", "найди", "покажи", "uncovered", "не покрыт", "непокрыт")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы найти непокрытые требования, укажите проект, модуль или релиз. "
                    + "После этого я сравню требования со связанными тест-кейсами и отдельно покажу требования без покрытия."
            ));
        }
        return Optional.empty();
    }
}
