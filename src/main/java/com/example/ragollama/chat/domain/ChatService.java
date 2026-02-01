package com.example.ragollama.chat.domain;

import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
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

    public Mono<Tuple2<String, Prompt>> processChatRequestAsync(List<Message> history) {
        log.info("Обработка 'чистого' асинхронного запроса в чат.");
        Prompt prompt = new Prompt(history);
        return llmClient.callChat(prompt, ModelCapability.BALANCED, false, false);
    }

    public Flux<String> processChatRequestStream(Prompt prompt) {
        log.info("Обработка 'чистого' потокового запроса в чат.");
        return llmClient.streamChat(prompt, ModelCapability.BALANCED, false);
    }

    public Flux<ChatResponse> processChatRequestStreamFullResponse(Prompt prompt) {
        log.info("Обработка 'чистого' потокового запроса в чат с метаданными.");
        return llmClient.streamChatResponse(prompt, ModelCapability.BALANCED, true);
    }
}
