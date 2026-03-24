package com.svedentsov.rag.agent.git.tools;

import com.svedentsov.rag.agent.git.model.GitMetricsReport;
import com.svedentsov.rag.agent.git.model.PullRequestMetrics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;

/**
 * Клиент для получения метрик из Git систем (GitHub, GitLab, Bitbucket).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GitMetricsClient {

    @Value("${git.provider:github}")
    private String provider;

    @Value("${git.base-url:}")
    private String baseUrl;

    @Value("${git.token:}")
    private String apiToken;

    private final WebClient.Builder webClientBuilder;

    /**
     * Получает метрики репозитория.
     */
    public Mono<GitMetricsReport> fetchMetrics(String repository, Instant startDate, Instant endDate) {
        log.debug("Получение Git метрик для {} за период {} - {}", repository, startDate, endDate);

        return fetchPullRequests(repository, startDate, endDate)
                .collectList()
                .map(prs -> calculateMetrics(prs, startDate, endDate));
    }

    /**
     * Получает список Pull Requests.
     */
    public Flux<PullRequestMetrics> fetchPullRequests(String repository, Instant startDate, Instant endDate) {
        switch (provider.toLowerCase()) {
            case "github":
                return fetchGitHubPRs(repository, startDate, endDate);
            case "gitlab":
                return fetchGitLabMRs(repository, startDate, endDate);
            case "bitbucket":
                return fetchBitbucketPRs(repository, startDate, endDate);
            default:
                return Flux.empty();
        }
    }

    /**
     * Получает PR из GitHub.
     */
    private Flux<PullRequestMetrics> fetchGitHubPRs(String repository, Instant startDate, Instant endDate) {
        if (baseUrl == null || baseUrl.isEmpty()) {
            return Flux.fromIterable(generateDemoPRs(repository, startDate, endDate));
        }

        WebClient webClient = webClientBuilder
                .baseUrl(baseUrl + "/repos/" + repository)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiToken)
                .defaultHeader("X-GitHub-Api-Version", "2022-11-28")
                .build();

        return webClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/pulls")
                        .queryParam("state", "all")
                        .queryParam("since", startDate.toString())
                        .queryParam("per_page", 100)
                        .build())
                .retrieve()
                .bodyToFlux(Map.class)
                .map(this::mapGitHubPR);
    }

    /**
     * Получает MR из GitLab.
     */
    private Flux<PullRequestMetrics> fetchGitLabMRs(String repository, Instant startDate, Instant endDate) {
        if (baseUrl == null || baseUrl.isEmpty()) {
            return Flux.fromIterable(generateDemoPRs(repository, startDate, endDate));
        }

        String encodedProjectId = repository.replace("/", "%2F");
        WebClient webClient = webClientBuilder
                .baseUrl(baseUrl + "/api/v4/projects/" + encodedProjectId)
                .defaultHeader("PRIVATE-TOKEN", apiToken)
                .build();

        return webClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/merge_requests")
                        .queryParam("state", "all")
                        .queryParam("created_after", startDate.toString())
                        .queryParam("per_page", 100)
                        .build())
                .retrieve()
                .bodyToFlux(Map.class)
                .map(this::mapGitLabMR);
    }

    /**
     * Получает PR из Bitbucket.
     */
    private Flux<PullRequestMetrics> fetchBitbucketPRs(String repository, Instant startDate, Instant endDate) {
        if (baseUrl == null || baseUrl.isEmpty()) {
            return Flux.fromIterable(generateDemoPRs(repository, startDate, endDate));
        }

        WebClient webClient = webClientBuilder
                .baseUrl(baseUrl + "/repositories/" + repository)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiToken)
                .build();

        return webClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/pullrequests")
                        .queryParam("state", "ALL")
                        .build())
                .retrieve()
                .bodyToFlux(Map.class)
                .map(this::mapBitbucketPR);
    }

    /**
     * Вычисляет метрики на основе списка PR.
     */
    private GitMetricsReport calculateMetrics(List<PullRequestMetrics> prs, Instant startDate, Instant endDate) {
        if (prs.isEmpty()) {
            return GitMetricsReport.builder()
                    .totalPRs(0)
                    .mergeRate(0)
                    .build();
        }

        int totalPRs = prs.size();
        int mergedPRs = (int) prs.stream().filter(p -> p.getStatus() == PullRequestMetrics.PRStatus.MERGED).count();
        int openPRs = (int) prs.stream().filter(p -> p.getStatus() == PullRequestMetrics.PRStatus.OPEN).count();
        int closedPRs = (int) prs.stream().filter(p -> p.getStatus() == PullRequestMetrics.PRStatus.CLOSED).count();

        double avgReviewTime = prs.stream()
                .filter(p -> p.getTimeToMergeMs() != null)
                .mapToLong(PullRequestMetrics::getTimeToMergeMs)
                .average()
                .orElse(0) / 3600000.0; // конвертация в часы

        double avgSize = prs.stream()
                .mapToDouble(p -> p.getAdditions() + p.getDeletions())
                .average()
                .orElse(0);

        double avgComments = prs.stream()
                .mapToInt(PullRequestMetrics::getCommentsCount)
                .average()
                .orElse(0);

        double avgReviewers = prs.stream()
                .mapToInt(p -> p.getReviewers() != null ? p.getReviewers().size() : 0)
                .average()
                .orElse(0);

        // Подсчёт stale PR (без активности > 7 дней)
        Instant staleThreshold = Instant.now().minus(Duration.ofDays(7));
        int stalePRs = (int) prs.stream()
                .filter(p -> p.getStatus() == PullRequestMetrics.PRStatus.OPEN)
                .filter(p -> p.getUpdatedAt() != null && p.getUpdatedAt().isBefore(staleThreshold))
                .count();

        // Метрики по авторам
        Map<String, GitMetricsReport.AuthorMetrics> authorMetrics = prs.stream()
                .collect(Collectors.groupingBy(PullRequestMetrics::getAuthor))
                .entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        e -> {
                            List<PullRequestMetrics> authorPRs = e.getValue();
                            int created = authorPRs.size();
                            int merged = (int) authorPRs.stream()
                                    .filter(p -> p.getStatus() == PullRequestMetrics.PRStatus.MERGED)
                                    .count();
                            return GitMetricsReport.AuthorMetrics.builder()
                                    .username(e.getKey())
                                    .prsCreated(created)
                                    .prsMerged(merged)
                                    .mergeRate(created > 0 ? (double) merged / created : 0)
                                    .avgPRSize(authorPRs.stream()
                                            .mapToDouble(p -> p.getAdditions() + p.getDeletions())
                                            .average()
                                            .orElse(0))
                                    .build();
                        }
                ));

        List<String> topAuthors = authorMetrics.entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue().getPrsCreated(), a.getValue().getPrsCreated()))
                .limit(5)
                .map(Map.Entry::getKey)
                .collect(Collectors.toList());

        return GitMetricsReport.builder()
                .totalPRs(totalPRs)
                .mergedPRs(mergedPRs)
                .openPRs(openPRs)
                .closedPRs(closedPRs)
                .mergeRate(totalPRs > 0 ? (double) mergedPRs / totalPRs : 0)
                .avgReviewTimeHours(avgReviewTime)
                .avgPRSize(avgSize)
                .avgCommentsPerPR(avgComments)
                .avgReviewersPerPR(avgReviewers)
                .stalePRs(stalePRs)
                .authorMetrics(authorMetrics)
                .topAuthors(topAuthors)
                .build();
    }

    @SuppressWarnings("unchecked")
    private PullRequestMetrics mapGitHubPR(Map<String, Object> data) {
        Map<String, Object> user = (Map<String, Object>) data.get("user");
        Map<String, Object> base = (Map<String, Object>) data.get("base");
        Map<String, Object> head = (Map<String, Object>) data.get("head");

        return PullRequestMetrics.builder()
                .prId(String.valueOf(data.get("id")))
                .prNumber(((Number) data.get("number")).intValue())
                .title((String) data.get("title"))
                .author(user != null ? (String) user.get("login") : "unknown")
                .status(mapGitHubState((String) data.get("state"), data.containsKey("merged_at")))
                .createdAt(parseInstant((String) data.get("created_at")))
                .updatedAt(parseInstant((String) data.get("updated_at")))
                .closedAt(parseInstant((String) data.get("closed_at")))
                .additions(data.get("additions") != null ? ((Number) data.get("additions")).intValue() : 0)
                .deletions(data.get("deletions") != null ? ((Number) data.get("deletions")).intValue() : 0)
                .changedFiles(data.get("changed_files") != null ? ((Number) data.get("changed_files")).intValue() : 0)
                .sourceBranch(head != null ? (String) head.get("ref") : "")
                .targetBranch(base != null ? (String) base.get("ref") : "main")
                .webUrl((String) data.get("html_url"))
                .build();
    }

    @SuppressWarnings("unchecked")
    private PullRequestMetrics mapGitLabMR(Map<String, Object> data) {
        Map<String, Object> author = (Map<String, Object>) data.get("author");

        return PullRequestMetrics.builder()
                .prId(String.valueOf(data.get("id")))
                .prNumber(data.get("iid") != null ? ((Number) data.get("iid")).intValue() : 0)
                .title((String) data.get("title"))
                .author(author != null ? (String) author.get("username") : "unknown")
                .status(mapGitLabState((String) data.get("state")))
                .createdAt(parseInstant((String) data.get("created_at")))
                .updatedAt(parseInstant((String) data.get("updated_at")))
                .sourceBranch((String) data.get("source_branch"))
                .targetBranch((String) data.get("target_branch"))
                .webUrl((String) data.get("web_url"))
                .build();
    }

    @SuppressWarnings("unchecked")
    private PullRequestMetrics mapBitbucketPR(Map<String, Object> data) {
        Map<String, Object> author = (Map<String, Object>) data.get("author");

        return PullRequestMetrics.builder()
                .prId(String.valueOf(data.get("id")))
                .title((String) data.get("title"))
                .author(author != null ? (String) author.get("display_name") : "unknown")
                .status(mapBitbucketState((String) data.get("state")))
                .createdAt(parseInstant((String) data.get("created_on")))
                .updatedAt(parseInstant((String) data.get("updated_on")))
                .build();
    }

    private PullRequestMetrics.PRStatus mapGitHubState(String state, boolean merged) {
        if ("closed".equals(state) && merged) return PullRequestMetrics.PRStatus.MERGED;
        if ("closed".equals(state)) return PullRequestMetrics.PRStatus.CLOSED;
        if ("open".equals(state)) return PullRequestMetrics.PRStatus.OPEN;
        return PullRequestMetrics.PRStatus.OPEN;
    }

    private PullRequestMetrics.PRStatus mapGitLabState(String state) {
        switch (state) {
            case "merged":
                return PullRequestMetrics.PRStatus.MERGED;
            case "closed":
                return PullRequestMetrics.PRStatus.CLOSED;
            case "opened":
                return PullRequestMetrics.PRStatus.OPEN;
            default:
                return PullRequestMetrics.PRStatus.OPEN;
        }
    }

    private PullRequestMetrics.PRStatus mapBitbucketState(String state) {
        switch (state.toUpperCase()) {
            case "MERGED":
                return PullRequestMetrics.PRStatus.MERGED;
            case "DECLINED":
                return PullRequestMetrics.PRStatus.CLOSED;
            case "OPEN":
                return PullRequestMetrics.PRStatus.OPEN;
            default:
                return PullRequestMetrics.PRStatus.OPEN;
        }
    }

    private Instant parseInstant(String dateStr) {
        if (dateStr == null || dateStr.isEmpty()) return null;
        try {
            return Instant.parse(dateStr);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Генерирует демо-данные для тестирования.
     */
    private List<PullRequestMetrics> generateDemoPRs(String repository, Instant startDate, Instant endDate) {
        List<PullRequestMetrics> prs = new ArrayList<>();
        Random random = new Random();

        String[] authors = {"developer1", "developer2", "developer3", "developer4", "developer5"};

        for (int i = 1; i <= 25; i++) {
            Instant createdAt = startDate.plus(Duration.ofDays(random.nextInt(25)));
            PullRequestMetrics.PRStatus status = random.nextDouble() < 0.7
                    ? PullRequestMetrics.PRStatus.MERGED
                    : (random.nextDouble() < 0.5 ? PullRequestMetrics.PRStatus.OPEN : PullRequestMetrics.PRStatus.CLOSED);

            prs.add(PullRequestMetrics.builder()
                    .prId(String.valueOf(i))
                    .prNumber(i)
                    .title("Feature/implementation-" + i)
                    .author(authors[random.nextInt(authors.length)])
                    .status(status)
                    .createdAt(createdAt)
                    .updatedAt(createdAt.plus(Duration.ofHours(random.nextInt(72))))
                    .closedAt(status != PullRequestMetrics.PRStatus.OPEN ? createdAt.plus(Duration.ofHours(random.nextInt(48))) : null)
                    .timeToMergeMs((long) (random.nextInt(48) * 3600000))
                    .commentsCount(random.nextInt(15))
                    .reviewCommentsCount(random.nextInt(10))
                    .additions(random.nextInt(500) + 10)
                    .deletions(random.nextInt(200) + 5)
                    .changedFiles(random.nextInt(10) + 1)
                    .sourceBranch("feature/impl-" + i)
                    .targetBranch("main")
                    .build());
        }

        return prs;
    }
}