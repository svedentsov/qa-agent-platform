package com.example.ragollama.tms.application.service.agents.support.prompt.impl;

import com.example.ragollama.tms.application.service.agents.support.prompt.AbstractPromptEnricher;
import com.example.ragollama.tms.application.service.agents.support.prompt.EnrichmentContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Обогатитель промпта историей взаимодействия.
 * <p>
 * При необходимости добавляет в промпт предыдущие сообщения и контекст
 * из текущей сессии/чата для поддержания непрерывности диалога.
 */
@Slf4j
@Component
public class HistoryEnricher extends AbstractPromptEnricher {

    // Интерфейс для загрузки истории - будет внедрен позже
    // private ChatHistoryService chatHistoryService;

    @Override
    public int getPriority() {
        return HISTORY_PRIORITY;
    }

    @Override
    public boolean canEnrich(EnrichmentContext context) {
        return requiresHistory(context);
    }

    @Override
    public Mono<String> enrich(String prompt, EnrichmentContext context) {
        if (!canEnrich(context)) {
            return Mono.just(prompt);
        }

        String sessionId = context.getSessionId();
        if (sessionId == null || sessionId.isBlank()) {
            return Mono.just(prompt);
        }

        // В реальной реализации здесь будет загрузка истории из сервиса
        // Пока возвращаем заглушку с инструкцией
        StringBuilder enrichment = new StringBuilder();
        
        enrichment.append("\n\n## История взаимодействия\n");
        enrichment.append("ID сессии: ").append(sessionId).append("\n");
        
        if (context.getMessageIds() != null && !context.getMessageIds().isEmpty()) {
            enrichment.append("Количество предыдущих сообщений: ")
                     .append(context.getMessageIds().size()).append("\n");
            enrichment.append("[Здесь будет автоматически загружена история сообщений]");
        } else {
            enrichment.append("Это первый запрос в данной сессии.");
        }

        log.debug("Enriching prompt with session history: {}", sessionId);

        return Mono.just(prompt + enrichment);
    }

    /*
     * Пример реальной реализации с историей чата:
     * 
     * @Autowired
     * public void setChatHistoryService(ChatHistoryService chatHistoryService) {
     *     this.chatHistoryService = chatHistoryService;
     * }
     * 
     * @Override
     * public Mono<String> enrich(String prompt, EnrichmentContext context) {
     *     if (!canEnrich(context)) {
     *         return Mono.just(prompt);
     *     }
     * 
     *     int maxMessages = 10; // количество последних сообщений
     *     
     *     return chatHistoryService.getMessages(context.getSessionId(), maxMessages)
     *         .flatMap(messages -> {
     *             if (messages.isEmpty()) {
     *                 return Mono.just(prompt);
     *             }
     *             
     *             StringBuilder enrichment = new StringBuilder();
     *             enrichment.append("\n\n## История взаимодействия\n");
     *             
     *             for (ChatMessage msg : messages) {
     *                 String role = msg.isFromUser() ? "Пользователь" : "Ассистент";
     *                 enrichment.append(String.format("\n%s: %s\n", role, msg.getContent()));
     *             }
     *             
     *             return Mono.just(prompt + enrichment);
     *         }).onErrorResume(e -> {
     *             log.error("Failed to load chat history: {}", e.getMessage());
     *             return Mono.just(prompt);
     *         });
     * }
     */
}
