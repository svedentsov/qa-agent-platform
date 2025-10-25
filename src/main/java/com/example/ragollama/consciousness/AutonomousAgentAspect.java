package com.example.ragollama.consciousness;

import com.example.ragollama.agent.AgentResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Аспект для перехвата выполнения всех QaAgent-ов и регистрации
 * событий успеха/неудачи в CoreEmotionStateService.
 */
@Aspect
@Component
@Slf4j
@RequiredArgsConstructor
public class AutonomousAgentAspect {

    private final CoreEmotionStateService emotionStateService;

    /**
     * Совет, который оборачивает выполнение метода execute() любого QaAgent.
     *
     * @param joinPoint Точка соединения.
     * @return Результат выполнения метода.
     * @throws Throwable если выполнение завершилось исключением.
     */
    @Around("execution(* com.example.ragollama.agent.QaAgent.execute(..))")
    public Object trackAgentExecution(ProceedingJoinPoint joinPoint) throws Throwable {
        String agentName = joinPoint.getTarget().getClass().getSimpleName();
        Object returnValue = joinPoint.proceed();

        if (returnValue instanceof Mono) {
            @SuppressWarnings("unchecked")
            Mono<AgentResult> resultMono = (Mono<AgentResult>) returnValue;

            return resultMono.doOnSuccess(result -> {
                if (result.status() == AgentResult.Status.SUCCESS) {
                    emotionStateService.recordEvent(CoreEmotionStateService.EmotionEvent.AGENT_SUCCESS).subscribe();
                } else {
                    emotionStateService.recordEvent(CoreEmotionStateService.EmotionEvent.AGENT_FAILURE).subscribe();
                }
                log.trace("Aspekt: Зарегистрировано событие для агента {}", agentName);
            }).doOnError(error -> {
                emotionStateService.recordEvent(CoreEmotionStateService.EmotionEvent.AGENT_FAILURE).subscribe();
                log.trace("Aspekt: Зарегистрировано событие FAILURE для агента {} из-за ошибки", agentName);
            });
        }
        return returnValue;
    }
}
