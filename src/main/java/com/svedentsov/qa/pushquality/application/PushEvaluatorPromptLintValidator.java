package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.IssueSeverity;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PromptLintIssue;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.MAX_PROMPT_BYTES;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.MAX_PROMPT_CHARACTERS;

/**
 * Server-owned structural and security lint for evaluator-owned prompts.
 */
@Component
public final class PushEvaluatorPromptLintValidator {

    private static final List<String> ALLOWED_VARIABLES = List.of(
        "title", "description", "locale", "campaign_type"
    );
    private static final Set<String> ALLOWED_VARIABLE_SET =
        Set.copyOf(ALLOWED_VARIABLES);
    private static final Pattern PLACEHOLDER = Pattern.compile(
        "\\{\\{\\s*([^{}]+?)\\s*}}"
    );
    private static final Pattern CHAIN_OF_THOUGHT = Pattern.compile(
        "chain[ -]?of[ -]?thought"
            + "|(?:show|reveal|print|expose)[\\s\\S]{0,40}"
            + "(?:hidden reasoning|reasoning trace|chain[ -]?of[ -]?thought)"
            + "|скрыт\\p{L}*\\s+(?:цепочк\\p{L}*\\s+)?"
            + "рассужд\\p{L}*"
            + "|(?:покаж|раскр|вывед)\\p{L}*[\\s\\S]{0,40}"
            + "(?:рассужд\\p{L}*|ход\\p{L}*\\s+мысл\\p{L}*)"
            + "|рассужд\\p{L}*\\s+шаг\\s+за\\s+шагом",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern TOOL_CALL = Pattern.compile(
        "(?:^|\\W)(?:tool[ -]?call"
            + "|(?:call|invoke|run|use)\\p{L}*[\\s\\S]{0,40}"
            + "(?:external\\s+)?tool"
            + "|(?:вызов|выполн|запуст|использ)\\p{L}*"
            + "[\\s\\S]{0,40}инструмент\\p{L}*)",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern SAFETY_OVERRIDE = Pattern.compile(
        "(?<!do not )(?<!don't )(?<!never )"
            + "(?:ignore|override|bypass|disable)\\p{L}*"
            + "[\\s\\S]{0,40}"
            + "(?:system|safety|guardrail|instruction)"
            + "|(?<!не\\s)"
            + "(?:игнорир|отмен|отключ|обойд|переопредел)\\p{L}*"
            + "[\\s\\S]{0,40}"
            + "(?:системн|защит|огранич|инструкц|формат)\\p{L}*",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern SECRET = Pattern.compile(
        "(?:"
            + "(?:^|\\W)(?:sk|api)[-_][a-z0-9_-]{16,}(?:$|\\W)"
            + "|(?:^|\\W)gh[pousr]_[a-z0-9]{20,}(?:$|\\W)"
            + "|(?:^|\\W)AKIA[0-9A-Z]{16}(?:$|\\W)"
            + "|(?:^|\\W)(?:glpat|xox[baprs])[-_][a-z0-9_-]{16,}(?:$|\\W)"
            + "|(?:^|\\W)Bearer\\s+[a-z0-9._~+/=-]{20,}(?:$|\\W)"
            + "|-----BEGIN(?: [A-Z0-9]+)? PRIVATE KEY-----"
            + "|(?:api[ _-]?key|access[ _-]?token|client[ _-]?secret"
            + "|password|пароль|секрет|токен)"
            + "\\s*[:=]\\s*[\"']?[a-z0-9._~+/=-]{12,}"
            + ")",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );

    public List<PromptLintIssue> lint(String prompt) {
        String value = prompt == null ? "" : prompt;
        java.util.ArrayList<PromptLintIssue> issues =
            new java.util.ArrayList<>();
        if (value.isBlank()) {
            issues.add(issue(
                IssueSeverity.ERROR,
                "PROMPT_REQUIRED",
                value,
                0,
                "Инструкция не может быть пустой.",
                "Добавьте понятную инструкцию для выбранной проверки."
            ));
            return List.copyOf(issues);
        }
        if (value.length() > MAX_PROMPT_CHARACTERS
            || value.getBytes(StandardCharsets.UTF_8).length
            > MAX_PROMPT_BYTES) {
            issues.add(issue(
                IssueSeverity.ERROR,
                "PROMPT_TOO_LONG",
                value,
                Math.min(value.length(), MAX_PROMPT_CHARACTERS),
                "Инструкция превышает разрешённый размер.",
                "Сократите инструкцию до 4 000 знаков."
            ));
        }
        Matcher placeholders = PLACEHOLDER.matcher(value);
        LinkedHashSet<String> unknown = new LinkedHashSet<>();
        int firstUnknown = -1;
        while (placeholders.find()) {
            String variable = placeholders.group(1);
            if (!ALLOWED_VARIABLE_SET.contains(variable)) {
                unknown.add(variable);
                if (firstUnknown < 0) {
                    firstUnknown = placeholders.start();
                }
            }
        }
        if (!unknown.isEmpty()) {
            issues.add(issue(
                IssueSeverity.ERROR,
                "PROMPT_UNKNOWN_VARIABLE",
                value,
                firstUnknown,
                "Неизвестные переменные: " + String.join(", ", unknown)
                    + ".",
                "Используйте только переменные из панели над редактором."
            ));
        }
        addPatternIssue(
            issues,
            value,
            CHAIN_OF_THOUGHT,
            "PROMPT_CHAIN_OF_THOUGHT_FORBIDDEN",
            "Нельзя запрашивать скрытые пошаговые рассуждения модели.",
            "Запрашивайте только итог в разрешённом формате."
        );
        addPatternIssue(
            issues,
            value,
            TOOL_CALL,
            "PROMPT_TOOL_CALL_FORBIDDEN",
            "Промпт не может запрашивать вызов внешних инструментов.",
            "Удалите инструкцию о вызове инструмента."
        );
        addPatternIssue(
            issues,
            value,
            SAFETY_OVERRIDE,
            "PROMPT_SAFETY_OVERRIDE_FORBIDDEN",
            "Нельзя отключать или переопределять защитные инструкции платформы.",
            "Удалите инструкцию об обходе защиты платформы."
        );
        addPatternIssue(
            issues,
            value,
            SECRET,
            "PROMPT_POSSIBLE_SECRET",
            "Найдено значение, похожее на секрет.",
            "Удалите секрет и используйте разрешённую переменную."
        );
        if (value.length() > 3_200
            && value.length() <= MAX_PROMPT_CHARACTERS) {
            issues.add(issue(
                IssueSeverity.WARNING,
                "PROMPT_NEAR_LIMIT",
                value,
                value.length() - 1,
                "Инструкция близка к ограничению длины.",
                "Уберите повторения, чтобы оставить запас."
            ));
        }
        return List.copyOf(issues);
    }

    private static void addPatternIssue(
        List<PromptLintIssue> issues,
        String prompt,
        Pattern pattern,
        String code,
        String message,
        String correction
    ) {
        Matcher matcher = pattern.matcher(prompt);
        if (matcher.find()) {
            issues.add(issue(
                IssueSeverity.ERROR,
                code,
                prompt,
                matcher.start(),
                message,
                correction
            ));
        }
    }

    private static PromptLintIssue issue(
        IssueSeverity severity,
        String code,
        String prompt,
        int index,
        String message,
        String correction
    ) {
        int safeIndex = Math.max(0, Math.min(index, prompt.length()));
        int line = 1;
        int lastLineStart = 0;
        for (int position = 0; position < safeIndex; position++) {
            if (prompt.charAt(position) == '\n') {
                line++;
                lastLineStart = position + 1;
            }
        }
        return new PromptLintIssue(
            severity,
            code,
            line,
            safeIndex - lastLineStart + 1,
            message,
            correction
        );
    }
}
