package com.example.ragollama.tms.application.mapper;

import com.example.ragollama.tms.api.dto.*;
import com.example.ragollama.tms.domain.integration.entity.TestCaseProject;
import com.example.ragollama.tms.domain.testcase.entity.ChecklistDraft;
import com.example.ragollama.tms.domain.testcase.entity.TestCase;
import com.example.ragollama.tms.domain.testcase.entity.TestCaseSource;
import com.example.ragollama.tms.domain.testcase.entity.TestCaseVersion;
import com.example.ragollama.tms.domain.testcase.model.Priority;
import com.example.ragollama.tms.domain.testcase.model.TestCaseStatus;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class TestCaseMapper {

    private final ObjectMapper objectMapper;

    public String[] mapEnumsToStringArray(List<? extends Enum<?>> enums) {
        if (enums == null || enums.isEmpty()) {
            return null;
        }
        return enums.stream()
                .map(Enum::name)
                .toArray(String[]::new);
    }

    public ProjectResponse toProjectResponse(TestCaseProject project, long totalTestCases, long activeTestCases, long draftTestCases) {
        return new ProjectResponse(
                project.getId(),
                project.getName(),
                project.getDescription(),
                project.getConfluenceUrl(),
                project.getJiraProjectKey(),
                project.getStatus(),
                project.getSortOrder() != null ? project.getSortOrder() : 0,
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

    public ChecklistDraftResponse toChecklistDraftResponse(ChecklistDraft draft) {
        return new ChecklistDraftResponse(
                draft.getId(),
                draft.getSourceId(),
                draft.getProjectId(),
                draft.getStatus(),
                parseJson(draft.getDraftItemsJson(), new TypeReference<List<DraftItemDto>>() {
                }, List.of()),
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
                parseJson(testCase.getStepsJson(), new TypeReference<List<TestCaseStep>>() {
                }, List.of()),
                testCase.getExpectedResult(),
                parseJson(testCase.getTestDataJson(), new TypeReference<Map<String, Object>>() {
                }, Map.of()),
                testCase.isAutomated(),
                testCase.getAutomatedTestId(),
                testCase.getInputTokens(),
                testCase.getOutputTokens(),
                testCase.getGenerationDurationMs(),
                testCase.getProgress(),
                testCase.getCreatedBy(),
                testCase.getCreatedAt(),
                testCase.getUpdatedBy(),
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
                .createdAt(OffsetDateTime.now())
                .updatedAt(OffsetDateTime.now())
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
                .createdAt(OffsetDateTime.now())
                .extractedAt(OffsetDateTime.now())
                .build();
    }

    public TestCase toTestCaseEntity(CreateTestCaseRequest request, String createdBy) {
        return TestCase.builder()
                .projectId(request.projectId())
                .sourceId(request.sourceId())
                .checklistDraftId(request.checklistDraftId())
                .title(request.title())
                .description(request.description())
                .type(request.type())
                .priority(request.priority() != null ? request.priority() : Priority.MEDIUM)
                .status(request.status() != null ? request.status() : TestCaseStatus.DRAFT)
                .preconditions(request.preconditions())
                .stepsJson(toJson(request.steps()))
                .expectedResult(request.expectedResult())
                .testDataJson(toJson(request.testData()))
                .automated(false)
                .createdBy(createdBy)
                .createdAt(OffsetDateTime.now())
                .updatedAt(OffsetDateTime.now())
                .build();
    }

    public void updateTestCaseFromRequest(TestCase testCase, UpdateTestCaseRequest request) {
        testCase.setTitle(request.title());
        testCase.setDescription(request.description());
        testCase.setType(request.type());
        testCase.setPriority(request.priority());
        testCase.setStatus(request.status());
        testCase.setPreconditions(request.preconditions());
        testCase.setStepsJson(toJson(request.steps()));
        testCase.setTestDataJson(toJson(request.testData()));
        testCase.setExpectedResult(request.expectedResult());
        testCase.setUpdatedAt(OffsetDateTime.now());
    }

    public void updateDraftFromRequest(ChecklistDraft draft, UpdateDraftRequest request) {
        if (request.draftItems() != null) {
            draft.setDraftItemsJson(toJson(request.draftItems()));
        }
        if (request.reviewComments() != null) {
            draft.setReviewComments(request.reviewComments());
        }
        draft.setUpdatedAt(OffsetDateTime.now());
    }

    public ChecklistDraft.DraftItem toDraftItemEntity(DraftItemDto dto) {
        return ChecklistDraft.DraftItem.builder()
                .id(dto.id())
                .title(dto.title())
                .description(dto.description())
                .priority(dto.priority())
                .build();
    }

    /**
     * Преобразует сущность TestCaseVersion в DTO для API ответа.
     * Конвертирует Json поля в нативные Java типы для корректной сериализации Jackson.
     */
    public TestCaseVersionResponse toVersionResponse(TestCaseVersion version) {
        return new TestCaseVersionResponse(
                version.getId(),
                version.getTestCaseId(),
                version.getVersionNumber(),
                version.getTitle(),
                version.getDescription(),
                version.getType(),
                version.getPriority(),
                version.getStatus(),
                version.getPreconditions(),
                parseJson(version.getSteps(), new TypeReference<List<TestCaseStep>>() {
                }, List.of()),
                version.getExpectedResult(),
                parseJson(version.getTestData(), new TypeReference<Map<String, Object>>() {
                }, Map.of()),
                version.getAutomated(),
                version.getChangeType(),
                version.getChangeSummary(),
                version.getChangedFields(),
                parseJson(version.getDiff(), new TypeReference<Map<String, Object>>() {
                }, Map.of()),
                version.getChangedBy(),
                version.getChangedAt(),
                version.getPreviousVersionId()
        );
    }

    private Json toJson(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize to JSON", e);
            return Json.of("[]");
        }
    }

    private <T> T parseJson(Json json, TypeReference<T> typeReference, T defaultValue) {
        if (json == null || json.asString() == null || json.asString().isBlank()) {
            return defaultValue;
        }
        try {
            return objectMapper.readValue(json.asString(), typeReference);
        } catch (JsonProcessingException e) {
            log.error("Failed to parse JSON field: {}", json.asString(), e);
            return defaultValue;
        }
    }
}
