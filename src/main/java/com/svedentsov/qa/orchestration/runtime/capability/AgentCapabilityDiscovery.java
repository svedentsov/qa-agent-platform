package com.svedentsov.qa.orchestration.runtime.capability;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Deterministic, policy-aware capability discovery and compact prompt disclosure.
 *
 * <p>The full catalog never enters a planner prompt. Runtime actions are always retained, while domain
 * capabilities are ranked by the current intent and disclosed under a measured UTF-8 JSON budget. The
 * same immutable disclosure is consumed by the JSON planner and provider-native tool schemas.</p>
 */
public final class AgentCapabilityDiscovery {

    public static final int TOP_K = 10;
    public static final int PROMPT_METADATA_BUDGET_BYTES = 8_192;

    private static final int MAX_SUMMARY_CODE_POINTS = 160;
    private static final int MAX_TAGS = 4;
    private static final int MAX_TAG_CODE_POINTS = 48;
    private static final Pattern NON_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern CAMEL_BOUNDARY = Pattern.compile("(?<=[\\p{Ll}\\p{N}])(?=\\p{Lu})");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> STOP_WORDS = Set.of(
            "a", "an", "and", "for", "in", "of", "on", "please", "the", "to", "with",
            "для", "и", "из", "на", "по", "пожалуйста", "с", "в", "во"
    );
    private static final Map<String, Set<String>> SYNONYMS = synonymIndex();

    private AgentCapabilityDiscovery() {
    }

    public static SearchResult search(AgentCapabilityCatalog catalog, Query rawQuery) {
        Query query = rawQuery == null ? Query.empty() : rawQuery;
        List<AgentCapability> capabilities = canonicalCapabilities(catalog);
        EnumMap<CapabilityAvailabilityStatus, Integer> excluded = new EnumMap<>(CapabilityAvailabilityStatus.class);
        List<RankedMatch> matches = new ArrayList<>();

        for (AgentCapability capability : capabilities) {
            CapabilityAvailabilityStatus status = availabilityStatus(capability);
            if (status != CapabilityAvailabilityStatus.AVAILABLE) {
                excluded.merge(status, 1, Integer::sum);
                continue;
            }
            if (!matchesType(capability, query.type())
                    || !matchesFacet(capability, query.tag(), Facet.TAG)
                    || !matchesFacet(capability, query.domain(), Facet.DOMAIN)
                    || !matchesFacet(capability, query.scope(), Facet.SCOPE)) {
                continue;
            }
            Score score = score(capability, query);
            if (score.value() > 0 || query.hasExplicitFacet()) {
                matches.add(new RankedMatch(capability, score.value(), score.signals()));
            }
        }

        Comparator<RankedMatch> ordering = Comparator.comparingInt(RankedMatch::score)
                .reversed()
                .thenComparing(match -> canonicalName(match.capability()))
                .thenComparing(match -> match.capability().type().name());
        List<RankedMatch> ranked = matches.stream()
                .sorted(ordering)
                .limit(query.limit())
                .toList();
        return new SearchResult(
                ranked,
                capabilities.size(),
                matches.size(),
                excluded,
                searchFingerprint(query, ranked, excluded)
        );
    }

    public static Disclosure disclose(AgentRuntimeState state) {
        if (state == null) {
            return disclose(null, Query.empty(), List.of(), PROMPT_METADATA_BUDGET_BYTES);
        }
        String query = state.request() == null ? "" : state.request().query();
        return disclose(
                state.catalog(),
                Query.forIntent(query),
                selectedCapabilityNames(state.observations()),
                PROMPT_METADATA_BUDGET_BYTES
        );
    }

