package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.assistant.contract.AssistantConversationPort;
import com.svedentsov.qa.assistant.contract.AssistantEvidenceCitation;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.conversation.AcceptedUserTurn;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import com.svedentsov.qa.rag.fast.FastRagFileInventoryIntent;
import org.springframework.stereotype.Service;
import reactor.adapter.JdkFlowAdapter;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.regex.Pattern;

/** Answers explicit questions about the source lineage of the previous assistant response. */
@Service
public class RagProvenanceFollowUpService {

    static final String PROMPT_MARKER = "PROVENANCE_FOLLOW_UP";
    static final String MODEL_NAME = "evidence-ledger-provenance";
    static final String INVENTORY_MODEL_NAME = "file-inventory-follow-up";
    private static final Pattern CYRILLIC = Pattern.compile(".*[А-Яа-яЁё].*");

    private final ChatMessageRepository messages;
    private final AssistantConversationPort conversation;

    public RagProvenanceFollowUpService(
            ChatMessageRepository messages,
            AssistantConversationPort conversation
    ) {
        this.messages = Objects.requireNonNull(messages, "messages");
        this.conversation = Objects.requireNonNull(conversation, "conversation");
    }

    public Mono<RagAnswer> answer(AcceptedUserTurn acceptedTurn) {
        AcceptedUserTurn accepted = Objects.requireNonNull(acceptedTurn, "acceptedTurn");
        String query = accepted.userContent();
        boolean provenanceQuestion = isProvenanceQuestion(query);
        OptionalInt inventoryLimit = FastRagFileInventoryIntent.requestedLimit(query);
        if (!provenanceQuestion && inventoryLimit.isEmpty()) {
            return Mono.empty();
        }
        return messages.findLatestBySessionId(accepted.sessionId(), 24)
                .filter(message -> message.getRole() == MessageRole.ASSISTANT)
                .filter(message -> Objects.equals(message.getBranchId(), accepted.branchId()))
                .next()
                .flatMap(previous -> canonicalCitations(previous)
                        .flatMap(citations -> {
                            if (inventoryLimit.isPresent()) {
                                return isFileInventory(citations)
                                        ? Mono.just(toInventoryAnswer(query, citations, inventoryLimit.getAsInt()))
                                        : Mono.empty();
                            }
                            return Mono.just(toAnswer(query, citations));
                        }));
    }

    static boolean isProvenanceQuestion(String query) {
        String lower = query == null ? "" : query.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
        if (lower.isEmpty()) {
            return false;
        }
        boolean source = containsAny(lower, "источник", "цитат", "source", "citation");
        boolean previous = containsAny(lower, "предыдущ", "последн", "прошл", "previous", "last", "prior");
        boolean provenance = containsAny(lower, "сколько", "какие", "какой", "происхожд", "откуда", "использован",
                "how many", "which", "what", "provenance", "used");
        return source && previous && provenance;
    }

    private Mono<List<SourceCitation>> canonicalCitations(ChatMessage previous) {
        return JdkFlowAdapter.flowPublisherToFlux(
                        conversation.citationsForMessages(List.of(previous.getId())))
                .collectList()
                .map(durable -> durable.isEmpty()
                        ? distinctLegacy(previous.getSourceCitations())
                        : distinctDurable(durable));
    }

    private List<SourceCitation> distinctDurable(List<AssistantEvidenceCitation> citations) {
        Map<UUID, SourceCitation> unique = new LinkedHashMap<>();
        for (AssistantEvidenceCitation citation : citations) {
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("evidenceId", citation.evidenceId().toString());
            metadata.put("sourceId", citation.sourceId().toString());
            metadata.put("versionId", citation.versionId().toString());
            metadata.put("contentHash", citation.contentHash());
            metadata.put("provenance", "EVIDENCE_LEDGER");
            metadata.put("retrievalPath", PROMPT_MARKER);
            unique.putIfAbsent(citation.sourceId(), new SourceCitation(
                    citation.sourceName(),
                    citation.excerpt(),
                    Map.copyOf(metadata),
                    citation.chunkId(),
                    citation.score() == null ? null : citation.score().floatValue()
            ));
        }
        return List.copyOf(unique.values());
    }

