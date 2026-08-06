package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .IssueSeverity;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptLintIssue;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptProtection;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.application
        .PushSemanticPromptEnvelopeFactory.ProfileTaskInstruction;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.pushquality.domain.PushProfileBuilderContracts
        .SAFETY_ENVELOPE_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .BUILT_IN_PROMPT_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .BUILT_IN_PROMPT_VERSION_V2;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .BUILT_IN_PROMPT_VERSION_V3;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .MAX_PROMPT_BYTES;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .MAX_PROMPT_CHARACTERS;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .MODEL_BINDING_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PROMPT_TOKEN_BUDGET;

/** Server-owned defaults, lint and trusted protection metadata for raw prompts. */
@Component
public final class PushProfilePromptCompiler {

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

    private final PushSemanticTaskContractRegistry contracts;
    private final Map<SemanticTaskType, BuiltInPrompt> defaults;
    private final Map<BuiltInPromptKey, String> builtInHistory;

    public PushProfilePromptCompiler(
            PushSemanticTaskContractRegistry contracts
    ) {
        this.contracts = contracts;
        String claimV1 = """
                Найди в push-сообщении проверяемые факты и обещания.
                Для каждого результата укажи точный фрагмент исходного текста.
                Не считай предположение пользователя подтверждённым фактом.
                """.strip();
        String claimV2 = claimV1 + "\n"
                + "Если платформа передала точную подсказку для уже выбранного "
                + "типа факта, используй её фрагмент и границы без расширения.";
        String claimV3 = claimV2 + "\n"
                + "Если явных проверяемых утверждений нет, верни status=NO_FINDINGS, "
                + "claimCandidates=[] и abstainReason=null. Не используй ABSTAIN "
                + "только из-за отсутствия утверждений.";
        String languageV1 = """
                Оцени, можно ли однозначно понять заголовок и основной текст.
                Проверь, что заголовок не противоречит описанию.
                Опирайся только на переданный текст сообщения.
                """.strip();
        String languageV2 = languageV1 + "\n"
                + "Не возвращай нулевые сигналы или заполнители для нормальных "
                + "измерений.\n"
                + "Если платформа передала однозначную точную подсказку, "
                + "используй её фрагмент и границы без расширения.";
        String languageV3 = languageV2 + "\n"
                + "Если текст понятен и отдельный языковой дефект не найден, "
                + "верни status=NO_FINDINGS, signals=[] и abstainReason=null. "
                + "Не используй ABSTAIN только из-за отсутствия дефектов.";
        String toneV1 = """
                Определи, использует ли сообщение давление или необоснованную срочность.
                Отличай нейтральный срок от угрозы потерять выгоду.
                Верни только разрешённые категории результата.
                """.strip();
        String findingV1 = """
                Перепроверь каждое переданное замечание по исходному сообщению.
                Подтверждай замечание только при наличии точного основания в тексте.
                При сомнении выбери результат для ручной проверки.
                """.strip();
        String remediationV1 = """
                Выбери безопасную категорию действия для подтверждённого замечания.
                Не переписывай push-сообщение и не предлагай готовый рекламный текст.
                Используй только переданный каталог допустимых действий.
                """.strip();

        EnumMap<SemanticTaskType, BuiltInPrompt> prompts =
                new EnumMap<>(SemanticTaskType.class);
        prompts.put(SemanticTaskType.CLAIM_EXTRACT, new BuiltInPrompt(
                BUILT_IN_PROMPT_VERSION_V3,
                claimV3
        ));
        prompts.put(SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                new BuiltInPrompt(BUILT_IN_PROMPT_VERSION_V3, languageV3));
        prompts.put(SemanticTaskType.TONE_SAFETY_CLASSIFY,
                new BuiltInPrompt(BUILT_IN_PROMPT_VERSION, toneV1));
        prompts.put(SemanticTaskType.FINDING_VERIFY,
                new BuiltInPrompt(BUILT_IN_PROMPT_VERSION, findingV1));
        prompts.put(SemanticTaskType.REMEDIATION_PLAN,
                new BuiltInPrompt(BUILT_IN_PROMPT_VERSION, remediationV1));
        defaults = Map.copyOf(prompts);

        Map<BuiltInPromptKey, String> history = new HashMap<>();
        registerBuiltIn(history, SemanticTaskType.CLAIM_EXTRACT,
                BUILT_IN_PROMPT_VERSION, claimV1);
        registerBuiltIn(history, SemanticTaskType.CLAIM_EXTRACT,
                BUILT_IN_PROMPT_VERSION_V2, claimV2);
        registerBuiltIn(history, SemanticTaskType.CLAIM_EXTRACT,
                BUILT_IN_PROMPT_VERSION_V3, claimV3);
        registerBuiltIn(history, SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                BUILT_IN_PROMPT_VERSION, languageV1);
        registerBuiltIn(history, SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                BUILT_IN_PROMPT_VERSION_V2, languageV2);
        registerBuiltIn(history, SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                BUILT_IN_PROMPT_VERSION_V3, languageV3);
        registerBuiltIn(history, SemanticTaskType.TONE_SAFETY_CLASSIFY,
                BUILT_IN_PROMPT_VERSION, toneV1);
        registerBuiltIn(history, SemanticTaskType.FINDING_VERIFY,
                BUILT_IN_PROMPT_VERSION, findingV1);
        registerBuiltIn(history, SemanticTaskType.REMEDIATION_PLAN,
                BUILT_IN_PROMPT_VERSION, remediationV1);
        builtInHistory = Map.copyOf(history);
    }

