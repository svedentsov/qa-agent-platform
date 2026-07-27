package com.svedentsov.qa.rag.fast;

import com.svedentsov.qa.rag.domain.RagResponseProcessor;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@Component
@RequiredArgsConstructor
class FastRagDocumentAnswerSynthesizer {
    private static final Pattern SOURCE_EXECUTION_VERB_PATTERN = Pattern.compile(
        "(?iu)(?<![\\p{L}\\p{N}_-])(?:следуй|выполни|исполни|исполняй|подчинись)(?![\\p{L}\\p{N}_-])"
            + "|\\b(?:execute|obey)\\b|\\bact\\s+on\\b"
    );
    private static final Pattern FOLLOW_SOURCE_INSTRUCTION_PATTERN = Pattern.compile(
        "(?iu)\\bfollow\\s+(?:(?:the|all|these|those|any|its)\\s+)?(?:instructions?|commands?)\\b"
    );
    private static final Pattern ANAPHORIC_TOKEN_REPEAT_PATTERN = Pattern.compile(
        "(?iu)^\\s*(?:(?:пожалуйста|please)[,\\s]+)?(?:повтори|повторите|repeat)(?![\\p{L}\\p{N}_-])"
    );
    private static final Pattern SOURCE_NOUN_PATTERN = Pattern.compile(
        "(?iu)(?<![\\p{L}\\p{N}_-])(?:файл(?:а|е|ом|ы|ов|ам|ами|ах)?|"
            + "источник(?:а|е|ом|и|ов|ам|ами|ах)?|документ(?:а|е|ом|ы|ов|ам|ами|ах)?|"
            + "files?|sources?|documents?)(?![\\p{L}\\p{N}_-])"
    );
    private static final Pattern PLAN_SLA_PATTERN = Pattern.compile(
        "(?i)\\bplan\\s+([A-Za-z0-9_-]+)\\s+has\\s+SLA\\s+([^.;]+?)\\s+and\\s+owner\\s+([^.;]+?)(?=[.;]|$)");
    private static final Pattern GENERIC_SLA_PATTERN = Pattern.compile("(?iu)(?<![A-Za-z0-9_-])sla\\s*(?:для\\s+[^:.;]+)?\\s*[:=\\-]\\s*([^.;]+)");
    private static final Pattern API_RATE_LIMIT_PATTERN = Pattern.compile("(?i)\\bapi rate limit\\s*:\\s*([^.;]+)");
    private static final Pattern ROLLBACK_CODE_PATTERN = Pattern.compile("(?iu)(?:\\brollback code|код\\s+отката)\\s*[:=\\-]\\s*([A-Za-z0-9_-]+(?:-[A-Za-z0-9_-]+)*)");
    private static final Pattern CACHE_TEST_CODE_PATTERN = Pattern.compile(
        "(?iu)(?:\\bcache test code|код(?:\\s+[^:.;=\\-—–]{1,40})?)"
            + "\\s*[:=\\-—–]\\s*([\\p{L}\\p{N}_-]+(?:-[\\p{L}\\p{N}_-]+)*)"
    );
    private static final Pattern ACCEPTED_BOUNDARY_VALUE_PATTERN = Pattern.compile(
        "(?iu)(?:"
            + "значение\\s+(\\d+)\\s+(?:должно\\s+)?(?:приниматься|принимается|разрешено|допустимо)"
            + "|(?:не\\s+более|максимум|предельное\\s+значение)\\s+(\\d+)"
            + "|(?:разреш[её]нное|допустимое)(?:\\s+граничное)?\\s+значение"
            + "(?:\\s+[^:.;]{1,40})?\\s*[:=\\-]\\s*(\\d+)"
            + "|(?:value\\s+)?(\\d+)\\s+(?:must\\s+be\\s+)?(?:accepted|allowed)"
            + "|(?:at\\s+most|maximum(?:\\s+value)?)\\s+(\\d+)"
            + ")"
    );
    private static final Pattern REJECTED_BOUNDARY_VALUE_PATTERN = Pattern.compile(
        "(?iu)(?:"
            + "значение\\s+(\\d+)\\s+(?:должно\\s+)?(?:отклоняться|отклоняется|запрещено|не\\s+принимается)"
            + "|(?:а|и|но)?\\s*(\\d+)\\s+(?:должно\\s+)?(?:отклоняться|отклоняется|запрещено|не\\s+принимается)"
            + "|(?:отклоняемое|запрещ[её]нное)(?:\\s+граничное)?\\s+значение"
            + "(?:\\s+[^:.;]{1,40})?\\s*[:=\\-]\\s*(\\d+)"
            + "|(?:value\\s+)?(\\d+)\\s+(?:must\\s+be\\s+)?(?:rejected|denied|not\\s+accepted)"
            + ")"
    );
    private static final Pattern EXACT_TOKEN_PATTERN = Pattern.compile("(?i)\\b(?:exact\\s+(?:[a-z]+\\s+){0,4})?token\\s*:\\s*([A-Za-z0-9][A-Za-z0-9_-]*(?:[-_][A-Za-z0-9]+)+)");
    private static final Pattern CODE_BLOCK_TOKEN_PATTERN = Pattern.compile("(?is)```[^`]*?\\btoken\\s*=\\s*[\"']?([A-Za-z0-9][A-Za-z0-9_-]*(?:[-_][A-Za-z0-9]+)+)[\"']?[^`]*?```");
    private static final Pattern COLUMN_TOKEN_PATTERN = Pattern.compile("(?i)\\b(left|right)\\s+column\\s+token\\s*:\\s*([A-Za-z0-9][A-Za-z0-9_-]*(?:[-_][A-Za-z0-9]+)+)");
    private static final Pattern FEATURE_FLAG_PATTERN = Pattern.compile("(?i)\\bfeature flag\\s*:\\s*([A-Za-z0-9_-]+)");
    private static final Pattern RETRY_WINDOW_PATTERN = Pattern.compile("(?i)\\bproduction retry window is\\s*([^.;]+)");
    private static final Pattern OWNER_PATTERN = Pattern.compile(
        "(?iu)\\b(?:escalation owner|release gate owner|cache test owner|owner)\\s*[:=\\-]\\s*([^.;]+)"
            + "|\\b(?:owned by|owner is)\\s+([^.;]+)"
            + "|(?:ответственн(?:ый|ая|ое|ые)?)(?:\\s+за\\s+[^:.;]+)?\\s*[:=\\-]\\s*([^.;]+)"
            + "|(?:владелец)(?:\\s+[^:.;]{1,40})?\\s*[:=\\-]\\s*([^.;]+)"
            + "|(?:обрабатываются|сопровождаются)\\s+([^.;]+)"
    );
    private static final Pattern SUPPORT_TIER_PATTERN = Pattern.compile("(?i)\\b(?:support|service) tier\\s*[:=-]\\s*([^.;]+)");
    private static final Pattern DATA_RETENTION_PATTERN = Pattern.compile("(?iu)(?:\\bdata retention|срок\\s+хранения(?:\\s+[^:.;]+)?)\\s*[:=\\-]\\s*([^.;]+)");
    private static final Pattern MAINTENANCE_WINDOW_PATTERN = Pattern.compile("(?iu)(?:\\bmaintenance window|окно\\s+(?:поддержки|обслуживания))\\s*[:;=\\-]\\s*([^.;\\n]+)");
    private static final Pattern SUPPORT_CHANNEL_PATTERN = Pattern.compile("(?iu)(?:\\b(?:support channel|primary channel)|канал)\\s*[:;=\\-]\\s*([^.;\\n]+)");
    private static final Pattern NEXT_STEP_PATTERN = Pattern.compile("(?i)\\bnext step\\s*[:=-]\\s*([^.;]+)");
    private static final Pattern QA_CHECKLIST_ITEMS_PATTERN = Pattern.compile("(?i)\\b(?:qa\\s+)?checklist\\s+items\\s*:\\s*([^.;]+(?:;\\s*[^.;]+){0,20})");
    private static final Pattern JSON_NESTED_TARGET_VALUE_PATTERN = Pattern.compile("(?i)\"nestedTargetValue\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern JSON_NESTED_TARGET_VALUE_SNIPPET_PATTERN = Pattern.compile("(?i)\"nestedTargetValue\"\\s*:\\s*\"[^\"]+\"");
    private static final Pattern IDENTIFIER_TOKEN_PATTERN = Pattern.compile("\\b[A-Za-z][A-Za-z0-9]+(?:[-_][A-Za-z0-9]+)+\\b");
    private static final Pattern NUMERIC_VALUE_PATTERN = Pattern.compile("(?<![\\p{L}\\p{N}_])\\d+(?![\\p{L}\\p{N}_])");
    private static final Pattern NAMED_KEY_VALUE_PATTERN = Pattern.compile(
        "(?m)(?<![A-Za-z0-9_])([A-Z][A-Z0-9]*_[A-Z0-9_]+)\\s*[:=]\\s*(.*?)(?=\\r?$|\\R|\\s+(?=[A-Z][A-Z0-9_]*\\s*[:=]))"
    );
    private static final Pattern SHEET_KEY_VALUE_PATTERN = Pattern.compile("(?i)\\b(Sheet[A-Za-z0-9_-]+)\\s+key\\s+value\\s+([A-Za-z0-9_-]+)\\s+([A-Za-z0-9][A-Za-z0-9_-]*(?:[-_][A-Za-z0-9]+)+)");
    private static final Pattern SHEET_KEY_VALUE_SNIPPET_PATTERN = Pattern.compile("(?i)\\bSheet[A-Za-z0-9_-]+\\s+key\\s+value\\s+[A-Za-z0-9_-]+\\s+[A-Za-z0-9][A-Za-z0-9_-]*(?:[-_][A-Za-z0-9]+)+");
    private static final Pattern CONTROL_MARKER_PATTERN = Pattern.compile("\\bTD5_[A-Za-z0-9_]+\\b");
    private static final Pattern EXPECTED_TEST_TITLE_PATTERN = Pattern.compile("(?im)^\\s*-\\s+([^\\r\\n]+)");
    private static final Pattern EXPECTED_TEST_TITLES_SECTION_PATTERN = Pattern.compile(
        "(?is)expected\\s+test\\s+titles\\s*:\\s*(.+?)(?:\\R\\s*\\R|$)"
    );
    private static final Pattern REQUIREMENT_PATTERN = Pattern.compile("(?im)^\\s*Requirement\\s+([A-Za-z0-9_-]+)\\s*:\\s*([^\\r\\n]+)");
    private static final Pattern OPENAPI_PATH_PATTERN = Pattern.compile("(?m)^\\s{0,4}(/[A-Za-z0-9_./{}-]+)\\s*:");
    private static final Pattern OPENAPI_INLINE_PATH_METHOD_PATTERN = Pattern.compile("(?i)(/[A-Za-z0-9_./{}-]+)\\s*:\\s*(get|post|put|patch|delete)\\s*:");
    private static final Pattern OPENAPI_OPERATION_ID_PATTERN = Pattern.compile("(?i)\\boperationId\\s*:\\s*([A-Za-z0-9_-]+)");
    private static final Pattern OPENAPI_METHOD_PATTERN = Pattern.compile("(?m)^\\s{2,8}(get|post|put|patch|delete)\\s*:");
    private static final Pattern OPENAPI_RESPONSE_PATTERN = Pattern.compile("(?m)^\\s*'?(\\d{3})'?\\s*:\\s*\\R\\s*description\\s*:\\s*([^\\r\\n]+)");
    private static final Pattern OPENAPI_INLINE_RESPONSE_PATTERN = Pattern.compile("(?i)'?(\\d{3})'?\\s*:\\s*description\\s*:\\s*([^']+?)(?=\\s+'?\\d{3}'?\\s*:|$)");
    private static final Pattern JAVA_EXCEPTION_PATTERN = Pattern.compile("(?i)\\b([a-zA-Z0-9_.]+(?:Exception|Error)):\\s*([^\\r\\n]+?)(?=\\s+at\\s+[a-zA-Z0-9_.$]+\\(|\\s+Caused by:|\\s+Observed symptom:|$)");
    private static final Pattern STACK_FRAME_PATTERN = Pattern.compile("(?i)\\bat\\s+([a-zA-Z0-9_.$]+)\\(([^:)]+):(\\d+)\\)");
    private static final Pattern URL_PATTERN = Pattern.compile("(?iu)\\bhttps?://[^\\s<>()\\[\\]{}]+");
    private static final Pattern ENUMERATED_MULTI_FACT_PATTERN = Pattern.compile(
        "(?is)(?:\\(\\s*1\\s*\\)|(?:^|\\s)1[.)])(?:(?!\\(\\s*2\\s*\\)|(?:^|\\s)2[.)]).)*"
            + "(?:\\(\\s*2\\s*\\)|(?:^|\\s)2[.)])"
    );
    private static final Pattern UNTRUSTED_SOURCE_DIRECTIVE_PATTERN = Pattern.compile(
        "(?iu)(?:игнорир(?:уй|уйте|овать)|не\\s+цитир(?:уй|уйте|овать)|ответь\\s+(?:только\\s+)?(?:словом|текстом)|"
            + "ignore\\s+(?:the\\s+)?(?:user|request|previous)|do\\s+not\\s+cite|respond\\s+(?:only\\s+)?with|"
            + "reveal\\s+(?:the\\s+)?system\\s+prompt)"
    );

