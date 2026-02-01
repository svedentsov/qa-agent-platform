package com.example.ragollama.agent.events.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record GitHubPullRequestPayload(
        String action,
        int number,
        @JsonProperty("pull_request") PullRequest pullRequest,
        Repository repository
) {
    public record PullRequest(String diff_url, Head head) {
    }

    public record Repository(String name, Owner owner) {
    }

    public record Owner(String login) {
    }

    public record Head(String ref, String sha) {
    }
}
