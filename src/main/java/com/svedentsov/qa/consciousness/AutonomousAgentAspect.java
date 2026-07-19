package com.svedentsov.qa.consciousness;

import com.svedentsov.qa.agent.AgentResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Aspect
@Component
@Slf4j
@RequiredArgsConstructor
public class AutonomousAgentAspect {

    private final CoreEmotionStateService emotionStateService;

    @Around("execution(* com.svedentsov.qa.agent.QaAgent.execute(..))")
    public Object trackAgentExecution(ProceedingJoinPoint joinPoint) throws Throwable {
        String agentName = joinPoint.getTarget().getClass().getSimpleName();
        Object returnValue = joinPoint.proceed();

        if (returnValue instanceof Mono) {
            @SuppressWarnings("unchecked")
            Mono<AgentResult> resultMono = (Mono<AgentResult>) returnValue;
            return resultMono
                    .flatMap(result -> {
                        CoreEmotionStateService.EmotionEvent event;
                        if (result.status() == AgentResult.Status.SUCCESS) {
                            event = CoreEmotionStateService.EmotionEvent.AGENT_SUCCESS;
                        } else {
                            event = CoreEmotionStateService.EmotionEvent.AGENT_FAILURE;
                        }
                        return emotionStateService.recordEvent(event, agentName, result.details())
                                .thenReturn(result);
                    })
                    .onErrorResume(error -> emotionStateService.recordEvent(
                                CoreEmotionStateService.EmotionEvent.AGENT_FAILURE,
                                agentName,
                                Map.of("error", error.getMessage() != null ? error.getMessage() : "Неизвестная ошибка")
                        )
                        .onErrorResume(recordError -> {
                            error.addSuppressed(recordError);
                            return Mono.empty();
                        })
                        .then(Mono.error(error)));
        }
        return returnValue;
    }
}