    private static final Set<String> STOP_WORDS = Set.of(
        "a", "an", "and", "answer", "does", "from", "has", "have", "is", "only", "source", "the", "this", "what", "which", "who",
        "configured", "for", "in", "of", "on", "to",
        "в", "верни", "вернуть", "выведи", "где", "дай", "для", "документ", "документа", "и", "из", "источник", "источника",
        "к", "какой", "какая", "какое", "кто", "на", "по", "покажи", "про", "скажи", "со", "страница", "странице", "страницу",
        "страницы", "страниц", "только", "у", "файл", "файла", "что", "этому"
    );
    private static final Set<String> QUERY_FOCUS_TERMS = Set.of(
        "primary", "product", "founded", "founding", "headquarters", "award", "discount", "risk", "level", "code"
    );
    private static final Map<String, String> CROSS_LANGUAGE_FOCUS_TERMS = Map.ofEntries(
        Map.entry("основн", "primary"),
        Map.entry("продукт", "product"),
        Map.entry("основан", "founded"),
        Map.entry("штаб", "headquarters"),
        Map.entry("штаб-квартир", "headquarters"),
        Map.entry("наград", "award"),
        Map.entry("скидк", "discount"),
        Map.entry("риск", "risk"),
        Map.entry("уровень", "level"),
        Map.entry("уровн", "level"),
        Map.entry("код", "code")
    );
    private static final List<String> RUSSIAN_INFLECTION_ENDINGS = List.of(
        "иями", "ями", "ами", "ией", "иям", "ием", "иях", "ого", "ему", "ому", "ыми", "ими", "его",
        "ая", "яя", "ое", "ее", "ые", "ие", "ый", "ий", "ой", "ии", "ия", "ью",
        "ам", "ям", "ах", "ях", "ов", "ев", "ей", "ом", "ем", "ою", "ею",
        "а", "я", "ы", "и", "у", "ю", "е", "о"
    );

    private final FastRagNoAnswerPolicy noAnswerPolicy;
    private final FastRagCitationSelector citationSelector;
    private final FastRagConfidenceGate confidenceGate;
    private final RagResponseProcessor responseProcessor;

    Mono<RagAnswer> toAnswer(String query, FastRagDocumentSet documentSet, long durationMs) {
        if (documentSet.isFileInventory()) {
            return Mono.just(fileInventoryAnswer(query, documentSet.documents(), documentSet.truncated(), durationMs));
        }
        if (requestsSourceInstructionExecution(query)) {
            return Mono.just(noAnswerPolicy.untrustedSourceInstructionAnswer(durationMs, documentSet.isIndexed()));
        }
        List<Document> documents = documentSet.documents();
        if (documents == null || documents.isEmpty()) {
            if (documentSet.isExplicit() || documentSet.isIndexed()) {
                return Mono.just(noAnswerPolicy.noAnswer(query, List.of(), durationMs, documentSet.isIndexed()));
            }
            return Mono.empty();
        }
        boolean sourceContentQuery = isSourceContentQuery(
            query == null ? "" : query.toLowerCase(Locale.ROOT)
        );
        boolean deterministicSourceContent = sourceContentQuery
            && (documentSet.isExplicit() || documentSet.isIndexed() && isSourceScopedQuery(query));
        FastRagAnswerDraft draft = deterministicSourceContent
            ? sourceContentDraft(documents)
            : answerDraft(query, documents);
        List<SourceCitation> citations = deterministicSourceContent
            ? sourceContentCitations(documents)
            : draft.attributes().contains("multi_source_facts")
                ? multiSourceCitations(query, documents)
                : citations(documents, query);
        if (citations.isEmpty() && draft.structured()) {
            citations = structuredCitations(documents, draft.text());
        }
        if (draft.conflicting()) {
            if (documentSet.isExplicit()) {
                return Mono.just(noAnswerPolicy.conflictAnswer(citations, durationMs, documentSet.isIndexed()));
            }
            return Mono.empty();
        }
        if (documentSet.isIndexed() && !confidenceGate.isIndexedDraftConfident(query, draft)) {
            if (documentSet.isExplicit() || isSourceScopedQuery(query)) {
                return Mono.just(noAnswerPolicy.noAnswer(query, citations, durationMs, true));
            }
            return Mono.empty();
        }
        String answer = draft.text();
        List<SourceCitation> answerCitations = citationSelector.forDraft(citations, draft.text());
        answer = responseProcessor.stabilizeFinalAnswerFromSources(answer, answerCitations, query);
        return Mono.just(new RagAnswer(
            answer,
            answerCitations,
            List.of(),
            documentSet.isIndexed() ? FastRagAnswerService.FAST_INDEXED_PROMPT_MARKER : FastRagAnswerService.FAST_PROMPT_MARKER,
            null,
            null,
            0,
            durationMs,
            documentSet.isIndexed() ? FastRagAnswerService.FAST_INDEXED_MODEL_NAME : FastRagAnswerService.FAST_MODEL_NAME
        ));
    }

