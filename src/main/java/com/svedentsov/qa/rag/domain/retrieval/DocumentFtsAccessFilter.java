package com.svedentsov.qa.rag.domain.retrieval;

import java.util.List;

final class DocumentFtsAccessFilter {

    private static final String USER_FILE_DOC_TYPE = "user_file";

    private DocumentFtsAccessFilter() {
    }

    static String sqlFor(List<String> docTypes, String userFileOwner) {
        boolean scopedToUserFiles = docTypes != null && docTypes.contains(USER_FILE_DOC_TYPE);
        boolean unscopedSearch = docTypes == null || docTypes.isEmpty();
        if (!scopedToUserFiles && !unscopedSearch) {
            return "";
        }
        if (userFileOwner == null) {
            return unscopedSearch ? """
                     AND COALESCE(metadata ->> 'doc_type', '') <> 'user_file'
                     AND COALESCE(metadata ->> 'source_owner_id', '') = ''
                    """ : """
                     AND metadata ->> 'doc_type' <> 'user_file'
                     AND COALESCE(metadata ->> 'source_file_id', '') = ''
                     AND COALESCE(metadata ->> 'source_owner_id', '') = ''
                    """;
        }
        return """
                 AND (
                      (
                          COALESCE(metadata ->> 'doc_type', '') <> 'user_file'
                          AND COALESCE(metadata ->> 'source_file_id', '') = ''
                          AND COALESCE(metadata ->> 'source_owner_id', '') = ''
                      )
                      OR (
                          metadata ->> 'source_owner_id' = :userFileOwner
                          AND COALESCE(metadata ->> 'source_file_id', '') <> ''
                          AND EXISTS (
                              SELECT 1
                                FROM file_metadata fm
                               WHERE fm.id::text = metadata ->> 'source_file_id'
                                 AND fm.user_name = :userFileOwner
                          )
                      )
                      OR (
                          COALESCE(metadata ->> 'source_owner_id', '') = ''
                          AND COALESCE(metadata ->> 'source_file_id', '') <> ''
                          AND EXISTS (
                          SELECT 1
                            FROM file_metadata fm
                           WHERE fm.id::text = metadata ->> 'source_file_id'
                             AND fm.user_name = :userFileOwner
                          )
                      )
                 )
                """;
    }

    static String sqlForExplicitKnowledgePages(List<String> pageParams, String sourceOwner) {
        if (pageParams == null || pageParams.isEmpty()) {
            return "";
        }
        String requestedPages = String.join(", ", pageParams);
        if (sourceOwner == null || sourceOwner.isBlank()) {
            return """
                    EXISTS (
                        SELECT 1
                          FROM knowledge_pages explicit_page
                          LEFT JOIN file_metadata explicit_page_file
                            ON explicit_page_file.id = explicit_page.source_file_id
                         WHERE explicit_page.id::text IN (%s)
                           AND metadata ->> 'documentId' = 'kb::' || explicit_page.id::text
                           AND explicit_page.source_owner_id IS NULL
                           AND explicit_page.source_file_id IS NULL
                    )
                    """.formatted(requestedPages).trim();
        }
        return """
                EXISTS (
                    SELECT 1
                      FROM knowledge_pages explicit_page
                      LEFT JOIN file_metadata explicit_page_file
                        ON explicit_page_file.id = explicit_page.source_file_id
                     WHERE explicit_page.id::text IN (%s)
                       AND metadata ->> 'documentId' = 'kb::' || explicit_page.id::text
                       AND (
                            (
                                explicit_page.source_owner_id IS NULL
                                AND explicit_page.source_file_id IS NULL
                            )
                            OR (
                                explicit_page.source_owner_id = :explicitSourceOwner
                                AND explicit_page.source_file_id IS NOT NULL
                                AND explicit_page_file.user_name = :explicitSourceOwner
                            )
                       )
                )
                """.formatted(requestedPages).trim();
    }

    static boolean shouldBindUserFileOwner(List<String> docTypes, String userFileOwner) {
        if (userFileOwner == null) {
            return false;
        }
        boolean scopedToUserFiles = docTypes != null && docTypes.contains(USER_FILE_DOC_TYPE);
        boolean unscopedSearch = docTypes == null || docTypes.isEmpty();
        return scopedToUserFiles || unscopedSearch;
    }
}
