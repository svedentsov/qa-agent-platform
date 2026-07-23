package com.svedentsov.qa.knowledge.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.dto.KnowledgePageDto;
import com.svedentsov.qa.knowledge.dto.UpdateKnowledgePageSpaceRequest;
import com.svedentsov.qa.knowledge.dto.UpdateKnowledgePageTitleRequest;
import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
import com.svedentsov.qa.orchestration.runtime.source.SourceGrantService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/knowledge-base")
@RequiredArgsConstructor
@Tag(name = "Knowledge Base", description = "Управление внутренними страницами знаний")
public class KnowledgeBaseController {

    private final KnowledgeBaseService service;
    private final ObjectMapper objectMapper;

    @GetMapping
    public Flux<KnowledgePageDto> list() {
        return service.getAllPages()
                .concatMap(this::toDto);
    }

    @GetMapping("/{id}")
    public Mono<KnowledgePageDto> get(@PathVariable UUID id) {
        return service.getPage(id)
                .flatMap(this::toDto);
    }

    @PostMapping
    public Mono<KnowledgePageDto> save(@RequestBody KnowledgePage page) {
        return service.savePage(page)
                .flatMap(this::toDto);
    }

    @PutMapping("/{id}")
    public Mono<KnowledgePageDto> update(@PathVariable UUID id, @RequestBody KnowledgePage page) {
        page.setId(id);
        return service.savePage(page)
                .flatMap(this::toDto);
    }

    @PatchMapping("/{id}/title")
    public Mono<KnowledgePageDto> updateTitle(@PathVariable UUID id, @RequestBody UpdateKnowledgePageTitleRequest request) {
        return service.updatePageTitle(id, request == null ? null : request.getTitle())
                .flatMap(this::toDto);
    }

    @PatchMapping("/{id}/space")
    public Mono<KnowledgePageDto> updateSpace(@PathVariable UUID id, @RequestBody UpdateKnowledgePageSpaceRequest request) {
        return service.updatePageSpace(id, request == null ? null : request.spaceId())
                .flatMap(this::toDto);
    }

    @DeleteMapping("/{id}")
    public Mono<Void> delete(@PathVariable UUID id) {
        return service.deletePage(id);
    }

    @PostMapping("/reindex")
    public Flux<KnowledgePageDto> reindexMultiple(@RequestBody List<UUID> ids) {
        return service.reindexPages(ids)
                .concatMap(this::toDto);
    }

    @GetMapping("/{id}/grants")
    public Flux<SourceGrantService.SourceGrantView> listGrants(@PathVariable UUID id) {
        return service.listPageGrants(id);
    }

    @PostMapping("/{id}/grants")
    public Mono<SourceGrantService.SourceGrantView> grantRead(
            @PathVariable UUID id,
            @RequestBody ReadGrantRequest request
    ) {
        return service.grantPageRead(id, request == null ? null : request.username());
    }

    @DeleteMapping("/{id}/grants/{granteeUserId}")
    public Mono<Void> revokeRead(@PathVariable UUID id, @PathVariable UUID granteeUserId) {
        return service.revokePageRead(id, granteeUserId);
    }

    @PostMapping("/{id}/ownership-transfer")
    public Mono<SourceGrantService.OwnershipTransferView> transferOwnership(
            @PathVariable UUID id,
            @RequestBody OwnershipTransferRequest request
    ) {
        return service.transferPageOwnership(id, request == null ? null : request.username());
    }

    private Mono<KnowledgePageDto> toDto(KnowledgePage page) {
        return Mono.zip(service.canEditPage(page), service.canManagePageGrants(page))
                .map(access -> KnowledgePageDto.from(
                        page,
                        objectMapper,
                        access.getT1(),
                        access.getT2()
                ));
    }

    public record ReadGrantRequest(String username) {
    }

    public record OwnershipTransferRequest(String username) {
    }
}