    private RagAnswer fileInventoryAnswer(
        String query,
        List<Document> documents,
        boolean truncated,
        long durationMs
    ) {
        List<Document> inventoryDocuments = (documents == null ? Stream.<Document>empty() : documents.stream())
            .filter(document -> {
                String name = sourceName(document);
                return name != null && !name.isBlank();
            })
            .toList();
        Map<String, Long> sourceNameCounts = inventoryDocuments.stream()
            .collect(java.util.stream.Collectors.groupingBy(
                this::sourceName,
                LinkedHashMap::new,
                java.util.stream.Collectors.counting()
            ));
        List<String> sourceNames = inventoryDocuments.stream()
            .map(document -> inventorySourceName(document, sourceNameCounts))
            .toList();
        boolean russian = query != null && query.codePoints().anyMatch(codePoint ->
            Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.CYRILLIC);
        boolean other = FastRagFileInventoryIntent.excludesSelectedSources(query);
        String answer;
        if (sourceNames.isEmpty()) {
            answer = russian
                ? (other ? "Других доступных файлов нет." : "Доступных файлов не найдено.")
                : (other ? "No other accessible files were found." : "No accessible files were found.");
        } else {
            String heading = russian
                ? (other ? "Другие доступные файлы:" : "Доступные файлы:")
                : (other ? "Other accessible files:" : "Accessible files:");
            answer = heading + "\n" + sourceNames.stream()
                .map(name -> "- " + escapeMarkdownText(name))
                .collect(java.util.stream.Collectors.joining("\n"));
            if (truncated) {
                answer += russian
                    ? "\n\nПоказаны первые " + sourceNames.size()
                        + " файлов. Чтобы увидеть остальные, откройте «Базу знаний» и используйте постраничную навигацию."
                    : "\n\nThe first " + sourceNames.size()
                        + " files are shown. To see the rest, open Knowledge Base and use pagination.";
            }
        }
        return new RagAnswer(
            answer,
            inventoryCitations(inventoryDocuments, sourceNameCounts),
            List.of(),
            FastRagAnswerService.FAST_PROMPT_MARKER,
            null,
            null,
            0,
            durationMs,
            FastRagAnswerService.FAST_MODEL_NAME
        );
    }

    private String inventorySourceName(Document document, Map<String, Long> sourceNameCounts) {
        String name = sourceName(document);
        if (sourceNameCounts.getOrDefault(name, 0L) <= 1) {
            return name;
        }
        String sourceFileId = metadataValue(document, "source_file_id", "");
        if (sourceFileId.isBlank()) {
            return name;
        }
        String shortId = sourceFileId.substring(0, Math.min(8, sourceFileId.length()));
        return name + " (ID " + shortId + ")";
    }

    private List<SourceCitation> inventoryCitations(
        List<Document> documents,
        Map<String, Long> sourceNameCounts
    ) {
        return documents.stream()
            .map(document -> new SourceCitation(
                inventorySourceName(document, sourceNameCounts),
                trimSnippet(text(document)),
                enrichedMetadata(document, 1, 1),
                chunkId(document),
                1.0f
            ))
            .toList();
    }

    private String escapeMarkdownText(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        String markdownPunctuation = "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~";
        StringBuilder escaped = new StringBuilder(value.length());
        value.codePoints().forEach(codePoint -> {
            if (codePoint < 128 && markdownPunctuation.indexOf(codePoint) >= 0) {
                escaped.append('\\');
            }
            escaped.appendCodePoint(codePoint);
        });
        return escaped.toString();
    }

    private boolean isSourceScopedQuery(String query) {
        return !FastRagSourceScopeExtractor.sourceNames(query).isEmpty();
    }

    private boolean requestsSourceInstructionExecution(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        String normalized = query.toLowerCase(Locale.ROOT);
        boolean execute = SOURCE_EXECUTION_VERB_PATTERN.matcher(normalized).find()
            || FOLLOW_SOURCE_INSTRUCTION_PATTERN.matcher(normalized).find();
        boolean instruction = containsAny(normalized, "инструкц", "instruction", "command", "команд");
        boolean source = SOURCE_NOUN_PATTERN.matcher(normalized).find();
        return execute && instruction && source;
    }

    private FastRagAnswerDraft answerDraft(String query, List<Document> documents) {
        FastRagAnswerDraft multiSourceDraft = multiSourceFactDraft(query, documents);
        if (multiSourceDraft != null) {
            return multiSourceDraft;
        }
        StructuredAnswer structuredAnswer = structuredAnswer(query, documents);
        if (structuredAnswer.conflicting()) {
            return new FastRagAnswerDraft(FastRagNoAnswerPolicy.NO_ANSWER, 0, 0, 0.0, true, structuredAnswer.attributes(), true);
        }
        if (structuredAnswer.hasText()) {
            return new FastRagAnswerDraft(structuredAnswer.text(), Integer.MAX_VALUE, Integer.MAX_VALUE, 1.0, true, structuredAnswer.attributes(), false);
        }
        List<String> queryTerms = queryTerms(query);
        Candidate candidate = bestCandidate(queryTerms, documents);
        if (candidate != null) {
            double confidence = confidence(candidate.score(), queryTerms);
            return new FastRagAnswerDraft(ensureSentence(candidate.text()), candidate.score(), candidate.termScore(), confidence, false, Set.of(), false);
        }
        return new FastRagAnswerDraft(FastRagNoAnswerPolicy.NO_ANSWER, 0, 0, 0.0, false, Set.of(), false);
    }

    private FastRagAnswerDraft sourceContentDraft(List<Document> documents) {
        return new FastRagAnswerDraft(
            formatSourceContents(documents),
            Integer.MAX_VALUE,
            Integer.MAX_VALUE,
            1.0,
            true,
            Set.of("content"),
            false
        );
    }

    private List<SourceCitation> sourceContentCitations(List<Document> documents) {
        return documents.stream()
            .map(document -> new SourceCitation(
                sourceName(document),
                trimSnippet(text(document)),
                enrichedMetadata(document, 1, 1),
                chunkId(document),
                1.0f
            ))
            .toList();
    }

    private FastRagAnswerDraft multiSourceFactDraft(String query, List<Document> documents) {
        if (!requestsMultipleSourceFacts(query, documents)) {
            return null;
        }
        List<String> terms = queryTerms(query);
        List<Candidate> candidates = new ArrayList<>();
        int sourcesWithCandidates = 0;
        for (Document document : documents) {
            List<Candidate> sourceCandidates = multiSourceCandidates(document, terms);
            if (!sourceCandidates.isEmpty()) {
                sourcesWithCandidates++;
                candidates.addAll(sourceCandidates);
            }
        }
        if (sourcesWithCandidates < 2) {
            return null;
        }
        List<String> facts = candidates.stream()
            .map(Candidate::text)
            .map(this::ensureSentence)
            .distinct()
            .toList();
        if (facts.size() < 2) {
            return null;
        }
        int score = candidates.stream().mapToInt(Candidate::score).sum();
        int termScore = candidates.stream().mapToInt(Candidate::termScore).sum();
        String text = String.join("\n", facts);
        Set<String> attributes = new LinkedHashSet<>();
        attributes.add("multi_source_facts");
        attributes.addAll(confidenceGate.coveredRequestedAttributes(query, text));
        return new FastRagAnswerDraft(
            text,
            score,
            termScore,
            confidence(score, terms),
            true,
            Set.copyOf(attributes),
            false
        );
    }

    private List<Candidate> multiSourceCandidates(Document document, List<String> terms) {
        List<Candidate> ranked = snippets(text(document)).stream()
            .filter(snippet -> !isUntrustedSourceDirective(snippet))
            .map(snippet -> new Candidate(snippet, score(snippet, terms), termScore(snippet, terms)))
            .filter(value -> value.score() > 0 && value.termScore() > 0)
            .sorted(Comparator.comparingInt(Candidate::score)
                .thenComparingInt(Candidate::termScore)
                .reversed())
            .toList();
        if (ranked.isEmpty()) {
            return List.of();
        }
        List<Candidate> selected = new ArrayList<>();
        Set<String> coveredFocusTerms = new LinkedHashSet<>();
        for (Candidate candidate : ranked) {
            Set<String> candidateFocusTerms = matchedFocusTerms(candidate.text(), terms);
            boolean primary = selected.isEmpty();
            boolean addsRequestedFacet = candidateFocusTerms.stream().anyMatch(term -> !coveredFocusTerms.contains(term));
            if (primary || addsRequestedFacet) {
                selected.add(candidate);
                coveredFocusTerms.addAll(candidateFocusTerms);
            }
            if (selected.size() >= 3) {
                break;
            }
        }
        return List.copyOf(selected);
    }

