package com.svedentsov.qa.ingestion.cleaning;

@FunctionalInterface
public interface TextCleaner {
    String clean(String text);
}
