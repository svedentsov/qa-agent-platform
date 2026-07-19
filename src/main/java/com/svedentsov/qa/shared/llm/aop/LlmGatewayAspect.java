package com.svedentsov.qa.shared.llm.aop;

import com.svedentsov.qa.agent.finops.domain.LlmUsageTracker;
import com.svedentsov.qa.agent.finops.domain.QuotaService;
import com.svedentsov.qa.shared.exception.QuotaExceededException;
import com.svedentsov.qa.shared.llm.model.LlmResponse;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.shared.tokenization.TokenizationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicReference;

@Aspect
@Component
@Slf4j
@RequiredArgsConstructor
public class LlmGatewayAspect {
    private static final String SYSTEM_ACTOR = "system";

    private final QuotaService quotaService;
    private final LlmUsageTracker usageTracker;
    private final TokenizationService tokenizationService;
    private final SecurityContextAccessor securityContextAccessor;

    @Around("@annotation(com.svedentsov.qa.shared.llm.aop.LlmQuotaCheck)")
    public Object checkQuota(ProceedingJoinPoint joinPoint) throws Throwable {
        Prompt prompt = (Prompt) joinPoint.getArgs()[0];
        int promptTokens = tokenizationService.countTokens(prompt.getContents());
        Mono<Boolean> quotaExceededMono = securityContextAccessor.getCurrentUsername()
                .onErrorReturn(SYSTEM_ACTOR)
                .flatMap(username -> quotaService.isQuotaExceeded(username, promptTokens));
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

    @Around("@annotation(com.svedentsov.qa.shared.llm.aop.LlmUsageTracking)")
    public Object trackUsage(ProceedingJoinPoint joinPoint) throws Throwable {
        OllamaChatOptions options = (OllamaChatOptions) joinPoint.getArgs()[1];
        String modelName = options.getModel();
        Object returnValue = joinPoint.proceed();
        if (returnValue instanceof Mono<?> mono) {
            return mono.flatMap(response -> {
                if (response instanceof ChatResponse chatResponse) {
                    return track(modelName, new LlmResponse(null, chatResponse.getMetadata().getUsage(), null))
                            .thenReturn(response);
                }
                return Mono.just(response);
            });
        }
        if (returnValue instanceof Flux<?> flux) {
            @SuppressWarnings("unchecked")
            Flux<ChatResponse> chatResponseFlux = (Flux<ChatResponse>) flux;
            return Flux.deferContextual(contextView -> {
                final AtomicReference<ChatResponse> lastResponseRef = new AtomicReference<>();
                return Flux.usingWhen(
                        Mono.just(lastResponseRef),
                        reference -> chatResponseFlux.doOnNext(reference::set),
                        reference -> trackLastResponse(modelName, reference, contextView),
                        (reference, error) -> trackLastResponse(modelName, reference, contextView),
                        reference -> trackLastResponse(modelName, reference, contextView)
                );
            });
        }
        return returnValue;
    }

    private Mono<Void> track(String modelName, LlmResponse response) {
        if (response != null && response.usage() != null) {
            return usageTracker.trackUsage(modelName, response)
                    .doOnError(error -> log.error("Аспект: не удалось записать использование LLM.", error))
                    .onErrorResume(error -> Mono.empty());
        }
        return Mono.empty();
    }

    private Mono<Void> trackLastResponse(
            String modelName,
            AtomicReference<ChatResponse> lastResponseRef,
            reactor.util.context.ContextView contextView
    ) {
        ChatResponse lastResponse = lastResponseRef.get();
        if (lastResponse == null
                || lastResponse.getMetadata() == null
                || lastResponse.getMetadata().getUsage() == null) {
            return Mono.empty();
        }
        return track(modelName, new LlmResponse(null, lastResponse.getMetadata().getUsage(), null))
                .contextWrite(context -> context.putAll(contextView));
    }
}
