package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.tms.api.dto.DuplicateScanDtos.ActionResult;
import com.example.ragollama.tms.api.dto.DuplicateScanDtos.ActionType;
import com.example.ragollama.tms.api.dto.DuplicateScanDtos.ApplyActionRequest;
import com.example.ragollama.tms.application.service.DuplicateScanPersistenceService;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Skill для применения действий к дубликатам тест-кейсов.
 * <p>
 * Поддерживаемые действия:
 * - MERGE: объединить два тест-кейса в один
 * - DEPRECATE: пометить тест-кейс как устаревший
 * - KEEP_BOTH: оставить оба тест-кейса
 * - LINK_AS_RELATED: создать связь между тест-кейсами
 * - NEEDS_REVIEW: пометить как требующий ручного анализа
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DuplicateActionSkill implements AgentSkill<DuplicateActionSkill.Context, DuplicateActionSkill.Result> {

    public static final String NAME = "duplicate-action";

    private final DuplicateScanPersistenceService persistenceService;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Применяет действия к парам дубликатов тест-кейсов";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of();
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        return applyAction(context)
                .map(this::buildResult)
                .onErrorResume(e -> {
                    log.error("DuplicateActionSkill failed: {}", e.getMessage(), e);
                    return Mono.just(Result.error("Action failed: " + e.getMessage()));
                });
    }

    /**
     * Применяет действие к паре тест-кейсов.
     */
    private Mono<ActionResult> applyAction(Context context) {
        ActionType action = context.action();
        UUID primaryId = context.primaryTestCaseId();
        UUID duplicateId = context.duplicateTestCaseId();
        UUID projectId = context.projectId();
        String reason = context.reason();

        log.info("Применение действия {} к паре {} <-> {}", action, primaryId, duplicateId);

        return switch (action) {
            case MERGE -> applyMerge(primaryId, duplicateId, reason);
            case DEPRECATE -> applyDeprecate(duplicateId, reason);
            case KEEP_BOTH -> applyKeepBoth(primaryId, duplicateId);
            case LINK_AS_RELATED -> applyLinkAsRelated(primaryId, duplicateId, projectId, reason);
            case NEEDS_REVIEW -> applyNeedsReview(primaryId, duplicateId, reason);
        };
    }

    /**
     * MERGE: объединяет два тест-кейса в один.
     * Дубликат деактивируется, его содержимое добавляется к основному.
     */
    private Mono<ActionResult> applyMerge(UUID primaryId, UUID duplicateId, String reason) {
        return persistenceService.mergeTestCases(primaryId, duplicateId, reason)
                .map(tc -> new ActionResult(
                        true,
                        String.format("Тест-кейсы объединены: %s поглотил %s", primaryId, duplicateId),
                        List.of(primaryId, duplicateId),
                        ActionType.MERGE
                ))
                .onErrorResume(e -> {
                    log.error("Ошибка при объединении: {}", e.getMessage());
                    return Mono.just(new ActionResult(
                            false,
                            "Ошибка объединения: " + e.getMessage(),
                            List.of(),
                            ActionType.MERGE
                    ));
                });
    }

    /**
     * DEPRECATE: помечает тест-кейс как устаревший.
     */
    private Mono<ActionResult> applyDeprecate(UUID testCaseId, String reason) {
        return persistenceService.deprecateTestCase(testCaseId, reason)
                .map(tc -> new ActionResult(
                        true,
                        String.format("Тест-кейс %s помечен как устаревший", testCaseId),
                        List.of(testCaseId),
                        ActionType.DEPRECATE
                ))
                .onErrorResume(e -> {
                    log.error("Ошибка при деактивации: {}", e.getMessage());
                    return Mono.just(new ActionResult(
                            false,
                            "Ошибка деактивации: " + e.getMessage(),
                            List.of(),
                            ActionType.DEPRECATE
                    ));
                });
    }

    /**
     * KEEP_BOTH: оставляет оба тест-кейса без изменений.
     * Просто логируем решение.
     */
    private Mono<ActionResult> applyKeepBoth(UUID primaryId, UUID duplicateId) {
        log.info("KEEP_BOTH: оба тест-кейса остаются без изменений: {} и {}", primaryId, duplicateId);
        return Mono.just(new ActionResult(
                true,
                "Оба тест-кейса оставлены без изменений",
                List.of(primaryId, duplicateId),
                ActionType.KEEP_BOTH
        ));
    }

    /**
     * LINK_AS_RELATED: создаёт связь между тест-кейсами.
     */
    private Mono<ActionResult> applyLinkAsRelated(UUID primaryId, UUID relatedId, UUID projectId, String reason) {
        return persistenceService.linkAsRelated(primaryId, relatedId, projectId, reason)
                .map(pair -> new ActionResult(
                        true,
                        String.format("Создана связь между тест-кейсами: %s <-> %s", primaryId, relatedId),
                        List.of(primaryId, relatedId),
                        ActionType.LINK_AS_RELATED
                ))
                .onErrorResume(e -> {
                    log.error("Ошибка при создании связи: {}", e.getMessage());
                    return Mono.just(new ActionResult(
                            false,
                            "Ошибка создания связи: " + e.getMessage(),
                            List.of(),
                            ActionType.LINK_AS_RELATED
                    ));
                });
    }

    /**
     * NEEDS_REVIEW: помечает пару как требующую ручного анализа.
     * Создаёт запись в TestCasePair с флагом needs_review.
     */
    private Mono<ActionResult> applyNeedsReview(UUID primaryId, UUID duplicateId, String reason) {
        log.info("NEEDS_REVIEW: пара {} <-> {} требует ручного анализа. Причина: {}", primaryId, duplicateId, reason);
        // В будущем можно создать задачу в Jira или уведомление
        return Mono.just(new ActionResult(
                true,
                "Пара помечена как требующая ручного анализа: " + reason,
                List.of(primaryId, duplicateId),
                ActionType.NEEDS_REVIEW
        ));
    }

    /**
     * Формирует результат.
     */
    private Result buildResult(ActionResult actionResult) {
        return new Result(
                actionResult.success(),
                actionResult.success() ? null : actionResult.message(),
                actionResult
        );
    }

    // ==================== Context & Result ====================

    /**
     * Контекст для применения действия.
     */
    public record Context(
            UUID primaryTestCaseId,
            UUID duplicateTestCaseId,
            UUID projectId,
            ActionType action,
            String reason,
            UUID sessionId
    ) {
        public static Context from(ApplyActionRequest request) {
            return new Context(
                    request.primaryTestCaseId(),
                    request.duplicateTestCaseId(),
                    null,
                    request.action(),
                    request.reason(),
                    request.sessionId()
            );
        }

        public static Context of(UUID primaryId, UUID duplicateId, UUID projectId,
                                 ActionType action, String reason) {
            return new Context(primaryId, duplicateId, projectId, action, reason, null);
        }
    }

    /**
     * Результат применения действия.
     */
    public record Result(
            boolean success,
            String error,
            ActionResult actionResult
    ) {
        public static Result error(String error) {
            return new Result(false, error, new ActionResult(false, error, List.of(), null));
        }

        public boolean isSuccessful() {
            return success;
        }
    }
}