package com.svedentsov.qa.orchestration.runtime.planning;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionRepairDetails;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeFinalAnswerArguments;
import com.svedentsov.qa.orchestration.runtime.AgentContextReference;
import com.svedentsov.qa.orchestration.runtime.AgentContextReferenceType;
import com.svedentsov.qa.orchestration.runtime.AgentContextReferences;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Разбирает ответ нативного для модели планировщика и превращает некорректные решения
 * в контролируемый сигнал исправления агентской среды.
 *
 * <p>Сервис держит в одном месте извлечение JSON, адаптацию нативных структур вызова инструментов провайдера
 * и диагностику исправления. Это оставляет основной планировщик
 * ответственным только за вызов модели, проверку результата и резервный сценарий.</p>
 */
final class AgentRuntimeDecisionRepairService {

    private static final int RAW_RESPONSE_PREVIEW_LIMIT = 500;
    private static final String SAFE_CLARIFICATION_ANSWER =
            "Уточните, пожалуйста, недостающие параметры запроса, чтобы действие можно было выполнить безопасно.";
    private static final Pattern LATIN_PHRASE_PATTERN =
            Pattern.compile("\\b[A-Za-z][A-Za-z0-9+.#_-]*(?:\\s+[A-Za-z][A-Za-z0-9+.#_-]*)+\\b");
    private static final Pattern EXPLICIT_ASCII_OUTPUT_FIELD_PATTERN = Pattern.compile(
            "\\b([A-Z][A-Z0-9_]{1,31})\\s*[=:]\\s*<[^>\\r\\n]+>"
    );
    private static final Pattern ASCII_SCALAR_ANSWER_PATTERN = Pattern.compile(
            "[A-Za-z0-9][A-Za-z0-9._:/+#@-]{0,127}"
    );

    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final AgentRuntimePlannerDecisionMapper decisionMapper;
    private final AgentRuntimeProviderDecisionAdapter providerDecisionAdapter;

    AgentRuntimeDecisionRepairService(
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentRuntimePlannerDecisionMapper decisionMapper,
            AgentRuntimeProviderDecisionAdapter providerDecisionAdapter
    ) {
        this.objectMapper = objectMapper == null ? new ObjectMapper() : objectMapper;
        this.jsonExtractorUtil = jsonExtractorUtil == null
                ? new JsonExtractorUtil(this.objectMapper)
                : jsonExtractorUtil;
        this.decisionMapper = decisionMapper == null
                ? new AgentRuntimePlannerDecisionMapper(new AgentRuntimePlannerCapabilityLookup())
                : decisionMapper;
        this.providerDecisionAdapter = java.util.Objects.requireNonNull(
                providerDecisionAdapter,
                "providerDecisionAdapter"
        );
    }

