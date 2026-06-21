package com.svedentsov.qa.skills.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.skills.api.dto.SkillDtos.ImportCommitRequest;
import com.svedentsov.qa.skills.api.dto.SkillDtos.ImportPreviewResponse;
import com.svedentsov.qa.skills.api.dto.SkillDtos.ImportPreviewRequest;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillDetailResponse;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillImportFileResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.net.IDN;
import java.net.InetAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
@RequiredArgsConstructor
public class SkillImportService {

    private static final Set<String> ALLOWED_HOSTS = Set.of(
            "github.com",
            "raw.githubusercontent.com",
            "api.github.com"
    );
    private static final int MAX_REDIRECTS = 3;
    private static final Duration PREVIEW_TTL = Duration.ofMinutes(20);
    private static final List<String> TEXT_EXTENSIONS = List.of(
            ".md", ".txt", ".json", ".yaml", ".yml", ".toml", ".xml", ".csv", ".properties"
    );

    private final ObjectMapper objectMapper;
    private final SkillValidationService validationService;
    private final SkillService skillService;
    private final Map<String, ImportPreviewResponse> previews = new ConcurrentHashMap<>();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    public Mono<ImportPreviewResponse> preview(ImportPreviewRequest request) {
        return Mono.fromCallable(() -> previewBlocking(request.url()))
                .subscribeOn(Schedulers.boundedElastic());
    }

    public Mono<SkillDetailResponse> commit(ImportCommitRequest request) {
        return Mono.fromCallable(() -> {
                    ImportPreviewResponse preview = previews.get(request.previewToken());
                    if (preview == null) {
                        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Import preview token was not found or expired.");
                    }
                    if (preview.expiresAt() != null && preview.expiresAt().isBefore(OffsetDateTime.now())) {
                        previews.remove(request.previewToken());
                        throw new ResponseStatusException(HttpStatus.GONE, "Import preview token has expired.");
                    }
                    previews.remove(request.previewToken());
                    return preview;
                })
                .flatMap(preview -> skillService.commitImport(preview, request));
    }

    private ImportPreviewResponse previewBlocking(String rawUrl) {
        try {
            cleanupExpiredPreviews();
            URI sourceUri = parseHttps(rawUrl);
            ImportPayload payload = resolveAndFetch(sourceUri);
            SkillValidationService.SkillValidation validation = validationService.validateSkillMd(payload.skillMd());
            SkillValidationService.ParsedSkillMetadata metadata = validationService.parseMetadata(payload.skillMd(), payload.fallbackName());
            String token = UUID.randomUUID().toString();
            OffsetDateTime expiresAt = OffsetDateTime.now().plus(PREVIEW_TTL);
            List<SkillImportFileResponse> files = new ArrayList<>();
            files.add(new SkillImportFileResponse(
                    "SKILL.md",
                    "text/markdown",
                    payload.skillMd().getBytes(StandardCharsets.UTF_8).length,
                    validationService.sha256(payload.skillMd()),
                    payload.skillMd()
            ));
            files.addAll(payload.files());
            ImportPreviewResponse response = new ImportPreviewResponse(
                    token,
                    "url",
                    sourceUri.toString(),
                    payload.resolvedUrl(),
                    sourceUri.getHost(),
                    metadata.slug(),
                    metadata.name(),
                    metadata.description(),
                    payload.skillMd(),
                    validationService.sha256(payload.skillMd()),
                    validation.status(),
                    validation.messages(),
                    files,
                    validation.invalid(),
                    validation.invalid() ? "INVALID_SKILL_MD" : null,
                    validation.invalid() ? String.join(" ", validation.messages()) : null,
                    expiresAt
            );
            previews.put(token, response);
            return response;
        } catch (ImportBlockedException error) {
            return blocked(rawUrl, error.code(), error.getMessage());
        } catch (ResponseStatusException error) {
            throw error;
        } catch (Exception error) {
            return blocked(rawUrl, "FETCH_FAILED", error.getMessage());
        }
    }

    private ImportPayload resolveAndFetch(URI sourceUri) throws IOException, InterruptedException {
        String host = normalizeHost(sourceUri.getHost());
        if ("github.com".equals(host)) {
            GitHubLocation location = parseGitHubLocation(sourceUri);
            if (location.tree()) {
                return fetchGitHubTree(location, sourceUri);
            }
            String skillMd = fetchText(URI.create(location.rawSkillUrl()), SkillValidationService.MAX_SKILL_MD_BYTES);
            return new ImportPayload(location.rawSkillUrl(), location.fallbackName(), skillMd, List.of());
        }
        if ("raw.githubusercontent.com".equals(host)) {
            if (!sourceUri.getPath().toLowerCase(Locale.ROOT).endsWith("/skill.md")) {
                throw new ImportBlockedException("SKILL_MD_NOT_FOUND", "Direct raw imports must point to SKILL.md.");
            }
            String skillMd = fetchText(sourceUri, SkillValidationService.MAX_SKILL_MD_BYTES);
            return new ImportPayload(sourceUri.toString(), fallbackNameFromPath(sourceUri.getPath()), skillMd, List.of());
        }
        throw new ImportBlockedException("UNSUPPORTED_SOURCE", "Only GitHub skill URLs are supported in MVP.");
    }

