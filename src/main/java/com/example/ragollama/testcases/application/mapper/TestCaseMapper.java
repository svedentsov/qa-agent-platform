package com.example.ragollama.testcases.application.mapper;

import com.example.ragollama.testcases.api.dto.*;
import com.example.ragollama.testcases.domain.entity.ChecklistDraft;
import com.example.ragollama.testcases.domain.entity.TestCase;
import com.example.ragollama.testcases.domain.entity.TestCaseProject;
import com.example.ragollama.testcases.domain.entity.TestCaseSource;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
public class TestCaseMapper {

    private final ObjectMapper objectMapper;

    public ProjectResponse toProjectResponse(TestCaseProject project, long totalTestCases,
                                             long activeTestCases, long draftTestCases) {
        return new ProjectResponse(
                project.getId(),
                project.getName(),
                project.getDescription(),
                project.getConfluenceUrl(),
                project.getJiraProjectKey(),
                project.getStatus(),
                project.getCreatedBy(),
                project.getCreatedAt(),
                project.getUpdatedAt(),
                totalTestCases,
                activeTestCases,
                draftTestCases
        );
    }

    public SourceResponse toSourceResponse(TestCaseSource source) {
        String contentPreview = source.getContent() != null
                ? source.getContent().substring(0, Math.min(200, source.getContent().length())) + "..."
                : null;

        return new SourceResponse(
                source.getId(),
                source.getProjectId(),
                source.getSourceType(),
                source.getConfluenceUrl(),
                source.getConfluencePageId(),
                source.getTitle(),
                contentPreview,
                source.getContentHash(),
                source.getExtractedAt(),
                source.getCreatedBy(),
                source.getCreatedAt()
        );
    }

    public DraftItemDto toDraftItemDto(ChecklistDraft.DraftItem item) {
        return new DraftItemDto(
                item.getId(),
                item.getTitle(),
                item.getDescription(),
                item.getPriority(),
                item.getTags()
        );
    }

    public ChecklistDraftResponse toChecklistDraftResponse(ChecklistDraft draft) {
        List<DraftItemDto> items = List.of();
        if (draft.getDraftItemsJson() != null && !draft.getDraftItemsJson().isEmpty()) {
            try {
                List<ChecklistDraft.DraftItem> draftItems = objectMapper.readValue(
                        draft.getDraftItemsJson(),
                        new TypeReference<List<ChecklistDraft.DraftItem>>() {
                        }
                );
                items = draftItems.stream()
                        .map(this::toDraftItemDto)
                        .collect(Collectors.toList());
            } catch (JsonProcessingException e) {
                log.error("Ошибка десериализации draftItems: {}", e.getMessage());
            }
        }

        return new ChecklistDraftResponse(
                draft.getId(),
                draft.getSourceId(),
                draft.getProjectId(),
                draft.getStatus(),
                items,
                draft.getGeneratedByAgent(),
                draft.isHumanReviewed(),
                draft.getReviewedBy(),
                draft.getReviewedAt(),
                draft.getReviewComments(),
                draft.getCreatedAt(),
                draft.getUpdatedAt()
        );
    }

    public TestCaseResponse toTestCaseResponse(TestCase testCase) {
        List<String> steps = List.of();
        Map<String, Object> testData = Map.of();
        List<String> tags = List.of();

        try {
            if (testCase.getStepsJson() != null) {
                steps = objectMapper.readValue(testCase.getStepsJson(), new TypeReference<List<String>>() {
                });
            }
            if (testCase.getTestDataJson() != null) {
                testData = objectMapper.readValue(testCase.getTestDataJson(), new TypeReference<Map<String, Object>>() {
                });
            }
            if (testCase.getTagsJson() != null) {
                tags = objectMapper.readValue(testCase.getTagsJson(), new TypeReference<List<String>>() {
                });
            }
        } catch (JsonProcessingException e) {
            log.error("Ошибка десериализации JSON полей: {}", e.getMessage());
        }

        return new TestCaseResponse(
                testCase.getId(),
                testCase.getProjectId(),
                testCase.getSourceId(),
                testCase.getChecklistDraftId(),
                testCase.getTitle(),
                testCase.getDescription(),
                testCase.getType(),
                testCase.getPriority(),
                testCase.getStatus(),
                testCase.getPreconditions(),
                steps,
                testCase.getExpectedResult(),
                testData,
                testCase.isAutomated(),
                testCase.getAutomatedTestId(),
                tags,
                testCase.getCreatedBy(),
                testCase.getCreatedAt(),
                testCase.getUpdatedAt(),
                testCase.getApprovedBy(),
                testCase.getApprovedAt()
        );
    }