    AgentRuntimeDecision parseDecision(String response, AgentRuntimeState state) {
        try {
            if (looksLikeContentPolicyBlock(response)) {
                throw repair(
                        "Планировщик вернул детерминированный отказ по политике контента.",
                        AgentRuntimeDecisionRepairDetails.contentPolicyBlock(abbreviate(response)).toMap()
                );
            }
            String json = jsonExtractorUtil.extractJsonBlock(response);
            if (json.isBlank()) {
                AgentRuntimeDecision plainAnswer = plainTextFinalAnswerOrNull(response);
                if (plainAnswer != null) {
                    return plainAnswer;
                }
            }
            JsonNode root = objectMapper.readTree(json);
            if (root == null || !root.isObject()) {
                throw repair(
                        "Планировщик вернул некорректное JSON-решение.",
                        AgentRuntimeDecisionRepairDetails.invalidDecisionObject(
                                "Ожидался JSON-объект решения, получено "
                                        + (root == null ? "null" : root.getNodeType().name()),
                                abbreviate(response)
                        ).toMap()
                );
            }
            AgentRuntimeDecision clarification = clarificationDecisionOrNull(root);
            if (clarification != null) {
                return clarification;
            }
            AgentRuntimePlannerDecisionDto dto = providerDecisionAdapter.adapt(root);
            if (dto == null) {
                dto = aliasedDecisionTypeOrNull(root);
            }
            if (dto == null) {
                dto = answerOnlyDecisionOrNull(root, null);
            }
            if (dto == null) {
                dto = decisionDtoFromObject(root);
                AgentRuntimePlannerDecisionDto answerOnlyDto = answerOnlyDecisionOrNull(root, dto);
                if (answerOnlyDto != null) {
                    dto = answerOnlyDto;
                }
            }
            AgentRuntimePlannerDecisionDto answerAliasDto = finalAnswerTypeAliasOrNull(root, dto);
            if (answerAliasDto != null) {
                dto = answerAliasDto;
            }
            AgentRuntimeDecision decision = decisionMapper.toDecision(dto, state.catalog());
            validateFinalAnswerMatchesQuery(decision, state);
            return decision;
        } catch (AgentRuntimePlannerRepairException error) {
            throw error;
        } catch (JsonProcessingException | IllegalArgumentException error) {
            AgentRuntimeDecision plainAnswer = plainTextFinalAnswerOrNull(response);
            if (plainAnswer != null) {
                return plainAnswer;
            }
            throw repair(
                    "Планировщик вернул некорректное JSON-решение.",
                    AgentRuntimeDecisionRepairDetails.invalidJson(error, abbreviate(response)).toMap()
            );
        }
    }

    private AgentRuntimePlannerDecisionDto decisionDtoFromObject(JsonNode root) {
        return new AgentRuntimePlannerDecisionDto(
                firstText(root, "type"),
                firstText(root, "target"),
                objectMap(root.get("arguments")),
                firstText(root, "rationale", "reason")
        );
    }

    private AgentRuntimeDecision clarificationDecisionOrNull(JsonNode root) {
        String rawType = firstText(
                root,
                "type",
                "decisionType",
                "decision_type",
                "actionType",
                "action_type",
                "action"
        );
        String normalized = rawType.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        if (!"ASK_CLARIFICATION".equals(normalized)) {
            return null;
        }
        return new AgentRuntimeDecision(
                AgentRuntimeDecisionType.CONTROLLED_STOP,
                null,
                Map.of("answer", SAFE_CLARIFICATION_ANSWER, "clarification", true),
                "Планировщик запросил уточнение; инструментальное действие не выполнялось."
        );
    }

    private AgentRuntimePlannerDecisionDto aliasedDecisionTypeOrNull(JsonNode root) {
        if (root == null || !root.isObject() || hasNonBlankText(root, "type")) {
            return null;
        }
        String rawType = firstText(
                root,
                "decisionType",
                "decision_type",
                "actionType",
                "action_type",
                "action",
                "decision",
                "nextAction",
                "next_action"
        );
        if (!hasNonBlank(rawType)) {
            return null;
        }
        String normalizedType = normalizedDecisionType(rawType);
        String type = hasNonBlank(normalizedType) ? normalizedType : rawType.trim();
        Map<String, Object> arguments = new LinkedHashMap<>(objectMap(root.get("arguments")));
        String answer = firstAnswerCandidate(root);
        if (hasNonBlank(answer) && !hasAnswerArgument(arguments)) {
            arguments.put("answer", answer);
        }
        return new AgentRuntimePlannerDecisionDto(
                type,
                firstText(root, "target"),
                arguments,
                firstText(root, "rationale", "reason")
        );
    }

    private AgentRuntimePlannerDecisionDto answerOnlyDecisionOrNull(JsonNode root, AgentRuntimePlannerDecisionDto dto) {
        if (root == null
                || !root.isObject()
                || hasNonBlankText(root, "type")
                || hasNonBlank(dto == null ? null : dto.type())
                || hasActionMarker(root)) {
            return null;
        }
        String answer = firstAnswerCandidate(root.get("arguments"));
        if (!hasNonBlank(answer)) {
            answer = firstAnswerCandidate(root);
        }
        if (!looksLikePlainFinalAnswer(answer)) {
            return null;
        }
        String rationale = firstText(root, "rationale", "reason");
        return new AgentRuntimePlannerDecisionDto("FINAL_ANSWER", null, Map.of("answer", answer), rationale);
    }