    private ImportPayload fetchGitHubTree(GitHubLocation location, URI sourceUri) throws IOException, InterruptedException {
        URI apiUri = URI.create("https://api.github.com/repos/%s/%s/contents/%s?ref=%s".formatted(
                encode(location.owner()),
                encode(location.repo()),
                encodePath(location.path()),
                encode(location.branch())
        ));
        String json = fetchText(apiUri, SkillValidationService.MAX_BUNDLE_BYTES);
        JsonNode root = objectMapper.readTree(json);
        if (!root.isArray()) {
            throw new ImportBlockedException("SKILL_MD_NOT_FOUND", "GitHub tree URL must point to a skill directory.");
        }

        JsonNode skillNode = null;
        List<JsonNode> textFiles = new ArrayList<>();
        for (JsonNode item : root) {
            String type = item.path("type").asText();
            String name = item.path("name").asText();
            if (!"file".equals(type)) {
                continue;
            }
            if ("SKILL.md".equalsIgnoreCase(name)) {
                skillNode = item;
            } else if (isTextLike(name)) {
                textFiles.add(item);
            }
        }
        if (skillNode == null) {
            throw new ImportBlockedException("SKILL_MD_NOT_FOUND", "SKILL.md was not found in the GitHub directory.");
        }

        String skillMd = fetchText(URI.create(skillNode.path("download_url").asText()), SkillValidationService.MAX_SKILL_MD_BYTES);
        List<SkillImportFileResponse> files = new ArrayList<>();
        long totalBytes = skillMd.getBytes(StandardCharsets.UTF_8).length;

        textFiles.stream()
                .sorted(Comparator.comparing(item -> item.path("name").asText()))
                .limit(SkillValidationService.MAX_FILES - 1L)
                .forEach(item -> {
                    try {
                        String path = validationService.validatePath(item.path("name").asText());
                        String content = fetchText(URI.create(item.path("download_url").asText()), SkillValidationService.MAX_FILE_BYTES);
                        long size = content.getBytes(StandardCharsets.UTF_8).length;
                        files.add(new SkillImportFileResponse(
                                path,
                                mimeType(path),
                                size,
                                validationService.sha256(content),
                                content
                        ));
                    } catch (Exception ignored) {
                        // Preview remains usable if optional supporting files cannot be fetched safely.
                    }
                });

        for (SkillImportFileResponse file : files) {
            totalBytes += file.sizeBytes();
        }
        if (totalBytes > SkillValidationService.MAX_BUNDLE_BYTES) {
            throw new ImportBlockedException("TOO_LARGE", "Skill bundle exceeds 5 MB.");
        }
        return new ImportPayload(sourceUri.toString(), fallbackNameFromPath(location.path()), skillMd, files);
    }

    private String fetchText(URI uri, int maxBytes) throws IOException, InterruptedException {
        URI current = uri;
        for (int redirect = 0; redirect <= MAX_REDIRECTS; redirect++) {
            assertSafeUri(current);
            HttpRequest request = HttpRequest.newBuilder(current)
                    .timeout(Duration.ofSeconds(10))
                    .header("Accept", "text/markdown,text/plain,application/json,*/*")
                    .GET()
                    .build();
            HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
            int status = response.statusCode();
            if (status >= 300 && status < 400) {
                String location = response.headers().firstValue("location")
                        .orElseThrow(() -> new ImportBlockedException("URL_BLOCKED", "Redirect without Location header."));
                current = current.resolve(location);
                continue;
            }
            if (status < 200 || status >= 300) {
                throw new ImportBlockedException("FETCH_FAILED", "Remote server returned HTTP " + status + ".");
            }
            byte[] body = response.body();
            if (body.length > maxBytes) {
                throw new ImportBlockedException("TOO_LARGE", "Downloaded file exceeds the size limit.");
            }
            return new String(body, StandardCharsets.UTF_8);
        }
        throw new ImportBlockedException("URL_BLOCKED", "Too many redirects.");
    }

