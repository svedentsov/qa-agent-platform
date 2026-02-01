package com.example.ragollama.agent.codegeneration.domain;

import com.example.ragollama.agent.codegeneration.api.dto.CodeGenerationRequest;
import com.example.ragollama.agent.codegeneration.api.dto.CodeGenerationResponse;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class CodeGenerationService {

    private final LlmClient llmClient;
    private final PromptService promptService;

    private static final Pattern CODE_BLOCK_LANGUAGE_PATTERN = Pattern.compile("^\\s*```(\\w+)");

    public Mono<Prompt> createPrompt(CodeGenerationRequest request) {
        return promptService.renderAsync("codeGenerationPrompt", Map.of(
                "instruction", request.instruction(),
                "context", request.context()
        )).map(Prompt::new);
    }

    public Mono<CodeGenerationResponse> generateCode(CodeGenerationRequest request) {
        log.info("CodeGenerationAgent: получен запрос на генерацию кода.");

        return createPrompt(request)
                .flatMap(prompt -> llmClient.callChat(prompt, ModelCapability.BALANCED, false)
                        .map(tuple -> {
                            String content = tuple.getT1();
                            String finalPrompt = tuple.getT2().getContents();
                            String detectedLang = detectLanguage(content);

                            return new CodeGenerationResponse(content, detectedLang, finalPrompt);
                        }));
    }

    public Flux<String> generateCodeStream(CodeGenerationRequest request) {
        return createPrompt(request)
                .flatMapMany(this::generateCodeStream);
    }

    public Flux<String> generateCodeStream(Prompt prompt) {
        log.info("CodeGenerationAgent: получен потоковый запрос на генерацию кода.");
        return llmClient.streamChat(prompt, ModelCapability.BALANCED);
    }

    private String detectLanguage(String code) {
        if (code == null || code.isBlank()) return "java";
        Matcher matcher = CODE_BLOCK_LANGUAGE_PATTERN.matcher(code);
        if (matcher.find()) {
            return matcher.group(1).toLowerCase();
        }
        return "java";
    }
}
