package com.example.ragollama.ingestion.cleaning;

@FunctionalInterface
public interface TextCleaner {
    String clean(String text);
}
