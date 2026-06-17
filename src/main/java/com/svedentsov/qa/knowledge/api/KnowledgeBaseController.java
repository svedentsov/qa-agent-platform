package com.svedentsov.qa.knowledge.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.dto.KnowledgePageDto;
import com.svedentsov.qa.knowledge.dto.UpdateKnowledgePageSpaceRequest;
import com.svedentsov.qa.knowledge.dto.UpdateKnowledgePageTitleRequest;
import com.svedentsov.qa.knowledge.service.KnowledgeBaseService;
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
                .map(this::toDto);
    }

    @GetMapping("/{id}")
    public Mono<KnowledgePageDto> get(@PathVariable UUID id) {
        return service.getPage(id)
                .map(this::toDto);
    }

    @PostMapping
    public Mono<KnowledgePageDto> save(@RequestBody KnowledgePage page) {
        return service.savePage(page)
                .map(this::toDto);
    }

    @PutMapping("/{id}")
    public Mono<KnowledgePageDto> update(@PathVariable UUID id, @RequestBody KnowledgePage page) {
        page.setId(id);
        return service.savePage(page)
                .map(this::toDto);
    }

    @PatchMapping("/{id}/title")
    public Mono<KnowledgePageDto> updateTitle(@PathVariable UUID id, @RequestBody UpdateKnowledgePageTitleRequest request) {
        return service.updatePageTitle(id, request == null ? null : request.getTitle())
                .map(this::toDto);
    }

    @PatchMapping("/{id}/space")
    public Mono<KnowledgePageDto> updateSpace(@PathVariable UUID id, @RequestBody UpdateKnowledgePageSpaceRequest request) {
        return service.updatePageSpace(id, request == null ? null : request.spaceId())
                .map(this::toDto);
    }

    @DeleteMapping("/{id}")
    public Mono<Void> delete(@PathVariable UUID id) {
        return service.deletePage(id);
    }

    @PostMapping("/reindex")
    public Flux<KnowledgePageDto> reindexMultiple(@RequestBody List<UUID> ids) {
        return service.reindexPages(ids)
                .map(this::toDto);
    }

    private KnowledgePageDto toDto(KnowledgePage page) {
        return KnowledgePageDto.from(page, objectMapper);
    }
}
