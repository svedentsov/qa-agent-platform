package com.svedentsov.qa.knowledge.api;

import com.svedentsov.qa.knowledge.dto.CreatePageTreeNodeRequest;
import com.svedentsov.qa.knowledge.dto.KnowledgePageTreeNodeDto;
import com.svedentsov.qa.knowledge.dto.MovePageTreeNodeRequest;
import com.svedentsov.qa.knowledge.dto.ReorderPageTreeRequest;
import com.svedentsov.qa.knowledge.service.KnowledgePageTreeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/knowledge/page-tree")
@RequiredArgsConstructor
@Tag(name = "Knowledge Page Tree", description = "Tree structure for knowledge pages and files")
public class KnowledgePageTreeController {

    private final KnowledgePageTreeService treeService;

    @GetMapping
    @Operation(summary = "Get knowledge page tree")
    public Flux<KnowledgePageTreeNodeDto> getTree(@RequestParam(required = false) UUID spaceId) {
        return treeService.getTree(spaceId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a page tree node")
    public Mono<KnowledgePageTreeNodeDto> createNode(@RequestBody CreatePageTreeNodeRequest request) {
        return treeService.createNode(request);
    }

    @PutMapping("/{id}/move")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Move a page tree node")
    public Mono<Void> moveNode(@PathVariable UUID id, @RequestBody MovePageTreeNodeRequest request) {
        return treeService.moveNode(id, request);
    }

    @PutMapping("/reorder")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Persist visible page tree order")
    public Mono<Void> reorderNodes(@RequestBody ReorderPageTreeRequest request) {
        return treeService.reorderNodes(request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a page tree node without deleting the underlying item")
    public Mono<Void> deleteNode(@PathVariable UUID id) {
        return treeService.deleteNode(id);
    }
}
