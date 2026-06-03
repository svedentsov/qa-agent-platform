package com.svedentsov.qa.knowledge.service;

import com.svedentsov.qa.knowledge.domain.KnowledgeSpace;
import com.svedentsov.qa.knowledge.dto.CreateSpaceRequest;
import com.svedentsov.qa.knowledge.dto.KnowledgeSpaceDto;
import com.svedentsov.qa.knowledge.repository.KnowledgeSpaceRepository;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class KnowledgeSpaceService {

    private static final String DEFAULT_SPACE_NAME = "Home";

    private final KnowledgeSpaceRepository spaceRepository;
    private final SecurityContextAccessor securityContextAccessor;
    @Value("${app.knowledge.bootstrap-actor:platform-bootstrap}")
    private String bootstrapActor;

    public Flux<KnowledgeSpaceDto> getAllSpaces() {
        return ensureDefaultSpace()
                .thenMany(spaceRepository.findAllOrdered())
                .flatMap(this::enrichWithStats);
    }

    public Flux<KnowledgeSpaceDto> getActiveSpaces() {
        return ensureDefaultSpace()
                .thenMany(spaceRepository.findByStatusOrdered("ACTIVE"))
                .flatMap(this::enrichWithStats);
    }

    public Mono<KnowledgeSpaceDto> getSpace(UUID id) {
        return spaceRepository.findById(id)
                .flatMap(this::enrichWithStats);
    }

    public Mono<KnowledgeSpace> ensureDefaultSpace() {
        return spaceRepository.findByName(DEFAULT_SPACE_NAME)
                .switchIfEmpty(spaceRepository.findAllOrdered().next())
                .switchIfEmpty(Mono.defer(() ->
                    spaceRepository.save(KnowledgeSpace.builder()
                            .name(DEFAULT_SPACE_NAME)
                            .description("Базовое пространство знаний")
                            .status("ACTIVE")
                            .sortOrder(0)
                            .createdBy(bootstrapActor)
                            .createdAt(OffsetDateTime.now())
                            .updatedAt(OffsetDateTime.now())
                            .build())
                ));
    }

    @Transactional
    public Mono<KnowledgeSpaceDto> createSpace(CreateSpaceRequest request) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(actor -> spaceRepository.findMaxSortOrder()
                        .defaultIfEmpty(0)
                        .flatMap(maxSortOrder -> spaceRepository.save(KnowledgeSpace.builder()
                                .name(request.getName())
                                .description(request.getDescription())
                                .status("ACTIVE")
                                .sortOrder(maxSortOrder + 10)
                                .createdBy(actor)
                                .createdAt(OffsetDateTime.now())
                                .updatedAt(OffsetDateTime.now())
                                .build())))
                .flatMap(this::enrichWithStats);
    }

    @Transactional
    public Mono<KnowledgeSpaceDto> createSpaceWithAutoName() {
        return spaceRepository.findAllOrdered()
                .map(KnowledgeSpace::getName)
                .collectList()
                .flatMap(existingNamesList -> {
                    var existingNames = new HashSet<>(existingNamesList);
                    int index = 1;
                    while (existingNames.contains("Новое пространство " + index)) {
                        index++;
                    }
                    CreateSpaceRequest request = new CreateSpaceRequest();
                    request.setName("Новое пространство " + index);
                    return createSpace(request);
                });
    }

    @Transactional
    public Mono<KnowledgeSpaceDto> updateSpace(UUID id, CreateSpaceRequest request) {
        return spaceRepository.findById(id)
                .flatMap(space -> {
                    space.setName(request.getName());
                    space.setDescription(request.getDescription());
                    space.setUpdatedAt(OffsetDateTime.now());
                    return spaceRepository.save(space);
                })
                .flatMap(this::enrichWithStats);
    }

    @Transactional
    public Mono<Void> deleteSpace(UUID id) {
        return Mono.when(
                        spaceRepository.detachPages(id),
                        spaceRepository.detachFiles(id)
                )
                .then(spaceRepository.deleteById(id));
    }

    @Transactional
    public Mono<KnowledgeSpaceDto> archiveSpace(UUID id) {
        return spaceRepository.findById(id)
                .flatMap(space -> {
                    space.setStatus("ARCHIVED");
                    space.setUpdatedAt(OffsetDateTime.now());
                    return spaceRepository.save(space);
                })
                .flatMap(this::enrichWithStats);
    }

    @Transactional
    public Mono<KnowledgeSpaceDto> unarchiveSpace(UUID id) {
        return spaceRepository.findById(id)
                .flatMap(space -> {
                    space.setStatus("ACTIVE");
                    space.setUpdatedAt(OffsetDateTime.now());
                    return spaceRepository.save(space);
                })
                .flatMap(this::enrichWithStats);
    }

    public Flux<UUID> getPageIdsBySpace(UUID spaceId) {
        return spaceRepository.findPageIdsBySpaceId(spaceId);
    }

    public Flux<UUID> getFileIdsBySpace(UUID spaceId) {
        return spaceRepository.findFileIdsBySpaceId(spaceId);
    }

    private Mono<KnowledgeSpaceDto> enrichWithStats(KnowledgeSpace space) {
        Mono<Long> pageCount = spaceRepository.countPagesBySpaceId(space.getId());
        Mono<Long> fileCount = spaceRepository.countFilesBySpaceId(space.getId());

        return Mono.zip(pageCount, fileCount)
                .map(tuple -> KnowledgeSpaceDto.builder()
                        .id(space.getId())
                        .name(space.getName())
                        .description(space.getDescription())
                        .status(space.getStatus())
                        .sortOrder(space.getSortOrder())
                        .createdBy(space.getCreatedBy())
                        .createdAt(space.getCreatedAt())
                        .updatedAt(space.getUpdatedAt())
                        .totalItems(tuple.getT1() + tuple.getT2())
                        .build());
    }
}
