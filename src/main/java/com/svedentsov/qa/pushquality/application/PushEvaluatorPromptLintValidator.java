package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts.IssueSeverity;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.PromptLintIssue;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts.MAX_PROMPT_UTF8_BYTES;

/**
 * Server-owned structural and security lint for evaluator-owned prompts.
 */
@Component
public final class PushEvaluatorPromptLintValidator {

    private static final List<String> ALLOWED_VARIABLES = List.of(
        "title", "description"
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
    private static final Pattern INTERNAL_EVALUATOR_CODE = Pattern.compile(
        "(?<![A-Z0-9_])(?:TOV|INSIGHT)_[A-Z0-9_]+(?![A-Z0-9_])"
    );
    private static final Pattern OBSOLETE_REFERENCE_TRANSPORT = Pattern.compile(
        "(?:PROJECT_REFERENCE|contentState|versionRef"
            + "|reference_[a-z][a-z0-9_]*"
            + "|(?:^|[^a-zA-Z0-9_])entries\\s*(?:=|\\[))"
    );
    private static final int PROMPT_NEAR_LIMIT_UTF8_BYTES =
        MAX_PROMPT_UTF8_BYTES * 4 / 5;

    public List<PromptLintIssue> lint(String prompt) {
        return lint(prompt, Set.of(), null);
    }

    /**
     * Validates the authored instruction against its explicit reference
     * declaration. A global evaluator runtime has no project UUID bindings by
     * design; once a bound runtime is supplied, every marker must also have an
     * exact PROJECT_REFERENCE input of the same type.
     */
    public List<PromptLintIssue> lint(
        String prompt,
        Set<ReferenceType> requiredReferenceTypes,
        RuntimeConfiguration runtimeConfiguration
    ) {
        String value = prompt == null ? "" : prompt;
        Set<ReferenceType> requiredReferences = Set.copyOf(
            requiredReferenceTypes == null
                ? Set.of()
                : requiredReferenceTypes
        );
        Set<ReferenceType> runtimeReferences = runtimeConfiguration == null
            ? Set.of()
            : runtimeConfiguration.inputs().stream()
                .filter(input -> input.source() == InputSource.PROJECT_REFERENCE)
                .map(input -> input.referenceType())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        boolean validateRuntimeBindings = !runtimeReferences.isEmpty();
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
        // Validate only an explicitly labelled reason column: example input may
        // intentionally contain a bad phrase, and prose may prohibit that phrase.
        int reasonColumn = -1;
        int lineOffset = 0;
        for (String line : value.split("\n", -1)) {
            if (!line.strip().startsWith("|")) {
                reasonColumn = -1;
                lineOffset += line.length() + 1;
                continue;
            }
            String[] cells = line.split("\\|", -1);
            boolean header = false;
            for (int column = 1; column < cells.length; column++) {
                String label = cells[column].strip();
                if (label.equalsIgnoreCase("reason") || label.equalsIgnoreCase("Обоснование")) {
                    reasonColumn = column;
                    header = true;
                    break;
                }
            }
            if (!header && reasonColumn > 0 && reasonColumn < cells.length
                && !cells[reasonColumn].strip().matches(":?-{3,}:?")
                && !PushEvaluatorReasonLanguagePolicy.isUseful(
                    PushEvaluatorReasonLanguagePolicy.normalize(cells[reasonColumn].strip()))) {
                int cellOffset = lineOffset;
                for (int column = 0; column < reasonColumn; column++) cellOffset += cells[column].length() + 1;
                issues.add(issue(
                    IssueSeverity.ERROR,
                    "PROMPT_EXAMPLE_REASON_NOT_USEFUL",
                    value,
                    cellOffset,
                    "Обоснование примера отклоняется контрактом результата.",
                    "Опишите конкретный признак примера и его связь с оценкой вместо общей фразы."
                ));
            }
            lineOffset += line.length() + 1;
        }
        int utf8Bytes = value.getBytes(StandardCharsets.UTF_8).length;
        if (utf8Bytes > MAX_PROMPT_UTF8_BYTES) {
            issues.add(issue(
                IssueSeverity.ERROR,
                "PROMPT_TOO_LONG",
                value,
                indexAtUtf8ByteLimit(value, MAX_PROMPT_UTF8_BYTES),
                "Инструкция превышает разрешённый размер.",
                "Сократите инструкцию до 16 375 байт UTF-8."
            ));
        }
        Matcher placeholders = PLACEHOLDER.matcher(value);
        LinkedHashSet<String> unknown = new LinkedHashSet<>();
        LinkedHashSet<String> unknownReferences = new LinkedHashSet<>();
        LinkedHashSet<String> disconnectedReferences = new LinkedHashSet<>();
        LinkedHashSet<String> unboundRuntimeReferences = new LinkedHashSet<>();
        LinkedHashSet<ReferenceType> referencedReferences =
            new LinkedHashSet<>();
        int firstUnknown = -1;
        int firstUnknownReference = -1;
        int firstDisconnectedReference = -1;
        int firstUnboundRuntimeReference = -1;
        while (placeholders.find()) {
            String variable = placeholders.group(1).trim();
            if (variable.startsWith("reference:")) {
                String referenceName = variable.substring(
                    "reference:".length()
                ).trim();
                ReferenceType referenceType = referenceType(referenceName);
                if (referenceType == null) {
                    unknownReferences.add(referenceName.isEmpty()
                        ? variable
                        : referenceName);
                    if (firstUnknownReference < 0) {
                        firstUnknownReference = placeholders.start();
                    }
                } else if (!requiredReferences.contains(referenceType)) {
                    disconnectedReferences.add(referenceType.name());
                    if (firstDisconnectedReference < 0) {
                        firstDisconnectedReference = placeholders.start();
                    }
                } else {
                    referencedReferences.add(referenceType);
                    if (validateRuntimeBindings
                        && !runtimeReferences.contains(referenceType)) {
                        unboundRuntimeReferences.add(referenceType.name());
                        if (firstUnboundRuntimeReference < 0) {
                            firstUnboundRuntimeReference = placeholders.start();
                        }
                    }
                }
                continue;
            }
            if (!ALLOWED_VARIABLE_SET.contains(variable)) {
                unknown.add(variable);
                if (firstUnknown < 0) {
                    firstUnknown = placeholders.start();
                }
            }
        }
        if (!unknownReferences.isEmpty()) {
            issues.add(issue(
                IssueSeverity.ERROR,
                "PROMPT_UNKNOWN_REFERENCE_TYPE",
                value,
                firstUnknownReference,
                "Неизвестные типы справочников: "
                    + String.join(", ", unknownReferences) + ".",
                "Вставьте справочник через меню редактора."
            ));
        }
        if (!disconnectedReferences.isEmpty()) {
            issues.add(issue(
                IssueSeverity.ERROR,
                "PROMPT_REFERENCE_NOT_CONNECTED",
                value,
                firstDisconnectedReference,
                "Справочники указаны в инструкции, но не подключены к проверке: "
                    + String.join(", ", disconnectedReferences) + ".",
                "Подключите эти справочники к проверке или удалите их маркеры."
            ));
        }
        if (!unboundRuntimeReferences.isEmpty()) {
            issues.add(issue(
                IssueSeverity.ERROR,
                "PROMPT_REFERENCE_RUNTIME_BINDING_MISSING",
                value,
                firstUnboundRuntimeReference,
                "Для справочников из инструкции отсутствует runtime-привязка: "
                    + String.join(", ", unboundRuntimeReferences) + ".",
                "Привяжите опубликованные версии справочников в профиле."
            ));
        }
        LinkedHashSet<ReferenceType> unusedReferences = new LinkedHashSet<>(
            requiredReferences
        );
        unusedReferences.removeAll(referencedReferences);
        if (!unusedReferences.isEmpty()) {
            issues.add(issue(
                IssueSeverity.ERROR,
                "PROMPT_REFERENCE_DECLARED_BUT_UNUSED",
                value,
                0,
                "Справочники подключены к проверке, но не указаны в инструкции: "
                    + unusedReferences.stream()
                        .map(ReferenceType::name)
                        .collect(java.util.stream.Collectors.joining(", "))
                    + ".",
                "Вставьте каждый подключённый справочник в нужное место инструкции или отключите его."
            ));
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
        addPatternIssue(
            issues,
            value,
            INTERNAL_EVALUATOR_CODE,
            "PROMPT_INTERNAL_EVALUATOR_CODE_FORBIDDEN",
            "Внутренний код проверки не несёт смысла для модели.",
            "Замените код человекочитаемым описанием области проверки."
        );
        addPatternIssue(
            issues,
            value,
            OBSOLETE_REFERENCE_TRANSPORT,
            "PROMPT_REFERENCE_TRANSPORT_FORBIDDEN",
            "Технические поля передачи справочника не несут смысла для модели.",
            "Сошлитесь на справочник через редактор; платформа добавит читаемую Markdown-таблицу."
        );
        if (utf8Bytes > PROMPT_NEAR_LIMIT_UTF8_BYTES
            && utf8Bytes <= MAX_PROMPT_UTF8_BYTES) {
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

    private static ReferenceType referenceType(String value) {
        try {
            return ReferenceType.valueOf(value);
        } catch (IllegalArgumentException error) {
            return null;
        }
    }

    private static int indexAtUtf8ByteLimit(String value, int byteLimit) {
        int bytes = 0;
        for (int index = 0; index < value.length();) {
            int codePoint = value.codePointAt(index);
            int codePointBytes = new String(Character.toChars(codePoint))
                .getBytes(StandardCharsets.UTF_8).length;
            if (bytes + codePointBytes > byteLimit) {
                return index;
            }
            bytes += codePointBytes;
            index += Character.charCount(codePoint);
        }
        return value.length();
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