    public static Disclosure disclose(
            AgentCapabilityCatalog catalog,
            Query query,
            Collection<String> selectedNames,
            int budgetBytes
    ) {
        int effectiveBudget = Math.max(512, budgetBytes);
        List<AgentCapability> all = canonicalCapabilities(catalog);
        List<AgentCapability> available = all.stream()
                .filter(capability -> availabilityStatus(capability) == CapabilityAvailabilityStatus.AVAILABLE)
                .toList();
        List<AgentCapability> core = available.stream()
                .filter(AgentCapabilityDiscovery::isCore)
                .sorted(capabilityOrdering())
                .toList();

        SearchResult rankedResult = search(catalog, query == null ? Query.empty() : query.withLimit(TOP_K));
        Map<String, AgentCapability> byName = available.stream().collect(Collectors.toMap(
                capability -> canonicalName(capability.name()),
                capability -> capability,
                AgentCapabilityDiscovery::canonicalWinner,
                TreeMap::new
        ));

        LinkedHashMap<String, AgentCapability> candidates = new LinkedHashMap<>();
        for (AgentCapability capability : core) {
            candidates.put(canonicalName(capability.name()), capability);
        }
        for (String selectedName : selectedNames == null ? List.<String>of() : selectedNames) {
            AgentCapability selected = byName.get(canonicalName(selectedName));
            if (selected != null) {
                candidates.putIfAbsent(canonicalName(selected.name()), selected);
            }
        }
        for (RankedMatch match : rankedResult.matches()) {
            candidates.putIfAbsent(canonicalName(match.capability().name()), match.capability());
        }

        List<CompactCapability> disclosed = new ArrayList<>();
        int coreCount = 0;
        boolean budgetTruncated = false;
        for (AgentCapability capability : candidates.values()) {
            CompactCapability compact = CompactCapability.from(capability);
            List<CompactCapability> proposed = new ArrayList<>(disclosed);
            proposed.add(compact);
            if (metadataBytes(proposed) <= effectiveBudget) {
                disclosed.add(compact);
                if (isCore(capability)) {
                    coreCount++;
                }
                continue;
            }
            if (isCore(capability)) {
                CompactCapability minimalCore = compact.asMinimalCore();
                proposed.set(proposed.size() - 1, minimalCore);
                if (metadataBytes(proposed) > effectiveBudget) {
                    throw new IllegalStateException("Core capability metadata exceeds the hard prompt budget");
                }
                disclosed.add(minimalCore);
                coreCount++;
            } else {
                budgetTruncated = true;
            }
        }

        int usedBytes = metadataBytes(disclosed);
        int availableNonCore = Math.max(0, available.size() - core.size());
        int disclosedNonCore = Math.max(0, disclosed.size() - coreCount);
        String truncationReason = budgetTruncated
                ? "PROMPT_METADATA_BUDGET"
                : availableNonCore > disclosedNonCore
                ? (query == null || query.isEmpty() ? "PROGRESSIVE_DISCLOSURE" : "TOP_K_RELEVANCE")
                : "NONE";
        String fingerprint = disclosureFingerprint(
                disclosed,
                effectiveBudget,
                usedBytes,
                all.size(),
                available.size(),
                truncationReason
        );
        return new Disclosure(
                disclosed,
                effectiveBudget,
                usedBytes,
                all.size(),
                available.size(),
                coreCount,
                disclosedNonCore,
                fingerprint,
                truncationReason
        );
    }

