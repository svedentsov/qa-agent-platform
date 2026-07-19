package com.svedentsov.qa.orchestration;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.datageneration.model.ConversationalAgentResponse;
import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.orchestration.conversation.AcceptTurnCommand;
import com.svedentsov.qa.orchestration.conversation.AcceptedUserTurn;
import com.svedentsov.qa.orchestration.conversation.AssistantPayload;
import com.svedentsov.qa.orchestration.conversation.ConversationSessionService;
import com.svedentsov.qa.orchestration.conversation.SaveTurnCommand;
import com.svedentsov.qa.orchestration.conversation.TurnAcceptanceService;
import com.svedentsov.qa.orchestration.conversation.TurnWriter;
import com.svedentsov.qa.orchestration.handlers.AssistantIntentHandler;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeContextKeys;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer;
import com.svedentsov.qa.tms.agent.skills.AgentSkillResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Описывает вложенный компонент Direct Invocation Handler, используемый в контуре универсального агентского workflow.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DirectInvocationUseCase implements AssistantIntentHandler {

    private static final Set<String> DETAILS_RENDERED_SEPARATELY = Set.of(
        "bugReportSummary",
        "code",
        "count",
        "data",
        "domain",
        "generatedTestCode",
        "generationType",
        "language",
        "response",
        "skillResult",
        "summary",
        "testData"
    );

    private final AgentPipelineExecutionService orchestratorService;
    private final ObjectMapper objectMapper;
    private final ConversationSessionService conversationSessionService;
    private final TurnAcceptanceService turnAcceptanceService;
    private final TurnWriter turnWriter;

    @Override
    public QueryIntent intent() {
        return QueryIntent.DIRECT_INVOCATION;
    }

    @Override
    public Mono<Void> execute(AssistantTurnRequest request, UUID taskId) {
        return handle(request, taskId).then();
    }

    @Override
    public Flux<AssistantStreamEvent> streamTurn(AssistantTurnRequest request, UUID taskId) {
        return Flux.concat(
            Flux.just(new AssistantStreamEvent.StatusUpdate("Выполняю агента...")),
            handle(request, taskId).flatMapMany(this::mapResultToStream)
        );
    }

    private Mono<AgentResult> handle(AssistantTurnRequest request, UUID taskId) {
        String fullQuery = trimSeparators(request.query());
        DirectCommand command = parseDirectCommand(fullQuery);
        String agentName = command.agentName();
        String userGoal = command.userGoal();
        log.info("Прямой вызов агента через команду '/'. Агент: '{}'. Цель: {}", agentName, userGoal);
        return conversationSessionService.findOrCreateSession(request.sessionId())
            .flatMap(session -> turnAcceptanceService.accept(new AcceptTurnCommand(
                    session.getSessionId(),
                    request.clientTurnId(),
                    request.parentMessageId(),
                    request.query(),
                    request.fileIds(),
                    request.knowledgePageIds(),
                    request.promptUsages(),
                    request.mode()
                ))
                .flatMap(acceptedTurn -> {
                    AssistantTurnRequest effectiveRequest = acceptedTurn.effectiveRequest(request);
                    return orchestratorService.runSingleAgent(
                            agentName,
                            buildDirectContext(effectiveRequest, fullQuery, agentName, userGoal)
                        )
                        .flatMap(result -> saveDirectTurn(acceptedTurn, taskId, result)
                            .thenReturn(result));
                }));
    }

    private DirectCommand parseDirectCommand(String fullQuery) {
        String commandText = trimSeparators(fullQuery.substring(1));
        int separatorIndex = findFirstSeparator(commandText);
        if (separatorIndex < 0) {
            return new DirectCommand(commandText, "");
        }
        String agentName = commandText.substring(0, separatorIndex);
        String userGoal = trimSeparators(commandText.substring(separatorIndex));
        return new DirectCommand(agentName, userGoal);
    }

    private String trimSeparators(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        int start = 0;
        int end = text.length();
        while (start < end && isCommandSeparator(text.charAt(start))) {
            start++;
        }
        while (end > start && isCommandSeparator(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(start, end);
    }

    private int findFirstSeparator(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (isCommandSeparator(text.charAt(i))) {
                return i;
            }
        }
        return -1;
    }

    private boolean isCommandSeparator(char current) {
        return Character.isWhitespace(current) || Character.isSpaceChar(current);
    }

    /**
     * Хранит компактный набор данных Direct Command, передаваемый внутри контура универсального агентского workflow.
     */
    private record DirectCommand(String agentName, String userGoal) {
    }

    private AgentContext buildDirectContext(AssistantTurnRequest request, String fullQuery, String agentName, String userGoal) {
        Map<String, Object> payload = new HashMap<>(AssistantTurnAgentContextFactory.from(request).payload());
        payload.put(AgentRuntimeContextKeys.QUERY, fullQuery);
        payload.put("directAgentName", agentName);
        payload.put("userGoal", userGoal);
        payload.put("message", userGoal);
        payload.put("userMessage", userGoal);
        payload.putIfAbsent("input", userGoal);
        payload.putIfAbsent("text", userGoal);
        payload.putIfAbsent("content", userGoal);
        payload.putIfAbsent(AgentRuntimeContextKeys.QUESTION, userGoal);
        payload.putIfAbsent(AgentRuntimeContextKeys.CONTEXT, directRequestContext(request, fullQuery, agentName, userGoal));
        if ("accessibility-auditor".equals(agentName)) {
            payload.putIfAbsent("htmlContent", extractHtmlContent(userGoal));
        }
        mergeJsonPayload(userGoal, payload);
        return AgentContext.builder()
            .sessionId(request.sessionId())
            .payload(payload)
            .build();
    }

    private Map<String, Object> directRequestContext(
        AssistantTurnRequest request,
        String fullQuery,
        String agentName,
        String userGoal
    ) {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put(AgentRuntimeContextKeys.QUERY, fullQuery);
        context.put("directAgentName", agentName);
        context.put("userGoal", userGoal);
        context.put("mode", request.mode() == null ? null : request.mode().name());
        if (request.context() != null && !request.context().isBlank()) {
            context.put("context", request.context());
        }
        return context;
    }

    private String extractHtmlContent(String userGoal) {
        if (userGoal == null || userGoal.isBlank()) {
            return "";
        }
        int firstTag = userGoal.indexOf('<');
        int lastTag = userGoal.lastIndexOf('>');
        if (firstTag >= 0 && lastTag > firstTag) {
            return userGoal.substring(firstTag, lastTag + 1);
        }
        return userGoal;
    }

    private void mergeJsonPayload(String userGoal, Map<String, Object> payload) {
        String trimmed = userGoal == null ? "" : userGoal.trim();
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            return;
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(trimmed, new TypeReference<>() {
            });
            Object arguments = parsed.get("arguments");
            if (arguments instanceof Map<?, ?> args) {
                args.forEach((key, value) -> {
                    if (key instanceof String stringKey) {
                        payload.put(stringKey, value);
                    }
                });
            } else {
                payload.putAll(parsed);
            }
        } catch (Exception e) {
            log.debug("Текст прямого вызова не является полезной нагрузкой JSON: {}",
                AgentRuntimeLogSanitizer.errorSummary(e));
        }
    }

    private Mono<Void> saveDirectTurn(
        AcceptedUserTurn acceptedTurn,
        UUID taskId,
        AgentResult result
    ) {
        return turnWriter.save(SaveTurnCommand.conversation(
                acceptedTurn,
                taskId,
                AssistantPayload.of(formatAssistantContent(result)),
                List.of()
            ))
            .then();
    }

    private String formatAssistantContent(AgentResult result) {
        StringBuilder content = new StringBuilder(primaryText(result));
        Map<String, Object> details = result.details() == null ? Map.of() : result.details();
        if (details.containsKey("bugReportSummary")) {
            appendJson(content, details.get("bugReportSummary"));
        }
        if (details.containsKey("testData")) {
            appendJson(content, details.get("testData"));
        }
        if (details.containsKey("response")) {
            appendConversationalPreview(content, details.get("response"));
        }
        appendRemainingStructuredDetails(content, details);
        if (details.containsKey("generatedTestCode") || details.containsKey("code")) {
            Object codeValue = details.getOrDefault("generatedTestCode", details.get("code"));
            if (codeValue instanceof String code && !code.isBlank()) {
                String language = String.valueOf(details.getOrDefault("language", "java"));
                content.append("\n\n```").append(language).append('\n').append(code).append("\n```");
            }
        }
        return content.toString();
    }

    private String summaryOrStatus(AgentResult result) {
        return AgentResultText.summaryOrStatus(result);
    }

    private String primaryText(AgentResult result) {
        Map<String, Object> details = result.details() == null ? Map.of() : result.details();
        String skillText = extractSkillResultText(details.get("skillResult"));
        if (skillText != null) {
            return skillText;
        }
        String nestedSkillText = extractNestedSkillText(details.get("data"));
        if (nestedSkillText != null) {
            return nestedSkillText;
        }
        String responseText = stringValue(details.get("response"));
        if (responseText != null) {
            return responseText;
        }
        String summaryText = stringValue(details.get("summary"));
        if (summaryText != null) {
            return summaryText;
        }
        return summaryOrStatus(result);
    }

    private String extractNestedSkillText(Object rawData) {
        if (!(rawData instanceof Map<?, ?> data)) {
            return null;
        }

        String directResponse = stringValue(data.get("response"));
        if (directResponse != null) {
            return directResponse;
        }
        String directSummary = stringValue(data.get("summary"));
        if (directSummary != null) {
            return directSummary;
        }
        String directMessage = stringValue(data.get("message"));
        if (directMessage != null) {
            return directMessage;
        }

        Object resultsObject = data.get("results");
        if (resultsObject instanceof Map<?, ?> results) {
            for (Object resultValue : results.values()) {
                if (resultValue instanceof Map<?, ?> resultMap) {
                    String skillText = extractSkillResultText(resultMap.get("skillResult"));
                    if (skillText != null) {
                        return skillText;
                    }
                    String nestedText = extractNestedSkillText(resultMap.get("data"));
                    if (nestedText != null) {
                        return nestedText;
                    }
                }
            }
        }

        return null;
    }

    private String extractSkillResultText(Object rawSkillResult) {
        if (rawSkillResult instanceof AgentSkillResult skillResult) {
            if (!skillResult.isSuccess()) {
                return stringValue(skillResult.getErrorMessage());
            }
            Map<String, Object> data = skillResult.getData() == null ? Map.of() : skillResult.getData();
            String response = stringValue(data.get("response"));
            if (response != null) {
                return response;
            }
            String summary = stringValue(data.get("summary"));
            if (summary != null) {
                return summary;
            }
            return stringValue(data.get("message"));
        }
        if (rawSkillResult instanceof Map<?, ?> map) {
            Object dataObject = map.get("data");
            if (dataObject instanceof Map<?, ?> data) {
                String response = stringValue(data.get("response"));
                if (response != null) {
                    return response;
                }
                String summary = stringValue(data.get("summary"));
                if (summary != null) {
                    return summary;
                }
                return stringValue(data.get("message"));
            }
            return stringValue(map.get("errorMessage"));
        }
        return null;
    }

    private String stringValue(Object value) {
        if (value instanceof String text && !text.isBlank()) {
            return text;
        }
        return null;
    }

    private void appendJson(StringBuilder content, Object value) {
        try {
            String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(value);
            content.append("\n\n```json\n").append(json).append("\n```");
        } catch (Exception e) {
            log.warn("Ошибка сериализации деталей агента: {}", AgentRuntimeLogSanitizer.errorSummary(e));
        }
    }

    private void appendConversationalPreview(StringBuilder content, Object rawResponse) {
        Object preview = extractConversationalPreview(rawResponse);
        if (preview instanceof Collection<?> collection && !collection.isEmpty()) {
            appendJson(content, preview);
        }
    }

    private void appendRemainingStructuredDetails(StringBuilder content, Map<String, Object> details) {
        Map<String, Object> remainingDetails = remainingStructuredDetails(details);
        if (!remainingDetails.isEmpty()) {
            appendJson(content, remainingDetails);
        }
    }

    private Map<String, Object> remainingStructuredDetails(Map<String, Object> details) {
        Map<String, Object> remaining = new LinkedHashMap<>();
        details.forEach((key, value) -> {
            if (!DETAILS_RENDERED_SEPARATELY.contains(key) && isStructuredDetail(value)) {
                remaining.put(key, value);
            }
        });
        return remaining;
    }

    private boolean isStructuredDetail(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof String text) {
            return !text.isBlank();
        }
        if (value instanceof Number || value instanceof Boolean || value instanceof Character || value instanceof Enum<?>) {
            return false;
        }
        return true;
    }

    private Object extractConversationalPreview(Object rawResponse) {
        if (rawResponse instanceof ConversationalAgentResponse response) {
            return response.getDataPreview();
        }
        if (rawResponse instanceof Map<?, ?> responseMap) {
            return responseMap.get("dataPreview");
        }
        return null;
    }

    private Flux<AssistantStreamEvent> mapResultToStream(AgentResult result) {
        Flux<AssistantStreamEvent> responseFlux = Flux.just(new AssistantStreamEvent.Content(primaryText(result)));
        var details = result.details() == null ? Map.<String, Object>of() : result.details();
        if (details.containsKey("generatedTestCode") || details.containsKey("code")) {
            String code = (String) details.getOrDefault("generatedTestCode", details.get("code"));
            String lang = (String) details.getOrDefault("language", "java");
            responseFlux = responseFlux.concatWith(Flux.just(new AssistantStreamEvent.Code(code, lang, null)));
        }
        if (details.containsKey("bugReportSummary")) {
            try {
                String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(details.get("bugReportSummary"));
                responseFlux = responseFlux.concatWith(Flux.just(new AssistantStreamEvent.Content("\n```json\n" + json + "\n```")));
            } catch (Exception e) {
                log.warn("Ошибка сериализации отчета: {}", AgentRuntimeLogSanitizer.errorSummary(e));
            }
        }
        if (details.containsKey("testData")) {
            try {
                String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(details.get("testData"));
                responseFlux = responseFlux.concatWith(Flux.just(new AssistantStreamEvent.Content("\n\n```json\n" + json + "\n```")));
            } catch (Exception e) {
                log.warn("Ошибка сериализации тестовых данных агента: {}", AgentRuntimeLogSanitizer.errorSummary(e));
            }
        }
        Map<String, Object> remainingDetails = remainingStructuredDetails(details);
        if (!remainingDetails.isEmpty()) {
            try {
                String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(remainingDetails);
                responseFlux = responseFlux.concatWith(Flux.just(new AssistantStreamEvent.Content("\n\n```json\n" + json + "\n```")));
            } catch (Exception e) {
                log.warn("Ошибка сериализации структурированных деталей агента: {}",
                    AgentRuntimeLogSanitizer.errorSummary(e));
            }
        }
        Object preview = extractConversationalPreview(details.get("response"));
        if (preview instanceof Collection<?> collection && !collection.isEmpty()) {
            try {
                String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(preview);
                responseFlux = responseFlux.concatWith(Flux.just(new AssistantStreamEvent.Content("\n\n```json\n" + json + "\n```")));
            } catch (Exception e) {
                log.warn("Ошибка сериализации превью данных агента: {}", AgentRuntimeLogSanitizer.errorSummary(e));
            }
        }

        return responseFlux.concatWith(Flux.just(new AssistantStreamEvent.Done(
            "Выполнение команды для агента " + result.agentName() + " завершено.")));
    }
}
