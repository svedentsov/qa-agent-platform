package com.svedentsov.qa.crawler.api;

import com.svedentsov.qa.crawler.confluence.ConfluenceCrawlerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/crawlers")
@RequiredArgsConstructor
@Tag(name = "Crawlers API", description = "Управление индексацией внешних источников")
public class ConfluenceCrawlerController {

    private final ConfluenceCrawlerService crawlerService;

    @PostMapping("/confluence/spaces/{spaceKey}/index")
    @Operation(summary = "Запустить индексацию пространства Confluence")
    public Mono<ResponseEntity<Void>> crawlConfluenceSpace(
            @PathVariable String spaceKey,
            @RequestParam(defaultValue = "docs") String category,
            @RequestParam(required = false) UUID integrationId) {
        return crawlerService.crawlSpaceForCurrentUser(spaceKey, category, integrationId)
                .map(started -> started
                        ? ResponseEntity.accepted().<Void>build()
                        : ResponseEntity.status(409).<Void>build()
                );
    }
}
