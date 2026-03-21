package com.example.ragollama.tms.application.service;

import com.example.ragollama.shared.exception.NotFoundException;
import com.example.ragollama.tms.domain.testplan.entity.TestPlan;
import com.example.ragollama.tms.domain.testplan.entity.TestPlanItem;
import com.example.ragollama.tms.domain.testplan.repository.TestPlanItemRepository;
import com.example.ragollama.tms.domain.testplan.repository.TestPlanRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Сервис для управления планами тестирования.
 * Аналог Test Cycle в Zephyr Scale.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TestPlanService {

    private final TestPlanRepository planRepository;
    private final TestPlanItemRepository itemRepository;

    // ==================== Plan Operations ====================

    @Transactional
    public Mono<TestPlan> createPlan(TestPlan plan) {
        if (plan.getCreatedAt() == null) {
            plan.setCreatedAt(OffsetDateTime.now());
        }
        if (plan.getUpdatedAt() == null) {
            plan.setUpdatedAt(OffsetDateTime.now());
        }

        return planRepository.existsByNameAndProjectId(plan.getName(), plan.getProjectId())
                .flatMap(exists -> {
                    if (Boolean.TRUE.equals(exists)) {
                        return Mono.error(new IllegalArgumentException(
                                "План с названием '" + plan.getName() + "' уже существует в проекте"));
                    }
                    return planRepository.save(plan);
                })
                .doOnSuccess(p -> log.info("Создан план тестирования: {} (id={})", p.getName(), p.getId()));
    }

    public Mono<TestPlan> getPlan(UUID id) {
        return planRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("План тестирования не найден: " + id)));
    }

    public Flux<TestPlan> getPlansByProject(UUID projectId) {
        return planRepository.findAllByProjectIdOrderByPriorityAscNameAsc(projectId);
    }

    public Flux<TestPlan> getActivePlansByProject(UUID projectId) {
        return planRepository.findAllByProjectIdAndStatusOrderByPriorityAscNameAsc(
                projectId, TestPlan.PlanStatus.ACTIVE);
    }

    public Flux<TestPlan> getChildPlans(UUID parentPlanId) {
        return planRepository.findAllByParentPlanIdOrderByPriorityAscNameAsc(parentPlanId);
    }

    @Transactional
    public Mono<TestPlan> updatePlan(UUID id, TestPlan updates, String updatedBy) {
        return planRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("План тестирования не найден: " + id)))
                .flatMap(plan -> {
                    if (updates.getName() != null) {
                        plan.setName(updates.getName());
                    }
                    if (updates.getDescription() != null) {
                        plan.setDescription(updates.getDescription());
                    }
                    if (updates.getType() != null) {
                        plan.setType(updates.getType());
                    }
                    if (updates.getStatus() != null) {
                        plan.setStatus(updates.getStatus());
                    }
                    if (updates.getPriority() != null) {
                        plan.setPriority(updates.getPriority());
                    }
                    if (updates.getEstimatedDurationMinutes() != null) {
                        plan.setEstimatedDurationMinutes(updates.getEstimatedDurationMinutes());
                    }
                    plan.setUpdatedBy(updatedBy);
                    plan.setUpdatedAt(OffsetDateTime.now());
                    return planRepository.save(plan);
                })
                .doOnSuccess(p -> log.info("Обновлен план тестирования: {} (by {})", id, updatedBy));
    }

    @Transactional
    public Mono<Void> deletePlan(UUID id) {
        return planRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("План тестирования не найден: " + id)))
                .flatMap(plan -> {
                    // Удаляем элементы плана
                    return itemRepository.deleteAllByPlanId(id)
                            .then(planRepository.delete(plan));
                })
                .doOnSuccess(v -> log.info("Удален план тестирования: {}", id));
    }

    @Transactional
    public Mono<TestPlan> archivePlan(UUID id) {
        return planRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("План тестирования не найден: " + id)))
                .flatMap(plan -> {
                    plan.setStatus(TestPlan.PlanStatus.ARCHIVED);
                    plan.setUpdatedAt(OffsetDateTime.now());
                    return planRepository.save(plan);
                })
                .doOnSuccess(p -> log.info("Архивирован план тестирования: {}", id));
    }

    @Transactional
    public Mono<TestPlan> startPlan(UUID id, String startedBy) {
        return planRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("План тестирования не найден: " + id)))
                .flatMap(plan -> {
                    plan.setStatus(TestPlan.PlanStatus.IN_PROGRESS);
                    plan.setUpdatedBy(startedBy);
                    plan.setUpdatedAt(OffsetDateTime.now());
                    return planRepository.save(plan);
                })
                .doOnSuccess(p -> log.info("Начат план тестирования: {} (by {})", id, startedBy));
    }

    @Transactional
    public Mono<TestPlan> completePlan(UUID id, String completedBy) {
        return planRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("План тестирования не найден: " + id)))
                .flatMap(plan -> {
                    plan.setStatus(TestPlan.PlanStatus.COMPLETED);
                    plan.setUpdatedBy(completedBy);
                    plan.setUpdatedAt(OffsetDateTime.now());
                    return planRepository.save(plan);
                })
                .doOnSuccess(p -> log.info("Завершен план тестирования: {} (by {})", id, completedBy));
    }

    // ==================== Plan Items Operations ====================

    @Transactional
    public Mono<TestPlanItem> addTestCaseToPlan(UUID planId, UUID testCaseId, String addedBy) {
        return itemRepository.existsByPlanIdAndTestCaseId(planId, testCaseId)
                .flatMap(exists -> {
                    if (Boolean.TRUE.equals(exists)) {
                        return Mono.error(new IllegalArgumentException(
                                "Тест-кейс уже добавлен в этот план"));
                    }
                    return getMaxSortOrder(planId);
                })
                .flatMap(maxOrder -> {
                    TestPlanItem item = TestPlanItem.builder()
                            .planId(planId)
                            .testCaseId(testCaseId)
                            .sortOrder(maxOrder + 1)
                            .isEnabled(true)
                            .addedBy(addedBy)
                            .addedAt(OffsetDateTime.now())
                            .build();
                    return itemRepository.save(item);
                })
                .doOnSuccess(item -> log.info("Добавлен тест-кейс {} в план {}", testCaseId, planId));
    }

    private Mono<Integer> getMaxSortOrder(UUID planId) {
        return itemRepository.findAllByPlanIdOrderBySortOrderAsc(planId)
                .reduce(0, (max, item) -> Math.max(max, item.getSortOrder()));
    }

    @Transactional
    public Mono<Void> addTestCasesToPlan(UUID planId, List<UUID> testCaseIds, String addedBy) {
        return Flux.fromIterable(testCaseIds)
                .flatMap(testCaseId -> addTestCaseToPlan(planId, testCaseId, addedBy))
                .then();
    }

    @Transactional
    public Mono<Void> removeTestCaseFromPlan(UUID planId, UUID testCaseId) {
        return itemRepository.findByPlanIdAndTestCaseId(planId, testCaseId)
                .flatMap(itemRepository::delete)
                .doOnSuccess(v -> log.info("Удален тест-кейс {} из плана {}", testCaseId, planId));
    }

    @Transactional
    public Mono<Void> reorderPlanItems(UUID planId, List<UUID> itemIds) {
        return Flux.fromIterable(itemIds)
                .index()
                .flatMap(tuple -> {
                    int order = tuple.getT1().intValue();
                    UUID itemId = tuple.getT2();
                    return itemRepository.findById(itemId)
                            .flatMap(item -> {
                                item.setSortOrder(order);
                                return itemRepository.save(item);
                            });
                })
                .then()
                .doOnSuccess(v -> log.info("Переупорядочены элементы плана {}", planId));
    }

    @Transactional
    public Mono<TestPlanItem> updatePlanItem(UUID itemId, TestPlanItem updates) {
        return itemRepository.findById(itemId)
                .switchIfEmpty(Mono.error(new NotFoundException("Элемент плана не найден: " + itemId)))
                .flatMap(item -> {
                    if (updates.getIsEnabled() != null) {
                        item.setIsEnabled(updates.getIsEnabled());
                    }
                    if (updates.getCustomPriority() != null) {
                        item.setCustomPriority(updates.getCustomPriority());
                    }
                    if (updates.getCustomTestData() != null) {
                        item.setCustomTestData(updates.getCustomTestData());
                    }
                    if (updates.getNotes() != null) {
                        item.setNotes(updates.getNotes());
                    }
                    return itemRepository.save(item);
                });
    }

    public Flux<TestPlanItem> getPlanItems(UUID planId) {
        return itemRepository.findAllByPlanIdOrderBySortOrderAsc(planId);
    }

    public Flux<TestPlanItem> getEnabledPlanItems(UUID planId) {
        return itemRepository.findAllByPlanIdAndIsEnabledTrueOrderBySortOrderAsc(planId);
    }

    public Mono<Long> getPlanItemCount(UUID planId) {
        return itemRepository.countByPlanId(planId);
    }

    // ==================== Bulk Operations ====================

    @Transactional
    public Mono<Void> enableAllItems(UUID planId, boolean enabled) {
        return itemRepository.findAllByPlanIdOrderBySortOrderAsc(planId)
                .flatMap(item -> {
                    item.setIsEnabled(enabled);
                    return itemRepository.save(item);
                })
                .then()
                .doOnSuccess(v -> log.info("Все элементы плана {} {}", planId, enabled ? "включены" : "выключены"));
    }

    @Transactional
    public Mono<Void> clearPlan(UUID planId) {
        return itemRepository.deleteAllByPlanId(planId)
                .doOnSuccess(v -> log.info("Очищен план {}", planId));
    }

    @Transactional
    public Mono<TestPlan> clonePlan(UUID planId, String newName, String createdBy) {
        return planRepository.findById(planId)
                .switchIfEmpty(Mono.error(new NotFoundException("План тестирования не найден: " + planId)))
                .flatMap(original -> {
                    TestPlan clone = TestPlan.builder()
                            .projectId(original.getProjectId())
                            .parentPlanId(original.getParentPlanId())
                            .name(newName)
                            .description(original.getDescription())
                            .type(original.getType())
                            .status(TestPlan.PlanStatus.DRAFT)
                            .priority(original.getPriority())
                            .estimatedDurationMinutes(original.getEstimatedDurationMinutes())
                            .createdBy(createdBy)
                            .createdAt(OffsetDateTime.now())
                            .updatedAt(OffsetDateTime.now())
                            .build();

                    return planRepository.save(clone)
                            .flatMap(savedClone ->
                                    itemRepository.findAllByPlanIdOrderBySortOrderAsc(planId)
                                            .flatMap(item -> {
                                                TestPlanItem clonedItem = TestPlanItem.builder()
                                                        .planId(savedClone.getId())
                                                        .testCaseId(item.getTestCaseId())
                                                        .sortOrder(item.getSortOrder())
                                                        .isEnabled(item.getIsEnabled())
                                                        .customPriority(item.getCustomPriority())
                                                        .customTestData(item.getCustomTestData())
                                                        .notes(item.getNotes())
                                                        .addedBy(createdBy)
                                                        .addedAt(OffsetDateTime.now())
                                                        .build();
                                                return itemRepository.save(clonedItem);
                                            })
                                            .then(Mono.just(savedClone))
                            );
                })
                .doOnSuccess(p -> log.info("Клонирован план тестирования {} в {}", planId, p.getId()));
    }

    // ==================== Search ====================

    public Flux<TestPlan> searchPlans(UUID projectId, String query) {
        return planRepository.searchByProjectIdAndText(projectId, query);
    }
}
