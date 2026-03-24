package com.svedentsov.rag.ingestion.cleaning;

@FunctionalInterface
public interface TextCleaner {
    String clean(String text);
}