    private static List<String> selectedCapabilityNames(List<AgentRuntimeObservation> observations) {
        if (observations == null || observations.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (AgentRuntimeObservation observation : observations) {
            if (observation == null || observation.status() != AgentRuntimeObservation.Status.SUCCESS) {
                continue;
            }
            if ("CAPABILITY_DESCRIBE".equals(observation.capabilityName())) {
                addText(names, observation.details().get("name"));
            }
            if ("CAPABILITY_SEARCH".equals(observation.capabilityName())) {
                Object rawMatches = observation.details().get("matches");
                if (rawMatches instanceof Collection<?> matches) {
                    for (Object rawMatch : matches) {
                        if (rawMatch instanceof Map<?, ?> match) {
                            addText(names, match.get("name"));
                        }
                    }
                }
            }
        }
        return List.copyOf(names);
    }

    private static void addText(Set<String> target, Object raw) {
        if (raw != null && !raw.toString().isBlank()) {
            target.add(raw.toString().trim());
        }
    }

    private static Score score(AgentCapability capability, Query query) {
        if (query == null || query.isEmpty()) {
            return new Score(0, List.of());
        }
        String normalizedQuery = normalize(query.query());
        String normalizedName = normalize(capability.name());
        Set<String> queryTokens = expandedTokens(String.join(" ",
                query.query(), query.domain(), query.scope(), query.tag(), query.type()
        ));
        Set<String> nameTokens = expandedTokens(capability.name());
        Set<String> tagTokens = expandedTokens(String.join(" ", capability.tags()));
        Set<String> domainTokens = expandedTokens(domainText(capability));
        Set<String> scopeTokens = expandedTokens(scopeText(capability));
        Set<String> descriptionTokens = expandedTokens(capability.description());
        Set<String> typeTokens = expandedTokens(capability.type().name());

        int value = 0;
        List<String> signals = new ArrayList<>();
        if (!normalizedQuery.isBlank() && normalizedQuery.equals(normalizedName)) {
            value += 100_000;
            signals.add("EXACT_NAME");
        } else if (!normalizedName.isBlank() && normalizedQuery.contains(normalizedName)) {
            value += 50_000;
            signals.add("NAME_PHRASE");
        }
        if (!nameTokens.isEmpty() && queryTokens.containsAll(nameTokens)) {
            value += 20_000;
            signals.add("ALL_NAME_TOKENS");
        }

        int nameMatches = overlap(queryTokens, nameTokens, true);
        int domainMatches = overlap(queryTokens, domainTokens, true);
        int tagMatches = overlap(queryTokens, tagTokens, true);
        int scopeMatches = overlap(queryTokens, scopeTokens, true);
        int descriptionMatches = overlap(queryTokens, descriptionTokens, false);
        int typeMatches = overlap(queryTokens, typeTokens, true);
        value += nameMatches * 4_000;
        value += domainMatches * 2_200;
        value += tagMatches * 1_800;
        value += scopeMatches * 1_200;
        value += descriptionMatches * 600;
        value += typeMatches * 500;
        addSignal(signals, "NAME_TOKEN", nameMatches);
        addSignal(signals, "DOMAIN", domainMatches);
        addSignal(signals, "TAG", tagMatches);
        addSignal(signals, "SCOPE", scopeMatches);
        addSignal(signals, "DESCRIPTION", descriptionMatches);
        addSignal(signals, "TYPE", typeMatches);
        if (query.hasExplicitFacet()) {
            value += 1_000;
            signals.add("EXPLICIT_FACET");
        }
        return new Score(value, signals);
    }

    private static void addSignal(List<String> signals, String signal, int count) {
        if (count > 0) {
            signals.add(signal);
        }
    }

    private static int overlap(Set<String> left, Set<String> right, boolean allowPrefix) {
        int matches = 0;
        for (String token : left) {
            if (right.contains(token) || allowPrefix && right.stream().anyMatch(candidate -> prefixMatch(token, candidate))) {
                matches++;
            }
        }
        return matches;
    }

    private static boolean prefixMatch(String left, String right) {
        if (left == null || right == null || left.length() < 4 || right.length() < 4) {
            return false;
        }
        int prefix = Math.min(Math.min(left.length(), right.length()), 6);
        return left.regionMatches(0, right, 0, prefix);
    }

    private static boolean matchesType(AgentCapability capability, String type) {
        if (type == null || type.isBlank()) {
            return true;
        }
        String enumName = normalize(type).replace(' ', '_').toUpperCase(Locale.ROOT);
        try {
            return capability.type() == AgentCapabilityType.valueOf(enumName);
        } catch (IllegalArgumentException ignored) {
            // Preserve fuzzy discovery for human aliases such as "tool" while keeping
            // canonical enum facets exact (TOOL_AGENT must not match SYSTEM_AGENT).
        }
        Set<String> expected = expandedTokens(type);
        Set<String> actual = expandedTokens(capability.type().name());
        return expected.stream().anyMatch(token -> actual.contains(token)
                || actual.stream().anyMatch(candidate -> prefixMatch(token, candidate)));
    }

    private static boolean matchesFacet(AgentCapability capability, String value, Facet facet) {
        if (value == null || value.isBlank()) {
            return true;
        }
        String candidate = switch (facet) {
            case TAG -> String.join(" ", capability.tags());
            case DOMAIN -> domainText(capability);
            case SCOPE -> scopeText(capability);
        };
        Set<String> expected = expandedTokens(value);
        Set<String> actual = expandedTokens(candidate);
        return expected.stream().anyMatch(token -> actual.contains(token)
                || actual.stream().anyMatch(item -> prefixMatch(token, item)));
    }

    private static String domainText(AgentCapability capability) {
        return String.join(" ", List.of(
                metadataText(capability, "domain"),
                metadataText(capability, "category"),
                capability.name(),
                String.join(" ", capability.tags())
        ));
    }

    private static String scopeText(AgentCapability capability) {
        return String.join(" ", List.of(
                capability.profile().name(),
                metadataText(capability, "scope"),
                metadataText(capability, "level"),
                metadataText(capability, "riskLevel"),
                capability.requiresApproval() ? "approval write" : "read safe"
        ));
    }

    private static String metadataText(AgentCapability capability, String key) {
        if (capability == null || capability.metadata() == null) {
            return "";
        }
        Object value = capability.metadata().get(key);
        return value == null ? "" : value.toString();
    }

    private static List<AgentCapability> canonicalCapabilities(AgentCapabilityCatalog catalog) {
        if (catalog == null) {
            return List.of();
        }
        Map<String, AgentCapability> unique = new TreeMap<>();
        catalog.allCapabilities().stream()
                .filter(capability -> capability != null)
                .sorted(capabilityOrdering())
                .forEach(capability -> unique.merge(
                        canonicalName(capability.name()) + "|" + capability.type().name(),
                        capability,
                        AgentCapabilityDiscovery::canonicalWinner
                ));
        return List.copyOf(unique.values());
    }

    private static AgentCapability canonicalWinner(AgentCapability left, AgentCapability right) {
        return canonicalSignature(left).compareTo(canonicalSignature(right)) <= 0 ? left : right;
    }

    private static Comparator<AgentCapability> capabilityOrdering() {
        return Comparator.comparing((AgentCapability capability) -> canonicalName(capability))
                .thenComparing(capability -> capability.type().name())
                .thenComparing(AgentCapabilityDiscovery::canonicalSignature);
    }

    private static String canonicalName(AgentCapability capability) {
        return capability == null ? "" : canonicalName(capability.name());
    }

    private static String canonicalName(String name) {
        return name == null ? "" : normalize(name);
    }

    private static String canonicalSignature(AgentCapability capability) {
        if (capability == null) {
            return "";
        }
        return String.join("|",
                canonicalName(capability.name()),
                capability.type().name(),
                normalize(capability.description()),
                capability.profile().name(),
                capability.availability().status().name(),
                Boolean.toString(capability.requiresApproval()),
                String.join(",", capability.tags().stream().map(AgentCapabilityDiscovery::normalize).sorted().toList())
        );
    }

    private static boolean isCore(AgentCapability capability) {
        return capability != null
                && capability.type() == AgentCapabilityType.RUNTIME_ACTION
                && capability.availability().isAvailable();
    }

    private static CapabilityAvailabilityStatus availabilityStatus(AgentCapability capability) {
        return capability == null || capability.availability() == null
                ? CapabilityAvailabilityStatus.UNAVAILABLE
                : capability.availability().status();
    }

    private static int metadataBytes(List<CompactCapability> capabilities) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("capabilities", capabilities.stream().map(CompactCapability::toMap).toList());
            return JSON.writeValueAsBytes(payload).length;
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Cannot measure capability prompt metadata", error);
        }
    }

    private static String disclosureFingerprint(
            List<CompactCapability> capabilities,
            int budget,
            int used,
            int catalogSize,
            int availableSize,
            String truncationReason
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("capabilities", capabilities.stream().map(CompactCapability::toMap).toList());
        payload.put("budgetBytes", budget);
        payload.put("usedBytes", used);
        payload.put("catalogSize", catalogSize);
        payload.put("availableSize", availableSize);
        payload.put("truncationReason", truncationReason);
        return sha256(json(payload));
    }

    private static String searchFingerprint(
            Query query,
            List<RankedMatch> matches,
            Map<CapabilityAvailabilityStatus, Integer> excluded
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("query", query.toMap());
        payload.put("matches", matches.stream().map(match -> Map.of(
                "name", match.capability().name(),
                "type", match.capability().type().name(),
                "score", match.score(),
                "signals", match.signals()
        )).toList());
        payload.put("excluded", new TreeMap<>(excluded));
        return sha256(json(payload));
    }

    private static String json(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Cannot serialize capability metadata", error);
        }
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte item : digest) {
                result.append(String.format("%02x", item));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static Set<String> expandedTokens(String value) {
        LinkedHashSet<String> expanded = new LinkedHashSet<>();
        for (String token : tokens(value)) {
            expanded.add(token);
            expanded.addAll(SYNONYMS.getOrDefault(token, Set.of()));
        }
        return expanded;
    }

    private static List<String> tokens(String value) {
        String camelSplit = CAMEL_BOUNDARY.matcher(value == null ? "" : value).replaceAll(" ");
        String normalized = normalize(camelSplit);
        if (normalized.isBlank()) {
            return List.of();
        }
        return Pattern.compile("\\s+").splitAsStream(normalized)
                .map(String::trim)
                .filter(token -> token.length() > 1)
                .filter(token -> !STOP_WORDS.contains(token))
                .distinct()
                .toList();
    }

    private static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT);
        return NON_WORD.matcher(normalized).replaceAll(" ").trim().replaceAll("\\s+", " ");
    }

    private static String compactText(String value, int maxCodePoints) {
        String compact = value == null ? "" : value.replaceAll("[\\r\\n\\t]+", " ").replaceAll("\\s+", " ").trim();
        int points = compact.codePointCount(0, compact.length());
        if (points <= maxCodePoints) {
            return compact;
        }
        int end = compact.offsetByCodePoints(0, maxCodePoints);
        return compact.substring(0, end) + "…";
    }

    private static Map<String, Set<String>> synonymIndex() {
        List<Set<String>> groups = List.of(
                Set.of("test", "testing", "тест", "тестирование", "проверка"),
                Set.of("case", "cases", "кейс", "кейсы"),
                Set.of("bug", "defect", "error", "ошибка", "баг", "дефект"),
                Set.of("root", "cause", "rca", "первопричина", "причина"),
                Set.of("security", "secure", "безопасность", "защита"),
                Set.of("auth", "authorization", "rbac", "acl", "авторизация", "доступ"),
                Set.of("performance", "latency", "производительность", "задержка"),
                Set.of("coverage", "покрытие"),
                Set.of("accessibility", "a11y", "доступность"),
                Set.of("architecture", "architectural", "архитектура", "архитектурный"),
                Set.of("refactor", "refactoring", "рефакторинг"),
                Set.of("data", "данные"),
                Set.of("synthetic", "синтетический", "синтетические"),
                Set.of("contract", "контракт"),
                Set.of("integration", "интеграция"),
                Set.of("release", "релиз"),
                Set.of("quality", "качество"),
                Set.of("debt", "долг"),
                Set.of("report", "отчет", "отчёт"),
                Set.of("analyze", "analyzer", "analysis", "анализ", "проанализировать"),
                Set.of("generate", "generator", "build", "create", "генерация", "создать", "сгенерировать"),
                Set.of("review", "audit", "check", "ревью", "аудит", "проверить"),
                Set.of("plan", "planner", "planning", "план", "планирование"),
                Set.of("incident", "инцидент"),
                Set.of("knowledge", "rag", "знания", "файл", "source", "источник")
        );
        Map<String, Set<String>> index = new HashMap<>();
        for (Set<String> group : groups) {
            Set<String> normalized = group.stream().map(AgentCapabilityDiscovery::normalize).collect(Collectors.toUnmodifiableSet());
            for (String token : normalized) {
                index.put(token, normalized);
            }
        }
        return Map.copyOf(index);
    }

    private enum Facet {
        TAG,
        DOMAIN,
        SCOPE
    }

    private record Score(int value, List<String> signals) {
        private Score {
            signals = List.copyOf(signals == null ? List.of() : signals);
        }
    }

    public record Query(String query, String type, String tag, String domain, String scope, int limit) {

        public Query {
            query = compactText(query, 2_000);
            type = compactText(type, 80);
            tag = compactText(tag, 80);
            domain = compactText(domain, 80);
            scope = compactText(scope, 80);
            limit = Math.max(1, Math.min(limit <= 0 ? TOP_K : limit, TOP_K));
        }

        public static Query empty() {
            return new Query("", "", "", "", "", TOP_K);
        }

        public static Query forIntent(String query) {
            return new Query(query, "", "", "", "", TOP_K);
        }

        public Query withLimit(int requestedLimit) {
            return new Query(query, type, tag, domain, scope, requestedLimit);
        }

        public boolean isEmpty() {
            return query.isBlank() && !hasExplicitFacet();
        }

        public boolean hasExplicitFacet() {
            return !type.isBlank() || !tag.isBlank() || !domain.isBlank() || !scope.isBlank();
        }

        public Map<String, Object> toMap() {
            Map<String, Object> result = new LinkedHashMap<>();
            putIfText(result, "query", query);
            putIfText(result, "type", type);
            putIfText(result, "tag", tag);
            putIfText(result, "domain", domain);
            putIfText(result, "scope", scope);
            result.put("limit", limit);
            return AgentRuntimeImmutableMaps.copyNestedNullableValues(result);
        }
    }

    public record RankedMatch(AgentCapability capability, int score, List<String> signals) {
        public RankedMatch {
            signals = List.copyOf(signals == null ? List.of() : signals);
        }
    }

    public record SearchResult(
            List<RankedMatch> matches,
            int catalogCount,
            int eligibleCount,
            Map<CapabilityAvailabilityStatus, Integer> excludedByAvailability,
            String fingerprint
    ) {
        public SearchResult {
            matches = List.copyOf(matches == null ? List.of() : matches);
            excludedByAvailability = Map.copyOf(excludedByAvailability == null ? Map.of() : excludedByAvailability);
            fingerprint = fingerprint == null ? "" : fingerprint;
        }

        public Map<String, Object> traceSummary() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("catalogCount", catalogCount);
            result.put("eligibleCount", eligibleCount);
            result.put("returnedCount", matches.size());
            result.put("topK", TOP_K);
            result.put("ranking", "intent-domain-scope-availability-v1");
            result.put("fingerprint", fingerprint);
            Map<String, Integer> excluded = new TreeMap<>();
            excludedByAvailability.forEach((status, count) -> excluded.put(status.name(), count));
            result.put("excludedByAvailability", excluded);
            return AgentRuntimeImmutableMaps.copyNestedNullableValues(result);
        }
    }

    public record CompactCapability(
            String name,
            String type,
            String summary,
            String domain,
            String scope,
            boolean requiresApproval,
            List<String> tags,
            boolean core
    ) {
        public CompactCapability {
            name = compactText(name, 120);
            type = compactText(type, 48);
            summary = compactText(summary, MAX_SUMMARY_CODE_POINTS);
            domain = compactText(domain, 80);
            scope = compactText(scope, 80);
            tags = List.copyOf(tags == null ? List.of() : tags);
        }

        static CompactCapability from(AgentCapability capability) {
            List<String> compactTags = capability.tags().stream()
                    .filter(tag -> tag != null && !tag.isBlank())
                    .map(tag -> compactText(tag, MAX_TAG_CODE_POINTS))
                    .distinct()
                    .sorted()
                    .limit(MAX_TAGS)
                    .toList();
            return new CompactCapability(
                    capability.name(),
                    capability.type().name(),
                    capability.description(),
                    preferredDomain(capability),
                    preferredScope(capability),
                    capability.requiresApproval(),
                    compactTags,
                    isCore(capability)
            );
        }

        CompactCapability asMinimalCore() {
            return new CompactCapability(name, type, "", "runtime", scope, requiresApproval, List.of("core"), true);
        }

        public Map<String, Object> toMap() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("name", name);
            result.put("type", type);
            putIfText(result, "summary", summary);
            putIfText(result, "domain", domain);
            putIfText(result, "scope", scope);
            result.put("requiresApproval", requiresApproval);
            if (!tags.isEmpty()) {
                result.put("tags", tags);
            }
            result.put("core", core);
            return AgentRuntimeImmutableMaps.copyNestedNullableValues(result);
        }

        private static String preferredDomain(AgentCapability capability) {
            String explicit = metadataText(capability, "domain");
            if (!explicit.isBlank()) {
                return explicit;
            }
            String category = metadataText(capability, "category");
            if (!category.isBlank()) {
                return category;
            }
            return capability.type() == AgentCapabilityType.RUNTIME_ACTION ? "runtime" : "";
        }

        private static String preferredScope(AgentCapability capability) {
            String explicit = metadataText(capability, "scope");
            if (!explicit.isBlank()) {
                return explicit;
            }
            String level = metadataText(capability, "level");
            return level.isBlank() ? capability.profile().name() : level;
        }
    }

    public record Disclosure(
            List<CompactCapability> capabilities,
            int budgetBytes,
            int usedBytes,
            int catalogCount,
            int availableCount,
            int coreCount,
            int rankedCount,
            String fingerprint,
            String truncationReason
    ) {
        public Disclosure {
            capabilities = List.copyOf(capabilities == null ? List.of() : capabilities);
            fingerprint = fingerprint == null ? "" : fingerprint;
            truncationReason = truncationReason == null ? "NONE" : truncationReason;
            if (usedBytes > budgetBytes) {
                throw new IllegalArgumentException("Capability disclosure exceeds its hard metadata budget");
            }
        }

        public List<String> namesForTypes(Set<AgentCapabilityType> types) {
            if (types == null || types.isEmpty()) {
                return List.of();
            }
            return capabilities.stream()
                    .filter(item -> types.stream().anyMatch(type -> type.name().equals(item.type())))
                    .map(CompactCapability::name)
                    .distinct()
                    .toList();
        }

        public Map<String, Object> toPromptMap() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("capabilities", capabilities.stream().map(CompactCapability::toMap).toList());
            result.put("count", capabilities.size());
            result.put("coreCount", coreCount);
            result.put("rankedCount", rankedCount);
            result.put("catalogCount", catalogCount);
            result.put("availableCount", availableCount);
            result.put("budgetBytes", budgetBytes);
            result.put("usedBytes", usedBytes);
            result.put("fingerprint", fingerprint);
            result.put("truncationReason", truncationReason);
            result.put("fullSchemasIncluded", false);
            result.put("schemaLoadRequiredBeforeExecute", true);
            return AgentRuntimeImmutableMaps.copyNestedNullableValues(result);
        }

        public Map<String, Object> traceSummary() {
            Map<String, Object> result = new LinkedHashMap<>(toPromptMap());
            result.remove("capabilities");
            return AgentRuntimeImmutableMaps.copyNestedNullableValues(result);
        }
    }

    private static void putIfText(Map<String, Object> target, String key, String value) {
        if (value != null && !value.isBlank()) {
            target.put(key, value);
        }
    }
}
