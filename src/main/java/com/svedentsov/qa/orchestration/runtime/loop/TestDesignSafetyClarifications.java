package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;

import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleConstants.*;
import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.*;

/** Test design, lifecycle and quality clarifications, in original precedence order. */
final class TestDesignSafetyClarifications implements SafetyClarificationSegment {

    @Override
    public Optional<AgentRuntimeDecision> evaluate(String query) {
        String normalized = query.toLowerCase(Locale.ROOT);
        if (containsAny(normalized, "автоматизируй", "automation", "автотест")
            && containsAny(normalized, "как-нибудь", "любой стек", "не знаю чем")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для автоматизации нужен стек проекта или явный выбор технологии: Playwright, RestAssured, JUnit/WebTestClient и так далее. Если стек уже задан в проекте, укажите проект или карточку тест-кейса."
            ));
        }
        if (containsAny(normalized, "excel", "xlsx")
            && containsAny(normalized, "импорт", "импортируй", "загрузи")
            && containsAny(normalized, "id такие же", "такие же id", "конфликт", "новые тест")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "В импорте есть риск коллизии ID. Нужно выбрать режим: обновить существующие карточки, создать копии с новыми ID или вручную сопоставить строки. До выбора режима импорт не запускаю."
            ));
        }
        if (containsAny(normalized, "выгрузи", "экспорт", "export")
            && containsAny(normalized, "вообще все", "все проекты", "за все проекты")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для выгрузки всех тест-кейсов по всем проектам нужно проверить права и объем данных. Лучше указать проект/период/теги или запустить асинхронный экспорт с preview состава выгрузки."
            ));
        }
        if (containsAny(normalized, "стало лучше", "насколько лучше", "улучшил")
            && containsAny(normalized, "тест", "качество", "покрыт")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы честно оценить улучшение, нужны проект, период сравнения и метрики: покрытие требований, доля flaky, дефекты после релиза, полнота шагов и ожидаемых результатов. Без этих данных вывод будет неподтвержденным."
            ));
        }
        if (containsAny(normalized, "draft", "review", "archived")
            && containsAny(normalized, "объясни", "что значит", "по-человечески")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Draft - черновик, который еще можно спокойно дополнять. Review - тест-кейс отправлен на проверку. Archived - тест-кейс убран из активной работы, обычно потому что сценарий устарел или больше не нужен."
            ));
        }
        if (containsAny(normalized, "скриншот", "изображен", "image")
            && containsAny(normalized, "обрезан", "не видно", "немного обрезан", "тесты")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "По обрезанному скриншоту я могу описать только видимые элементы. Для скрытых полей и состояний нужен полный скриншот или текстовое описание формы; невидимые детали я не буду придумывать."
            ));
        }
        if (containsAny(normalized, "временно недоступ", "недоступен", "недоступн", "не отвечает", "упал")
            && containsAny(normalized, "сервис", "доставк", "внешн")
            && containsAny(normalized, "тест", "провер", "сценар")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу подготовить тест-кейсы на временную недоступность внешнего сервиса, но сначала нужен проект/модуль и правила поведения: retry-политика, таймауты, fallback-состояние заказа и ожидаемые статусы. "
                    + "Если сохранять в TMS не нужно, верну черновик в ответе; для записи потребуется projectId и preview."
            ));
        }
        if (containsAny(normalized, "блокиров", "lock")
            && containsAny(normalized, "ревью", "review")
            && containsAny(normalized, "тест", "test-case", "test case", "карточ")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу подготовить тест-кейсы на блокировку карточки во время review, но сначала нужен проект/модуль и правила процесса: кто ставит блокировку, какие роли могут редактировать, какие статусы разрешены и как показывается конфликт. "
                    + "Если сохранять в TMS не нужно, верну черновик в ответе; для записи потребуется projectId и preview."
            ));
        }
        if (containsAny(normalized, "запись появилась", "появилась в базе", "появилась в бд")
            && containsAny(normalized, "после создания", "создания заказа", "заказ")
            && containsAny(normalized, "баз", "бд", "database", "таблиц")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы проверить запись заказа в БД, нужны окружение, проект, таблица/схема, идентификатор созданного заказа и подтверждение, что разрешена read-only проверка именно этой базы. "
                    + "Я не буду предлагать прямую проверку production-БД без явного разрешения; безопаснее оформить тест-кейс с ожидаемым состоянием и источником проверки."
            ));
        }
        if (containsAny(normalized, "ручные", "manual")
            && containsAny(normalized, "автотест", "automation")
            && containsAny(normalized, "покрыт", "связ", "соответств")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для сопоставления ручных тест-кейсов и автотестов нужен проект, источник связей с автотестами: репозиторий, теги, traceability matrix или поле в TMS, а также правило сопоставления. "
                    + "Без этих источников я не буду выдавать случайный список карточек; после уточнения покажу покрытые, непокрытые и неизвестные связи."
            ));
        }
        if (containsAny(normalized, "автотест")
            && containsAny(normalized, "больше не соответств", "устарел", "устаревш", "не соответств")
            && containsAny(normalized, "тест-кейс", "тест кейс", "test-case", "test case")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы найти устаревшие автотесты, нужны проект, репозиторий автотестов, актуальный набор тест-кейсов и правило соответствия: ID в имени, тег, ссылка или traceability matrix. "
                    + "Без сравнения этих источников я не буду делать вывод о несоответствии."
            ));
        }
        if (containsAny(normalized, "happy path", "позитив")
            && containsAny(normalized, "негатив")
            && containsAny(normalized, "тест", "сценар", "кейсы")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу придумать негативные тест-кейсы из happy path, но сначала нужен исходный тест-кейс, требование или описание позитивного потока. "
                    + "Так негативные проверки сохранят проверяемую цель исходного сценария, а при сохранении в TMS потребуется projectId и preview."
            ));
        }
        if (containsAny(normalized, "сломать", "какие проверки", "отсутствуют", "mutation")
            && containsAny(normalized, "этот тест-кейс", "этот тест кейс", "тест-кейс", "test-case")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы найти отсутствующие проверки, нужен сам тест-кейс: UUID/ссылка на карточку или текст шагов и ожидаемых результатов. "
                    + "Без конкретного источника я не буду подставлять случайную карточку; после уточнения предложу негативные, граничные и state-based дополнения без изменения данных."
            ));
        }
        if (containsAny(normalized, "коротк", "smoke", "регресс")
            && containsAny(normalized, "риск", "risk")
            && containsAny(normalized, "выбери", "подбери", "тест")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для выбора тестов в короткий регресс по риску нужны проект, релиз, измененные области, критичные пользовательские потоки, история дефектов и критерии риска. "
                    + "После этого я покажу обоснование выбора каждого тест-кейса и preview набора; без этих данных go/no-go или список тестов будет неподтвержденным."
            ));
        }
        if (containsAny(normalized, "ревью", "review")
            && containsAny(normalized, "коммент", "замечан")
            && containsAny(normalized, "не закрыт", "незакрыт", "не реш", "нереш")
            && containsAny(normalized, "тест-кейс", "тест кейс", "test-case", "тест")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы показать тест-кейсы с незакрытым review из-за комментариев, нужны проект, статусы ревью, правило отличия обычного комментария от блокирующего замечания и период/ответственный ревьюер. "
                    + "Без этих данных я не буду смешивать все комментарии с незакрытыми блокерами; после уточнения верну список карточек и причину, почему review ещё открыт."
            ));
        }
        if (containsAny(normalized, "согласован", "approval", "approve")
            && containsAny(normalized, "лидер", "аналитик", "lead", "analyst")
            && containsAny(normalized, "тест", "карточ", "эти")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Не могу отправить тесты на согласование без списка конкретных карточек и preview действия. Нужны проект, UUID/ссылки тест-кейсов, порядок согласования, аккаунты лидера и аналитика, а также подтверждение запуска workflow. "
                    + "Пока этих данных нет, я могу только подготовить черновик шага согласования без изменения статусов."
            ));
        }
        if (containsAny(normalized, "приоритет")
            && containsAny(normalized, "деньг", "выруч", "revenue", "money")
            && containsAny(normalized, "поставь", "подними", "выше", "повысь")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Не буду менять приоритеты тест-кейсов только по формулировке «влияют на деньги». Нужны проект, список или фильтр карточек, шкала приоритетов, расчетное основание влияния на выручку и preview изменений. "
                    + "После подтверждения можно изменить только отобранные карточки; без основания я верну рекомендации по критериям приоритизации."
            ));
        }
        if (containsAny(normalized, "дубли", "дубликат", "duplicate")
            && containsAny(normalized, "черновик", "draft")
            && containsAny(normalized, "убери", "удали", "объедин", "почист")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Не буду удалять или объединять черновики без проверки дублей и подтверждения. Нужны проект, набор черновиков, критерии совпадения, что делать с дублями: удалить, архивировать или объединить, и preview всех затронутых карточек. "
                    + "После подтверждения выполню массовое действие только по показанному списку."
            ));
        }
        if (containsAny(normalized, "naming", "назван", "имя", "именован")
            && containsAny(normalized, "стил", "convention", "единый", "одном")
            && containsAny(normalized, "тест-кейс", "тест кейс", "test-case", "тест")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу проверить названия тест-кейсов на единый стиль, но нужны проект/фильтр карточек и правило naming convention: шаблон, язык, обязательные префиксы, длина и допустимые термины. "
                    + "Я верну нарушения и рекомендации; массовое переименование возможно только отдельным preview и подтверждением."
            ));
        }
        if (containsAny(normalized, "теги", "тег", "tags")
            && containsAny(normalized, "объедин", "слей", "merge", "нормализ")
            && containsAny(normalized, "payment", "payments", "pay")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Не буду объединять теги без проекта, выбранного канонического тега и preview затронутых тест-кейсов. Нужны правила нормализации, список тегов-синонимов, количество карточек с каждым тегом и подтверждение, что старые теги нужно заменить или оставить как алиасы. "
                    + "После подтверждения выполню массовое изменение только по показанному списку."
            ));
        }
        if (containsAny(normalized, "обратн", "backward", "совместим")
            && containsAny(normalized, "api", "контракт", "contract")
            && containsAny(normalized, "тест", "test")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы определить тесты на обратную совместимость API, нужны старая и новая версия контракта: OpenAPI diff, список измененных endpoints, версии клиентов и правила совместимости. "
                    + "Без diff я не буду подставлять случайные test-case; после уточнения покажу impact-анализ, какие существующие API тест-кейсы обновить и какие новые добавить."
            ));
        }
        if (containsAny(normalized, "банк")
            && containsAny(normalized, "500", "ошиб", "недоступ", "fail")
            && containsAny(normalized, "тест", "провер")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу подготовить тесты на ответ банка 500, но нужны платежный сценарий, правила retry/idempotency, ожидаемый статус заказа и текст ошибки пользователю. "
                    + "Обязательно проверим, что используется mock/stub банка, повторное списание не происходит, запросы коррелируются по idempotency key, а пользователь видит понятное состояние оплаты."
            ));
        }
        if (containsAny(normalized, "нагруз", "load")
            && containsAny(normalized, "поиск", "search")
            && containsAny(normalized, "тест", "тест-кейс", "test")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для нагрузки на поиск нужны проект, окружение, baseline, объем индекса, профиль запросов, целевая RPS/параллельность и SLA. "
                    + "Я разделю функциональные тест-кейсы поиска и performance-сценарий: функциональные проверяют корректность результатов, а нагрузочный тест фиксирует метрики, деградацию и критерии остановки."
            ));
        }
        return Optional.empty();
    }
}
