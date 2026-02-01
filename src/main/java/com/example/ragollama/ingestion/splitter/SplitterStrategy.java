package com.example.ragollama.ingestion.splitter;

import java.util.List;

@FunctionalInterface
public interface SplitterStrategy {
    List<String> split(String text, SplitterConfig config);
}
