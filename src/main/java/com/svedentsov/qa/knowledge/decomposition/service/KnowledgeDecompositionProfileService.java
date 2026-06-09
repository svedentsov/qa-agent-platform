package com.svedentsov.qa.knowledge.decomposition.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionProfile;
import com.svedentsov.qa.knowledge.decomposition.domain.KnowledgeDecompositionProfileVersion;
import com.svedentsov.qa.knowledge.decomposition.dto.CloneKnowledgeDecompositionProfileRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.CreateKnowledgeDecompositionProfileRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.CreateKnowledgeDecompositionProfileVersionRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionProfileDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionProfileVersionDto;
import com.svedentsov.qa.knowledge.decomposition.dto.UpdateKnowledgeDecompositionProfileRequest;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionProfileRepository;
import com.svedentsov.qa.knowledge.decomposition.repository.KnowledgeDecompositionProfileVersionRepository;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class KnowledgeDecompositionProfileService {

    private final KnowledgeDecompositionProfileRepository profileRepository;
    private final KnowledgeDecompositionProfileVersionRepository versionRepository;
    private final ObjectMapper objectMapper;

    public Flux<KnowledgeDecompositionProfileDto> listProfiles() {
        return profileRepository.findAllOrdered().concatMap(this::toDto);
    }

    public Mono<KnowledgeDecompositionProfileDto> getProfile(UUID profileId) {
        return findProfile(profileId).flatMap(this::toDto);
    }

    public Flux<KnowledgeDecompositionProfileVersionDto> listVersions(UUID profileId) {
        return findProfile(profileId)
                .thenMany(versionRepository.findByProfileIdOrderByVersionDesc(profileId))
                .map(this::toVersionDto);
    }

    public Mono<ResolvedProfileVersion> resolveProfileVersion(UUID profileId, UUID profileVersionId) {
        if (profileId == null) {
            return Mono.empty();
        }

        return findProfile(profileId)
                .flatMap(profile -> {
                    if (KnowledgeDecompositionProfile.STATUS_ARCHIVED.equals(profile.getStatus())) {
                        return Mono.error(new ResponseStatusException(
                                HttpStatus.BAD_REQUEST,
                                "Архивный профиль декомпозиции нельзя использовать в новом запуске: " + profileId));
                    }
                    UUID selectedVersionId = profileVersionId == null
                            ? profile.getPublishedVersionId()
                            : profileVersionId;
                    if (selectedVersionId == null) {
                        return Mono.error(new ResponseStatusException(
                                HttpStatus.BAD_REQUEST,
                                "У профиля декомпозиции нет опубликованной версии: " + profileId));
                    }
                    return findVersion(profile.getId(), selectedVersionId)
                            .map(version -> new ResolvedProfileVersion(
                                    profile.getId(),
                                    version.getId(),
                                    profile.getName(),
                                    version.getVersion(),
                                    mapFromJson(version.getConfigJson())));
                });
    }

    @Transactional
    public Mono<KnowledgeDecompositionProfileDto> createProfile(
            CreateKnowledgeDecompositionProfileRequest request,
            String actor) {

        String resolvedActor = requireActor(actor);
        if (!hasText(request == null ? null : request.name())) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Название профиля обязательно."));
        }

        OffsetDateTime now = OffsetDateTime.now();
        KnowledgeDecompositionProfile profile = KnowledgeDecompositionProfile.builder()
                .name(request.name().trim())
                .description(trim(request.description()))
                .domain(trim(request.domain()))
                .status(Boolean.TRUE.equals(request.publish())
                        ? KnowledgeDecompositionProfile.STATUS_ACTIVE
                        : KnowledgeDecompositionProfile.STATUS_DRAFT)
                .createdBy(resolvedActor)
                .createdAt(now)
                .updatedAt(now)
                .build();

        return profileRepository.save(profile)
                .flatMap(saved -> createVersionEntity(saved.getId(), 1, request.config(), Boolean.TRUE.equals(request.publish()), resolvedActor)
                        .flatMap(version -> Boolean.TRUE.equals(request.publish())
                                ? publish(saved.getId(), version.getId())
                                : Mono.just(saved))
                        .then(getProfile(saved.getId())));
    }

    @Transactional
    public Mono<KnowledgeDecompositionProfileDto> updateProfile(
            UUID profileId,
            UpdateKnowledgeDecompositionProfileRequest request,
            String actor) {

        requireActor(actor);
        if (!hasText(request == null ? null : request.name())) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Название профиля обязательно."));
        }

        return findProfile(profileId)
                .flatMap(profile -> {
                    profile.setName(request.name().trim());
                    profile.setDescription(trim(request.description()));
                    profile.setDomain(trim(request.domain()));
                    profile.setStatus(normalizeStatus(request.status()));
                    profile.setUpdatedAt(OffsetDateTime.now());
                    return profileRepository.save(profile);
                })
                .flatMap(this::toDto);
    }

    @Transactional
    public Mono<KnowledgeDecompositionProfileDto> createVersion(
            UUID profileId,
            CreateKnowledgeDecompositionProfileVersionRequest request,
            String actor) {

        String resolvedActor = requireActor(actor);
        Map<String, Object> config = request == null || request.config() == null ? Map.of() : request.config();
        boolean publish = request != null && Boolean.TRUE.equals(request.publish());

        return findProfile(profileId)
                .then(versionRepository.findMaxVersion(profileId).defaultIfEmpty(0))
                .map(maxVersion -> maxVersion + 1)
                .flatMap(nextVersion -> createVersionEntity(profileId, nextVersion, config, publish, resolvedActor))
                .flatMap(version -> publish ? publish(profileId, version.getId()) : findProfile(profileId))
                .flatMap(this::toDto);
    }

    @Transactional
    public Mono<KnowledgeDecompositionProfileDto> publishVersion(UUID profileId, UUID versionId, String actor) {
        requireActor(actor);
        return findVersion(profileId, versionId)
                .then(publish(profileId, versionId))
                .flatMap(this::toDto);
    }

    @Transactional
    public Mono<KnowledgeDecompositionProfileDto> cloneProfile(
            UUID profileId,
            CloneKnowledgeDecompositionProfileRequest request,
            String actor) {

        String resolvedActor = requireActor(actor);
        boolean publish = request != null && Boolean.TRUE.equals(request.publish());
        return findProfile(profileId)
                .flatMap(source -> resolveCloneConfig(source)
                        .flatMap(config -> createProfile(new CreateKnowledgeDecompositionProfileRequest(
                                hasText(request == null ? null : request.name())
                                        ? request.name().trim()
                                : source.getName() + " / копия",
                        source.getDescription(),
                        source.getDomain(),
                        config,
                        publish), resolvedActor)));
    }

    @Transactional
    public Mono<Void> deleteProfile(UUID profileId, String actor) {
        requireActor(actor);
        return findProfile(profileId)
                .then(profileRepository.deleteById(profileId));
    }

    private Mono<KnowledgeDecompositionProfile> publish(UUID profileId, UUID versionId) {
        return versionRepository.markPublished(profileId, versionId)
                .then(profileRepository.publishVersion(profileId, versionId))
                .then(findProfile(profileId));
    }

    private Mono<KnowledgeDecompositionProfileVersion> createVersionEntity(
            UUID profileId,
            int versionNumber,
            Map<String, Object> config,
            boolean publish,
            String actor) {

        KnowledgeDecompositionProfileVersion version = KnowledgeDecompositionProfileVersion.builder()
                .profileId(profileId)
                .version(versionNumber)
                .configJson(json(config == null ? Map.of() : config))
                .status(publish
                        ? KnowledgeDecompositionProfileVersion.STATUS_ACTIVE
                        : KnowledgeDecompositionProfileVersion.STATUS_DRAFT)
                .createdBy(actor)
                .createdAt(OffsetDateTime.now())
                .build();
        return versionRepository.save(version);
    }

    private Mono<Map<String, Object>> resolveCloneConfig(KnowledgeDecompositionProfile profile) {
        Mono<KnowledgeDecompositionProfileVersion> selected = profile.getPublishedVersionId() == null
                ? Mono.empty()
                : versionRepository.findById(profile.getPublishedVersionId());

        return selected
                .switchIfEmpty(versionRepository.findByProfileIdOrderByVersionDesc(profile.getId()).next())
                .map(version -> mapFromJson(version.getConfigJson()))
                .defaultIfEmpty(Map.of());
    }

    private Mono<KnowledgeDecompositionProfile> findProfile(UUID profileId) {
        return profileRepository.findById(profileId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Профиль декомпозиции не найден: " + profileId)));
    }

    private Mono<KnowledgeDecompositionProfileVersion> findVersion(UUID profileId, UUID versionId) {
        return versionRepository.findById(versionId)
                .filter(version -> profileId.equals(version.getProfileId()))
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Версия профиля декомпозиции не найдена: " + versionId)));
    }

    private Mono<KnowledgeDecompositionProfileDto> toDto(KnowledgeDecompositionProfile profile) {
        Mono<KnowledgeDecompositionProfileVersionDto> publishedVersion = profile.getPublishedVersionId() == null
                ? Mono.empty()
                : versionRepository.findById(profile.getPublishedVersionId()).map(this::toVersionDto);

        return publishedVersion
                .map(version -> toDto(profile, version))
                .defaultIfEmpty(toDto(profile, null));
    }

    private KnowledgeDecompositionProfileDto toDto(
            KnowledgeDecompositionProfile profile,
            KnowledgeDecompositionProfileVersionDto publishedVersion) {

        return new KnowledgeDecompositionProfileDto(
                profile.getId(),
                profile.getName(),
                profile.getDescription(),
                profile.getDomain(),
                profile.getStatus(),
                profile.getPublishedVersionId(),
                publishedVersion,
                profile.getCreatedBy(),
                profile.getCreatedAt(),
                profile.getUpdatedAt()
        );
    }

    private KnowledgeDecompositionProfileVersionDto toVersionDto(KnowledgeDecompositionProfileVersion version) {
        return new KnowledgeDecompositionProfileVersionDto(
                version.getId(),
                version.getProfileId(),
                version.getVersion(),
                version.getStatus(),
                mapFromJson(version.getConfigJson()),
                version.getCreatedBy(),
                version.getCreatedAt()
        );
    }

    private String normalizeStatus(String status) {
        if (!hasText(status)) {
            return KnowledgeDecompositionProfile.STATUS_DRAFT;
        }
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        if (!KnowledgeDecompositionProfile.STATUS_DRAFT.equals(normalized)
                && !KnowledgeDecompositionProfile.STATUS_ACTIVE.equals(normalized)
                && !KnowledgeDecompositionProfile.STATUS_ARCHIVED.equals(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Неподдерживаемый статус профиля: " + status);
        }
        return normalized;
    }

    private Json json(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value == null ? Map.of() : value));
        } catch (JsonProcessingException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Конфигурация профиля не является JSON-совместимой.", e);
        }
    }

    private Map<String, Object> mapFromJson(Json json) {
        if (json == null || json.asString() == null || json.asString().isBlank()) {
            return Map.of();
        }
        try {
            Object value = objectMapper.readValue(json.asString(), new TypeReference<>() {
            });
            if (value instanceof Map<?, ?> map) {
                Map<String, Object> result = new LinkedHashMap<>();
                map.forEach((key, item) -> result.put(String.valueOf(key), item));
                return result;
            }
            return Map.of();
        } catch (Exception ignored) {
            return Map.of();
        }
    }

    private String trim(String value) {
        return value == null ? null : value.trim();
    }

    private String requireActor(String value) {
        if (!hasText(value)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Для изменения профиля декомпозиции требуется заголовок X-User-Id.");
        }
        return value.trim();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public record ResolvedProfileVersion(
            UUID profileId,
            UUID profileVersionId,
            String profileName,
            Integer version,
            Map<String, Object> config
    ) {
    }
}
