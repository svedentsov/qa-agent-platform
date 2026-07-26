package com.svedentsov.qa.ingestion;

import java.nio.file.Path;

/**
 * Security boundary for parsing untrusted, non-plain-text documents.
 */
public interface DocumentParserClient {

    String parse(Path path, String mimeType);
}
