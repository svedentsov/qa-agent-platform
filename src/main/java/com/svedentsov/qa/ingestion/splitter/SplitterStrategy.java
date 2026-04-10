package com.svedentsov.qa.ingestion.splitter;

import java.util.List;

@FunctionalInterface
public interface SplitterStrategy {
    List<String> split(String text, SplitterConfig config);
}