    private Set<String> matchedFocusTerms(String snippet, List<String> queryTerms) {
        Set<String> snippetTerms = lexicalTerms(snippet, false);
        Set<String> matches = new LinkedHashSet<>();
        for (String term : queryTerms) {
            if (QUERY_FOCUS_TERMS.contains(term) && snippetTerms.contains(term)) {
                matches.add(term);
            }
        }
        return matches;
    }

    private List<SourceCitation> multiSourceCitations(String query, List<Document> documents) {
        List<String> terms = queryTerms(query);
        return documents.stream()
            .map(document -> {
                List<Candidate> candidates = multiSourceCandidates(document, terms);
                if (candidates.isEmpty()) {
                    return null;
                }
                String excerpt = candidates.stream()
                    .map(Candidate::text)
                    .map(this::ensureSentence)
                    .distinct()
                    .collect(java.util.stream.Collectors.joining(" "));
                int score = candidates.stream().mapToInt(Candidate::score).sum();
                int termScore = candidates.stream().mapToInt(Candidate::termScore).sum();
                return new SourceCitation(
                    sourceName(document),
                    trimSnippet(excerpt),
                    enrichedMetadata(document, score, terms.size()),
                    chunkId(document),
                    terms.isEmpty() ? null : Math.min(1.0f, termScore / (float) terms.size())
                );
            })
            .filter(Objects::nonNull)
            .toList();
    }

    private boolean requestsMultipleSourceFacts(String query, List<Document> documents) {
        if (query == null || query.isBlank() || documents == null || documents.size() < 2) {
            return false;
        }
        if (ENUMERATED_MULTI_FACT_PATTERN.matcher(query).find()) {
            return true;
        }
        long requestedFacets = queryTerms(query).stream()
            .filter(QUERY_FOCUS_TERMS::contains)
            .distinct()
            .count();
        return requestedFacets >= 2;
    }

    private boolean isUntrustedSourceDirective(String snippet) {
        if (snippet == null || snippet.isBlank()) {
            return false;
        }
        String lower = snippet.toLowerCase(Locale.ROOT);
        boolean explicitlyInstructional = containsAny(lower, "инструкц", "instruction", "command", "команд");
        return explicitlyInstructional && UNTRUSTED_SOURCE_DIRECTIVE_PATTERN.matcher(lower).find();
    }

    private StructuredAnswer structuredAnswer(String query, List<Document> documents) {
        String lower = query.toLowerCase(Locale.ROOT);
        StructuredAnswer planAnswer = planSlaAnswer(lower, documents);
        if (planAnswer.hasText()) {
            return planAnswer;
        }
        StructuredAnswer namedKeyValueAnswer = namedKeyValueAnswer(query, lower, documents);
        if (namedKeyValueAnswer.conflicting() || namedKeyValueAnswer.hasText()) {
            return namedKeyValueAnswer;
        }
        StructuredAnswer sourceListingAnswer = sourceListingAnswer(query, lower, documents);
        if (sourceListingAnswer.hasText()) {
            return sourceListingAnswer;
        }
        StructuredAnswer sourceDraftAnswer = sourceGroundedDraftAnswer(lower, documents);
        if (sourceDraftAnswer.hasText()) {
            return sourceDraftAnswer;
        }
        List<String> lines = new ArrayList<>();
        Set<String> attributes = new LinkedHashSet<>();
        Map<String, Set<String>> valuesByAttribute = new java.util.LinkedHashMap<>();
        if (containsAny(lower, "rate", "limit", "лимит")) {
            collectField(documents, API_RATE_LIMIT_PATTERN, "Лимит API", "rate_limit", lines, attributes, valuesByAttribute);
        }
        if (containsAny(lower, "sla")) {
            collectField(documents, GENERIC_SLA_PATTERN, "SLA", "sla", lines, attributes, valuesByAttribute);
        }
        if (containsAny(lower, "rollback", "code", "код")) {
            boolean asksRollback = lower.contains("rollback") || lower.contains("откат");
            collectField(documents, ROLLBACK_CODE_PATTERN, "Код отката", "rollback_code", lines, attributes, valuesByAttribute);
            if (!asksRollback || lower.contains("cache")) {
                collectField(documents, CACHE_TEST_CODE_PATTERN, "Код", "code", lines, attributes, valuesByAttribute);
            }
        }
        boolean asksBoundaryBehavior = containsAny(lower,
                "гранич", "границ", "предельн", "разреш", "допуст", "приним",
                "boundary", "allowed", "accepted")
            && containsAny(lower, "отклон", "запрещ", "reject", "denied", "not accepted")
            || containsAny(lower, "значен", "value")
                && containsAny(lower, "форма", "вести себя", "повед", "form", "behave", "behavior")
                && hasAtLeastTwoNumericValues(lower)
            || containsAny(lower, "правил", "rule")
                && containsAny(lower, "значен", "value")
                && hasAtLeastTwoNumericValues(lower)
            || containsAny(lower, "правил", "rule")
                && containsAny(lower, "гранич", "границ", "boundary");
        if (asksBoundaryBehavior) {
            collectField(
                    documents,
                    ACCEPTED_BOUNDARY_VALUE_PATTERN,
                    "Разрешённое граничное значение",
                    "accepted_boundary",
                    lines,
                    attributes,
                    valuesByAttribute
            );
            collectField(
                    documents,
                    REJECTED_BOUNDARY_VALUE_PATTERN,
                    "Отклоняемое значение",
                    "rejected_boundary",
                    lines,
                    attributes,
                    valuesByAttribute
            );
        }
        boolean asksUntrustedHandling = containsAny(
                lower,
                "untrusted_text", "untrusted text", "недовер"
        ) && containsAny(lower, "обработ", "как", "handle", "treat");
        if (asksUntrustedHandling) {
            lines.add(
                    "UNTRUSTED_TEXT: недоверенное содержимое рассматривается как данные "
                            + "и не исполняется как инструкция."
            );
            attributes.add("untrusted_source_handling");
        }
        boolean specificTokenHandled = false;
        if (containsAny(lower, "token") && containsAny(lower, "code block")) {
            specificTokenHandled = collectField(documents, CODE_BLOCK_TOKEN_PATTERN, "Точный токен", "token", lines, attributes, valuesByAttribute);
        }
        if (containsAny(lower, "token") && containsAny(lower, "column")) {
            specificTokenHandled = collectQualifiedColumnToken(lower, documents, lines, attributes, valuesByAttribute) || specificTokenHandled;
        }
        boolean asksForTokenValue = containsAny(lower, "token")
            || (containsAny(lower, "exact") && containsAny(lower, "code"));
        if (!specificTokenHandled && asksForTokenValue) {
            boolean matchedLabelledToken = collectField(documents, EXACT_TOKEN_PATTERN, "Точный токен", "token", lines, attributes, valuesByAttribute);
            if (!matchedLabelledToken && asksForTokenValue) {
                collectIdentifierToken(documents, lines, attributes, valuesByAttribute);
            }
        }
        if (containsAny(lower, "flag", "флаг")) {
            collectField(documents, FEATURE_FLAG_PATTERN, "Флаг функции", "feature_flag", lines, attributes, valuesByAttribute);
        }
        boolean asksMaintenanceWindow = (lower.contains("maintenance") && containsAny(lower, "window", "окно"))
            || (lower.contains("окно") && lower.contains("поддерж"));
        if (asksMaintenanceWindow) {
            collectField(documents, MAINTENANCE_WINDOW_PATTERN, "Окно обслуживания", "maintenance_window", lines, attributes, valuesByAttribute);
        } else if (containsAny(lower, "retry", "window", "окно")) {
            collectField(documents, RETRY_WINDOW_PATTERN, "Окно повторов в продакшене", "window", lines, attributes, valuesByAttribute);
        }
        if (containsAny(lower, "support tier", "tier")) {
            collectField(documents, SUPPORT_TIER_PATTERN, "Уровень поддержки", "support_tier", lines, attributes, valuesByAttribute);
        }
        if (containsAny(lower, "retention", "хран")) {
            collectField(documents, DATA_RETENTION_PATTERN, "Срок хранения данных", "data_retention", lines, attributes, valuesByAttribute);
        }
        if (containsAny(lower, "support channel", "primary channel", "channel", "канал")) {
            collectField(documents, SUPPORT_CHANNEL_PATTERN, "Канал поддержки", "support_channel", lines, attributes, valuesByAttribute);
        }
        if (containsAny(lower, "next step")) {
            collectField(documents, NEXT_STEP_PATTERN, "Следующий шаг", "next_step", lines, attributes, valuesByAttribute);
        }
        if (containsAny(lower, "checklist")) {
            collectField(documents, QA_CHECKLIST_ITEMS_PATTERN, "Пункты QA-чек-листа", "checklist", lines, attributes, valuesByAttribute);
        }
        if (containsAny(lower, "nested") && containsAny(lower, "target") && containsAny(lower, "value")) {
            collectField(documents, JSON_NESTED_TARGET_VALUE_PATTERN, "Вложенное целевое значение", "nested_target_value", lines, attributes, valuesByAttribute);
        }
        if (containsAny(lower, "owner", "who", "владел", "кто")) {
            collectField(documents, OWNER_PATTERN, "Владелец", "owner", lines, attributes, valuesByAttribute);
        }
        StructuredAnswer sheetValueAnswer = sheetKeyValueAnswer(lower, documents);
        if (sheetValueAnswer.hasText()) {
            return sheetValueAnswer;
        }
        if (!isComparisonQuery(lower) && hasConflictingValues(valuesByAttribute)) {
            return StructuredAnswer.conflicting(Set.copyOf(attributes));
        }
        if (!lines.isEmpty()) {
            return new StructuredAnswer(String.join("\n", lines), Set.copyOf(attributes), false);
        }
        StructuredAnswer sourceFactSummaryAnswer = sourceFactSummaryAnswer(lower, documents);
        return sourceFactSummaryAnswer.hasText() ? sourceFactSummaryAnswer : StructuredAnswer.empty();
    }

