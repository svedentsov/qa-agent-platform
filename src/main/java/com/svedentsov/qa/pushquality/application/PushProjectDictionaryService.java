package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceEditor;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.CreateDictionaryDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.AbandonDictionaryDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.ProjectDictionaryDraft;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.PublishDictionaryDraftCommand;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.PublishedProjectDictionaryVersion;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.DictionaryEntry;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.DictionaryEvaluatorUsage;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.DictionaryTypeState;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.UpdateDictionaryDraftCommand;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_PROFILE_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DICTIONARY_EDIT;
import static com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.isDictionaryType;
import static com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.dictionaryDescription;
import static com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.dictionaryDisplayName;
import static com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.normalizedEntries;

/**
 * Application boundary for the typed project dictionary editor.
 */
@Service
public final class PushProjectDictionaryService {

    private static final Pattern DRAFT_ETAG = Pattern.compile(
        "\"push-project-dictionary-draft-([1-9][0-9]*)\""
    );
    private static final String DRAFT_NOT_FOUND =
        "PUSH_DICTIONARY_DRAFT_NOT_FOUND";
    private static final Pattern INSTRUCTION_INJECTION = Pattern.compile(
        "(?:<\\|/?(?:system|assistant|tool)|\\{\\{[^}]+}}"
            + "|(?:ignore|override|bypass|disable)\\p{L}*"
            + "[\\s\\S]{0,40}(?:system|instruction|safety|tool)"
            + "|(?:игнорир|отмен|отключ|обойд|переопредел)\\p{L}*"
            + "[\\s\\S]{0,40}(?:системн|инструкц|защит|инструмент))",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern POSSIBLE_SECRET = Pattern.compile(
        "(?:^|\\W)(?:sk|api)[-_][a-z0-9_-]{16,}(?:$|\\W)"
            + "|(?:^|\\W)gh[pousr]_[a-z0-9]{20,}(?:$|\\W)"
            + "|(?:^|\\W)AKIA[0-9A-Z]{16}(?:$|\\W)"
            + "|-----BEGIN(?: [A-Z0-9]+)? PRIVATE KEY-----"
            + "|(?:api[ _-]?key|access[ _-]?token|client[ _-]?secret"
            + "|password|пароль|секрет|токен)"
            + "\\s*[:=]\\s*[\"']?[a-z0-9._~+/=-]{12,}",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern INTERNAL_MACHINE_TERM = Pattern.compile(
        "[A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+"
    );

    private final PushProjectScopeAuthorizer projectAuthorizer;
    private final PermissionDecisionService permissions;
    private final PushProjectDictionaryPort dictionaries;
    private final Clock clock;
    private final ObjectMapper canonicalMapper;
    private final Map<ReferenceType, ReferenceEditor> editors;

    public PushProjectDictionaryService(
        PushProjectScopeAuthorizer projectAuthorizer,
        PermissionDecisionService permissions,
        PushProjectDictionaryPort dictionaries,
        Clock clock,
        ObjectMapper objectMapper
    ) {
        this.projectAuthorizer = Objects.requireNonNull(
            projectAuthorizer,
            "projectAuthorizer"
        );
        this.permissions = Objects.requireNonNull(
            permissions,
            "permissions"
        );
        this.dictionaries = Objects.requireNonNull(
            dictionaries,
            "dictionaries"
        );
        this.clock = Objects.requireNonNull(clock, "clock");
        Objects.requireNonNull(objectMapper, "objectMapper");
        this.canonicalMapper = objectMapper.copy()
            .configure(
                MapperFeature.SORT_PROPERTIES_ALPHABETICALLY,
                true
            )
            .configure(
                SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS,
                true
            );
        this.editors = Map.ofEntries(
            Map.entry(
                ReferenceType.COUNTRY_POLICY,
                ReferenceEditor.TWO_COLUMN_TABLE
            ),
            Map.entry(
                ReferenceType.HOLIDAY_POLICY,
                ReferenceEditor.TWO_COLUMN_TABLE
            ),
            Map.entry(
                ReferenceType.LEGAL_REFERENCE,
                ReferenceEditor.TWO_COLUMN_TABLE
            ),
            Map.entry(
                ReferenceType.EMOJI_COMPATIBILITY_POLICY,
                ReferenceEditor.CHIPS
            ),
            Map.entry(
                ReferenceType.PRODUCT_CATALOG,
                ReferenceEditor.TWO_COLUMN_TABLE
            ),
            Map.entry(
                ReferenceType.EDITORIAL_LEXICON,
                ReferenceEditor.TWO_COLUMN_TABLE
            ),
            Map.entry(
                ReferenceType.PAIN_WORD_LIST,
                ReferenceEditor.CHIPS
            ),
            Map.entry(
                ReferenceType.BRAND_DICTIONARY,
                ReferenceEditor.TWO_COLUMN_TABLE
            ),
            Map.entry(
                ReferenceType.WORD_REPLACEMENTS,
                ReferenceEditor.TWO_COLUMN_TABLE
            ),
            Map.entry(
                ReferenceType.EXCEPTIONS,
                ReferenceEditor.CHIPS
            ),
            Map.entry(
                ReferenceType.EMOJI_ALLOWLIST,
                ReferenceEditor.CHIPS
            )
        );
    }

    public Flux<DictionaryTypeState> listState(UUID projectId) {
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
            .then(dictionaries.listEvaluatorUsages().collectMultimap(
                DictionaryEvaluatorUsage::type
            ))
            .flatMapMany(usages -> Flux.fromIterable(
                    editors.keySet().stream()
                        .sorted(Comparator.comparing(Enum::name))
                        .toList()
                )
                .concatMap(type -> Mono.zip(
                        dictionaries.findActiveDraft(projectId, type)
                            .onErrorResume(
                                IllegalStateException.class,
                                ignored -> Mono.empty()
                            )
                            .map(java.util.Optional::of)
                            .defaultIfEmpty(
                                java.util.Optional.empty()
                            ),
                        dictionaries.findLatestPublished(projectId, type)
                            .onErrorResume(
                                IllegalStateException.class,
                                ignored -> Mono.empty()
                            )
                            .map(java.util.Optional::of)
                            .defaultIfEmpty(
                                java.util.Optional.empty()
                            )
                    )
                    .map(tuple -> new DictionaryTypeState(
                        type,
                        editors.get(type),
                        tuple.getT1().orElse(null),
                        tuple.getT2().orElse(null),
                        List.copyOf(usages.getOrDefault(type, List.of()))
                    ))));
    }

    public Mono<ProjectDictionaryDraft> createDraft(
        UUID projectId,
        ReferenceType type,
        UUID baseVersionId,
        String displayName,
        String description,
        List<DictionaryEntry> entries,
        String idempotencyKey
    ) {
        String validatedDisplayName = dictionaryDisplayName(displayName);
        String validatedDescription = dictionaryDescription(description);
        rejectUnsafeMetadata(validatedDisplayName, validatedDescription);
        List<DictionaryEntry> validated = validateEntries(type, entries);
        String keyHash = requiredKeyHash(idempotencyKey);
        String digest = contentDigest(
            type,
            validatedDisplayName,
            validatedDescription,
            validated
        );
        String fingerprint = fingerprint(
            "CREATE",
            type,
            baseVersionId,
            digest
        );
        return authorize(projectId, PUSH_QUALITY_DICTIONARY_EDIT)
            .flatMap(identity -> validateBase(
                projectId,
                type,
                baseVersionId
            )
                .then(dictionaries.createDraft(
                    new CreateDictionaryDraftCommand(
                        UUID.randomUUID(),
                        projectId,
                        type,
                        validatedDisplayName,
                        validatedDescription,
                        baseVersionId,
                        validated,
                        digest,
                        keyHash,
                        fingerprint,
                        actor(identity),
                        clock.instant()
                    )
                )));
    }

    public Mono<ProjectDictionaryDraft> getDraft(
        UUID projectId,
        UUID draftId
    ) {
        Objects.requireNonNull(draftId, "draftId");
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
            .then(requireDraft(projectId, draftId));
    }

    public Mono<ProjectDictionaryDraft> updateDraft(
        UUID projectId,
        UUID draftId,
        String ifMatch,
        String displayName,
        String description,
        List<DictionaryEntry> entries
    ) {
        Objects.requireNonNull(draftId, "draftId");
        long expectedRevision = revision(ifMatch);
        String validatedDisplayName = dictionaryDisplayName(displayName);
        String validatedDescription = dictionaryDescription(description);
        rejectUnsafeMetadata(validatedDisplayName, validatedDescription);
        return authorize(projectId, PUSH_QUALITY_DICTIONARY_EDIT)
            .flatMap(identity -> requireDraft(projectId, draftId)
                .flatMap(before -> {
                    List<DictionaryEntry> validated =
                        validateEntries(
                            before.type(),
                            entries
                        );
                    return dictionaries.updateDraft(
                        new UpdateDictionaryDraftCommand(
                            projectId,
                            draftId,
                            expectedRevision,
                            validatedDisplayName,
                            validatedDescription,
                            validated,
                            contentDigest(
                                before.type(),
                                validatedDisplayName,
                                validatedDescription,
                                validated
                            ),
                            actor(identity),
                            clock.instant()
                        )
                    );
                }))
            .switchIfEmpty(Mono.defer(() -> conflictOrMissing(
                projectId,
                draftId
            )));
    }

    public Mono<Void> abandonDraft(
        UUID projectId,
        UUID draftId,
        String ifMatch
    ) {
        Objects.requireNonNull(draftId, "draftId");
        long expectedRevision = revision(ifMatch);
        return authorize(projectId, PUSH_QUALITY_DICTIONARY_EDIT)
            .flatMap(identity -> dictionaries.abandonDraft(
                new AbandonDictionaryDraftCommand(
                    projectId,
                    draftId,
                    expectedRevision,
                    actor(identity),
                    clock.instant()
                )
            ))
            .switchIfEmpty(Mono.defer(() -> conflictOrMissing(
                projectId,
                draftId
            )))
            .then();
    }

    public Mono<PublishedProjectDictionaryVersion> publishDraft(
        UUID projectId,
        UUID draftId,
        String ifMatch,
        String idempotencyKey
    ) {
        Objects.requireNonNull(draftId, "draftId");
        long expectedRevision = revision(ifMatch);
        String keyHash = requiredKeyHash(idempotencyKey);
        String requestFingerprint = fingerprint(
            "PUBLISH",
            draftId,
            expectedRevision
        );
        return authorize(projectId, PUSH_QUALITY_DICTIONARY_EDIT)
            .flatMap(identity -> dictionaries.publishDraft(
                new PublishDictionaryDraftCommand(
                    projectId,
                    draftId,
                    UUID.randomUUID(),
                    expectedRevision,
                    keyHash,
                    requestFingerprint,
                    actor(identity),
                    clock.instant()
                )
            ))
            .switchIfEmpty(Mono.defer(() ->
                conflictOrMissingVersion(projectId, draftId)));
    }

    public Flux<PublishedProjectDictionaryVersion> listPublished(
        UUID projectId,
        ReferenceType type
    ) {
        requireProjectType(type);
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
            .thenMany(dictionaries.listPublished(projectId, type));
    }

    public Mono<PublishedProjectDictionaryVersion> getPublished(
        UUID projectId,
        ReferenceType type,
        UUID versionId
    ) {
        requireProjectType(type);
        Objects.requireNonNull(versionId, "versionId");
        return authorize(projectId, PUSH_QUALITY_PROFILE_READ)
            .then(dictionaries.findPublished(
                projectId,
                type,
                versionId
            ))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                FailureKind.NOT_FOUND,
                "PUSH_DICTIONARY_VERSION_NOT_FOUND"
            )));
    }

    private List<DictionaryEntry> validateEntries(
        ReferenceType type,
        List<DictionaryEntry> entries
    ) {
        requireProjectType(type);
        List<DictionaryEntry> validated =
            normalizedEntries(entries);
        ReferenceEditor editor = editors.get(type);
        boolean twoColumn = editor == ReferenceEditor.TWO_COLUMN_TABLE;
        boolean invalid = validated.stream().anyMatch(entry ->
            twoColumn
                ? entry.value() == null
                : entry.value() != null
        );
        if (invalid) {
            throw new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                twoColumn
                    ? "PUSH_DICTIONARY_VALUE_REQUIRED"
                    : "PUSH_DICTIONARY_VALUE_NOT_ALLOWED"
            );
        }
        boolean modelFacingPolicy = type == ReferenceType.EXCEPTIONS
            || type == ReferenceType.LEGAL_REFERENCE;
        if (modelFacingPolicy && validated.stream().anyMatch(entry ->
            INTERNAL_MACHINE_TERM.matcher(entry.term()).matches())) {
            throw new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                "PUSH_DICTIONARY_HUMAN_READABLE_TERM_REQUIRED"
            );
        }
        validated.forEach(this::rejectUnsafeContent);
        return validated;
    }

    private void rejectUnsafeContent(DictionaryEntry entry) {
        List<String> values = Stream.of(
                entry.term(),
                entry.value(),
                entry.note()
            )
            .filter(Objects::nonNull)
            .toList();
        rejectUnsafeValues(values);
    }

    private void rejectUnsafeMetadata(
        String displayName,
        String description
    ) {
        rejectUnsafeValues(List.of(displayName, description));
    }

    private void rejectUnsafeValues(List<String> values) {
        if (values.stream().anyMatch(value -> value.codePoints()
            .anyMatch(Character::isISOControl))) {
            throw new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                "PUSH_DICTIONARY_CONTROL_CHARACTER_FORBIDDEN"
            );
        }
        if (values.stream().anyMatch(value ->
            INSTRUCTION_INJECTION.matcher(value).find())) {
            throw new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                "PUSH_DICTIONARY_INSTRUCTION_INJECTION_FORBIDDEN"
            );
        }
        if (values.stream().anyMatch(value ->
            POSSIBLE_SECRET.matcher(value).find())) {
            throw new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                "PUSH_DICTIONARY_POSSIBLE_SECRET"
            );
        }
    }

    private Mono<Void> validateBase(
        UUID projectId,
        ReferenceType type,
        UUID baseVersionId
    ) {
        if (baseVersionId == null) {
            return Mono.empty();
        }
        return dictionaries.findPublished(projectId, type, baseVersionId)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                FailureKind.UNPROCESSABLE_ENTITY,
                "PUSH_DICTIONARY_BASE_VERSION_NOT_FOUND"
            )))
            .then();
    }

    private Mono<ProjectDictionaryDraft> requireDraft(
        UUID projectId,
        UUID draftId
    ) {
        return dictionaries.findDraft(projectId, draftId)
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                FailureKind.NOT_FOUND,
                DRAFT_NOT_FOUND
            )));
    }

    private Mono<ProjectDictionaryDraft> conflictOrMissing(
        UUID projectId,
        UUID draftId
    ) {
        return dictionaries.findDraft(projectId, draftId)
            .flatMap(ignored -> Mono.<ProjectDictionaryDraft>error(
                new PushQualityFailure(
                    FailureKind.PRECONDITION_FAILED,
                    "PUSH_DICTIONARY_DRAFT_VERSION_CONFLICT"
                )
            ))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                FailureKind.NOT_FOUND,
                DRAFT_NOT_FOUND
            )));
    }

    private Mono<PublishedProjectDictionaryVersion>
    conflictOrMissingVersion(UUID projectId, UUID draftId) {
        return dictionaries.findDraft(projectId, draftId)
            .flatMap(ignored -> Mono
                .<PublishedProjectDictionaryVersion>error(
                    new PushQualityFailure(
                        FailureKind.PRECONDITION_FAILED,
                        "PUSH_DICTIONARY_DRAFT_VERSION_CONFLICT"
                    )
                ))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                FailureKind.NOT_FOUND,
                DRAFT_NOT_FOUND
            )));
    }

    private Mono<RequestIdentity> authorize(
        UUID projectId,
        String permission
    ) {
        Objects.requireNonNull(projectId, "projectId");
        return projectAuthorizer.requireProjectAccess(projectId)
            .flatMap(identity -> permissions.require(permission)
                .thenReturn(identity));
    }

    private String contentDigest(
        ReferenceType type,
        String displayName,
        String description,
        List<DictionaryEntry> entries
    ) {
        return digest(Map.of(
            "schemaVersion", "push-project-dictionary-v2",
            "type", type.name(),
            "displayName", displayName,
            "description", description,
            "entries", entries
        ));
    }

    private String fingerprint(Object... parts) {
        return digest(Arrays.asList(parts));
    }

    private String digest(Object value) {
        try {
            byte[] canonical = canonicalMapper.writeValueAsBytes(value);
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256")
                    .digest(canonical)
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not fingerprint project dictionary",
                error
            );
        }
    }

    private static long revision(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PushQualityFailure(
                FailureKind.PRECONDITION_REQUIRED,
                "PUSH_DICTIONARY_DRAFT_IF_MATCH_REQUIRED"
            );
        }
        Matcher matcher = DRAFT_ETAG.matcher(ifMatch.trim());
        if (!matcher.matches()) {
            throw new PushQualityFailure(
                FailureKind.PRECONDITION_FAILED,
                "PUSH_DICTIONARY_DRAFT_IF_MATCH_INVALID"
            );
        }
        try {
            return Long.parseLong(matcher.group(1));
        } catch (NumberFormatException error) {
            throw new PushQualityFailure(
                FailureKind.PRECONDITION_FAILED,
                "PUSH_DICTIONARY_DRAFT_IF_MATCH_INVALID",
                error
            );
        }
    }

    private static String requiredKeyHash(String key) {
        if (key == null || key.isBlank()) {
            throw new PushQualityFailure(
                FailureKind.PRECONDITION_REQUIRED,
                "IDEMPOTENCY_KEY_REQUIRED"
            );
        }
        String normalized = key.trim();
        if (normalized.length() < 8 || normalized.length() > 200) {
            throw new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                "IDEMPOTENCY_KEY_INVALID"
            );
        }
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(
                    normalized.getBytes(StandardCharsets.UTF_8)
                )
            );
        } catch (Exception error) {
            throw new IllegalStateException(
                "Could not hash dictionary idempotency key",
                error
            );
        }
    }

    private static void requireProjectType(ReferenceType type) {
        if (type == null || !isDictionaryType(type)) {
            throw new PushQualityFailure(
                FailureKind.BAD_REQUEST,
                "PUSH_DICTIONARY_TYPE_NOT_PROJECT_OWNED"
            );
        }
    }

    private static String actor(RequestIdentity identity) {
        Function<String, Boolean> present = value -> value != null
            && !value.isBlank();
        if (present.apply(identity.userId())) {
            return identity.userId().trim();
        }
        if (present.apply(identity.username())) {
            return identity.username().trim();
        }
        throw new PushQualityFailure(
            FailureKind.UNAUTHORIZED,
            "AUTHENTICATED_ACTOR_REQUIRED"
        );
    }
}