    private URI parseHttps(String rawUrl) {
        try {
            URI uri = URI.create(rawUrl.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme())) {
                throw new ImportBlockedException("URL_BLOCKED", "Only HTTPS URLs are supported.");
            }
            assertSafeUri(uri);
            return uri;
        } catch (IllegalArgumentException error) {
            throw new ImportBlockedException("UNSUPPORTED_SOURCE", "Invalid skill URL.");
        }
    }

    private void assertSafeUri(URI uri) {
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new ImportBlockedException("URL_BLOCKED", "Redirects must stay on HTTPS.");
        }
        String host = normalizeHost(uri.getHost());
        if (!ALLOWED_HOSTS.contains(host)) {
            throw new ImportBlockedException("UNSUPPORTED_SOURCE", "Host is not allowed for skill imports: " + host);
        }
        rejectPrivateHost(host);
    }

    private void rejectPrivateHost(String host) {
        try {
            for (InetAddress address : InetAddress.getAllByName(host)) {
                if (address.isAnyLocalAddress()
                        || address.isLoopbackAddress()
                        || address.isLinkLocalAddress()
                        || address.isSiteLocalAddress()
                        || address.isMulticastAddress()
                        || isIpv6UniqueLocal(address)) {
                    throw new ImportBlockedException("URL_BLOCKED", "Host resolves to a private or local address.");
                }
            }
        } catch (IOException error) {
            throw new ImportBlockedException("URL_BLOCKED", "Could not resolve import host.");
        }
    }

    private boolean isIpv6UniqueLocal(InetAddress address) {
        byte[] bytes = address.getAddress();
        return bytes.length == 16 && (bytes[0] & 0xfe) == 0xfc;
    }

    private GitHubLocation parseGitHubLocation(URI uri) {
        String[] parts = uri.getPath().split("/");
        List<String> values = new ArrayList<>();
        for (String part : parts) {
            if (!part.isBlank()) {
                values.add(part);
            }
        }
        if (values.size() < 5) {
            throw new ImportBlockedException("UNSUPPORTED_SOURCE", "GitHub URL must point to a blob or tree.");
        }
        String owner = values.get(0);
        String repo = values.get(1);
        String mode = values.get(2);
        String branch = values.get(3);
        String path = String.join("/", values.subList(4, values.size()));
        if ("tree".equals(mode)) {
            return new GitHubLocation(owner, repo, branch, path, true, null, fallbackNameFromPath(path));
        }
        if ("blob".equals(mode) && path.toLowerCase(Locale.ROOT).endsWith("skill.md")) {
            String raw = "https://raw.githubusercontent.com/%s/%s/%s/%s".formatted(owner, repo, branch, path);
            return new GitHubLocation(owner, repo, branch, path, false, raw, fallbackNameFromPath(path));
        }
        throw new ImportBlockedException("SKILL_MD_NOT_FOUND", "GitHub blob imports must point to SKILL.md.");
    }

    private ImportPreviewResponse blocked(String rawUrl, String code, String message) {
        return new ImportPreviewResponse(
                null,
                "url",
                rawUrl,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                "invalid",
                List.of(message),
                List.of(),
                true,
                code,
                message,
                null
        );
    }

    private void cleanupExpiredPreviews() {
        OffsetDateTime now = OffsetDateTime.now();
        previews.entrySet().removeIf(entry -> entry.getValue().expiresAt() != null && entry.getValue().expiresAt().isBefore(now));
    }

    private boolean isTextLike(String fileName) {
        String normalized = fileName.toLowerCase(Locale.ROOT);
        return TEXT_EXTENSIONS.stream().anyMatch(normalized::endsWith);
    }

    private String mimeType(String path) {
        String normalized = path.toLowerCase(Locale.ROOT);
        if (normalized.endsWith(".md")) {
            return "text/markdown";
        }
        if (normalized.endsWith(".json")) {
            return "application/json";
        }
        if (normalized.endsWith(".yaml") || normalized.endsWith(".yml")) {
            return "text/yaml";
        }
        return "text/plain";
    }

    private String fallbackNameFromPath(String path) {
        String normalized = path == null ? "" : path.replace('\\', '/');
        if (normalized.endsWith("/SKILL.md")) {
            normalized = normalized.substring(0, normalized.length() - "/SKILL.md".length());
        }
        int slash = normalized.lastIndexOf('/');
        String name = slash >= 0 ? normalized.substring(slash + 1) : normalized;
        return name.isBlank() ? "Imported skill" : name;
    }

    private String normalizeHost(String host) {
        if (host == null || host.isBlank()) {
            throw new ImportBlockedException("URL_BLOCKED", "URL host is required.");
        }
        return IDN.toASCII(host.trim().toLowerCase(Locale.ROOT));
    }

    private String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private String encodePath(String path) {
        if (path == null || path.isBlank()) {
            return "";
        }
        String[] parts = path.split("/");
        List<String> encoded = new ArrayList<>();
        for (String part : parts) {
            if (!part.isBlank()) {
                encoded.add(encode(part));
            }
        }
        return String.join("/", encoded);
    }

    private record ImportPayload(
            String resolvedUrl,
            String fallbackName,
            String skillMd,
            List<SkillImportFileResponse> files
    ) {
    }

    private record GitHubLocation(
            String owner,
            String repo,
            String branch,
            String path,
            boolean tree,
            String rawSkillUrl,
            String fallbackName
    ) {
    }

    private static final class ImportBlockedException extends RuntimeException {
        private final String code;

        private ImportBlockedException(String code, String message) {
            super(message);
            this.code = code;
        }

        private String code() {
            return code;
        }
    }
}
