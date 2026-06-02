package com.svedentsov.qa.knowledge.api;

import com.svedentsov.qa.knowledge.domain.KnowledgePage;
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

    @GetMapping
    public Flux<KnowledgePage> list() {
        return service.getAllPages();
    }

    @GetMapping("/{id}")
    public Mono<KnowledgePage> get(@PathVariable UUID id) {
        return service.getPage(id);
    }

    @PostMapping
    public Mono<KnowledgePage> save(@RequestBody KnowledgePage page) {
        return service.savePage(page);
    }

    @PutMapping("/{id}")
    public Mono<KnowledgePage> update(@PathVariable UUID id, @RequestBody KnowledgePage page) {
        page.setId(id);
        return service.savePage(page);
    }

    @PatchMapping("/{id}/title")
    public Mono<KnowledgePage> updateTitle(@PathVariable UUID id, @RequestBody UpdateKnowledgePageTitleRequest request) {
        return service.updatePageTitle(id, request == null ? null : request.getTitle());
    }

    @DeleteMapping("/{id}")
    public Mono<Void> delete(@PathVariable UUID id) {
        return service.deletePage(id);
    }

    @PostMapping("/reindex")
    public Flux<KnowledgePage> reindexMultiple(@RequestBody List<UUID> ids) {
        return service.reindexPages(ids);
    }
}
