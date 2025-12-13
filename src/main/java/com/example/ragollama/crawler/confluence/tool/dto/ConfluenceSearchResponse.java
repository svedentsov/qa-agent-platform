package com.example.ragollama.crawler.confluence.tool.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ConfluenceSearchResponse(
        List<ConfluencePageDto> results,
        @JsonProperty("_links") Links links
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Links(String next, String base) {
    }
}
