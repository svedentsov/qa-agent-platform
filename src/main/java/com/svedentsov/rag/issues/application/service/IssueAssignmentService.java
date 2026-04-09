package com.svedentsov.rag.issues.application.service;

import com.svedentsov.rag.issues.api.dto.IssueAssignmentDto;
import com.svedentsov.rag.issues.application.mapper.IssueAssignmentMapper;
import com.svedentsov.rag.issues.domain.entity.IssueAssignment;
import com.svedentsov.rag.issues.domain.model.AssigneeType;
import com.svedentsov.rag.issues.domain.repository.IssueAssignmentRepository;
import com.svedentsov.rag.issues.domain.repository.IssueRepository;
import com.svedentsov.rag.shared.exception.NotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Сервис для назначения задач пользователям и AI-агентам.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IssueAssignmentService {

    private final IssueAssignmentRepository assignmentRepository;
    private final IssueRepository issueRepository;
    private final IssueAssignmentMapper mapper;

    public Flux<IssueAssignmentDto> getAssignmentsByIssue(UUID issueId) {
        return assignmentRepository.findAllByIssueIdOrderByAssignedAtDesc(issueId)
                .map(mapper::toAssignmentDto);
    }

    public Flux<IssueAssignmentDto> getAssignmentsByAssignee(UUID assigneeId, AssigneeType type) {
        return assignmentRepository.findAllByAssigneeIdAndAssigneeTypeOrderByAssignedAtDesc(assigneeId, type)
                .map(mapper::toAssignmentDto);
    }

    @Transactional
    public Mono<IssueAssignmentDto> assignIssue(UUID issueId, UUID assigneeId, AssigneeType assigneeType, String assignedBy, String agentType) {
        return issueRepository.existsById(issueId)
                .flatMap(exists -> {
                    if (!exists) {
                        return Mono.error(new NotFoundException("Задача не найдена: " + issueId));
                    }
                    IssueAssignment assignment = IssueAssignment.builder()
                            .issueId(issueId)
                            .assigneeId(assigneeId)
                            .assigneeType(assigneeType)
                            .agentType(agentType)
                            .assignedBy(null) // assignedBy is UUID in entity, but controller passes String
                            .assignedAt(OffsetDateTime.now())
                            .status(IssueAssignment.AssignmentStatus.PENDING)
                            .build();
                    return assignmentRepository.save(assignment);
                })
                .map(mapper::toAssignmentDto)
                .doOnSuccess(a -> log.info("Задача {} назначена {} (id={})", issueId, assigneeType, assigneeId));
    }

    @Transactional
    public Mono<IssueAssignmentDto> updateAssignmentStatus(UUID assignmentId, IssueAssignment.AssignmentStatus status,
                                                           String result, String updatedBy) {
        return assignmentRepository.findById(assignmentId)
                .switchIfEmpty(Mono.error(new NotFoundException("Назначение не найдено: " + assignmentId)))
                .flatMap(assignment -> {
                    assignment.setStatus(status);
                    assignment.setResult(result);
                    // updatedBy and updatedAt fields don't exist in IssueAssignment entity
                    if (status == IssueAssignment.AssignmentStatus.COMPLETED) {
                        assignment.setCompletedAt(OffsetDateTime.now());
                    }

                    return assignmentRepository.save(assignment);
                })
                .map(mapper::toAssignmentDto);
    }

    @Transactional
    public Mono<Void> removeAssignment(UUID assignmentId) {
        return assignmentRepository.deleteById(assignmentId)
                .doOnSuccess(v -> log.info("Назначение удалено: {}", assignmentId));
    }
}