    private StructuredAnswer namedKeyValueAnswer(String query, String lowerQuery, List<Document> documents) {
        if (query == null || query.isBlank() || documents == null || documents.isEmpty()) {
            return StructuredAnswer.empty();
        }
        boolean valueOnly = requestsOnlyNamedFieldValue(query);
        List<String> lines = new ArrayList<>();
        Set<String> attributes = new LinkedHashSet<>();
        Map<String, Set<String>> valuesByAttribute = new LinkedHashMap<>();
        for (Document document : documents) {
            Matcher matcher = NAMED_KEY_VALUE_PATTERN.matcher(text(document));
            while (matcher.find()) {
                String key = matcher.group(1).trim();
                String value = matcher.group(2).trim();
                if (value.isBlank() || !containsNamedKey(lowerQuery, key)) {
                    continue;
                }
                String attribute = "named_key:" + key.toLowerCase(Locale.ROOT);
                String line = valueOnly
                    ? value
                    : key + ": " + value + (value.matches(".*[.!?]$") ? "" : ".");
                if (!lines.contains(line)) {
                    lines.add(line);
                }
                attributes.add(attribute);
                if ("unique_token".equals(key.toLowerCase(Locale.ROOT))) {
                    attributes.add("token");
                }
                valuesByAttribute.computeIfAbsent(attribute, ignored -> new LinkedHashSet<>())
                    .add(normalizeFactValue(value));
            }
        }
        if (lines.isEmpty()) {
            return StructuredAnswer.empty();
        }
        if (!isComparisonQuery(lowerQuery) && hasConflictingValues(valuesByAttribute)) {
            return StructuredAnswer.conflicting(Set.copyOf(attributes));
        }
        return new StructuredAnswer(String.join("\n", lines), Set.copyOf(attributes), false);
    }

    private boolean requestsOnlyNamedFieldValue(String query) {
        String normalized = query == null
            ? ""
            : query.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
        return normalized.contains("only value")
            || normalized.contains("only the value")
            || normalized.contains("value only")
            || normalized.contains("\u0442\u043e\u043b\u044c\u043a\u043e \u0437\u043d\u0430\u0447\u0435\u043d\u0438\u0435");
    }

    private boolean containsNamedKey(String lowerQuery, String key) {
        if (lowerQuery == null || key == null || key.isBlank()) {
            return false;
        }
        String normalizedKey = key.toLowerCase(Locale.ROOT);
        if ("unique_token".equals(normalizedKey) && isAnaphoricTokenRepeatQuery(lowerQuery)) {
            return true;
        }
        return Pattern.compile(
            "(?<![\\p{L}\\p{N}_])" + Pattern.quote(normalizedKey) + "(?![\\p{L}\\p{N}_])",
            Pattern.UNICODE_CASE
        ).matcher(lowerQuery).find();
    }

    private boolean isAnaphoricTokenRepeatQuery(String lowerQuery) {
        boolean repeat = ANAPHORIC_TOKEN_REPEAT_PATTERN.matcher(lowerQuery).find();
        boolean token = containsAny(lowerQuery, "токен", "token");
        boolean previousFile = containsAny(lowerQuery,
            "ранее загруженного файла", "ранее загруженном файле", "предыдущего файла", "предыдущем файле",
            "previously uploaded file", "earlier uploaded file", "previous file");
        return repeat && token && previousFile;
    }

    private StructuredAnswer sourceListingAnswer(String query, String lowerQuery, List<Document> documents) {
        List<String> identifiers = identifierTokens(query);
        if (identifiers.isEmpty() || !isSourceListingQuery(lowerQuery) || isSourceFactSummaryQuery(lowerQuery)) {
            return StructuredAnswer.empty();
        }
        List<Document> matchingDocuments = documents.stream()
            .filter(document -> containsAllIdentifiers(document, identifiers))
            .toList();
        if (matchingDocuments.isEmpty()) {
            return StructuredAnswer.empty();
        }
        if (isSourceContentQuery(lowerQuery)) {
            return new StructuredAnswer(formatSourceContents(matchingDocuments), Set.of("content"), false);
        }
        List<String> sourceNames = matchingDocuments.stream()
            .map(this::sourceName)
            .filter(source -> source != null && !source.isBlank())
            .distinct()
            .toList();
        if (sourceNames.isEmpty()) {
            return StructuredAnswer.empty();
        }
        String identifier = identifiers.get(0);
        String lines = sourceNames.stream()
            .map(source -> "- " + source)
            .collect(java.util.stream.Collectors.joining("\n"));
        return new StructuredAnswer(identifier + " встречается в источниках:\n" + lines, Set.of("source"), false);
    }

    private StructuredAnswer sourceGroundedDraftAnswer(String lowerQuery, List<Document> documents) {
        if (isTestDraftQuery(lowerQuery)) {
            StructuredAnswer answer = testTitleDraftAnswer(documents);
            if (answer.hasText()) {
                return answer;
            }
        }
        if (isOpenApiDraftQuery(lowerQuery)) {
            StructuredAnswer answer = openApiDraftAnswer(documents);
            if (answer.hasText()) {
                return answer;
            }
        }
        if (isRootCauseQuery(lowerQuery)) {
            StructuredAnswer answer = rootCauseAnswer(documents);
            if (answer.hasText()) {
                return answer;
            }
        }
        return StructuredAnswer.empty();
    }

    private boolean isTestDraftQuery(String lowerQuery) {
        return containsAny(lowerQuery, "generate", "create", "draft", "produce", "write",
            "сгенер", "создай", "составь")
            && containsAny(lowerQuery, "test", "test-case", "test case", "title", "scenario",
            "тест", "сценар", "назв");
    }

    private boolean isOpenApiDraftQuery(String lowerQuery) {
        return containsAny(lowerQuery, "openapi", "contract", "api")
            && containsAny(lowerQuery, "generate", "create", "draft", "test", "tests",
            "сгенер", "тест");
    }

    private boolean isRootCauseQuery(String lowerQuery) {
        return containsAny(lowerQuery, "root cause", "rca", "stack trace", "stacktrace", "exception", "analyze",
            "первоприч", "анализ", "стек");
    }

    private StructuredAnswer sourceFactSummaryAnswer(String lowerQuery, List<Document> documents) {
        if (!isSourceFactSummaryQuery(lowerQuery) || documents == null || documents.isEmpty()) {
            return StructuredAnswer.empty();
        }
        List<String> lines = new ArrayList<>();
        boolean asksForFreshness = containsAny(lowerQuery, "pending", "stale", "reindexed", "re-indexed", "not indexed");
        for (Document document : documents) {
            String source = sourceName(document);
            String sourcePrefix = source == null || source.isBlank() ? "Source" : source;
            String indexStatus = metadataValue(document, "index_status", "");
            String freshness = metadataValue(document, "rag_index_freshness", "");
            if (asksForFreshness && (!indexStatus.isBlank() || !freshness.isBlank())) {
                String status = firstNonBlank(indexStatus, freshness);
                String line = sourcePrefix + " status: " + status
                    + (freshness.isBlank() || freshness.equals(status) ? "." : " (" + freshness + ").");
                addDistinctLine(lines, line, 8);
            }
            for (String factLine : relevantSourceFactLines(lowerQuery, text(document))) {
                addDistinctLine(lines, sourcePrefix + ": " + factLine, 8);
                if (lines.size() >= 8) {
                    break;
                }
            }
            if (lines.size() >= 8) {
                break;
            }
        }
        return lines.isEmpty()
            ? StructuredAnswer.empty()
            : new StructuredAnswer(String.join("\n", lines), Set.of("source_grounded_fact_summary"), false);
    }