    private List<SourceCitation> distinctLegacy(List<SourceCitation> citations) {
        Map<String, SourceCitation> unique = new LinkedHashMap<>();
        for (SourceCitation citation : citations == null ? List.<SourceCitation>of() : citations) {
            String key = citation.sourceName() == null
                    ? ""
                    : citation.sourceName().trim().toLowerCase(Locale.ROOT);
            unique.putIfAbsent(key, withFollowUpPath(citation));
        }
        return List.copyOf(unique.values());
    }

    private SourceCitation withFollowUpPath(SourceCitation citation) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (citation.metadata() != null) {
            metadata.putAll(citation.metadata());
        }
        metadata.put("retrievalPath", PROMPT_MARKER);
        return new SourceCitation(
                citation.sourceName(),
                citation.textSnippet(),
                Map.copyOf(metadata),
                citation.chunkId(),
                citation.similarityScore()
        );
    }

    private boolean isFileInventory(List<SourceCitation> citations) {
        return citations != null
                && !citations.isEmpty()
                && citations.stream().allMatch(citation -> citation != null
                    && citation.metadata() != null
                    && "file_inventory".equalsIgnoreCase(
                        String.valueOf(citation.metadata().get("doc_type"))
                    ));
    }

    private RagAnswer toInventoryAnswer(
            String query,
            List<SourceCitation> citations,
            int requestedLimit
    ) {
        int limit = Math.max(1, Math.min(100, requestedLimit));
        List<SourceCitation> selected = List.copyOf(
                citations.subList(0, Math.min(limit, citations.size()))
        );
        boolean russian = query != null && query.codePoints().anyMatch(codePoint ->
                Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.CYRILLIC);
        String heading = russian ? "Доступные файлы:" : "Accessible files:";
        String answer = heading + "\n" + selected.stream()
                .map(SourceCitation::sourceName)
                .filter(name -> name != null && !name.isBlank())
                .map(name -> "- " + escapeMarkdownText(name))
                .collect(java.util.stream.Collectors.joining("\n"));
        return new RagAnswer(
                answer,
                selected,
                List.of(),
                PROMPT_MARKER,
                null,
                null,
                0,
                1L,
                INVENTORY_MODEL_NAME
        );
    }

    private RagAnswer toAnswer(String query, List<SourceCitation> citations) {
        List<String> names = citations.stream()
                .map(SourceCitation::sourceName)
                .filter(name -> name != null && !name.isBlank())
                .distinct()
                .toList();
        boolean russian = query != null && CYRILLIC.matcher(query).matches();
        String answer;
        if (russian) {
            answer = names.isEmpty()
                    ? "В предыдущем ответе источники не использовались."
                    : "В предыдущем ответе использовано " + russianSourceCount(names.size()) + ": "
                    + String.join(", ", names) + ".";
        } else {
            answer = names.isEmpty()
                    ? "The previous answer used no sources."
                    : "The previous answer used " + names.size() + " unique sources: "
                    + String.join(", ", names) + ".";
        }
        return new RagAnswer(
                answer,
                citations,
                List.of(),
                PROMPT_MARKER,
                null,
                null,
                0,
                1L,
                MODEL_NAME
        );
    }

    private String russianSourceCount(int count) {
        int mod100 = Math.floorMod(count, 100);
        int mod10 = Math.floorMod(count, 10);
        if (mod100 >= 11 && mod100 <= 14) {
            return count + " уникальных источников";
        }
        return switch (mod10) {
            case 1 -> count + " уникальный источник";
            case 2, 3, 4 -> count + " уникальных источника";
            default -> count + " уникальных источников";
        };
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

    private static boolean containsAny(String value, String... needles) {
        for (String needle : needles) {
            if (value.contains(needle)) {
                return true;
            }
        }
        return false;
    }
}
