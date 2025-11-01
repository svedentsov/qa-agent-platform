package com.example.ragollama.consciousness;

import com.example.ragollama.agent.AgentResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * Аспект для перехвата выполнения всех QaAgent-ов и регистрации
 * событий успеха/неудачи в CoreEmotionStateService с полным контекстом.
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
                CoreEmotionStateService.EmotionEvent event = (result.status() == AgentResult.Status.SUCCESS)
                        ? CoreEmotionStateService.EmotionEvent.AGENT_SUCCESS
                        : CoreEmotionStateService.EmotionEvent.AGENT_FAILURE;

                emotionStateService.recordEvent(event, agentName, result.details()).subscribe();
                log.trace("Аспект: Зарегистрировано событие {} для агента {}", event, agentName);

            }).doOnError(error -> {
                emotionStateService.recordEvent(
                        CoreEmotionStateService.EmotionEvent.AGENT_FAILURE,
                        agentName,
                        Map.of("error", error.getMessage())
                ).subscribe();
                log.trace("Аспект: Зарегистрировано событие FAILURE для агента {} из-за ошибки", agentName);
            });
        }
        return returnValue;
    }
}
