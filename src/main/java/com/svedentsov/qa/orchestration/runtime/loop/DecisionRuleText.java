package com.svedentsov.qa.orchestration.runtime.loop;

import java.util.*;
import java.util.regex.Pattern;

/** Common text predicates; contains no dispatch order or domain decision. */
final class DecisionRuleText {

    private static final Pattern SCOPED_PROJECT_REFERENCE = Pattern.compile(
        "(?iu)(?:project(?:\\s+id)?|projectid|проект\\S*)"
            + "[\\s\u00A0]*(?:#|id|№|:|=)?[\\s\u00A0]*"
            + "[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"
    );
    private static final Pattern EXPLICIT_NUMERIC_BOUNDARY = Pattern.compile(
        "(?iu)(?:не\\s+более|не\\s+менее|лимит\\S*|максим\\S*|миним\\S*)"
            + "[^\\d]{0,40}\\d+"
    );

    static boolean looksLikeUnscopedDomainTestDesignRequest(String normalized) {
        if (containsAny(normalized, "документац", "documentation", "импорт", "import", "экспорт", "export", "выгрузи")) {
            return false;
        }
        if (normalized != null && SCOPED_PROJECT_REFERENCE.matcher(normalized).find()) {
            return false;
        }
        if (isSelfContainedReadOnlyFormattingRequest(normalized)) {
            return false;
        }
        if (isSelfContainedBoundaryRequest(normalized)) {
            return false;
        }
        if (!containsAny(normalized,
            "сделай", "добавь", "нужн", "проверь", "провер", "построй", "выбери",
            "конверт", "переделай", "разложи", "generate", "create", "add")) {
            return false;
        }
        if (!containsAny(normalized, "тест", "test", "провер", "сценар", "кейсы", "matrix", "таблиц")) {
            return false;
        }
        return containsAny(normalized,
            "валют", "евро", "доллар", "usd", "eur", "currency", "часов", "timezone", "offline", "интернет пропал",
            "доставк", "временно недоступ", "внешн", "сервис", "fallback", "файл", "rate limit", "код",
            "a11y", "скринрид", "screen reader", "csrf", "idor", "2fa", "сесс", "reset token", "аудит",
            "уведом", "webhook", "retry", "refund", "подписк", "grace period", "feature flag",
            "a/b", "checkout", "миграц", "rollback", "браузер", "chrome", "firefox", "safari",
            "телефон", "темн", "23:59", "полуноч", "29 февраля", "daylight", "emoji", "rtl",
            "пагинац", "тысяч", "поиск", "сортиров", "одновременно", "устаревш", "блокиров",
            "mention", "вложен", "антивирус", "gherkin", "given when then", "база", "бд",
            "автотест", "happy path", "негатив", "risk", "pairwise", "boundary", "state transition",
            "таблиц", "pci", "gdpr", "audit trail", "метрик", "defect", "flaky", "rerun", "quality gate",
            "ревью", "согласован", "фидбэк", "выруч", "дубли", "naming", "теги", "java-класс",
            "контракт", "банк", "нагруз", "p95", "visual", "png", "cache", "tenant", "матриц", "роль",
            "autofill", "письмо", "sms", "секрет");
    }

    private static boolean isSelfContainedReadOnlyFormattingRequest(String normalized) {
        boolean numberedRequirements = containsAny(normalized, "1.", "1)")
            && containsAny(normalized, "2.", "2)")
            && containsAny(normalized, "3.", "3)")
            && containsAny(normalized, "готово", "successful http", "код успешного http");
        boolean explicitRenderingExample = containsAny(normalized, "markdown")
            && containsAny(normalized, "java")
            && containsAny(normalized, "http 200", "200 ok")
            && containsAny(normalized, "кодовый блок", "code block");
        return numberedRequirements || explicitRenderingExample;
    }

    private static boolean isSelfContainedBoundaryRequest(String normalized) {
        if (normalized == null || !EXPLICIT_NUMERIC_BOUNDARY.matcher(normalized).find()) {
            return false;
        }
        boolean allowedOutcome = containsAny(
            normalized,
            "может", "разреш", "принима", "допуска", "успеш"
        );
        boolean rejectedOutcome = containsAny(
            normalized,
            "отклон", "не принима", "запрещ", "отказ", "ошиб"
        );
        return allowedOutcome && rejectedOutcome;
    }

    static boolean containsAny(String value, String... candidates) {
        if (value == null || candidates == null) {
            return false;
        }
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank() && value.contains(candidate)) {
                return true;
            }
        }
        return false;
    }

    static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * Хранит компактный набор данных Direct Agent Command, передаваемый внутри контура диалогового цикла agent runtime.
     */
}
