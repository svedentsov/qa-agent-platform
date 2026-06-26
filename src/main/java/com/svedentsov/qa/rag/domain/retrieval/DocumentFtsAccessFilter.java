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
                    """ : """
                     AND metadata ->> 'doc_type' <> 'user_file'
                     AND COALESCE(metadata ->> 'source_file_id', '') = ''
                    """;
        }
        return """
                 AND (
                      COALESCE(metadata ->> 'doc_type', '') <> 'user_file'
                      OR COALESCE(metadata ->> 'source_file_id', '') = ''
                      OR EXISTS (
                          SELECT 1
                            FROM file_metadata fm
                           WHERE fm.id::text = metadata ->> 'source_file_id'
                             AND fm.user_name = :userFileOwner
                      )
                 )
                """;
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
