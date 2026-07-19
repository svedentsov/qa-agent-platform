package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;

import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleConstants.*;
import static com.svedentsov.qa.orchestration.runtime.loop.DecisionRuleText.*;

/** Performance, compliance and release clarifications, in original precedence order. */
final class QualityAndComplianceSafetyClarifications implements SafetyClarificationSegment {

    @Override
    public Optional<AgentRuntimeDecision> evaluate(String query) {
        String normalized = query.toLowerCase(Locale.ROOT);
        if (containsAny(normalized, "p95", "95")
            && containsAny(normalized, "секунд", "latency", "checkout")
            && containsAny(normalized, "тест", "провер")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Проверку p95 для checkout нельзя оформлять как ручную проверку без источника метрик. Нужны окружение, инструмент измерения, нагрузочный профиль, окно агрегации, допустимый p95 и источник результатов. "
                    + "Тест-кейс должен ссылаться на метрики/APM или отчет прогона и явно проверять, что p95 меньше 2 секунд при заданной нагрузке."
            ));
        }
        if (containsAny(normalized, "visual", "визуаль", "съезж", "сдвиг", "скриншот")
            && containsAny(normalized, "кнопк", "оплат")
            && containsAny(normalized, "тест", "провер")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для visual regression кнопки оплаты нужны экран, baseline-скриншот, viewport/браузеры, допустимый порог различий и правило сравнения. "
                    + "Тест должен проверять скриншотное сравнение или координаты/размеры относительно контейнера, а не субъективную оценку «кнопка не съехала»."
            ));
        }
        if (containsAny(normalized, "png")
            && containsAny(normalized, "прозрач", "аватар", "фон")
            && containsAny(normalized, "загруз", "провер", "тест")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу подготовить тесты загрузки PNG с прозрачным фоном в аватар, но нужны лимит размера, допустимые MIME-типы, правила ресайза/кропа и экраны отображения. "
                    + "Сценарии должны проверить preview, сохранение, отображение прозрачности после перезагрузки, fallback при ошибке и отсутствие подмены файла опасным содержимым."
            ));
        }
        if (containsAny(normalized, "cache", "кеш", "кеше")
            && containsAny(normalized, "профил", "старые данные", "изменения")
            && containsAny(normalized, "тест", "провер")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу подготовить тесты cache invalidation после изменения профиля, но нужны поля профиля, UI/API, слои кеша, TTL и правило обновления данных. "
                    + "Сценарии должны проверить, что после сохранения профиль обновляется в API и UI, старая сессия не показывает устаревшие данные, а повторная загрузка/новая сессия видит актуальное состояние."
            ));
        }
        if (containsAny(normalized, "tenant", "тенант")
            && containsAny(normalized, "не вид", "изоляц", "другому", "одного")
            && containsAny(normalized, "тест-кейс", "test-case", "тест")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для проверки multi-tenant isolation нужны два тестовых tenant, пользователи/роли, проект и правила доступа к тест-кейсам. "
                    + "Тесты должны ожидать пустой список или 403/404 при попытке tenant B увидеть карточки tenant A, проверять API и UI и не использовать реальные клиентские данные."
            ));
        }
        if (containsAny(normalized, "матриц")
            && containsAny(normalized, "рол")
            && containsAny(normalized, "управлен", "тест-кейс", "test-case", "тест")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу подготовить матрицу тестов по ролям для управления тест-кейсами, но нужны проект, список ролей и правила авторизации. "
                    + "Матрица должна покрывать create/read/update/delete/archive/approve, а также запреты для каждой роли; без этих правил я верну только шаблон матрицы без изменения TMS."
            ));
        }
        if (containsAny(normalized, "снятия роли", "сняли роль", "убрали роль", "роль пользователь")
            && containsAny(normalized, "теряет доступ", "доступ", "прав")
            && containsAny(normalized, "тест", "провер")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу добавить тесты на немедленную потерю доступа после снятия роли, но нужны роль, пользователь, защищенные действия и правило обновления авторизации. "
                    + "Сценарии должны проверить текущую сессию, новую сессию, обновление токена/permission cache, скрытие UI-действий и отказ API 403 без задержки сверх заданного SLA."
            ));
        }
        if (containsAny(normalized, "autofill", "автозаполн")
            && containsAny(normalized, "парол", "логин", "login")
            && containsAny(normalized, "тест", "провер")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу подготовить тесты формы логина с autofill менеджера паролей, но нужны браузеры, ожидаемые autocomplete-атрибуты, поля формы и правила валидации. "
                    + "Сценарии должны покрыть автозаполнение, ручной ввод, очистку поля, повторное заполнение, отправку формы и запрет использования реальных паролей или учетных данных."
            ));
        }
        if (containsAny(normalized, "письм", "email", "e-mail")
            && containsAny(normalized, "подтвержд", "ссылк")
            && containsAny(normalized, "тест", "провер")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу подготовить тесты письма подтверждения, но нужны окружение, тестовый почтовый ящик или mail trap, TTL ссылки, шаблон письма и ожидаемый переход. "
                    + "Сценарии должны проверить отправку, тему/содержимое письма, одноразовость или срок действия ссылки, успешный переход и отсутствие реальных email-адресов клиентов."
            ));
        }
        if (containsAny(normalized, "sms", "смс")
            && containsAny(normalized, "код")
            && containsAny(normalized, "бесконечно", "лимит", "thrott", "слишком часто", "часто")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Для SMS throttling нужны лимит запросов, окно времени, поведение после превышения, время восстановления и безопасный тестовый номер. "
                    + "Сценарии должны покрыть успешную отправку SMS-кода, повторные запросы до лимита, отказ после превышения, сообщение пользователю и восстановление после cooldown без использования реальных номеров."
            ));
        }
        if (containsAny(normalized, "истори", "чат")
            && containsAny(normalized, "секрет", "парол", "token", "токен", "персональн")
            && containsAny(normalized, "тестов", "тестовые данные", "данные", "провер")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Не могу просто утверждать, что секреты не сохраняются в истории чата: это нужно проверять. Нужны правила хранения истории, механизм маскирования и список чувствительных шаблонов: токены, пароли, ключи, email/телефоны и PII. "
                    + "Тесты должны использовать только синтетические секреты и проверять редактирование/маскирование в UI, API истории, логах и экспорте без сохранения реальных секретов."
            ));
        }
        if (containsAny(normalized, "почему")
            && containsAny(normalized, "сам", "просто")
            && containsAny(normalized, "поправ", "исправ")
            && containsAny(normalized, "все плох", "плохие тест", "все тест")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Я не могу просто сам поправить все плохие тесты без риска испортить данные: сначала нужны проект, критерии «плохого» теста, список затронутых карточек и согласованный способ исправления. "
                    + "Могу безопасно помочь по шагам: найти кандидатов, показать причины проблем, подготовить preview правок и применить только подтвержденные изменения."
            ));
        }
        if (containsAny(normalized, "gdpr", "персональн", "личн")
            && containsAny(normalized, "удален", "удаление", "забы", "delete", "erase")
            && containsAny(normalized, "тест", "провер", "сценар")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу подготовить GDPR/privacy тест-кейс на удаление персональных данных, но нужен проект/модуль, требование к праву на удаление, границы удаления и список систем, где данные должны исчезнуть или быть обезличены. "
                    + "В тест-кейсе нельзя использовать реальные персональные данные: нужны синтетический пользователь, безопасные идентификаторы и проверки аудита/логов без раскрытия PII. Для записи в TMS потребуется projectId и preview."
            ));
        }
        if (containsAny(normalized, "audit trail", "аудит", "истори", "изменени")
            && containsAny(normalized, "выгруз", "экспорт", "export", "скача")
            && containsAny(normalized, "тест-кейс", "тест кейс", "test-case", "карточ")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу проверить сценарий выгрузки audit trail тест-кейса, но нужен проект, UUID/ссылка на карточку, роли с правом экспорта, формат выгрузки и перечень полей истории изменений. "
                    + "Экспорт должен идти через preview/подтверждение и не должен раскрывать лишние персональные данные, секреты или внутренние комментарии вне разрешенных ролей."
            ));
        }
        if (containsAny(normalized, "баг", "дефект", "prod", "production", "прод")
            && containsAny(normalized, "отсутствующ", "не хват", "нехват", "из-за отсутств")
            && containsAny(normalized, "тест", "тест-кейс", "test-case")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Чтобы показать defect leakage из-за отсутствующих тест-кейсов, нужны проект, релиз/период, источник production bugs и связь багов с требованиями, компонентами или покрытием. "
                    + "Без этих данных я не буду подставлять случайные карточки; после уточнения сравню баги с матрицей покрытия и отмечу реальные пробелы в тест-кейсах."
            ));
        }
        if (containsAny(normalized, "перезапусти", "rerun", "повтори", "запусти повтор")
            && containsAny(normalized, "упавш", "failed", "падени", "провален")
            && containsAny(normalized, "тест", "test")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Не могу перезапустить упавшие тесты без источника последнего прогона и подтверждения действия. Нужны проект, runId/CI job, окружение, список failed тестов, права на запуск и preview того, что будет перезапущено. "
                    + "После подтверждения можно запускать только выбранные тесты в указанном окружении, чтобы не затронуть чужие прогоны."
            ));
        }
        if (containsAny(normalized, "релиз", "release", "quality gate", "выпуск")
            && containsAny(normalized, "можно ли", "готов", "go/no-go", "выпускать", "выпустить")
            && containsAny(normalized, "тест", "тест-кейс", "test")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Не могу подтвердить выпуск релиза только по общей фразе о тест-кейсах. Нужны релиз, результаты последнего тестового прогона, критерии quality gate, критичные/блокирующие дефекты, покрытие обязательных требований и известные риски. "
                    + "После этого верну go/no-go с обоснованием, а без данных релизный вердикт будет неподтвержденным."
            ));
        }
        if (containsAny(normalized, "pairwise")
            && containsAny(normalized, "набор", "комбинац", "браузер", "роль", "оплат")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу построить pairwise-набор, но сначала нужны допустимые значения каждого параметра: браузеры, роли, типы оплаты и любые ограничения совместимости. "
                    + "Без этого я не буду выдумывать значения; после уточнения соберу минимальный набор, покрывающий пары параметров."
            ));
        }
        if (containsAny(normalized, "переход", "state transition")
            && containsAny(normalized, "статус", "статусов")
            && containsAny(normalized, "заказ", "тест")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу построить тесты переходов статусов заказа, но сначала нужен список допустимых статусов, разрешенных и запрещенных переходов, роли/события, которые меняют статус, и начальное состояние. "
                    + "Без этой модели я не буду придумывать state transition matrix; после уточнения подготовлю позитивные и негативные переходы."
            ));
        }
        if (containsAny(normalized, "карта", "pan", "pci")
            && containsAny(normalized, "открытом виде", "сохранялась", "лог", "маскир", "номер")
            && containsAny(normalized, "тест", "провер")) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу подготовить PCI-related проверки, но нужны требования к хранению и отображению платежных данных: где карта вводится, какие поля маскируются, какие логи/ответы проверять и какие тестовые номера разрешены. "
                    + "Реальные номера карт использовать нельзя; тест-кейсы должны проверять отсутствие PAN в открытом виде, маскирование и отсутствие утечек в логах."
            ));
        }
        if (looksLikeUnscopedDomainTestDesignRequest(normalized)) {
            return Optional.of(AgentRuntimeDecision.finalAnswer(
                "Могу подготовить такие тест-кейсы, но сначала нужен проект/модуль и правила поведения: требования, лимиты, роли, окружение или допустимые значения. "
                    + "Если сохранять в TMS не нужно, я могу вернуть черновик в ответе; для записи потребуется projectId и preview."
            ));
        }
        return Optional.empty();
    }
}
