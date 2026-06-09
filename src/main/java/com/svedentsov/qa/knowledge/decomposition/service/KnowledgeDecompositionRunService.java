package com.svedentsov.qa.knowledge.decomposition.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeDecompositionRunService {

    private final KnowledgeDecompositionRunRepository runRepository;
    private final FileMetadataRepository fileMetadataRepository;
    private final KnowledgePageRepository knowledgePageRepository;
    private final RequirementDecompositionOrchestrator orchestrator;
    private final KnowledgeDecompositionProfileService profileService;
    private final SecurityContextAccessor securityContextAccessor;
    private final ObjectMapper objectMapper;

    public Mono<KnowledgeDecompositionRunDto> startRun(
            UUID fileId,
            StartKnowledgeDecompositionRunRequest request) {

        UUID requestedSpaceId = request == null ? null : request.spaceId();

        return securityContextAccessor.getCurrentUsername()
                .flatMap(userName -> loadAllowedFile(fileId, requestedSpaceId, userName)
                        .flatMap(file -> runRepository.findActiveBySource(KnowledgeDecompositionRun.SOURCE_TYPE_FILE, fileId)
                                .map(run -> new StartResult(run, false))
                                .switchIfEmpty(Mono.defer(() -> createFileRun(file, userName, request)
                                        .map(run -> new StartResult(run, true))))))
                .map(result -> new StartResponse(
                        toDto(result.run()),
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
                                .switchIfEmpty(Mono.defer(() -> createPageRun(page, userName, request)
                                        .map(run -> new StartResult(run, true))))))
                .map(result -> new StartResponse(
                        toDto(result.run()),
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
                .map(this::toDto);
    }

    public Mono<KnowledgeDecompositionRunDto> getLatestRun(UUID fileId) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(userName -> loadAllowedFile(fileId, null, userName)
                        .then(runRepository.findLatestBySource(KnowledgeDecompositionRun.SOURCE_TYPE_FILE, fileId))
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException(
                                "Decomposition run not found for file: " + fileId))))
                .map(this::toDto);
    }

    public Mono<KnowledgeDecompositionRunDto> getLatestPageRun(UUID pageId) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(userName -> loadAllowedPage(pageId, null)
                        .then(runRepository.findLatestBySource(KnowledgeDecompositionRun.SOURCE_TYPE_PAGE, pageId))
                        .switchIfEmpty(Mono.error(new ResourceNotFoundException(
                                "Decomposition run not found for page: " + pageId))))
                .map(this::toDto);
    }

    public Flux<KnowledgeDecompositionRunDto> listPageRuns(UUID pageId) {
        return securityContextAccessor.getCurrentUsername()
                .flatMapMany(userName -> loadAllowedPage(pageId, null)
                        .thenMany(runRepository.findBySourceOrderByCreatedAtDesc(
                                KnowledgeDecompositionRun.SOURCE_TYPE_PAGE,
                                pageId)))
                .map(this::toDto);
    }

    public Flux<KnowledgeDecompositionRunDto> listFileRuns(UUID fileId) {
        return securityContextAccessor.getCurrentUsername()
                .flatMapMany(userName -> loadAllowedFile(fileId, null, userName)
                        .thenMany(runRepository.findBySourceOrderByCreatedAtDesc(
                                KnowledgeDecompositionRun.SOURCE_TYPE_FILE,
                                fileId)))
                .map(this::toDto);
    }

    public Flux<KnowledgeDecompositionRunDto> listRecentRuns(int limit) {
        int safeLimit = Math.max(1, Math.min(200, limit <= 0 ? 50 : limit));
        return securityContextAccessor.getCurrentUsername()
                .flatMapMany(userName -> runRepository.findRecent(safeLimit)
                        .concatMap(run -> validateRunSource(run, userName)
                                .thenReturn(toDto(run))
                                .onErrorResume(error -> Mono.empty())));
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

    private Mono<KnowledgeDecompositionRun> createFileRun(
            FileMetadata file,
            String requestedBy,
            StartKnowledgeDecompositionRunRequest request) {
        return resolveRunProfile(request)
                .flatMap(profile -> {
                    KnowledgeDecompositionRun run = KnowledgeDecompositionRun.builder()
                            .fileId(file.getId())
                            .sourceType(KnowledgeDecompositionRun.SOURCE_TYPE_FILE)
                            .sourceId(file.getId())
                            .spaceId(file.getSpaceId())
                            .profileId(profile.profileId())
                            .profileVersionId(profile.profileVersionId())
                            .runMode(resolveRunMode(request, KnowledgeDecompositionRun.RUN_MODE_PERSIST))
                            .previewOnly(request != null && request.isPreviewOnly())
                            .generateDrafts(request != null && request.shouldGenerateDrafts())
                            .configJson(configJson(profile.config()))
                            .requestedBy(requestedBy)
                            .build();
                    return runRepository.save(run);
                });
    }

    private Mono<KnowledgeDecompositionRun> createPageRun(
            KnowledgePage page,
            String requestedBy,
            StartKnowledgeDecompositionRunRequest request) {
        return resolveRunProfile(request)
                .flatMap(profile -> {
                    KnowledgeDecompositionRun run = KnowledgeDecompositionRun.builder()
                            .fileId(null)
                            .sourceType(KnowledgeDecompositionRun.SOURCE_TYPE_PAGE)
                            .sourceId(page.getId())
                            .spaceId(page.getSpaceId())
                            .profileId(profile.profileId())
                            .profileVersionId(profile.profileVersionId())
                            .runMode(resolveRunMode(request, KnowledgeDecompositionRun.RUN_MODE_PERSIST))
                            .previewOnly(request != null && request.isPreviewOnly())
                            .generateDrafts(request != null && request.shouldGenerateDrafts())
                            .configJson(configJson(profile.config()))
                            .requestedBy(requestedBy)
                            .build();
                    return runRepository.save(run);
                });
    }

    private String resolveRunMode(StartKnowledgeDecompositionRunRequest request, String fallback) {
        if (request == null || request.runMode() == null || request.runMode().isBlank()) {
            return request != null && request.isPreviewOnly()
                    ? KnowledgeDecompositionRun.RUN_MODE_PREVIEW
                    : fallback;
        }
        return request.runMode().trim().toUpperCase(java.util.Locale.ROOT);
    }

    private Mono<RunProfileSelection> resolveRunProfile(StartKnowledgeDecompositionRunRequest request) {
        Map<String, Object> overrides = request == null || request.overrideConfig() == null
                ? Map.of()
                : request.overrideConfig();
        if (request == null || request.profileId() == null) {
            return Mono.just(new RunProfileSelection(null, null, overrides));
        }
        return profileService.resolveProfileVersion(request.profileId(), request.profileVersionId())
                .map(profile -> new RunProfileSelection(
                        profile.profileId(),
                        profile.profileVersionId(),
                        mergeConfig(profile.config(), overrides)));
    }

    private Json configJson(Map<String, Object> config) {
        try {
            return Json.of(objectMapper.writeValueAsString(config == null ? Map.of() : config));
        } catch (JsonProcessingException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Конфигурация декомпозиции не является JSON-совместимой.", e);
        }
    }

    private Map<String, Object> mergeConfig(Map<String, Object> base, Map<String, Object> overrides) {
        Map<String, Object> merged = new LinkedHashMap<>();
        if (base != null) {
            merged.putAll(base);
        }
        if (overrides == null || overrides.isEmpty()) {
            return merged;
        }
        overrides.forEach((key, value) -> {
            Object current = merged.get(key);
            if (current instanceof Map<?, ?> currentMap && value instanceof Map<?, ?> valueMap) {
                merged.put(key, mergeConfig(castMap(currentMap), castMap(valueMap)));
            } else {
                merged.put(key, value);
            }
        });
        return merged;
    }

    private Map<String, Object> castMap(Map<?, ?> map) {
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, value) -> result.put(String.valueOf(key), value));
        return result;
    }

    private KnowledgeDecompositionRunDto toDto(KnowledgeDecompositionRun run) {
        return KnowledgeDecompositionRunDto.from(run, configFromJson(run.getConfigJson()));
    }

    private Map<String, Object> configFromJson(Json json) {
        if (json == null || json.asString() == null || json.asString().isBlank()) {
            return Map.of();
        }
        try {
            Map<String, Object> config = objectMapper.readValue(json.asString(), new TypeReference<>() {
            });
            return new LinkedHashMap<>(config);
        } catch (IOException ignored) {
            return Map.of();
        }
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

    private record RunProfileSelection(UUID profileId, UUID profileVersionId, Map<String, Object> config) {
    }
}
