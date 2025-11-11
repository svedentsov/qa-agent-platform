package com.example.ragollama.shared.llm.aop;

import com.example.ragollama.agent.finops.domain.LlmUsageTracker;
import com.example.ragollama.agent.finops.domain.QuotaService;
import com.example.ragollama.shared.exception.QuotaExceededException;
import com.example.ragollama.shared.llm.model.LlmResponse;
import com.example.ragollama.shared.tokenization.TokenizationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaOptions;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Аспект для применения сквозных задач (проверка квот, логирование)
 * к вызовам LLM-шлюза в реактивном стиле.
 */
@Aspect
@Component
@Slf4j
@RequiredArgsConstructor
public class LlmGatewayAspect {
    private final QuotaService quotaService;
    private final LlmUsageTracker usageTracker;
    private final TokenizationService tokenizationService;

    /**
     * Совет, который оборачивает вызов LLM для проверки квоты пользователя.
     * Корректно работает как с {@link Mono}, так и с {@link Flux}.
     *
     * @param joinPoint Точка соединения.
     * @return Результат выполнения метода (Mono или Flux).
     * @throws Throwable если выполнение завершилось исключением.
     */
    @Around("@annotation(com.example.ragollama.shared.llm.aop.LlmQuotaCheck)")
    public Object checkQuota(ProceedingJoinPoint joinPoint) throws Throwable {
        String username = "anonymous_user";
        Prompt prompt = (Prompt) joinPoint.getArgs()[0];
        int promptTokens = tokenizationService.countTokens(prompt.getContents());
        Mono<Boolean> quotaExceededMono = quotaService.isQuotaExceeded(username, promptTokens);
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Class<?> returnType = signature.getReturnType();
        boolean returnsFlux = Flux.class.isAssignableFrom(returnType);

        if (returnsFlux) {
            return quotaExceededMono.flatMapMany(isExceeded -> {
                if (isExceeded) {
                    return Flux.error(new QuotaExceededException("Месячный лимит токенов исчерпан."));
                }
                try {
                    return (Flux<?>) joinPoint.proceed();
                } catch (Throwable e) {
                    return Flux.error(e);
                }
            });
        } else {
            return quotaExceededMono.flatMap(isExceeded -> {
                if (isExceeded) {
                    return Mono.error(new QuotaExceededException("Месячный лимит токенов исчерпан."));
                }
                try {
                    return (Mono<?>) joinPoint.proceed();
                } catch (Throwable e) {
                    return Mono.error(e);
                }
            });
        }
    }

    /**
     * Совет, который оборачивает вызов LLM для асинхронного логирования использования токенов.
     * <p>
     * Эталонная реализация для реактивного стека:
     * <ul>
     *     <li>Для {@link Mono} используется оператор {@code doOnSuccess}.</li>
     *     <li>Для {@link Flux} используется {@code doOnNext} для захвата последнего чанка
     *     и {@code doFinally} для гарантированного выполнения логирования после любого
     *     завершения потока (включая отмену).</li>
     * </ul>
     *
     * @param joinPoint Точка соединения.
     * @return Результат выполнения метода (Mono или Flux).
     * @throws Throwable если выполнение завершилось исключением.
     */
    @Around("@annotation(com.example.ragollama.shared.llm.aop.LlmUsageTracking)")
    public Object trackUsage(ProceedingJoinPoint joinPoint) throws Throwable {
        OllamaOptions options = (OllamaOptions) joinPoint.getArgs()[1];
        String modelName = options.getModel();
        Object returnValue = joinPoint.proceed();

        if (returnValue instanceof Mono<?> mono) {
            return mono.doOnSuccess(response -> {
                if (response instanceof ChatResponse chatResponse) {
                    track(modelName, new LlmResponse(null, chatResponse.getMetadata().getUsage(), null));
                }
            });
        }

        if (returnValue instanceof Flux<?> flux) {
            @SuppressWarnings("unchecked")
            Flux<ChatResponse> chatResponseFlux = (Flux<ChatResponse>) flux;
            final AtomicReference<ChatResponse> lastResponseRef = new AtomicReference<>();

            return chatResponseFlux
                    .doOnNext(lastResponseRef::set) // Сохраняем каждый чанк, последний останется
                    .doFinally(signalType -> {
                        ChatResponse lastResponse = lastResponseRef.get();
                        if (lastResponse != null && lastResponse.getMetadata() != null && lastResponse.getMetadata().getUsage() != null) {
                            track(modelName, new LlmResponse(null, lastResponse.getMetadata().getUsage(), null));
                        }
                    });
        }

        return returnValue;
    }

    private void track(String modelName, LlmResponse response) {
        if (response != null && response.usage() != null) {
            usageTracker.trackUsage(modelName, response).subscribe(
                    null,
                    error -> log.error("Аспект: не удалось асинхронно записать использование LLM.", error)
            );
        }
    }
}
