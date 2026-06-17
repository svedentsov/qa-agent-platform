package com.svedentsov.qa.web.application.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.ingestion.ContentExtractionService;
import com.svedentsov.qa.knowledge.traceability.KnowledgeTraceabilityService;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.tms.agent.TmsGenerationAgent;
import com.svedentsov.qa.tms.api.dto.ChecklistDraftResponse;
import com.svedentsov.qa.tms.api.dto.DraftItemDto;
import com.svedentsov.qa.tms.api.dto.SourceResponse;
import com.svedentsov.qa.tms.application.service.DraftService;
import com.svedentsov.qa.tms.application.service.TestCaseManagementService;
import com.svedentsov.qa.tms.domain.testcase.entity.ChecklistDraft;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseGenerationResult;
import com.svedentsov.qa.web.api.dto.GenerateTestsFromFileRequest;
import com.svedentsov.qa.web.api.dto.GeneratedTestCaseResponse;
import com.svedentsov.qa.web.domain.model.FileMetadata;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class FileTestGenerationService {

    private final FileMetadataRepository fileMetadataRepository;
    private final ContentExtractionService contentExtractionService;
    private final TmsGenerationAgent testCaseGeneratorAgent;
    private final TestCaseManagementService managementService;
    private final KnowledgeTraceabilityService traceabilityService;
    private final DraftService draftService;
    private final ObjectMapper objectMapper;
    private final SecurityContextAccessor securityContextAccessor;

    @Transactional
    public Mono<GeneratedTestCaseResponse> generateTestsFromFile(GenerateTestsFromFileRequest request) {
        log.info("Generating tests from file {} for project {}", request.fileId(), request.projectId());

        return securityContextAccessor.getCurrentUsername()
                .flatMap(userName -> fileMetadataRepository.findById(request.fileId())
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException(
                                "File not found: " + request.fileId())))
                        .flatMap(metadata -> {
                            if (!metadata.getUserName().equals(userName)) {
                                return Mono.error(new AccessDeniedException("Access denied."));
                            }

                            return resolveGenerationSource(metadata)
                                    .flatMap(source -> managementService.importFromFile(
                                                    request.projectId(),
                                                    source.importTitle(),
                                                    source.content(),
                                                    sha256(source.content()),
                                                    userName
                                            )
                                            .flatMap(sourceResponse -> linkSourceToKnowledgePage(
                                                    sourceResponse.id(),
                                                    request.knowledgePageId(),
                                                    userName
                                            ).thenReturn(sourceResponse))
                                            .flatMap(sourceResponse -> generateTestCases(
                                                    source.content(),
                                                    request,
                                                    sourceResponse,
                                                    source.responseFileName()
                                            )));
                        }));
    }

    private Mono<ResolvedGenerationSource> resolveGenerationSource(FileMetadata metadata) {
        return Mono.fromCallable(() -> contentExtractionService.extractContent(
                        Path.of(metadata.getFilePath()),
                        metadata.getMimeType()
                ))
                .map(content -> new ResolvedGenerationSource(
                        content,
                        metadata.getFileName(),
                        metadata.getFileName()
                ));
    }

    private Mono<Void> linkSourceToKnowledgePage(UUID sourceId, UUID knowledgePageId, String userName) {
        if (knowledgePageId == null) {
            return Mono.empty();
        }
        return traceabilityService.linkSourceToKnowledgePage(sourceId, knowledgePageId, userName).then();
    }

    private Mono<GeneratedTestCaseResponse> generateTestCases(
            String content,
            GenerateTestsFromFileRequest request,
            SourceResponse sourceResponse,
            String fileName
    ) {
        AgentContext context = new AgentContext(Map.of(
                "requirementsText", content,
                "testTypes", request.testTypes(),
                "count", request.count(),
                "projectId", request.projectId().toString(),
                "additionalContext", request.additionalContext() != null ? request.additionalContext() : ""
        ));

        return testCaseGeneratorAgent.execute(context)
                .flatMap(result -> {
                    if (result.status() == AgentResult.Status.FAILURE) {
                        throw new RuntimeException("Test case generation failed: " + result.summary());
                    }

                    List<TestCaseGenerationResult> testCases = toGeneratedTestCases(result.details().get("testCases"));
                    if (testCases.isEmpty()) {
                        return Mono.error(new IllegalStateException("No test cases were generated"));
                    }
                    long positiveCount = (Long) result.details().getOrDefault("positiveCount", 0L);
                    long negativeCount = (Long) result.details().getOrDefault("negativeCount", 0L);
                    long edgeCaseCount = (Long) result.details().getOrDefault("edgeCaseCount", 0L);

                    List<GeneratedTestCaseResponse.GeneratedTestCase> generatedTestCases = testCases.stream()
                            .map(tc -> new GeneratedTestCaseResponse.GeneratedTestCase(
                                    tc.title(),
                                    tc.description(),
                                    tc.type(),
                                    tc.steps(),
                                    tc.expectedResult(),
                                    tc.priority()
                            ))
                            .toList();

                    log.info("Generated {} test cases from file {}", testCases.size(), fileName);

                    return Mono.just(new GeneratedTestCaseResponse(
                            sourceResponse.id(),
                            null,
                            fileName,
                            generatedTestCases,
                            testCases.size(),
                            positiveCount,
                            negativeCount,
                            edgeCaseCount
                    ));
                })
                .flatMap(response -> createDraft(request.projectId(), sourceResponse.id(), response.testCases())
                        .map(draft -> new GeneratedTestCaseResponse(
                                response.sourceId(),
                                draft.id(),
                                response.fileName(),
                                response.testCases(),
                                response.totalCount(),
                                response.positiveCount(),
                                response.negativeCount(),
                                response.edgeCaseCount()
                        )));
    }

    private Mono<ChecklistDraftResponse> createDraft(
            UUID projectId,
            UUID sourceId,
            List<GeneratedTestCaseResponse.GeneratedTestCase> testCases
    ) {
        List<DraftItemDto> draftItems = testCases.stream()
                .map(testCase -> new DraftItemDto(
                        UUID.randomUUID().toString(),
                        testCase.title(),
                        testCase.description(),
                        testCase.priority()
                ))
                .toList();

        ChecklistDraft draft = ChecklistDraft.builder()
                .sourceId(sourceId)
                .projectId(projectId)
                .status(ChecklistDraft.DraftStatus.DRAFT)
                .draftItemsJson(toJson(draftItems))
                .generatedByAgent(testCaseGeneratorAgent.getName())
                .build();

        return draftService.createDraft(draft);
    }

    private List<TestCaseGenerationResult> toGeneratedTestCases(Object value) {
        if (value == null) {
            return List.of();
        }
        return objectMapper.convertValue(value, new TypeReference<>() {
        });
    }

    private Json toJson(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize generated draft", e);
        }
    }

    private String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm is not available", e);
        }
    }

    private record ResolvedGenerationSource(
            String content,
            String importTitle,
            String responseFileName
    ) {
    }
}
