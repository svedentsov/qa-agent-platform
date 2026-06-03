package com.svedentsov.qa.knowledge.decomposition.service;

import com.svedentsov.qa.knowledge.agent.RequirementDecompositionOrchestrator;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionRunDto;
import com.svedentsov.qa.knowledge.decomposition.dto.StartKnowledgeDecompositionRunRequest;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionRunRepository;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.web.domain.model.FileMetadata;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeDecompositionRunService {

    private final KnowledgeDecompositionRunRepository runRepository;
    private final FileMetadataRepository fileMetadataRepository;
    private final KnowledgePageRepository knowledgePageRepository;
    private final RequirementDecompositionOrchestrator orchestrator;
    private final SecurityContextAccessor securityContextAccessor;

    public Mono<KnowledgeDecompositionRunDto> startRun(
            UUID fileId,
            StartKnowledgeDecompositionRunRequest request) {

        UUID requestedSpaceId = request == null ? null : request.spaceId();

        return securityContextAccessor.getCurrentUsername()
                .flatMap(userName -> loadAllowedFile(fileId, requestedSpaceId, userName)
                        .flatMap(file -> runRepository.findActiveBySource(KnowledgeDecompositionRun.SOURCE_TYPE_FILE, fileId)
                                .map(run -> new StartResult(run, false))
                                .switchIfEmpty(Mono.defer(() -> createFileRun(file, userName)
                                        .map(run -> new StartResult(run, true))))))
                .map(result -> new StartResponse(
                        KnowledgeDecompositionRunDto.from(result.run()),
                        result.run(),
                        result.created()))
                .doOnNext(response -> {
                    if (response.created()) {
                        launchRun(response.run());
                    }
                })
                .map(StartResponse::dto);
    }

    public Mono<KnowledgeDecompositionRunDto> startPageRun(
            UUID pageId,
            StartKnowledgeDecompositionRunRequest request) {

        UUID requestedSpaceId = request == null ? null : request.spaceId();

        return securityContextAccessor.getCurrentUsername()
                .flatMap(userName -> loadAllowedPage(pageId, requestedSpaceId)
                        .flatMap(page -> runRepository.findActiveBySource(KnowledgeDecompositionRun.SOURCE_TYPE_PAGE, pageId)
                                .map(run -> new StartResult(run, false))
                                .switchIfEmpty(Mono.defer(() -> createPageRun(page, userName)
                                        .map(run -> new StartResult(run, true))))))
                .map(result -> new StartResponse(
                        KnowledgeDecompositionRunDto.from(result.run()),
                        result.run(),
                        result.created()))
                .doOnNext(response -> {
                    if (response.created()) {
                        launchRun(response.run());
                    }
                })
                .map(StartResponse::dto);
    }

    public Mono<KnowledgeDecompositionRunDto> getRun(UUID runId) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(userName -> runRepository.findById(runId)
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException("Decomposition run not found: " + runId)))
                        .flatMap(run -> validateRunSource(run, userName).thenReturn(run)))
                .map(KnowledgeDecompositionRunDto::from);
    }

    public Mono<KnowledgeDecompositionRunDto> getLatestRun(UUID fileId) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(userName -> loadAllowedFile(fileId, null, userName)
                        .then(runRepository.findLatestBySource(KnowledgeDecompositionRun.SOURCE_TYPE_FILE, fileId))
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException(
                                "Decomposition run not found for file: " + fileId))))
                .map(KnowledgeDecompositionRunDto::from);
    }

    public Mono<KnowledgeDecompositionRunDto> getLatestPageRun(UUID pageId) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(userName -> loadAllowedPage(pageId, null)
                        .then(runRepository.findLatestBySource(KnowledgeDecompositionRun.SOURCE_TYPE_PAGE, pageId))
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException(
                                "Decomposition run not found for page: " + pageId))))
                .map(KnowledgeDecompositionRunDto::from);
    }

    private Mono<FileMetadata> loadAllowedFile(UUID fileId, UUID requestedSpaceId, String userName) {
        return fileMetadataRepository.findById(fileId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("File not found: " + fileId)))
                .flatMap(file -> {
                    if (!userName.equals(file.getUserName())) {
                        return Mono.error(new AccessDeniedException("File belongs to another user."));
                    }
                    if (requestedSpaceId != null && !requestedSpaceId.equals(file.getSpaceId())) {
                        return Mono.error(new AccessDeniedException("File belongs to another knowledge space."));
                    }
                    return Mono.just(file);
                });
    }

    private Mono<KnowledgePage> loadAllowedPage(UUID pageId, UUID requestedSpaceId) {
        return knowledgePageRepository.findById(pageId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Knowledge page not found: " + pageId)))
                .flatMap(page -> {
                    if (requestedSpaceId != null && !requestedSpaceId.equals(page.getSpaceId())) {
                        return Mono.error(new AccessDeniedException("Knowledge page belongs to another knowledge space."));
                    }
                    return Mono.just(page);
                });
    }

    private Mono<Void> validateRunSource(KnowledgeDecompositionRun run, String userName) {
        String sourceType = run.getSourceType() == null
                ? KnowledgeDecompositionRun.SOURCE_TYPE_FILE
                : run.getSourceType();
        UUID sourceId = run.getSourceId() == null ? run.getFileId() : run.getSourceId();
        if (KnowledgeDecompositionRun.SOURCE_TYPE_PAGE.equals(sourceType)) {
            return loadAllowedPage(sourceId, run.getSpaceId()).then();
        }
        return loadAllowedFile(sourceId, run.getSpaceId(), userName).then();
    }

    private Mono<KnowledgeDecompositionRun> createFileRun(FileMetadata file, String requestedBy) {
        KnowledgeDecompositionRun run = KnowledgeDecompositionRun.builder()
                .fileId(file.getId())
                .sourceType(KnowledgeDecompositionRun.SOURCE_TYPE_FILE)
                .sourceId(file.getId())
                .spaceId(file.getSpaceId())
                .requestedBy(requestedBy)
                .build();
        return runRepository.save(run);
    }

    private Mono<KnowledgeDecompositionRun> createPageRun(KnowledgePage page, String requestedBy) {
        KnowledgeDecompositionRun run = KnowledgeDecompositionRun.builder()
                .fileId(null)
                .sourceType(KnowledgeDecompositionRun.SOURCE_TYPE_PAGE)
                .sourceId(page.getId())
                .spaceId(page.getSpaceId())
                .requestedBy(requestedBy)
                .build();
        return runRepository.save(run);
    }

    private void launchRun(KnowledgeDecompositionRun run) {
        orchestrator.execute(run)
                .subscribeOn(Schedulers.boundedElastic())
                .subscribe(
                        completed -> log.info("Knowledge decomposition run {} finished with status {}",
                                completed.getId(), completed.getStatus()),
                        error -> log.error("Knowledge decomposition run {} crashed: {}", run.getId(), error.getMessage(), error)
                );
    }

    private record StartResult(KnowledgeDecompositionRun run, boolean created) {
    }

    private record StartResponse(KnowledgeDecompositionRunDto dto, KnowledgeDecompositionRun run, boolean created) {
    }
}