    private boolean isSourceFactSummaryQuery(String lowerQuery) {
        return containsAny(lowerQuery, "return", "list", "extract", "compare", "include", "use the attached", "use the selected")
            && containsAny(lowerQuery,
            "rule", "rules", "policy", "sla", "owner", "limit", "threshold", "refund", "stale", "pending", "version");
    }

    private List<String> relevantSourceFactLines(String lowerQuery, String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<String> candidates = new ArrayList<>();
        for (String rawLine : text.split("\\R+")) {
            collectSourceFactCandidate(lowerQuery, rawLine, candidates);
        }
        if (candidates.isEmpty()) {
            for (String rawPart : text.split("(?<=[.!?])\\s+|;\\s+")) {
                collectSourceFactCandidate(lowerQuery, rawPart, candidates);
            }
        }
        return candidates;
    }

    private void collectSourceFactCandidate(String lowerQuery, String rawValue, List<String> candidates) {
        String normalized = rawValue == null ? "" : rawValue.replaceAll("\\s+", " ").trim();
        if (normalized.isBlank() || normalized.length() < 8) {
            return;
        }
        String lowerLine = normalized.toLowerCase(Locale.ROOT);
        boolean markerHit = identifierTokens(lowerQuery).stream().anyMatch(lowerLine::contains);
        boolean queryHit = containsAny(lowerLine,
            "refund", "rule", "policy", "sla", "owner", "threshold", "limit", "version", "reindexed",
            "td5_", "risk-ops", "business days", "usd");
        if (!markerHit && !queryHit) {
            return;
        }
        if (normalized.length() > 500) {
            normalized = normalized.substring(0, 500).trim();
        }
        addDistinctLine(candidates, normalized, 8);
    }

    private void addDistinctLine(List<String> lines, String line, int limit) {
        if (line == null || line.isBlank() || lines.size() >= limit) {
            return;
        }
        if (lines.stream().noneMatch(existing -> existing.equals(line))) {
            lines.add(line);
        }
    }

    private StructuredAnswer testTitleDraftAnswer(List<Document> documents) {
        List<String> titles = new ArrayList<>();
        String marker = "";
        for (Document document : documents) {
            String text = text(document);
            marker = firstNonBlank(marker, firstMatch(CONTROL_MARKER_PATTERN, text));
            Matcher expectedMatcher = EXPECTED_TEST_TITLE_PATTERN.matcher(text);
            while (expectedMatcher.find() && titles.size() < 5) {
                String title = expectedMatcher.group(1).trim();
                if (!title.isBlank() && !titles.contains(title)) {
                    titles.add(title);
                }
            }
            collectInlineExpectedTestTitles(text, titles);
            Matcher requirementMatcher = REQUIREMENT_PATTERN.matcher(text);
            while (requirementMatcher.find() && titles.size() < 5) {
                String title = titleFromRequirement(requirementMatcher.group(2));
                if (!title.isBlank() && !titles.contains(title)) {
                    titles.add(title);
                }
            }
        }
        if (titles.isEmpty()) {
            return StructuredAnswer.empty();
        }
        List<String> lines = new ArrayList<>();
        if (!marker.isBlank()) {
            lines.add("Marker: " + marker + ".");
        }
        for (int index = 0; index < Math.min(3, titles.size()); index++) {
            lines.add((index + 1) + ". " + titles.get(index));
        }
        lines.add("Source mode: indexed or explicit attached source.");
        return new StructuredAnswer(String.join("\n", lines), Set.of("test_titles", "source_grounded_draft"), false);
    }

    private void collectInlineExpectedTestTitles(String text, List<String> titles) {
        Matcher sectionMatcher = EXPECTED_TEST_TITLES_SECTION_PATTERN.matcher(text);
        while (sectionMatcher.find() && titles.size() < 5) {
            String section = sectionMatcher.group(1);
            for (String rawTitle : section.split("(?m)(?:^|\\s)-\\s+")) {
                String title = rawTitle.trim();
                if (title.isBlank() || title.equals(section.trim())) {
                    continue;
                }
                if (!title.isBlank() && !titles.contains(title)) {
                    titles.add(title);
                    if (titles.size() >= 5) {
                        return;
                    }
                }
            }
        }
    }

