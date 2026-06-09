package com.svedentsov.qa.knowledge.artifact.service;

import com.svedentsov.qa.knowledge.artifact.domain.Artifact;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactRevision;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactDiffDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactPublishedPageDiffDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactRevisionDto;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRevisionRepository;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ArtifactRevisionService {

    private final ArtifactRevisionRepository revisionRepository;
    private final ArtifactRepository artifactRepository;
    private final KnowledgePageRepository knowledgePageRepository;
    private final ArtifactJsonMapper jsonMapper;
    private final ArtifactDtoMapper dtoMapper;

    public Mono<ArtifactRevision> snapshot(
            Artifact artifact,
            String changeType,
            String actor,
            String changeDescription) {

        return revisionRepository.findMaxRevisionNumber(artifact.getId())
                .defaultIfEmpty(0)
                .flatMap(current -> revisionRepository.save(ArtifactRevision.builder()
                        .artifactId(artifact.getId())
                        .runId(artifact.getRunId())
                        .revisionNumber(current + 1)
                        .changeType(changeType)
                        .title(artifact.getTitle())
                        .payloadJson(artifact.getPayloadJson())
                        .renderedMarkdown(artifact.getRenderedMarkdown())
                        .diffSummaryJson(jsonMapper.toJson(Map.of(
                                "description", defaultString(changeDescription),
                                "status", defaultString(artifact.getStatus())
                        )))
                        .createdBy(actor)
                        .build()));
    }

    public Flux<ArtifactRevisionDto> list(UUID artifactId) {
        return revisionRepository.findByArtifactIdOrderByRevisionNumberDesc(artifactId)
                .map(dtoMapper::toDto);
    }

    public Mono<ArtifactDiffDto> diff(UUID artifactId, Integer fromRevision, Integer toRevision) {
        if (fromRevision == null || toRevision == null) {
            return Mono.error(new IllegalArgumentException("Нужно указать fromRevision и toRevision."));
        }
        return Mono.zip(load(artifactId, fromRevision), load(artifactId, toRevision))
                .map(tuple -> toDiff(artifactId, tuple.getT1(), tuple.getT2()));
    }

    public Mono<ArtifactPublishedPageDiffDto> diffPublishedPage(UUID artifactId) {
        return artifactRepository.findById(artifactId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Артефакт не найден: " + artifactId)))
                .flatMap(artifact -> {
                    if (artifact.getTargetKnowledgePageId() == null) {
                        return Mono.error(new ResourceNotFoundException(
                                "Артефакт еще не опубликован в страницу базы знаний: " + artifactId));
                    }
                    return knowledgePageRepository.findById(artifact.getTargetKnowledgePageId())
                            .switchIfEmpty(Mono.error(new ResourceNotFoundException(
                                    "Опубликованная страница артефакта не найдена: " + artifact.getTargetKnowledgePageId())))
                            .map(page -> toPublishedPageDiff(artifact, page));
                });
    }

    private Mono<ArtifactRevision> load(UUID artifactId, Integer revisionNumber) {
        return revisionRepository.findByArtifactIdAndRevisionNumber(artifactId, revisionNumber)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException(
                        "Версия артефакта не найдена: " + artifactId + " #" + revisionNumber)));
    }

    private ArtifactDiffDto toDiff(UUID artifactId, ArtifactRevision from, ArtifactRevision to) {
        Map<String, Object> fromPayload = jsonMapper.toMap(from.getPayloadJson());
        Map<String, Object> toPayload = jsonMapper.toMap(to.getPayloadJson());
        PayloadKeyDiff payloadDiff = diffPayloadKeys(fromPayload, toPayload);

        boolean markdownChanged = !Objects.equals(
                defaultString(from.getRenderedMarkdown()),
                defaultString(to.getRenderedMarkdown()));
        boolean titleChanged = !Objects.equals(defaultString(from.getTitle()), defaultString(to.getTitle()));

        return new ArtifactDiffDto(
                artifactId,
                from.getRevisionNumber(),
                to.getRevisionNumber(),
                titleChanged,
                markdownChanged,
                payloadDiff.added(),
                payloadDiff.removed(),
                payloadDiff.changed(),
                Map.of(
                        "fromChangeType", from.getChangeType(),
                        "toChangeType", to.getChangeType(),
                        "changeCount", payloadDiff.changeCount() + (markdownChanged ? 1 : 0) + (titleChanged ? 1 : 0)
                )
        );
    }

    private ArtifactPublishedPageDiffDto toPublishedPageDiff(Artifact artifact, KnowledgePage page) {
        Map<String, Object> artifactPayload = jsonMapper.toMap(artifact.getPayloadJson());
        Map<String, Object> pagePayload = jsonMapper.toMap(page.getArtifactPayloadJson());
        PayloadKeyDiff payloadDiff = diffPayloadKeys(artifactPayload, pagePayload);

        boolean titleChanged = !Objects.equals(defaultString(artifact.getTitle()), defaultString(page.getTitle()));
        boolean markdownChanged = !Objects.equals(
                defaultString(artifact.getRenderedMarkdown()),
                defaultString(page.getContent()));
        boolean payloadChanged = payloadDiff.changeCount() > 0;

        return new ArtifactPublishedPageDiffDto(
                artifact.getId(),
                page.getId(),
                titleChanged,
                markdownChanged,
                payloadChanged,
                payloadDiff.added(),
                payloadDiff.removed(),
                payloadDiff.changed(),
                Map.of(
                        "comparisonMode", "ARTIFACT_TO_PUBLISHED_PAGE",
                        "artifactStatus", defaultString(artifact.getStatus()),
                        "knowledgePageStatus", defaultString(page.getStatus()),
                        "artifactMarkdownLength", defaultString(artifact.getRenderedMarkdown()).length(),
                        "knowledgePageContentLength", defaultString(page.getContent()).length(),
                        "changeCount", payloadDiff.changeCount() + (markdownChanged ? 1 : 0) + (titleChanged ? 1 : 0)
                )
        );
    }

    private PayloadKeyDiff diffPayloadKeys(Map<String, Object> fromPayload, Map<String, Object> toPayload) {
        Set<String> fromKeys = new LinkedHashSet<>(fromPayload.keySet());
        Set<String> toKeys = new LinkedHashSet<>(toPayload.keySet());

        List<String> added = new ArrayList<>(toKeys);
        added.removeAll(fromKeys);
        List<String> removed = new ArrayList<>(fromKeys);
        removed.removeAll(toKeys);
        List<String> changed = fromKeys.stream()
                .filter(toKeys::contains)
                .filter(key -> !Objects.equals(fromPayload.get(key), toPayload.get(key)))
                .toList();

        return new PayloadKeyDiff(added, removed, changed);
    }

    private String defaultString(String value) {
        return value == null ? "" : value;
    }

    private record PayloadKeyDiff(
            List<String> added,
            List<String> removed,
            List<String> changed
    ) {
        int changeCount() {
            return added.size() + removed.size() + changed.size();
        }
    }
}
