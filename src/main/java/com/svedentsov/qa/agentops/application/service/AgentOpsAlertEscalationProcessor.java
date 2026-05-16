package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.alerting.entity.AgentAlert;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsAlertEventAction;
import com.svedentsov.qa.agentops.domain.alerting.entity.AgentOpsEscalationStep;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentAlertRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsAlertEventActionRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsEscalationStepRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AgentOpsAlertEscalationProcessor {

    private static final String ACTOR = "agentops-escalation-worker";

    private final AgentAlertRepository alertRepository;
    private final AgentOpsEscalationStepRepository stepRepository;
    private final AgentOpsAlertEventActionRepository actionRepository;
    private final AgentOpsAlertNotificationService notificationService;
    private final AgentOpsJsonService jsonService;

    public Mono<Integer> processDueEscalations(int limit) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return alertRepository.findDueEscalations(now, Math.max(limit, 1))
                .concatMap(alert -> processAlert(alert, now))
                .reduce(0, Integer::sum);
    }

    public Mono<Integer> processAlert(AgentAlert alert, OffsetDateTime now) {
        if (alert.getEscalationChainId() == null || !"ACTIVE".equalsIgnoreCase(alert.getStatus())) {
            return completeEscalation(alert, now).thenReturn(0);
        }
        return stepRepository.findByChainIdOrderBySortOrderAscStepNumberAsc(alert.getEscalationChainId())
                .collectList()
                .flatMap(steps -> {
                    AgentOpsEscalationStep nextStep = nextStep(alert, steps);
                    if (nextStep == null) {
                        return completeEscalation(alert, now).thenReturn(0);
                    }
                    return executeStep(alert, nextStep, steps, now).thenReturn(1);
                });
    }

    private Mono<Void> executeStep(
            AgentAlert alert,
            AgentOpsEscalationStep step,
            List<AgentOpsEscalationStep> steps,
            OffsetDateTime now
    ) {
        List<String> targets = step.getTarget() == null || step.getTarget().isBlank()
                ? List.of(step.getTargetType())
                : List.of(step.getTarget());
        alert.setEscalationStepNumber(step.getStepNumber());
        alert.setLastEscalatedAt(now);
        alert.setEscalationCompleted(step.isTerminal());
        alert.setNextEscalationAt(step.isTerminal() ? null : nextRunAt(step, steps, now));
        alert.setUpdatedAt(now);

        Map<String, Object> details = Map.of(
                "stepNumber", step.getStepNumber(),
                "stepTitle", step.getTitle(),
                "targetType", step.getTargetType(),
                "target", String.valueOf(step.getTarget()),
                "actionType", step.getActionType()
        );
        return notificationService.notifyTargets(alert, targets, "escalation_step_" + step.getStepNumber())
                .then(recordAction(alert, "escalated", "completed", "Шаг эскалации: " + step.getTitle(), details))
                .then(alertRepository.save(alert))
                .then();
    }

    private Mono<Void> completeEscalation(AgentAlert alert, OffsetDateTime now) {
        alert.setEscalationCompleted(true);
        alert.setNextEscalationAt(null);
        alert.setUpdatedAt(now);
        return alertRepository.save(alert).then();
    }

    private AgentOpsEscalationStep nextStep(AgentAlert alert, List<AgentOpsEscalationStep> steps) {
        return steps.stream()
                .filter(step -> step.getStepNumber() > alert.getEscalationStepNumber())
                .min(Comparator.comparingInt(AgentOpsEscalationStep::getStepNumber))
                .orElse(null);
    }

    private OffsetDateTime nextRunAt(AgentOpsEscalationStep current, List<AgentOpsEscalationStep> steps, OffsetDateTime now) {
        return steps.stream()
                .filter(step -> step.getStepNumber() > current.getStepNumber())
                .min(Comparator.comparingInt(AgentOpsEscalationStep::getStepNumber))
                .map(step -> now.plusMinutes(Math.max(step.getWaitMinutes(), 0)))
                .orElse(null);
    }

    private Mono<AgentOpsAlertEventAction> recordAction(
            AgentAlert alert,
            String actionType,
            String status,
            String comment,
            Map<String, Object> details
    ) {
        return actionRepository.save(AgentOpsAlertEventAction.builder()
                .alertId(alert.getId())
                .actionType(actionType)
                .actionStatus(status)
                .actor(ACTOR)
                .comment(comment)
                .details(jsonService.toJson(details))
                .createdAt(OffsetDateTime.now(ZoneOffset.UTC))
                .build());
    }
}
