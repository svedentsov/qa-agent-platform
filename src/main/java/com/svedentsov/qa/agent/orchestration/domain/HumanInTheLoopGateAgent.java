package com.svedentsov.qa.agent.orchestration.domain;

import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.orchestration.model.ApprovalStatus;
import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.agent.orchestration.repository.PendingApprovalRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * L2 Tool Agent для ожидания утверждения от человека.
 * Приостанавливает выполнение плана и ожидает подтверждения.
 */
@Slf4j
@Component
@Toolbox(name = "OrchestrationTools", description = "Инструменты для оркестрации рабочих процессов и координации агентов.")
@AgentMetadata(level = AgentLevel.L2)
@RequiredArgsConstructor
public class HumanInTheLoopGateAgent implements ToolAgent {

    public static final String ACTION_TO_APPROVE_KEY = "actionToApprove";
    public static final String APPROVER_KEY = "approver";
    public static final String TIMEOUT_MINUTES_KEY = "timeoutMinutes";
    public static final String CONTEXT_KEY = "context";
    public static final String APPROVAL_ID_KEY = "approvalId";

    private final PendingApprovalRepository approvalRepository;

    @Override
    public String getName() {
        return "human-in-the-loop-gate";
    }

    @Override
    public String getDescription() {
        return "Приостанавливает выполнение плана и ожидает утверждения от человека для следующего шага.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        Map<String, Object> payload = context.payload();
        return payload.containsKey(ACTION_TO_APPROVE_KEY) || payload.containsKey(APPROVAL_ID_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> payload = context.payload();
        if (isDryRun(payload) && payload.containsKey(ACTION_TO_APPROVE_KEY)) {
            int timeoutMinutes = toInt(payload.get(TIMEOUT_MINUTES_KEY), 60);
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.SUCCESS,
                    "Dry run: approval request validated but not persisted.",
                    Map.of(
                            "actionToApprove", payload.get(ACTION_TO_APPROVE_KEY),
                            "approver", payload.getOrDefault(APPROVER_KEY, ""),
                            "timeoutMinutes", timeoutMinutes,
                            "dryRun", true,
                            "wouldCreatePendingApproval", true
                    )
            ));
        }

        // Если указан approvalId - проверяем статус
        if (payload.containsKey(APPROVAL_ID_KEY)) {
            return checkApprovalStatus((String) payload.get(APPROVAL_ID_KEY));
        }

        // Иначе создаём новый запрос на утверждение
        return createApprovalRequest(
                (String) payload.get(ACTION_TO_APPROVE_KEY),
                (String) payload.get(APPROVER_KEY),
                toInt(payload.get(TIMEOUT_MINUTES_KEY), 60),
                (String) payload.get(CONTEXT_KEY)
        );
    }

    private boolean isDryRun(Map<String, Object> payload) {
        Object value = payload.get("dryRun");
        return value instanceof Boolean bool ? bool : Boolean.parseBoolean(String.valueOf(value));
    }

    private int toInt(Object value, int defaultValue) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String string && !string.isBlank()) {
            return Integer.parseInt(string);
        }
        return defaultValue;
    }

    /**
     * Создаёт новый запрос на утверждение.
     */
    private Mono<AgentResult> createApprovalRequest(String actionToApprove, String approver,
                                                    Integer timeoutMinutes, String context) {
        String approvalId = UUID.randomUUID().toString();

        log.info("HumanInTheLoopGate: создание запроса на утверждение {} для {}", approvalId, approver);

        PendingApproval approval = PendingApproval.builder()
                .id(approvalId)
                .actionToApprove(actionToApprove)
                .approver(approver)
                .context(context)
                .status(ApprovalStatus.PENDING)
                .createdAt(Instant.now())
                .expiresAt(Instant.now().plus(Duration.ofMinutes(timeoutMinutes)))
                .build();

        return approvalRepository.save(approval)
                .map(saved -> {
                    String summary = String.format("Запрос на утверждение создан. ID: %s. Ожидание решения от %s",
                            approvalId, approver != null ? approver : "любого пользователя");

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.PENDING,
                            summary,
                            Map.of(
                                    "approvalId", approvalId,
                                    "actionToApprove", actionToApprove,
                                    "approver", approver != null ? approver : "",
                                    "status", ApprovalStatus.PENDING.name(),
                                    "expiresAt", saved.getExpiresAt().toString()
                            )
                    );
                });
    }

    /**
     * Проверяет статус запроса на утверждение.
     */
    private Mono<AgentResult> checkApprovalStatus(String approvalId) {
        log.debug("HumanInTheLoopGate: проверка статуса запроса {}", approvalId);

        return approvalRepository.findById(approvalId)
                .map(approval -> {
                    if (approval.getStatus() == ApprovalStatus.APPROVED) {
                        return new AgentResult(
                                getName(),
                                AgentResult.Status.SUCCESS,
                                "Действие утверждено: " + approval.getActionToApprove(),
                                Map.of(
                                        "approvalId", approvalId,
                                        "status", ApprovalStatus.APPROVED.name(),
                                        "approvedBy", approval.getApprovedBy() != null ? approval.getApprovedBy() : "",
                                        "approvedAt", approval.getApprovedAt() != null ? approval.getApprovedAt().toString() : ""
                                )
                        );
                    } else if (approval.getStatus() == ApprovalStatus.REJECTED) {
                        return new AgentResult(
                                getName(),
                                AgentResult.Status.FAILURE,
                                "Действие отклонено: " + approval.getActionToApprove(),
                                Map.of(
                                        "approvalId", approvalId,
                                        "status", ApprovalStatus.REJECTED.name(),
                                        "rejectedBy", approval.getRejectedBy() != null ? approval.getRejectedBy() : "",
                                        "rejectionReason", approval.getRejectionReason() != null ? approval.getRejectionReason() : ""
                                )
                        );
                    } else if (approval.getStatus() == ApprovalStatus.EXPIRED ||
                            Instant.now().isAfter(approval.getExpiresAt())) {
                        // Обновляем статус на EXPIRED
                        approval.setStatus(ApprovalStatus.EXPIRED);
                        approvalRepository.save(approval).subscribe();

                        return new AgentResult(
                                getName(),
                                AgentResult.Status.FAILURE,
                                "Время ожидания утверждения истекло",
                                Map.of(
                                        "approvalId", approvalId,
                                        "status", ApprovalStatus.EXPIRED.name()
                                )
                        );
                    } else {
                        return new AgentResult(
                                getName(),
                                AgentResult.Status.PENDING,
                                "Ожидание утверждения...",
                                Map.of(
                                        "approvalId", approvalId,
                                        "status", ApprovalStatus.PENDING.name(),
                                        "expiresAt", approval.getExpiresAt().toString()
                                )
                        );
                    }
                })
                .switchIfEmpty(Mono.just(new AgentResult(
                        getName(),
                        AgentResult.Status.FAILURE,
                        "Запрос на утверждение не найден: " + approvalId,
                        Map.of("error", "Approval request not found")
                )));
    }
}
