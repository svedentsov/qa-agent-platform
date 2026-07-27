package com.svedentsov.qa.orchestration.runtime;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses only explicit, executable source references from user text.
 *
 * <p>Loopback absolute URLs and relative application URLs are compatibility inputs. Browser
 * clients behind a reverse proxy submit already-canonical ids, so an arbitrary absolute host is
 * never promoted to a local source merely because its path resembles {@code /knowledge/...}.
 * Markdown code literals and raw HTML attributes are documentation, not source selections.</p>
 */
final class AgentSourceUrlParser {

    static final UUID MALFORMED_SOURCE_ID = new UUID(0L, 0L);

    private static final Pattern CODE_LITERAL = Pattern.compile(
        "(?s)```.*?```|~~~.*?~~~|(?m)`[^`\\r\\n]*`"
    );
    private static final Pattern HTML_TAG = Pattern.compile(
        "(?is)<\\s*/?\\s*[a-z][a-z0-9:-]*(?:\\s[^<>]*?)?\\s*/?>"
    );
    private static final Pattern URL_CANDIDATE = Pattern.compile(
        "(?iu)https?://[^\\s\\\"'<>]+|(?<![\\p{L}\\p{N}:])/(?:knowledge(?:/files)?|api/v1/files)/[^\\s\\\"'<>]+"
    );
    private static final String[] TRAILING_PUNCTUATION = {
        ".", ",", ";", ":", "!", "?", ")", "]", "}", "»", "”", "’"
    };

    ParsedSourceUrls parse(String query) {
        if (query == null || query.isBlank()) {
            return ParsedSourceUrls.empty();
        }
        String withoutCodeLiterals = CODE_LITERAL.matcher(query).replaceAll(" ");
        String executableText = HTML_TAG.matcher(withoutCodeLiterals).replaceAll(" ");
        Matcher matcher = URL_CANDIDATE.matcher(executableText);
        Set<UUID> fileIds = new LinkedHashSet<>();
        Set<UUID> pageIds = new LinkedHashSet<>();
        boolean malformedKnowledgeReference = false;
        while (matcher.find()) {
            URI candidate = uri(cleanCandidate(matcher.group()));
            if (candidate == null) {
                continue;
            }
            String path = decodedPath(candidate);
            if (path == null || path.isBlank()) {
                continue;
            }
            String normalized = stripTrailingSlash(path);
            String lower = normalized.toLowerCase(Locale.ROOT);
            if (!acceptedOrigin(candidate)) {
                if (lower.startsWith("/knowledge/files/") || lower.startsWith("/api/v1/files/")) {
                    fileIds.add(MALFORMED_SOURCE_ID);
                } else if (lower.startsWith("/knowledge/")) {
                    malformedKnowledgeReference = true;
                }
                continue;
            }
            if (lower.startsWith("/knowledge/files/")) {
                UUID id = exactId(normalized, 3);
                if (id != null) {
                    fileIds.add(id);
                }
                continue;
            }
            if (lower.startsWith("/api/v1/files/")) {
                UUID id = exactId(normalized, 4);
                if (id != null) {
                    fileIds.add(id);
                }
                continue;
            }
            if (lower.startsWith("/knowledge/")) {
                UUID id = knowledgePageId(normalized);
                if (id == null) {
                    malformedKnowledgeReference = true;
                } else {
                    pageIds.add(id);
                }
            }
        }
        if (malformedKnowledgeReference) {
            pageIds.add(MALFORMED_SOURCE_ID);
        }
        return new ParsedSourceUrls(List.copyOf(fileIds), List.copyOf(pageIds));
    }

    private boolean acceptedOrigin(URI uri) {
        if (!uri.isAbsolute()) {
            return true;
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            return false;
        }
        String host = uri.getHost();
        return host != null && (host.equalsIgnoreCase("localhost")
            || host.equals("127.0.0.1")
            || host.equals("::1"));
    }

    private UUID knowledgePageId(String path) {
        String[] segments = path.split("/", -1);
        boolean canonicalAttachmentRoute = segments.length == 3;
        boolean canonicalEditorRoute = segments.length == 4 && "edit".equalsIgnoreCase(segments[3]);
        if (segments[0].length() != 0 || !"knowledge".equalsIgnoreCase(segments[1])
                || (!canonicalAttachmentRoute && !canonicalEditorRoute)) {
            return null;
        }
        try {
            return UUID.fromString(segments[2]);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private UUID exactId(String path, int idSegment) {
        String[] segments = path.split("/", -1);
        if (segments.length != idSegment + 1 || segments[0].length() != 0) {
            return null;
        }
        try {
            return UUID.fromString(segments[idSegment]);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private String decodedPath(URI uri) {
        String rawPath = uri.getRawPath();
        if (rawPath == null) {
            return null;
        }
        try {
            return URLDecoder.decode(rawPath, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private URI uri(String candidate) {
        try {
            return URI.create(candidate);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private String cleanCandidate(String raw) {
        String value = raw == null ? "" : raw.trim();
        boolean changed;
        do {
            changed = false;
            for (String punctuation : TRAILING_PUNCTUATION) {
                if (value.endsWith(punctuation)) {
                    value = value.substring(0, value.length() - punctuation.length());
                    changed = true;
                    break;
                }
            }
        } while (changed && !value.isBlank());
        return value;
    }

    private String stripTrailingSlash(String path) {
        String value = path;
        while (value.length() > 1 && value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    record ParsedSourceUrls(List<UUID> fileIds, List<UUID> knowledgePageIds) {
        ParsedSourceUrls {
            fileIds = fileIds == null ? List.of() : List.copyOf(fileIds);
            knowledgePageIds = knowledgePageIds == null ? List.of() : List.copyOf(knowledgePageIds);
        }

        static ParsedSourceUrls empty() {
            return new ParsedSourceUrls(List.of(), List.of());
        }

        boolean emptyResult() {
            return fileIds.isEmpty() && knowledgePageIds.isEmpty();
        }
    }
}