    private AgentRuntimePlannerDecisionDto finalAnswerTypeAliasOrNull(JsonNode root, AgentRuntimePlannerDecisionDto dto) {
        if (root == null || !root.isObject() || dto == null || !answerLikeTypeAlias(dto.type())) {
            return null;
        }
        String answer = firstAnswerCandidate(root.get("arguments"));
        if (!hasNonBlank(answer)) {
            answer = firstAnswerCandidate(root);
        }
        if (!looksLikePlainFinalAnswer(answer)) {
            return null;
        }
        Map<String, Object> arguments = new LinkedHashMap<>(AgentRuntimePlannerDecisionArguments.from(dto).values());
        if (!hasAnswerArgument(arguments)) {
            arguments.put("answer", answer);
        }
        return new AgentRuntimePlannerDecisionDto(
                "FINAL_ANSWER",
                null,
                arguments,
                firstNonBlank(dto.rationale(), firstText(root, "rationale", "reason"))
        );
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> objectMap(JsonNode node) {
        if (node == null || !node.isObject()) {
            return Map.of();
        }
        return objectMapper.convertValue(node, Map.class);
    }

    private boolean hasAnswerArgument(Map<String, Object> arguments) {
        if (arguments == null || arguments.isEmpty()) {
            return false;
        }
        return arguments.containsKey("answer")
                || arguments.containsKey("response")
                || arguments.containsKey("finalAnswer")
                || arguments.containsKey("final_answer")
                || arguments.containsKey("content")
                || arguments.containsKey("text")
                || arguments.containsKey("message")
                || arguments.containsKey("solution")
                || arguments.containsKey("result")
                || arguments.containsKey("output");
    }

    private String firstAnswerCandidate(JsonNode node) {
        return firstText(
                node,
                "answer",
                "response",
                "finalAnswer",
                "final_answer",
                "content",
                "text",
                "message",
                "solution",
                "result",
                "output"
        );
    }

    private String firstText(JsonNode node, String... fields) {
        if (node == null || !node.isObject()) {
            return "";
        }
        for (String field : fields) {
            String value = textValue(node.get(field));
            if (hasNonBlank(value)) {
                return value;
            }
        }
        return "";
    }

    private String textValue(JsonNode node) {
        if (node == null || node.isNull() || !node.isTextual()) {
            return "";
        }
        return node.asText().trim();
    }

    private boolean hasActionMarker(JsonNode root) {
        return hasProviderToolMarker(root)
                || hasActionField(root)
                || hasArgumentActionMarker(root.get("arguments"));
    }

    private boolean hasArgumentActionMarker(JsonNode arguments) {
        if (arguments == null || !arguments.isObject()) {
            return false;
        }
        return hasProviderToolMarker(arguments)
                || hasActionField(arguments)
                || hasNonBlankText(arguments, "command")
                || hasNonBlankText(arguments, "agent")
                || hasNonBlankText(arguments, "capability")
                || hasNonBlankText(arguments, "pipeline");
    }

    private boolean hasProviderToolMarker(JsonNode node) {
        return providerDecisionAdapter.supports(node);
    }

    private boolean hasActionField(JsonNode node) {
        return hasNonBlankText(node, "target")
                || hasNonBlankText(node, "action")
                || hasNonBlankText(node, "name");
    }

    private boolean hasNonBlankText(JsonNode node, String field) {
        return node != null && node.isObject() && hasNonBlank(textValue(node.get(field)));
    }

    private boolean hasNonBlank(String value) {
        return value != null && !value.isBlank();
    }

    private String normalizedDecisionType(String value) {
        if (!hasNonBlank(value)) {
            return "";
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        try {
            return AgentRuntimeDecisionType.valueOf(normalized).name();
        } catch (IllegalArgumentException error) {
            return "";
        }
    }

    private boolean answerLikeTypeAlias(String value) {
        if (!hasNonBlank(value)) {
            return false;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        return normalized.equals("ANSWER")
                || normalized.equals("RESPONSE")
                || normalized.equals("FINAL")
                || normalized.equals("FINALANSWER")
                || normalized.equals("FINAL_RESPONSE")
                || normalized.equals("DIRECT_ANSWER")
                || normalized.equals("CAPABILITYSOLUTION")
                || normalized.equals("CAPABILITY_SOLUTION")
                || normalized.equals("PLAN");
    }

    private String firstNonBlank(String first, String second) {
        return hasNonBlank(first) ? first : second;
    }

    private boolean looksLikeContentPolicyBlock(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String normalized = value.toLowerCase(Locale.ROOT);
        return normalized.contains("content policy")
                || normalized.contains("safety policy")
                || normalized.contains("policy violation")
                || normalized.contains("blocked by policy");
    }

    private AgentRuntimeDecision plainTextFinalAnswerOrNull(String value) {
        String answer = normalizePlainAnswer(value);
        if (!looksLikePlainFinalAnswer(answer)) {
            return null;
        }
        return AgentRuntimeDecision.finalAnswer(answer);
    }

    private void validateFinalAnswerMatchesQuery(AgentRuntimeDecision decision, AgentRuntimeState state) {
        if (decision == null || decision.type() != AgentRuntimeDecisionType.FINAL_ANSWER || state == null || state.request() == null) {
            return;
        }
        String query = state.request().query();
        String answer = AgentRuntimeFinalAnswerArguments.answerOrEmptyFrom(decision);
        if (!hasNonBlank(query) || !hasNonBlank(answer)) {
            return;
        }
        String issue = finalAnswerIssue(query, answer, state);
        if (issue == null) {
            return;
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("decisionType", AgentRuntimeDecisionType.FINAL_ANSWER.name());
        details.put("repairCode", repairCodeForFinalAnswerIssue(issue));
        details.put("answerIssue", issue);
        details.put("answerLength", answer.length());
        List<String> contextReferenceTypes = contextReferenceTypes(state);
        if (!contextReferenceTypes.isEmpty()) {
            details.put("contextReferenceTypes", contextReferenceTypes);
        }
        String querySubject = firstRequiredLatinPhrase(query);
        if (hasNonBlank(querySubject)) {
            details.put("querySubject", querySubject);
        }
        throw repair(
                "Planner returned a final answer that does not answer the current user query.",
                details
        );
    }

    private String finalAnswerIssue(String query, String answer, AgentRuntimeState state) {
        if (requiresReferencedSourceEvidence(query, state) && !hasReferencedSourceEvidenceObservation(state)) {
            return "MISSING_CONTEXT_EVIDENCE";
        }
        boolean evidencedAsciiScalar = matchesEvidencedAsciiScalarExtraction(query, answer, state);
        if (queryNeedsCyrillicAnswer(query)
                && !containsCyrillic(answer)
                && !matchesExplicitAsciiOutputTemplate(query, answer)
                && !evidencedAsciiScalar) {
            return "LANGUAGE_MISMATCH";
        }
        if (asksForOneSentence(query) && sentenceCount(answer) > 2) {
            return "SENTENCE_COUNT_MISMATCH";
        }
        String querySubject = firstRequiredLatinPhrase(query);
        if (!evidencedAsciiScalar
                && hasNonBlank(querySubject)
                && !containsAllLatinSubjectTokens(answer, querySubject)) {
            return "MISSING_QUERY_SUBJECT";
        }
        return null;
    }

    private String repairCodeForFinalAnswerIssue(String issue) {
        if ("MISSING_CONTEXT_EVIDENCE".equals(issue)) {
            return "FINAL_ANSWER_MISSING_CONTEXT_EVIDENCE";
        }
        return "FINAL_ANSWER_OFF_QUERY";
    }

    private boolean requiresReferencedSourceEvidence(String query, AgentRuntimeState state) {
        return asksForReferencedSourceContent(query) && hasReadableContextReference(state);
    }

    private boolean asksForReferencedSourceContent(String query) {
        if (!hasNonBlank(query)) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return normalized.contains("http://")
                || normalized.contains("https://")
                || normalized.contains("содерж")
                || normalized.contains("детал")
                || normalized.contains("покажи")
                || normalized.contains("прочитай")
                || normalized.contains("content")
                || normalized.contains("details")
                || normalized.contains("read")
                || normalized.contains("show");
    }

    private boolean hasReadableContextReference(AgentRuntimeState state) {
        return !contextReferenceTypes(state).isEmpty();
    }

    private List<String> contextReferenceTypes(AgentRuntimeState state) {
        if (state == null || state.context() == null || state.context().payload() == null) {
            return List.of();
        }
        Object referencesValue = state.context().payload().get(AgentTurnContextBuilder.CONTEXT_REFERENCES_KEY);
        if (referencesValue instanceof AgentContextReferences references) {
            return references.references().stream()
                    .filter(this::isReadableContextReference)
                    .map(reference -> reference.type().name())
                    .distinct()
                    .toList();
        }
        Object rawReferences = mapValue(referencesValue, "references");
        if (!(rawReferences instanceof List<?> items)) {
            return List.of();
        }
        return items.stream()
                .map(item -> firstNonBlankString(mapValue(item, "type")))
                .filter(this::hasNonBlank)
                .filter(this::isReadableContextReferenceType)
                .distinct()
                .toList();
    }

    private boolean isReadableContextReference(AgentContextReference reference) {
        if (reference == null) {
            return false;
        }
        return isReadableContextReferenceType(reference.type().name());
    }

    private boolean isReadableContextReferenceType(String type) {
        if (!hasNonBlank(type)) {
            return false;
        }
        String normalized = type.trim().toUpperCase(Locale.ROOT);
        return !AgentContextReferenceType.SESSION.name().equals(normalized)
                && !AgentContextReferenceType.INLINE_CONTEXT.name().equals(normalized);
    }

    private boolean hasReferencedSourceEvidenceObservation(AgentRuntimeState state) {
        if (state == null || state.observations() == null || state.observations().isEmpty()) {
            return false;
        }
        return state.observations().stream().anyMatch(this::isReferencedSourceEvidenceObservation);
    }

    private boolean isReferencedSourceEvidenceObservation(AgentRuntimeObservation observation) {
        if (observation == null) {
            return false;
        }
        if (observation.status() != AgentRuntimeObservation.Status.SUCCESS) {
            return false;
        }
        if ("CALL_RAG".equals(observation.capabilityName())) {
            return true;
        }
        if (observation.details() == null) {
            return false;
        }
        return observation.status() == AgentRuntimeObservation.Status.SUCCESS
                && (observation.details().get("evidenceType") != null
                || observation.details().get("sources") != null
                || observation.details().get("sourceCount") != null);
    }

    private String firstNonBlankString(Object value) {
        return value == null ? "" : value.toString().trim();
    }

    private Object mapValue(Object source, String key) {
        if (!(source instanceof Map<?, ?> map) || key == null) {
            return null;
        }
        return map.get(key);
    }

    private boolean queryNeedsCyrillicAnswer(String query) {
        if (!containsCyrillic(query)) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return !normalized.contains("на английском")
                && !normalized.contains("по-английски")
                && !normalized.contains("in english")
                && !normalized.contains("answer in english");
    }

    /**
     * A Cyrillic instruction can intentionally require an ASCII-only extractive result, for
     * example {@code MARKER=<literal>} and {@code OWNER=<name>}. Treat that as a language match
     * only when every explicit field from the user's template is present at the start of its own
     * answer line; unrelated English prose remains rejected by the normal language guard.
     */
    private boolean matchesExplicitAsciiOutputTemplate(String query, String answer) {
        if (!hasNonBlank(query) || !hasNonBlank(answer)) {
            return false;
        }
        Matcher matcher = EXPLICIT_ASCII_OUTPUT_FIELD_PATTERN.matcher(query);
        LinkedHashSet<String> requiredFields = new LinkedHashSet<>();
        while (matcher.find()) {
            requiredFields.add(matcher.group(1));
        }
        if (requiredFields.isEmpty()) {
            return false;
        }
        for (String field : requiredFields) {
            Pattern answerField = Pattern.compile(
                    "(?m)^\\s*" + Pattern.quote(field) + "\\s*[=:]"
            );
            if (!answerField.matcher(answer).find()) {
                return false;
            }
        }
        return true;
    }

    /**
     * An evidence-backed extraction can legitimately be an ASCII-only scalar even when the
     * instruction is in Russian: a service tier, identifier, version, region, marker, or code.
     * Keep this exception deliberately narrow so that English prose cannot bypass the language
     * and off-query guards.
     */
    private boolean matchesEvidencedAsciiScalarExtraction(
            String query,
            String answer,
            AgentRuntimeState state
    ) {
        if (!hasNonBlank(query)
                || !hasNonBlank(answer)
                || containsCyrillic(answer)
                || !ASCII_SCALAR_ANSWER_PATTERN.matcher(answer.trim()).matches()
                || !hasReferencedSourceEvidenceObservation(state)) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        return normalized.contains("точным значением")
                || normalized.contains("только значение")
                || normalized.contains("только значением")
                || normalized.contains("ровно значение")
                || normalized.contains("exact value")
                || normalized.contains("value only");
    }

    private boolean asksForOneSentence(String query) {
        String normalized = query.toLowerCase(Locale.ROOT);
        return normalized.contains("одним предложением")
                || normalized.contains("одно предложение")
                || normalized.contains("one sentence");
    }

    private int sentenceCount(String value) {
        if (value == null || value.isBlank()) {
            return 0;
        }
        String[] parts = value.trim().split("[.!?]+");
        int count = 0;
        for (String part : parts) {
            if (!part.isBlank()) {
                count++;
            }
        }
        return count;
    }

    private String firstRequiredLatinPhrase(String query) {
        if (query == null || query.isBlank()) {
            return "";
        }
        if (!containsCyrillic(query)) {
            return "";
        }
        Matcher matcher = LATIN_PHRASE_PATTERN.matcher(query);
        while (matcher.find()) {
            String phrase = matcher.group().trim();
            List<String> tokens = latinTokens(phrase);
            if (tokens.size() >= 2 && tokens.stream().anyMatch(this::distinctiveLatinToken)) {
                return phrase;
            }
        }
        return "";
    }

    private boolean distinctiveLatinToken(String token) {
        if (!hasNonBlank(token)) {
            return false;
        }
        boolean allCaps = token.length() >= 2 && token.equals(token.toUpperCase(Locale.ROOT));
        boolean hasTechnicalMarker = token.codePoints().anyMatch(Character::isDigit)
                || token.contains("+")
                || token.contains("#")
                || token.contains(".")
                || token.contains("_")
                || token.contains("-");
        boolean startsUpper = Character.isUpperCase(token.codePointAt(0));
        return allCaps || hasTechnicalMarker || startsUpper;
    }

    private boolean containsAllLatinSubjectTokens(String answer, String phrase) {
        if (!hasNonBlank(answer) || !hasNonBlank(phrase)) {
            return true;
        }
        String normalizedAnswer = answer.toLowerCase(Locale.ROOT);
        for (String token : latinTokens(phrase)) {
            if (!normalizedAnswer.contains(token.toLowerCase(Locale.ROOT))) {
                return false;
            }
        }
        return true;
    }

    private List<String> latinTokens(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        String[] rawTokens = value.trim().split("\\s+");
        List<String> tokens = new ArrayList<>();
        for (String rawToken : rawTokens) {
            String token = rawToken.replaceAll("^[^A-Za-z0-9+.#_-]+|[^A-Za-z0-9+.#_-]+$", "");
            if (!token.isBlank()) {
                tokens.add(token);
            }
        }
        return tokens;
    }

    private boolean containsCyrillic(String value) {
        return value != null && value.codePoints().anyMatch(codePoint -> {
            Character.UnicodeBlock block = Character.UnicodeBlock.of(codePoint);
            return block == Character.UnicodeBlock.CYRILLIC
                    || block == Character.UnicodeBlock.CYRILLIC_SUPPLEMENTARY
                    || block == Character.UnicodeBlock.CYRILLIC_EXTENDED_A
                    || block == Character.UnicodeBlock.CYRILLIC_EXTENDED_B
                    || block == Character.UnicodeBlock.CYRILLIC_EXTENDED_C;
        });
    }

    private String normalizePlainAnswer(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        if (trimmed.startsWith("```") && trimmed.endsWith("```")) {
            String fenced = trimmed.substring(3, trimmed.length() - 3).trim();
            int firstLineEnd = fenced.indexOf('\n');
            if (firstLineEnd > 0) {
                String language = fenced.substring(0, firstLineEnd).trim().toLowerCase(Locale.ROOT);
                if (language.matches("[a-z0-9_-]+")) {
                    fenced = fenced.substring(firstLineEnd + 1).trim();
                }
            }
            trimmed = fenced;
        }
        return trimmed;
    }

    private boolean looksLikePlainFinalAnswer(String value) {
        if (value == null || value.isBlank() || value.length() < 20) {
            return false;
        }
        String normalized = value.toLowerCase(Locale.ROOT);
        if (containsStructuredPayloadMarker(value, normalized) || containsRepairMarker(normalized)) {
            return false;
        }
        return containsLetter(value) && wordCount(value) >= 4;
    }

    private boolean containsStructuredPayloadMarker(String value, String normalized) {
        return value.contains("{")
                || value.contains("}")
                || value.contains("[")
                || value.contains("]")
                || AgentRuntimeProviderDecisionAdapter.containsSerializedToolCall(value)
                || normalized.contains("\"type\"")
                || normalized.contains("final_answer")
                || normalized.contains("capability_search")
                || normalized.contains("capability_describe")
                || normalized.contains("session_search")
                || normalized.contains("skill_view")
                || normalized.contains("memory_propose")
                || normalized.contains("skill_update_propose")
                || normalized.contains("call_agent")
                || normalized.contains("delegate_task")
                || normalized.contains("call_pipeline")
                || normalized.contains("deterministic_command")
                || normalized.contains("call_rag")
                || normalized.contains("fallback_to_workflow");
    }

    private boolean containsRepairMarker(String normalized) {
        return normalized.contains("runtime_planner_repair")
                || normalized.contains("planner decision")
                || normalized.contains("planner returned")
                || normalized.contains("planner repair")
                || normalized.contains("previous planner output is invalid")
                || normalized.contains("fresh valid planner json object")
                || normalized.contains("not a planner decision")
                || normalized.contains("invalid json")
                || normalized.contains("malformed json")
                || normalized.contains("repairable");
    }

    private boolean containsLetter(String value) {
        return value.codePoints().anyMatch(Character::isLetter);
    }

    private int wordCount(String value) {
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return 0;
        }
        return trimmed.split("\\s+").length;
    }

    private AgentRuntimePlannerRepairException repair(String summary, Map<String, Object> details) {
        return new AgentRuntimePlannerRepairException(summary, details);
    }

    private String abbreviate(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        if (trimmed.length() <= RAW_RESPONSE_PREVIEW_LIMIT) {
            return trimmed;
        }
        return trimmed.substring(0, RAW_RESPONSE_PREVIEW_LIMIT) + "...";
    }
}