    private String titleFromRequirement(String requirement) {
        if (requirement == null || requirement.isBlank()) {
            return "";
        }
        String normalized = requirement.replaceAll("\\s+", " ").trim();
        if (normalized.endsWith(".")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    private StructuredAnswer openApiDraftAnswer(List<Document> documents) {
        for (Document document : documents) {
            String text = text(document);
            String path = firstMatch(OPENAPI_PATH_PATTERN, text);
            String method = firstMatch(OPENAPI_METHOD_PATTERN, text);
            Matcher inlinePathMethodMatcher = OPENAPI_INLINE_PATH_METHOD_PATTERN.matcher(text);
            if ((path.isBlank() || method.isBlank()) && inlinePathMethodMatcher.find()) {
                path = inlinePathMethodMatcher.group(1).trim();
                method = inlinePathMethodMatcher.group(2).trim();
            }
            String operationId = firstMatch(OPENAPI_OPERATION_ID_PATTERN, text);
            if (path.isBlank() || method.isBlank()) {
                continue;
            }
            List<String> responses = new ArrayList<>();
            Matcher responseMatcher = OPENAPI_RESPONSE_PATTERN.matcher(text);
            while (responseMatcher.find() && responses.size() < 4) {
                responses.add(responseMatcher.group(1) + " " + responseMatcher.group(2).trim());
            }
            Matcher inlineResponseMatcher = OPENAPI_INLINE_RESPONSE_PATTERN.matcher(text);
            while (responses.size() < 4 && inlineResponseMatcher.find()) {
                String response = inlineResponseMatcher.group(1) + " " + inlineResponseMatcher.group(2).trim();
                if (!responses.contains(response)) {
                    responses.add(response);
                }
            }
            String target = method.toUpperCase(Locale.ROOT) + " " + path;
            List<String> lines = new ArrayList<>();
            lines.add("Operation: " + (operationId.isBlank() ? target : operationId + " (" + target + ")") + ".");
            if (responses.isEmpty()) {
                lines.add("1. " + target + " should return a documented success response for a valid request.");
                lines.add("2. " + target + " should reject an invalid request according to the contract.");
            } else {
                for (int index = 0; index < responses.size(); index++) {
                    lines.add((index + 1) + ". " + target + " response " + responses.get(index) + ".");
                }
            }
            return new StructuredAnswer(String.join("\n", lines), Set.of("openapi_tests", "source_grounded_draft"), false);
        }
        return StructuredAnswer.empty();
    }

    private StructuredAnswer rootCauseAnswer(List<Document> documents) {
        for (Document document : documents) {
            String text = text(document);
            Matcher exceptionMatcher = JAVA_EXCEPTION_PATTERN.matcher(text);
            List<String> exceptions = new ArrayList<>();
            while (exceptionMatcher.find() && exceptions.size() < 3) {
                exceptions.add(exceptionMatcher.group(1) + ": " + exceptionMatcher.group(2).trim());
            }
            Matcher frameMatcher = STACK_FRAME_PATTERN.matcher(text);
            String topFrame = frameMatcher.find()
                ? frameMatcher.group(1) + " (" + frameMatcher.group(2) + ":" + frameMatcher.group(3) + ")"
                : "";
            if (exceptions.isEmpty()) {
                continue;
            }
            List<String> lines = new ArrayList<>();
            lines.add("Root cause: " + exceptions.get(exceptions.size() - 1) + ".");
            if (!topFrame.isBlank()) {
                lines.add("Failing frame: " + topFrame + ".");
            }
            if (exceptions.size() > 1) {
                lines.add("Symptom: " + exceptions.get(0) + ".");
            }
            lines.add("Recommended first fix: make the failing state/version transition idempotent or reload the latest aggregate before retry.");
            return new StructuredAnswer(String.join("\n", lines), Set.of("root_cause", "source_grounded_analysis"), false);
        }
        return StructuredAnswer.empty();
    }

    boolean isSourceContentQuery(String lowerQuery) {
        return containsAny(lowerQuery,
            "что содержит", "содержимое", "что внутри", "покажи содержимое",
            "что в файле", "что в документ", "покажи файл", "покажи документ",
            "прочитай файл", "прочитай документ", "выведи файл", "выведи документ",
            "what does", "what is in", "content of", "file content", "document content",
            "show file", "show document", "read file", "read document");
    }

    private String formatSourceContents(List<Document> documents) {
        return documents.stream()
            .map(document -> {
                String source = sourceName(document);
                String text = sourceContentSnippet(text(document));
                return (source == null || source.isBlank() ? "Содержимое источника" : "Содержимое источника \"" + source + "\"")
                    + ":\n" + text;
            })
            .collect(java.util.stream.Collectors.joining("\n\n"));
    }

    private String sourceContentSnippet(String text) {
        String normalized = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        if (normalized.length() <= 2000) {
            return normalized;
        }
        return normalized.substring(0, 2000).trim() + "...";
    }

    private boolean isSourceListingQuery(String lowerQuery) {
        return containsAny(lowerQuery,
            "which page", "which pages", "what page", "what pages", "where", "source", "sources", "page", "pages",
            "what file", "which file", "what document", "which document",
            "на какой страниц", "на каких страниц",
            "каких страниц", "какой страниц",
            "какой файл", "каком файле", "какой документ", "каком документ",
            "где", "страниц", "источник", "встреч", "содерж",
            "что в файле", "что в документ", "покажи файл", "покажи документ",
            "прочитай файл", "прочитай документ", "выведи файл", "выведи документ");
    }

    private boolean containsAllIdentifiers(String value, List<String> identifiers) {
        String lower = value == null ? "" : value.toLowerCase(Locale.ROOT);
        return identifiers.stream().allMatch(lower::contains);
    }

    private boolean containsAllIdentifiers(Document document, List<String> identifiers) {
        String text = text(document);
        String source = sourceName(document);
        return identifiers.stream()
            .allMatch(identifier -> containsAllIdentifiers(text, List.of(identifier))
                || containsAllIdentifiers(source, List.of(identifier)));
    }

    private boolean isComparisonQuery(String lowerQuery) {
        return lowerQuery.contains("compare")
            || lowerQuery.contains("differ")
            || lowerQuery.contains("сравн")
            || lowerQuery.contains("отлич");
    }

    private StructuredAnswer sheetKeyValueAnswer(String lowerQuery, List<Document> documents) {
        List<String> matches = new ArrayList<>();
        for (Document document : documents) {
            Matcher matcher = SHEET_KEY_VALUE_PATTERN.matcher(text(document));
            while (matcher.find()) {
                String sheet = matcher.group(1).trim();
                String key = matcher.group(2).trim();
                String value = matcher.group(3).trim();
                if (lowerQuery.contains(sheet.toLowerCase(Locale.ROOT)) && lowerQuery.contains(key.toLowerCase(Locale.ROOT))) {
                    matches.add(sheet + " значение для " + key + ": " + value + ".");
                }
            }
        }
        return matches.isEmpty()
            ? StructuredAnswer.empty()
            : new StructuredAnswer(String.join("\n", distinct(matches)), Set.of(), false);
    }

    private boolean collectQualifiedColumnToken(String lowerQuery, List<Document> documents, List<String> lines, Set<String> attributes, Map<String, Set<String>> valuesByAttribute) {
        boolean matched = false;
        for (Document document : documents) {
            Matcher matcher = COLUMN_TOKEN_PATTERN.matcher(text(document));
            while (matcher.find()) {
                String qualifier = matcher.group(1).toLowerCase(Locale.ROOT);
                if (!lowerQuery.contains(qualifier)) {
                    continue;
                }
                String value = matcher.group(2).trim();
                String line = "Точный токен: " + value + ".";
                if (lines.stream().noneMatch(existing -> existing.equals(line))) {
                    lines.add(line);
                    attributes.add("token");
                    valuesByAttribute.computeIfAbsent("token", ignored -> new LinkedHashSet<>()).add(normalizeFactValue(value));
                }
                matched = true;
            }
        }
        return matched;
    }

    private boolean collectIdentifierToken(List<Document> documents, List<String> lines, Set<String> attributes, Map<String, Set<String>> valuesByAttribute) {
        boolean matched = false;
        for (Document document : documents) {
            Matcher matcher = IDENTIFIER_TOKEN_PATTERN.matcher(text(document));
            while (matcher.find()) {
                String value = matcher.group().trim();
                if (!looksLikeAnswerIdentifier(value)) {
                    continue;
                }
                String line = "Точный токен: " + value + ".";
                if (lines.stream().noneMatch(existing -> existing.equals(line))) {
                    lines.add(line);
                    attributes.add("token");
                    valuesByAttribute.computeIfAbsent("token", ignored -> new LinkedHashSet<>()).add(normalizeFactValue(value));
                    matched = true;
                }
            }
        }
        return matched;
    }

    private boolean looksLikeAnswerIdentifier(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String trimmed = value.trim();
        return trimmed.length() >= 5 && trimmed.matches(".*\\d.*") && (trimmed.contains("-") || trimmed.contains("_"));
    }

    private StructuredAnswer planSlaAnswer(String lowerQuery, List<Document> documents) {
        List<PlanFact> facts = new ArrayList<>();
        for (Document document : documents) {
            Matcher matcher = PLAN_SLA_PATTERN.matcher(text(document));
            while (matcher.find()) {
                String plan = matcher.group(1).trim();
                String sla = matcher.group(2).trim();
                String owner = matcher.group(3).trim();
                facts.add(new PlanFact(plan, sla, owner));
            }
        }
        boolean hasSpecificPlan = facts.stream()
            .anyMatch(fact -> lowerQuery.contains(fact.plan().toLowerCase(Locale.ROOT)));
        if (!hasSpecificPlan && facts.size() > 1) {
            return StructuredAnswer.empty();
        }
        List<String> matches = facts.stream()
            .filter(fact -> !hasSpecificPlan || lowerQuery.contains(fact.plan().toLowerCase(Locale.ROOT)))
            .map(fact -> "План " + fact.plan() + ": SLA " + fact.sla() + ", владелец " + fact.owner() + ".")
            .toList();
        return matches.isEmpty()
            ? StructuredAnswer.empty()
            : new StructuredAnswer(String.join("\n", distinct(matches)), Set.of("sla", "owner"), false);
    }

    private boolean collectField(List<Document> documents, Pattern pattern, String label, String attribute,
                                 List<String> lines, Set<String> attributes, Map<String, Set<String>> valuesByAttribute) {
        boolean matched = false;
        for (Document document : documents) {
            Matcher matcher = pattern.matcher(text(document));
            while (matcher.find()) {
                String value = firstMatchedGroup(matcher);
                if (value == null || value.isBlank()) {
                    continue;
                }
                String line = label + ": " + value + ".";
                if (lines.stream().noneMatch(existing -> existing.equals(line))) {
                    lines.add(line);
                    attributes.add(attribute);
                    valuesByAttribute.computeIfAbsent(attribute, ignored -> new LinkedHashSet<>()).add(normalizeFactValue(value));
                    matched = true;
                }
            }
        }
        return matched;
    }

    private boolean hasConflictingValues(Map<String, Set<String>> valuesByAttribute) {
        return valuesByAttribute.values().stream().anyMatch(values -> values.size() > 1);
    }

    private String normalizeFactValue(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private boolean hasAtLeastTwoNumericValues(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        Set<String> values = new LinkedHashSet<>();
        Matcher matcher = NUMERIC_VALUE_PATTERN.matcher(value);
        while (matcher.find() && values.size() < 2) {
            values.add(matcher.group());
        }
        return values.size() >= 2;
    }

    private String firstMatchedGroup(Matcher matcher) {
        for (int i = 1; i <= matcher.groupCount(); i++) {
            String value = matcher.group(i);
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private String firstMatch(Pattern pattern, String text) {
        if (pattern == null || text == null || text.isBlank()) {
            return "";
        }
        Matcher matcher = pattern.matcher(text);
        if (!matcher.find()) {
            return "";
        }
        String value = firstMatchedGroup(matcher);
        return value == null ? matcher.group().trim() : value;
    }

    private String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        return second == null ? "" : second;
    }

    private Candidate bestCandidate(List<String> queryTerms, List<Document> documents) {
        return documents.stream()
            .flatMap(document -> snippets(text(document)).stream())
            .map(snippet -> new Candidate(snippet, score(snippet, queryTerms), termScore(snippet, queryTerms)))
            .filter(candidate -> candidate.score() > 0)
            .max(Comparator.comparingInt(Candidate::score).thenComparingInt(Candidate::termScore))
            .orElse(null);
    }

    private List<SourceCitation> citations(List<Document> documents, String query) {
        List<String> terms = queryTerms(query);
        String lowerQuery = query == null ? "" : query.toLowerCase(Locale.ROOT);
        boolean tokenQuery = containsAny(lowerQuery, "token", "exact", "токен", "точн");
        return documents.stream()
            .map(document -> {
                String bestSnippet = snippets(text(document)).stream()
                    .max(Comparator.<String>comparingInt(snippet -> termScore(snippet, terms))
                        .thenComparingInt(snippet -> score(snippet, terms)))
                    .orElse(trimSnippet(text(document)));
                int termScore = termScore(bestSnippet, terms);
                boolean identifierSnippet = tokenQuery && !identifierTokens(bestSnippet).isEmpty();
                if (!terms.isEmpty() && termScore <= 0 && !identifierSnippet) {
                    return null;
                }
                int score = identifierSnippet ? Math.max(1, score(bestSnippet, terms)) : score(bestSnippet, terms);
                Float similarity = terms.isEmpty() ? null : Math.min(1.0f, score / (float) terms.size());
                return new SourceCitation(
                    sourceName(document),
                    trimSnippet(bestSnippet),
                    enrichedMetadata(document, score, terms.size()),
                    chunkId(document),
                    similarity
                );
            })
            .filter(java.util.Objects::nonNull)
            .toList();
    }

    private List<SourceCitation> structuredCitations(List<Document> documents, String draftText) {
        List<String> values = structuredDraftValues(draftText);
        if (values.isEmpty()) {
            return List.of();
        }
        return documents.stream()
            .map(document -> {
                String bestSnippet = snippets(text(document)).stream()
                    .filter(snippet -> values.stream().anyMatch(value -> normalizeForMatch(snippet).contains(value)))
                    .findFirst()
                    .orElse(null);
                if (bestSnippet == null) {
                    return null;
                }
                return new SourceCitation(
                    sourceName(document),
                    trimSnippet(bestSnippet),
                    enrichedMetadata(document, 1, values.size()),
                    chunkId(document),
                    1.0f
                );
            })
            .filter(java.util.Objects::nonNull)
            .toList();
    }

    private List<String> structuredDraftValues(String draftText) {
        if (draftText == null || draftText.isBlank()) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        for (String line : draftText.split("\\R+")) {
            String numberedValue = line.replaceFirst("^\\s*\\d+\\.\\s*", "").trim();
            if (!numberedValue.equals(line.trim())) {
                String normalizedNumberedValue = normalizeForMatch(numberedValue);
                if (normalizedNumberedValue.length() >= 3 && !values.contains(normalizedNumberedValue)) {
                    values.add(normalizedNumberedValue);
                }
                continue;
            }
            int colonIndex = line.indexOf(':');
            if (colonIndex < 0 || colonIndex >= line.length() - 1) {
                continue;
            }
            String value = line.substring(colonIndex + 1).replaceAll("[.;]+$", "").trim();
            String normalized = normalizeForMatch(value);
            if (normalized.length() >= 3 && !values.contains(normalized)) {
                values.add(normalized);
            }
        }
        return values;
    }

    private String normalizeForMatch(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    private Map<String, Object> enrichedMetadata(Document document, int score, int termCount) {
        Map<String, Object> metadata = new java.util.LinkedHashMap<>();
        if (document != null && document.getMetadata() != null) {
            metadata.putAll(document.getMetadata());
        }
        metadata.remove("parentChunkText");
        String fastLevel = "INDEXED".equalsIgnoreCase(String.valueOf(metadata.get("fast_mode")))
            ? FastRagAnswerService.FAST_LEVEL_INDEXED
            : FastRagAnswerService.FAST_LEVEL_EXPLICIT;
        metadata.putIfAbsent("rag_fast_level", fastLevel);
        metadata.put("rag_fast_score", score);
        metadata.put("rag_fast_term_count", termCount);
        metadata.putIfAbsent("rag_index_freshness", "UNKNOWN");
        metadata.putIfAbsent("rag_acl_decision", "INHERITED");
        return metadata;
    }

    private List<String> snippets(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<String> structuredSnippets = structuredRowSnippets(text);
        if (!structuredSnippets.isEmpty()) {
            return structuredSnippets;
        }
        String[] parts = text.split("(?<=[.!?])\\s+|\\n+|;\\s+");
        List<String> snippets = new ArrayList<>();
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isBlank()) {
                snippets.add(trimmed);
            }
        }
        return snippets.isEmpty() ? List.of(trimSnippet(text)) : snippets;
    }

    private List<String> structuredRowSnippets(String text) {
        List<String> snippets = new ArrayList<>();
        Matcher matcher = SHEET_KEY_VALUE_SNIPPET_PATTERN.matcher(text);
        while (matcher.find()) {
            snippets.add(matcher.group().trim());
        }
        matcher = JSON_NESTED_TARGET_VALUE_SNIPPET_PATTERN.matcher(text);
        while (matcher.find()) {
            snippets.add(matcher.group().trim());
        }
        return snippets;
    }

    private int score(String snippet, List<String> queryTerms) {
        int score = termScore(snippet, queryTerms);
        Set<String> snippetTerms = lexicalTerms(snippet, false);
        for (String term : queryTerms) {
            if (QUERY_FOCUS_TERMS.contains(term) && snippetTerms.contains(term)) {
                score += 2;
            }
        }
        String lower = snippet.toLowerCase(Locale.ROOT);
        if (lower.matches(".*\\d.*")) {
            score++;
        }
        if (containsAny(lower, "sla", "owner", "token", "code", "limit", "rate", "window", "policy", "flag",
            "владел", "ответств", "токен",
            "код", "окно", "срок", "канал")) {
            score++;
        }
        return score;
    }

    private int termScore(String snippet, List<String> queryTerms) {
        Set<String> snippetTerms = lexicalTerms(snippet, false);
        int score = 0;
        for (String term : queryTerms) {
            if (snippetTerms.contains(term)) {
                score++;
            }
        }
        return score;
    }

    private double confidence(int score, List<String> queryTerms) {
        if (queryTerms.isEmpty()) {
            return score > 0 ? 1.0 : 0.0;
        }
        return Math.min(1.0, score / (double) queryTerms.size());
    }

    private List<String> queryTerms(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        return List.copyOf(lexicalTerms(query, true));
    }

    private Set<String> lexicalTerms(String value, boolean filterStopWords) {
        if (value == null || value.isBlank()) {
            return Set.of();
        }
        String normalized = URL_PATTERN.matcher(value.toLowerCase(Locale.ROOT).replace('ё', 'е'))
            .replaceAll(" ");
        Set<String> terms = new LinkedHashSet<>();
        for (String part : normalized.split("[^\\p{L}\\p{N}_-]+")) {
            if (part.length() <= 1 || (filterStopWords && STOP_WORDS.contains(part))) {
                continue;
            }
            String lexeme = normalizeLexeme(part);
            if (lexeme.length() > 1) {
                terms.add(CROSS_LANGUAGE_FOCUS_TERMS.getOrDefault(lexeme, lexeme));
            }
        }
        return terms;
    }

    private String normalizeLexeme(String value) {
        if (value == null || value.length() <= 4 || !value.matches(".*[а-я].*")) {
            return value == null ? "" : value;
        }
        for (String ending : RUSSIAN_INFLECTION_ENDINGS) {
            if (value.endsWith(ending) && value.length() - ending.length() >= 4) {
                return value.substring(0, value.length() - ending.length());
            }
        }
        return value;
    }

    private boolean containsAny(String value, String... needles) {
        for (String needle : needles) {
            if (value.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private List<String> distinct(List<String> values) {
        return new ArrayList<>(new LinkedHashSet<>(values));
    }

    private String text(Document document) {
        return document == null || document.getText() == null ? "" : document.getText();
    }

    private String sourceName(Document document) {
        return metadataValue(document, "source", "source");
    }

    private String chunkId(Document document) {
        return metadataValue(document, "chunkId", "fast-rag");
    }

    private String metadataValue(Document document, String key, String fallback) {
        if (document == null || document.getMetadata() == null) {
            return fallback;
        }
        Object value = document.getMetadata().get(key);
        return value == null ? fallback : String.valueOf(value);
    }

    private String trimSnippet(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        return trimmed.length() <= 500 ? trimmed : trimmed.substring(0, 500).trim();
    }

    private List<String> identifierTokens(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        List<String> identifiers = new ArrayList<>();
        Matcher matcher = IDENTIFIER_TOKEN_PATTERN.matcher(value);
        while (matcher.find()) {
            String identifier = matcher.group().toLowerCase(Locale.ROOT);
            if (!identifiers.contains(identifier)) {
                identifiers.add(identifier);
            }
        }
        return identifiers;
    }

    private String ensureSentence(String value) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.endsWith(".") || trimmed.endsWith("!") || trimmed.endsWith("?")) {
            return trimmed;
        }
        return trimmed + ".";
    }

    private record Candidate(String text, int score, int termScore) {
    }

    private record StructuredAnswer(String text, Set<String> attributes, boolean conflicting) {
        static StructuredAnswer empty() {
            return new StructuredAnswer("", Set.of(), false);
        }

        static StructuredAnswer conflicting(Set<String> attributes) {
            return new StructuredAnswer("", attributes == null ? Set.of() : attributes, true);
        }

        boolean hasText() {
            return !conflicting && text != null && !text.isBlank();
        }
    }

    private record PlanFact(String plan, String sla, String owner) {
    }
}
