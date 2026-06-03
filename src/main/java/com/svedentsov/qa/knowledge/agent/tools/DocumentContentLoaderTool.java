package com.svedentsov.qa.knowledge.agent.tools;

import com.svedentsov.qa.ingestion.ContentExtractionService;
import com.svedentsov.qa.knowledge.agent.model.LoadedKnowledgeDocument;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionRun;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.tms.agent.tools.AgentTool;
import com.svedentsov.qa.web.domain.repository.FileMetadataRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.file.Path;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class DocumentContentLoaderTool implements AgentTool<DocumentContentLoaderTool.Request, LoadedKnowledgeDocument> {

    public static final String NAME = "document-content-loader-tool";

    private final FileMetadataRepository fileMetadataRepository;
    private final KnowledgePageRepository knowledgePageRepository;
    private final ContentExtractionService contentExtractionService;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Loads extracted content for an uploaded knowledge file or an existing knowledge page.";
    }

    @Override
    public Mono<LoadedKnowledgeDocument> execute(Request request) {
        if (KnowledgeDecompositionRun.SOURCE_TYPE_PAGE.equals(request.sourceType())) {
            return loadPage(request.sourceId());
        }
        return loadFile(request.sourceId());
    }

    private Mono<LoadedKnowledgeDocument> loadFile(UUID fileId) {
        return fileMetadataRepository.findById(fileId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("File not found: " + fileId)))
                .flatMap(file -> knowledgePageRepository.findBySourceFileId(fileId)
                        .map(KnowledgePage::getContent)
                        .filter(this::hasText)
                        .switchIfEmpty(Mono.fromCallable(() -> contentExtractionService.extractContent(
                                        Path.of(file.getFilePath()),
                                        file.getMimeType()
                                ))
                                .subscribeOn(Schedulers.boundedElastic()))
                        .map(content -> new LoadedKnowledgeDocument(
                                KnowledgeDecompositionRun.SOURCE_TYPE_FILE,
                                fileId,
                                fileId,
                                null,
                                file.getSpaceId(),
                                file.getFileName(),
                                content
                        )));
    }

    private Mono<LoadedKnowledgeDocument> loadPage(UUID pageId) {
        return knowledgePageRepository.findById(pageId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Knowledge page not found: " + pageId)))
                .filter(page -> hasText(page.getContent()))
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Knowledge page is empty: " + pageId)))
                .map(page -> new LoadedKnowledgeDocument(
                        KnowledgeDecompositionRun.SOURCE_TYPE_PAGE,
                        pageId,
                        null,
                        pageId,
                        page.getSpaceId(),
                        page.getTitle(),
                        page.getContent()
                ));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public record Request(
            String sourceType,
            UUID sourceId
    ) {
    }
}