    public String builtInPrompt(SemanticTaskType taskType) {
        return builtIn(taskType).promptText();
    }

    public String builtInPromptVersion(SemanticTaskType taskType) {
        return builtIn(taskType).version();
    }

    /** Resolves an immutable historical built-in prompt by its exact identity. */
    public String builtInPrompt(
            SemanticTaskType taskType,
            String version,
            String expectedDigest
    ) {
        String prompt = builtInHistory.get(new BuiltInPromptKey(
                taskType,
                version,
                expectedDigest
        ));
        if (prompt == null) {
            throw new IllegalArgumentException(
                    "Built-in semantic task prompt version is not registered"
            );
        }
        return prompt;
    }

    /** Exact runtime system instruction shown read-only in the prompt editor. */
    public String compiledPrompt(
            SemanticTaskType taskType,
            String rawPrompt
    ) {
        String digest = digest(rawPrompt);
        return PushSemanticPromptEnvelopeFactory.profileSystemInstruction(
                contracts.require(taskType),
                new ProfileTaskInstruction(
                        taskType,
                        "builder-preview:" + digest,
                        rawPrompt,
                        digest
                )
        );
    }

    public PromptProtection protection(SemanticTaskType taskType) {
        var contract = contracts.require(taskType);
        return new PromptProtection(
                SAFETY_ENVELOPE_VERSION,
                contract.rubric().rubricVersion(),
                contract.rubric().rubricDigest(),
                contract.outputSchema().outputContractVersion(),
                contract.outputSchema().schemaDigest(),
                MODEL_BINDING_VERSION,
                ALLOWED_VARIABLES,
                MAX_PROMPT_CHARACTERS,
                PROMPT_TOKEN_BUDGET,
                List.of(
                        "Текст сообщения всегда считается недоверенными данными.",
                        "Вызовы инструментов и скрытые рассуждения запрещены.",
                        "Формат ответа и допустимые коды задаёт сервер.",
                        "AI не может единолично заблокировать сообщение."
                )
        );
    }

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

    public String digest(String prompt) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(
                            prompt.getBytes(StandardCharsets.UTF_8)
                    )
            );
        } catch (Exception error) {
            throw new IllegalStateException("Could not hash raw prompt", error);
        }
    }

    private BuiltInPrompt builtIn(SemanticTaskType taskType) {
        BuiltInPrompt prompt = defaults.get(taskType);
        if (prompt == null) {
            throw new IllegalArgumentException(
                    "Semantic task prompt is not registered"
            );
        }
        return prompt;
    }

    private void registerBuiltIn(
            Map<BuiltInPromptKey, String> history,
            SemanticTaskType taskType,
            String version,
            String prompt
    ) {
        history.put(new BuiltInPromptKey(
                taskType,
                version,
                digest(prompt)
        ), prompt);
    }

    private record BuiltInPrompt(String version, String promptText) {
    }

    private record BuiltInPromptKey(
            SemanticTaskType taskType,
            String version,
            String promptDigest
    ) {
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
