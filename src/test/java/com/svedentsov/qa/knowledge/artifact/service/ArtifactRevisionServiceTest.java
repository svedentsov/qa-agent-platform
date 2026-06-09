package com.svedentsov.qa.knowledge.artifact.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.artifact.domain.Artifact;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactRevisionRepository;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ArtifactRevisionServiceTest {

    @Mock
    private ArtifactRevisionRepository revisionRepository;

    @Mock
    private ArtifactRepository artifactRepository;

    @Mock
    private KnowledgePageRepository knowledgePageRepository;

    private ArtifactRevisionService service;

    @BeforeEach
    void setUp() {
        ArtifactJsonMapper jsonMapper = new ArtifactJsonMapper(new ObjectMapper());
        service = new ArtifactRevisionService(
                revisionRepository,
                artifactRepository,
                knowledgePageRepository,
                jsonMapper,
                new ArtifactDtoMapper(jsonMapper)
        );
    }

    @Test
    void diffPublishedPageComparesArtifactWithTargetKnowledgePage() {
        UUID artifactId = UUID.randomUUID();
        UUID pageId = UUID.randomUUID();
        Artifact artifact = Artifact.builder()
                .id(artifactId)
                .title("Описание таблицы: payments")
                .status(Artifact.STATUS_PUBLISHED)
                .targetKnowledgePageId(pageId)
                .payloadJson(Json.of("""
                        {"tableName":"payments","businessPurpose":"Хранит платежи.","columns":[]}
                        """))
                .renderedMarkdown("# Описание таблицы: payments\n\n## Назначение\n\nХранит платежи.\n")
                .build();
        KnowledgePage page = KnowledgePage.builder()
                .id(pageId)
                .title("Описание таблицы: payments")
                .content("# Описание таблицы: payments\n\n## Назначение\n\nХранит платежи и возвраты.\n")
                .status("SUCCESS")
                .artifactPayloadJson(Json.of("""
                        {"tableName":"payments","businessPurpose":"Хранит платежи и возвраты.","columns":[],"risks":[]}
                        """))
                .build();

        when(artifactRepository.findById(artifactId)).thenReturn(Mono.just(artifact));
        when(knowledgePageRepository.findById(pageId)).thenReturn(Mono.just(page));

        StepVerifier.create(service.diffPublishedPage(artifactId))
                .assertNext(diff -> {
                    assertThat(diff.artifactId()).isEqualTo(artifactId);
                    assertThat(diff.knowledgePageId()).isEqualTo(pageId);
                    assertThat(diff.titleChanged()).isFalse();
                    assertThat(diff.markdownChanged()).isTrue();
                    assertThat(diff.payloadChanged()).isTrue();
                    assertThat(diff.payloadAddedKeys()).containsExactly("risks");
                    assertThat(diff.payloadChangedKeys()).containsExactly("businessPurpose");
                    assertThat(diff.summary()).containsEntry("comparisonMode", "ARTIFACT_TO_PUBLISHED_PAGE");
                    assertThat(diff.summary()).containsEntry("changeCount", 3);
                })
                .verifyComplete();
    }
}