    public TestCaseProject toProjectEntity(CreateProjectRequest request, String createdBy) {
        return TestCaseProject.builder()
                .name(request.name())
                .description(request.description())
                .confluenceUrl(request.confluenceUrl())
                .jiraProjectKey(request.jiraProjectKey())
                .status(TestCaseProject.ProjectStatus.ACTIVE)
                .createdBy(createdBy)
                .build();
    }

    public TestCaseSource toSourceEntity(ImportFromConfluenceRequest request, String content,
                                         String contentHash, String createdBy) {
        return TestCaseSource.builder()
                .projectId(request.projectId())
                .sourceType(TestCaseSource.SourceType.CONFLUENCE)
                .confluenceUrl(request.confluenceUrl())
                .confluencePageId(request.confluencePageId())
                .title(request.title())
                .content(content)
                .contentHash(contentHash)
                .createdBy(createdBy)
                .build();
    }

    public ChecklistDraft.DraftItem toDraftItemEntity(DraftItemDto dto) {
        return ChecklistDraft.DraftItem.builder()
                .id(dto.id())
                .title(dto.title())
                .description(dto.description())
                .priority(dto.priority())
                .tags(dto.tags())
                .build();
    }

    public void updateDraftFromRequest(ChecklistDraft draft, UpdateDraftRequest request) {
        if (request.draftItems() != null) {
            try {
                List<ChecklistDraft.DraftItem> items = request.draftItems().stream()
                        .map(this::toDraftItemEntity)
                        .collect(Collectors.toList());
                draft.setDraftItemsJson(objectMapper.writeValueAsString(items));
            } catch (JsonProcessingException e) {
                log.error("Ошибка сериализации draftItems: {}", e.getMessage());
            }
        }
        if (request.reviewComments() != null) {
            draft.setReviewComments(request.reviewComments());
        }
    }

    public TestCase toTestCaseEntity(CreateTestCaseRequest request, String createdBy) {
        try {
            return TestCase.builder()
                    .projectId(request.projectId())
                    .sourceId(request.sourceId())
                    .checklistDraftId(request.checklistDraftId())
                    .title(request.title())
                    .description(request.description())
                    .type(request.type())
                    .priority(request.priority() != null ? request.priority() : TestCase.Priority.MEDIUM)
                    .status(TestCase.TestCaseStatus.DRAFT)
                    .preconditions(request.preconditions())
                    .stepsJson(request.steps() != null ? objectMapper.writeValueAsString(request.steps()) : null)
                    .expectedResult(request.expectedResult())
                    .testDataJson(request.testData() != null ? objectMapper.writeValueAsString(request.testData()) : null)
                    .tagsJson(request.tags() != null ? objectMapper.writeValueAsString(request.tags()) : null)
                    .automated(false)
                    .createdBy(createdBy)
                    .build();
        } catch (JsonProcessingException e) {
            log.error("Ошибка сериализации JSON полей: {}", e.getMessage());
            throw new RuntimeException("Ошибка создания тест-кейса", e);
        }
    }

    public void updateTestCaseFromRequest(TestCase testCase, UpdateTestCaseRequest request) {
        testCase.setTitle(request.title());
        testCase.setDescription(request.description());
        testCase.setType(request.type());
        testCase.setPriority(request.priority());
        testCase.setPreconditions(request.preconditions());
        try {
            testCase.setStepsJson(request.steps() != null ? objectMapper.writeValueAsString(request.steps()) : null);
            testCase.setTestDataJson(request.testData() != null ? objectMapper.writeValueAsString(request.testData()) : null);
            testCase.setTagsJson(request.tags() != null ? objectMapper.writeValueAsString(request.tags()) : null);
        } catch (JsonProcessingException e) {
            log.error("Ошибка сериализации JSON полей: {}", e.getMessage());
        }
        testCase.setExpectedResult(request.expectedResult());
    }
}
