package com.svedentsov.rag.crawler.confluence.tool.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ConfluencePageDto(
        String id,
        String type,
        String title,
        Body body,
        Version version,
        List<Ancestor> ancestors,
        @JsonProperty("_links") Links links
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Body(Storage storage) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Storage(String value) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Version(String when, int number, boolean minorEdit) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Links(String webui, String self) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Ancestor(String id, String title) {
    }
}
