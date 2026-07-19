package com.svedentsov.qa.rag.domain.retrieval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.TestSourceFailureFactory;
import com.svedentsov.qa.orchestration.runtime.source.SourceFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentFtsRepositoryTest {

    private final DocumentFtsRepository repository = new DocumentFtsRepository(
            null,
            new ObjectMapper(),
            TestSourceFailureFactory.INSTANCE
    );

    @Test
    void normalizesHumanQuestionToSafeTsQuery() {
        String tsQuery = repository.toTsQuery("\"Сценарий CashFlow если клиент выбрал\" что там?");

        assertThat(tsQuery).isEqualTo("Сценарий | CashFlow | если | клиент | выбрал | что | там");
    }
    @Test
    void dropsEnglishQuestionWordsFromFactLookup() {
        String tsQuery = repository.toTsQuery("What SLA and owner does the Gold plan have?");

        assertThat(tsQuery).isEqualTo("SLA | owner | Gold | plan");
    }

    @Test
    void excludesUserFilesWhenOwnerIsMissing() {
        String sql = DocumentFtsAccessFilter.sqlFor(List.of("knowledge_page", "user_file"), null);

        assertThat(sql).contains("metadata ->> 'doc_type' <> 'user_file'");
        assertThat(sql).contains("source_file_id");
        assertThat(DocumentFtsAccessFilter.shouldBindUserFileOwner(List.of("knowledge_page", "user_file"), null)).isFalse();
    }

    @Test
    void allowsOwnerScopedUserFiles() {
        String sql = DocumentFtsAccessFilter.sqlFor(List.of("knowledge_page", "user_file"), "igor");

        assertThat(sql).contains("file_metadata fm");
        assertThat(sql).contains(":userFileOwner");
        assertThat(sql).contains("source_owner_id");
        assertThat(DocumentFtsAccessFilter.shouldBindUserFileOwner(List.of("knowledge_page", "user_file"), "igor")).isTrue();
    }

    @Test
    void guardsUnscopedSearchAgainstPrivateUserFiles() {
        String sql = DocumentFtsAccessFilter.sqlFor(List.of(), null);

        assertThat(sql).contains("COALESCE(metadata ->> 'doc_type', '') <> 'user_file'");
        assertThat(sql).contains("COALESCE(metadata ->> 'source_owner_id', '') = ''");
    }

    @Test
    void explicitKnowledgePageWithoutOwnerAllowsOnlyCanonicalStandalonePage() {
        String sql = DocumentFtsAccessFilter.sqlForExplicitKnowledgePages(
                List.of(":knowledgePageId0"),
                null
        );

        assertThat(sql)
                .contains("FROM knowledge_pages explicit_page")
                .contains("LEFT JOIN file_metadata explicit_page_file")
                .contains("metadata ->> 'documentId' = 'kb::' || explicit_page.id::text")
                .contains("explicit_page.source_owner_id IS NULL")
                .contains("explicit_page.source_file_id IS NULL")
                .doesNotContain(":explicitSourceOwner");
    }

    @Test
    void explicitKnowledgePageWithOwnerUsesSnapshotAndLiveFileAcl() {
        String sql = DocumentFtsAccessFilter.sqlForExplicitKnowledgePages(
                List.of(":knowledgePageId0", ":knowledgePageId1"),
                "owner@example.test"
        );

        assertThat(sql)
                .contains("explicit_page.source_owner_id = :explicitSourceOwner")
                .contains("explicit_page.source_file_id IS NOT NULL")
                .contains("explicit_page_file.user_name = :explicitSourceOwner")
                .contains(":knowledgePageId0, :knowledgePageId1");
    }

    @Test
    void rejectsExplicitFileLookupWithoutOwnerBeforeExecutingSql() {
        UUID fileId = UUID.randomUUID();

        StepVerifier.create(repository.findIndexedByExplicitSources(
                        List.of(), List.of(fileId), 4, "selected file query"))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(SourceResolutionException.class);
                    SourceResolutionException sourceError = (SourceResolutionException) error;
                    assertThat(sourceError.internalCode()).isEqualTo(SourceFailureCode.SOURCE_FORBIDDEN);
                    assertThat(sourceError.publicFailure().code()).isEqualTo(SourceFailureCode.SOURCE_NOT_FOUND);
                })
                .verify();
    }
}
