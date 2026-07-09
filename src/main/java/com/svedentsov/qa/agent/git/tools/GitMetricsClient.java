package com.svedentsov.qa.agent.git.tools;

import com.svedentsov.qa.agent.git.model.GitMetricsReport;
import com.svedentsov.qa.agent.git.model.PullRequestMetrics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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

    private static final String GIT_LOG_FIELD_SEPARATOR = String.valueOf((char) 31);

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
        Path localRepository = resolveLocalRepository(repository);
        if (localRepository != null) {
            return fetchLocalGitChanges(localRepository, startDate, endDate);
        }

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

    private Path resolveLocalRepository(String repository) {
        if (repository == null || repository.isBlank()) {
            return null;
        }
        String candidate = repository.startsWith("local:")
                ? repository.substring("local:".length())
                : repository;
        if ("local".equalsIgnoreCase(candidate)) {
            candidate = ".";
        }
        try {
            Path path = Path.of(candidate).toAbsolutePath().normalize();
            if (Files.isDirectory(path) && isGitRepository(path)) {
                return path;
            }
        } catch (Exception ignored) {
            return null;
        }
        return null;
    }

    private boolean isGitRepository(Path path) {
        try {
            GitCommandResult result = runGit(path, "rev-parse", "--is-inside-work-tree");
            return result.exitCode() == 0 && result.stdout().trim().equals("true");
        } catch (Exception e) {
            return false;
        }
    }

    private Flux<PullRequestMetrics> fetchLocalGitChanges(Path repositoryPath, Instant startDate, Instant endDate) {
        return Mono.fromCallable(() -> readLocalGitChanges(repositoryPath, startDate, endDate))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMapMany(Flux::fromIterable);
    }

    private List<PullRequestMetrics> readLocalGitChanges(Path repositoryPath, Instant startDate, Instant endDate) throws IOException, InterruptedException {
        GitCommandResult branchResult = runGit(repositoryPath, "rev-parse", "--abbrev-ref", "HEAD");
        String targetBranch = branchResult.exitCode() == 0 && !branchResult.stdout().isBlank()
                ? branchResult.stdout().trim()
                : "HEAD";

        GitCommandResult logResult = runGit(
                repositoryPath,
                "log",
                "--since=" + startDate,
                "--until=" + endDate,
                "--date=iso-strict",
                "--numstat",
                "--pretty=format:--COMMIT--%x1f%H%x1f%an%x1f%aI%x1f%s"
        );
        if (logResult.exitCode() != 0) {
            throw new IOException("git log failed: " + logResult.stderr());
        }

        List<PullRequestMetrics> changes = new ArrayList<>();
        LocalGitChange current = null;
        int index = 1;
        for (String line : logResult.stdout().split("\\R")) {
            if (line.startsWith("--COMMIT--")) {
                if (current != null) {
                    changes.add(current.toMetrics(index++, targetBranch));
                }
                current = LocalGitChange.fromCommitLine(line);
            } else if (current != null && !line.isBlank()) {
                current.addNumstat(line);
            }
        }
        if (current != null) {
            changes.add(current.toMetrics(index, targetBranch));
        }
        return changes;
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

    private GitCommandResult runGit(Path repositoryPath, String... args) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>();
        command.add("git");
        command.add("-C");
        command.add(repositoryPath.toString());
        command.addAll(List.of(args));

        Process process = new ProcessBuilder(command)
                .redirectErrorStream(false)
                .start();
        String stdout;
        String stderr;
        try (BufferedReader out = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
             BufferedReader err = new BufferedReader(new InputStreamReader(process.getErrorStream(), StandardCharsets.UTF_8))) {
            stdout = out.lines().collect(Collectors.joining(System.lineSeparator()));
            stderr = err.lines().collect(Collectors.joining(System.lineSeparator()));
        }
        int exitCode = process.waitFor();
        return new GitCommandResult(exitCode, stdout, stderr);
    }

    private record GitCommandResult(int exitCode, String stdout, String stderr) {
    }

    private static class LocalGitChange {
        private final String hash;
        private final String author;
        private final Instant committedAt;
        private final String subject;
        private int additions;
        private int deletions;
        private int changedFiles;

        private LocalGitChange(String hash, String author, Instant committedAt, String subject) {
            this.hash = hash;
            this.author = author;
            this.committedAt = committedAt;
            this.subject = subject;
        }

        private static LocalGitChange fromCommitLine(String line) {
            String[] parts = line.split(GIT_LOG_FIELD_SEPARATOR, 5);
            String hash = parts.length > 1 ? parts[1] : "unknown";
            String author = parts.length > 2 ? parts[2] : "unknown";
            Instant committedAt = parts.length > 3 ? Instant.parse(parts[3]) : Instant.EPOCH;
            String subject = parts.length > 4 ? parts[4] : "local git change";
            return new LocalGitChange(hash, author, committedAt, subject);
        }

        private void addNumstat(String line) {
            String[] parts = line.split("\\t");
            if (parts.length < 3) {
                return;
            }
            additions += parseNumstat(parts[0]);
            deletions += parseNumstat(parts[1]);
            changedFiles++;
        }

        private int parseNumstat(String value) {
            if (value == null || value.equals("-")) {
                return 0;
            }
            try {
                return Integer.parseInt(value);
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }

        private PullRequestMetrics toMetrics(int index, String targetBranch) {
            return PullRequestMetrics.builder()
                    .prId(hash)
                    .prNumber(index)
                    .title(subject)
                    .author(author)
                    .status(PullRequestMetrics.PRStatus.MERGED)
                    .createdAt(committedAt)
                    .updatedAt(committedAt)
                    .closedAt(committedAt)
                    .timeToMergeMs(0L)
                    .commentsCount(0)
                    .reviewCommentsCount(0)
                    .additions(additions)
                    .deletions(deletions)
                    .changedFiles(changedFiles)
                    .sourceBranch(hash.length() > 12 ? hash.substring(0, 12) : hash)
                    .targetBranch(targetBranch)
                    .webUrl("")
                    .build();
        }
    }
}
