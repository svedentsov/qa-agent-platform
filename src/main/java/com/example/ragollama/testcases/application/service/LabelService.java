package com.example.ragollama.testcases.application.service;

import com.example.ragollama.testcases.api.dto.ExtendedTestCaseDtos.LabelRequest;
import com.example.ragollama.testcases.api.dto.ExtendedTestCaseDtos.LabelResponse;
import com.example.ragollama.testcases.domain.entity.TestCaseLabel;
import com.example.ragollama.testcases.domain.repository.TestCaseLabelRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Сервис для управления лейблами тест-кейсов.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LabelService {

    private final TestCaseLabelRepository labelRepository;

    @Transactional
    public Mono<LabelResponse> createLabel(UUID projectId, LabelRequest request, String userId) {
        return labelRepository.existsByProjectIdAndName(projectId, request.name())
                .flatMap(exists -> {
                    if (exists) {
                        return Mono.error(new IllegalArgumentException("Label with name '" + request.name() + "' already exists"));
                    }
                    TestCaseLabel label = TestCaseLabel.builder()
                            .projectId(projectId)
                            .name(request.name())
                            .color(request.color() != null ? request.color() : "#6c757d")
                            .icon(request.icon())
                            .description(request.description())
                            .priority(request.priority())
                            .createdBy(userId)
                            .build();
                    return labelRepository.save(label);
                })
                .map(this::toLabelResponse);
    }

    public Flux<LabelResponse> getProjectLabels(UUID projectId) {
        return labelRepository.findByProjectIdOrderByPriorityAscNameAsc(projectId)
                .map(this::toLabelResponse);
    }

    @Transactional
    public Mono<LabelResponse> updateLabel(UUID labelId, LabelRequest request) {
        return labelRepository.findById(labelId)
                .flatMap(label -> {
                    label.setName(request.name());
                    label.setColor(request.color());
                    label.setIcon(request.icon());
                    label.setDescription(request.description());
                    label.setPriority(request.priority());
                    return labelRepository.save(label);
                })
                .map(this::toLabelResponse);
    }

    @Transactional
    public Mono<Void> deleteLabel(UUID labelId, UUID projectId) {
        return labelRepository.deleteByIdAndProjectId(labelId, projectId).then();
    }

    private LabelResponse toLabelResponse(TestCaseLabel label) {
        return new LabelResponse(
                label.getId(),
                label.getProjectId(),
                label.getName(),
                label.getColor(),
                label.getIcon(),
                label.getDescription(),
                label.getPriority(),
                label.getCreatedBy(),
                label.getCreatedAt()
        );
    }
}