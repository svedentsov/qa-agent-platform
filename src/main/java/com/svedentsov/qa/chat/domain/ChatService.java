package com.svedentsov.qa.chat.domain;

import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.config.properties.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.function.Tuple2;

import java.util.List;

@Service
@Slf4j
@RequiredArgsConstructor
public class ChatService {

    private final LlmClient llmClient;
    private final AppProperties appProperties;

    public Mono<Tuple2<String, Prompt>> processChatRequestAsync(List<Message> history) {
        return processChatRequestAsync(history, null);
    }

    public Mono<Tuple2<String, Prompt>> processChatRequestAsync(List<Message> history, String modelName) {
        log.info("Обработка 'чистого' асинхронного запроса в чат.");
        Prompt prompt = new Prompt(history);
        return llmClient.callChat(
                prompt,
                ModelCapability.BALANCED,
                false,
                false,
                modelName,
                appProperties.chat().maxOutputTokens()
        );
    }

    public Flux<String> processChatRequestStream(Prompt prompt) {
        return processChatRequestStream(prompt, null);
    }

    public Flux<String> processChatRequestStream(Prompt prompt, String modelName) {
        log.info("Обработка 'чистого' потокового запроса в чат.");
        return llmClient.streamChat(
                prompt,
                ModelCapability.BALANCED,
                false,
                modelName,
                appProperties.chat().maxOutputTokens()
        );
    }

    public Flux<ChatResponse> processChatRequestStreamFullResponse(Prompt prompt) {
        return processChatRequestStreamFullResponse(prompt, null);
    }

    public Flux<ChatResponse> processChatRequestStreamFullResponse(Prompt prompt, String modelName) {
        log.info("Обработка 'чистого' потокового запроса в чат с метаданными.");
        return llmClient.streamChatResponse(
                prompt,
                ModelCapability.BALANCED,
                true,
                modelName,
                appProperties.chat().maxOutputTokens()
        );
    }
}
