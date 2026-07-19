package com.svedentsov.qa.skills.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.assistant.contract.AssistantSkillFile;
import com.svedentsov.qa.assistant.contract.AssistantSkillInvocation;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.repository.ScheduledJobRepository;
import com.svedentsov.qa.skills.api.dto.SkillDtos.AgentSkillBindingRequest;
import com.svedentsov.qa.skills.api.dto.SkillDtos.CreateSkillRequest;
import com.svedentsov.qa.skills.api.dto.SkillDtos.CreateSkillVersionRequest;
import com.svedentsov.qa.skills.api.dto.SkillDtos.ImportCommitRequest;
import com.svedentsov.qa.skills.api.dto.SkillDtos.ImportPreviewResponse;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillBindingResponse;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillDetailResponse;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillFileRequest;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillFileResponse;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillRunSnapshotResponse;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillSummaryResponse;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillVersionResponse;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SkillService {

    private static final int MAX_RUNTIME_SKILLS = 20;

    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;
    private final SkillValidationService validationService;
    private final ScheduledJobRepository scheduledJobRepository;
    private final ScheduledSkillReferenceMatcher scheduledSkillReferenceMatcher;

    public Flux<SkillSummaryResponse> listSkills(String status, String sourceType, String query, int limit, int offset) {
        String normalizedQuery = normalizeQuery(query);
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                SELECT
                    s.id,
                    s.slug,
                    s.name,
                    s.description,
                    s.status,
                    s.visibility,
                    s.source_type,
                    s.source_url,
                    s.source_host,
                    s.current_version_id,
                    s.created_at,
                    s.updated_at,
                    v.version_number AS current_version_number,
                    v.content_hash,
                    v.validation_status,
                    COALESCE(COUNT(b.id) FILTER (WHERE b.enabled = TRUE), 0) AS attached_agents_count
                FROM skills s
                LEFT JOIN skill_versions v ON v.id = s.current_version_id
                LEFT JOIN custom_agent_skill_bindings b ON b.skill_id = s.id
                WHERE (:status IS NULL OR s.status = :status)
                  AND (:sourceType IS NULL OR s.source_type = :sourceType)
                  AND (:query IS NULL
                       OR LOWER(s.name) LIKE :query
                       OR LOWER(s.slug) LIKE :query
                       OR LOWER(s.description) LIKE :query)
                GROUP BY s.id, v.id
                ORDER BY s.updated_at DESC
                LIMIT :limit OFFSET :offset
                """)
                .bind("limit", Math.max(1, Math.min(limit, 200)))
                .bind("offset", Math.max(0, offset));
        spec = bindNullable(spec, "status", normalizeEnum(status), String.class);
        spec = bindNullable(spec, "sourceType", normalizeEnum(sourceType), String.class);
        spec = bindNullable(spec, "query", normalizedQuery, String.class);
        return spec.map((row, metadata) -> mapSummary(row)).all();
    }

    public Mono<SkillDetailResponse> getSkill(UUID skillId) {
        Mono<SkillSummaryResponse> summary = getSummary(skillId);
        Mono<List<SkillVersionResponse>> versions = listVersions(skillId).collectList();
        Mono<List<SkillBindingResponse>> bindings = listBindingsForSkill(skillId).collectList();
        return Mono.zip(summary, versions, bindings)
                .flatMap(tuple -> {
                    SkillSummaryResponse skill = tuple.getT1();
                    List<SkillVersionResponse> allVersions = tuple.getT2();
                    SkillVersionResponse current = allVersions.stream()
                            .filter(version -> Objects.equals(version.id(), skill.currentVersionId()))
                            .findFirst()
                            .orElse(null);
                    Mono<List<SkillFileResponse>> files = current == null
                            ? Mono.just(List.of())
                            : listFiles(current.id()).collectList();
                    return files.map(currentFiles -> new SkillDetailResponse(
                            skill,
                            current,
                            allVersions,
                            currentFiles,
                            tuple.getT3()
                    ));
                });
    }

    @Transactional
    public Mono<SkillDetailResponse> createSkill(CreateSkillRequest request) {
        SkillValidationService.SkillValidation validation = validationService.validateSkillMd(request.skillMd());
        rejectInvalid(validation);
        validationService.validateFiles(request.files());
        SkillValidationService.ParsedSkillMetadata metadata = validationService.parseMetadata(request.skillMd(), request.name());
        String slug = normalizeSlug(firstNonBlank(request.slug(), metadata.slug()));
        String name = firstNonBlank(request.name(), metadata.name());
        String description = firstNonBlank(request.description(), metadata.description());
        UUID skillId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        String contentHash = validationService.sha256(request.skillMd());

        return ensureSlugAvailable(slug, null)
                .then(databaseClient.sql("""
                        INSERT INTO skills (
                            id, slug, name, description, status, visibility, source_type,
                            source_url, source_host, created_by, updated_by
                        )
                        VALUES (:id, :slug, :name, :description, 'active', 'workspace', 'manual',
                                NULL, NULL, 'system', 'system')
                        """)
                        .bind("id", skillId)
                        .bind("slug", slug)
                        .bind("name", name)
                        .bind("description", description)
                        .fetch()
                        .rowsUpdated())
                .then(insertVersion(skillId, versionId, 1, request.skillMd(), request.files(), firstNonBlank(request.name(), "Initial version"), validation, contentHash, Map.of("sourceType", "manual")))
                .then(setCurrentVersion(skillId, versionId))
                .then(audit("skill_created", skillId, versionId, null, null, Map.of("sourceType", "manual")))
                .then(getSkill(skillId));
    }

    @Transactional
    public Mono<SkillDetailResponse> updateSkill(UUID skillId, String name, String description, String status, String visibility) {
        return getSummary(skillId)
                .flatMap(existing -> {
                    String nextName = firstNonBlank(name, existing.name());
                    String nextDescription = description == null ? existing.description() : safe(description);
                    String nextStatus = normalizeStatus(firstNonBlank(status, existing.status()));
                    String nextVisibility = normalizeVisibility(firstNonBlank(visibility, existing.visibility()));
                    return databaseClient.sql("""
                                    UPDATE skills
                                    SET name = :name,
                                        description = :description,
                                        status = :status,
                                        visibility = :visibility,
                                        updated_by = 'system',
                                        updated_at = NOW()
                                    WHERE id = :id
                                    """)
                            .bind("id", skillId)
                            .bind("name", nextName)
                            .bind("description", nextDescription)
                            .bind("status", nextStatus)
                            .bind("visibility", nextVisibility)
                            .fetch()
                            .rowsUpdated()
                            .then(audit("skill_metadata_updated", skillId, existing.currentVersionId(), null, null, Map.of("status", nextStatus)))
                            .then(getSkill(skillId));
                });
    }

    @Transactional
    public Mono<SkillDetailResponse> createVersion(UUID skillId, CreateSkillVersionRequest request) {
        SkillValidationService.SkillValidation validation = validationService.validateSkillMd(request.skillMd());
        rejectInvalid(validation);
        validationService.validateFiles(request.files());
        UUID versionId = UUID.randomUUID();
        String contentHash = validationService.sha256(request.skillMd());
        return nextVersionNumber(skillId)
                .flatMap(versionNumber -> insertVersion(
                                skillId,
                                versionId,
                                versionNumber,
                                request.skillMd(),
                                request.files(),
                                safe(request.summary()),
                                validation,
                                contentHash,
                                Map.of("sourceType", "manual-update")
                        )
                        .then(setCurrentVersion(skillId, versionId))
                        .then(audit("skill_version_created", skillId, versionId, null, null, Map.of("versionNumber", versionNumber)))
                        .then(getSkill(skillId)));
    }

    public Flux<SkillVersionResponse> listVersions(UUID skillId) {
        return databaseClient.sql("""
                        SELECT id, skill_id, version_number, summary, skill_md, content_hash,
                               validation_status, validation_errors, created_at
                        FROM skill_versions
                        WHERE skill_id = :skillId
                        ORDER BY version_number DESC
                        """)
                .bind("skillId", skillId)
                .map((row, metadata) -> mapVersion(row))
                .all();
    }

    @Transactional
    public Mono<Void> archive(UUID skillId) {
        return getSummary(skillId)
                .flatMap(skill -> rejectArchiveIfReferencedByScheduledJob(skill)
                        .then(databaseClient.sql("""
                                        UPDATE skills
                                        SET status = 'archived',
                                            updated_by = 'system',
                                            updated_at = NOW()
                                        WHERE id = :id
                                        """)
                                .bind("id", skillId)
                                .fetch()
                                .rowsUpdated()))
                .then(audit("skill_archived", skillId, null, null, null, Map.of()))
                .then();
    }

    @Transactional
    public Mono<SkillDetailResponse> commitImport(ImportPreviewResponse preview, ImportCommitRequest request) {
        if (preview.blocked()) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, firstNonBlank(preview.errorMessage(), "Import preview is blocked.")));
        }
        String slug = normalizeSlug(firstNonBlank(request.slug(), preview.slug()));
        String name = firstNonBlank(request.name(), preview.name());
        String description = firstNonBlank(request.description(), preview.description());
        UUID skillId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        SkillValidationService.SkillValidation validation = new SkillValidationService.SkillValidation(
                preview.validationStatus(),
                preview.warnings() == null ? List.of() : preview.warnings()
        );
        List<SkillFileRequest> files = preview.files() == null
                ? List.of()
                : preview.files().stream()
                .filter(file -> !"SKILL.md".equalsIgnoreCase(file.path()))
                .map(file -> new SkillFileRequest(file.path(), file.mimeType(), file.contentText(), false))
                .toList();

        return ensureSlugAvailable(slug, null)
                .then(databaseClient.sql("""
                        INSERT INTO skills (
                            id, slug, name, description, status, visibility, source_type,
                            source_url, source_host, created_by, updated_by
                        )
                        VALUES (:id, :slug, :name, :description, 'active', 'workspace', 'url',
                                :sourceUrl, :sourceHost, 'system', 'system')
                        """)
                        .bind("id", skillId)
                        .bind("slug", slug)
                        .bind("name", name)
                        .bind("description", description)
                        .bind("sourceUrl", preview.sourceUrl())
                        .bind("sourceHost", preview.sourceHost())
                        .fetch()
                        .rowsUpdated())
                .then(insertVersion(
                        skillId,
                        versionId,
                        1,
                        preview.skillMd(),
                        files,
                        "Imported from URL",
                        validation,
                        preview.contentHash(),
                        Map.of("sourceUrl", preview.sourceUrl(), "resolvedUrl", preview.resolvedUrl())
                ))
                .then(setCurrentVersion(skillId, versionId))
                .then(audit("skill_import_committed", skillId, versionId, null, null, Map.of("sourceUrl", preview.sourceUrl())))
                .then(getSkill(skillId));
    }

    public Flux<SkillBindingResponse> getAgentBindings(String agentId) {
        return databaseClient.sql("""
                        SELECT id, custom_agent_id, skill_id, pinned_version_id, sort_order,
                               enabled, created_at, updated_at
                        FROM custom_agent_skill_bindings
                        WHERE custom_agent_id = :agentId
                        ORDER BY sort_order ASC, created_at ASC
                        """)
                .bind("agentId", safe(agentId))
                .map((row, metadata) -> mapBinding(row))
                .all();
    }

    @Transactional
    public Flux<SkillBindingResponse> replaceAgentBindings(String agentId, List<AgentSkillBindingRequest> bindings) {
        String normalizedAgentId = safe(agentId);
        if (normalizedAgentId.isBlank()) {
            return Flux.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Agent id is required."));
        }
        List<AgentSkillBindingRequest> normalized = normalizeBindingRequests(bindings);
        return databaseClient.sql("DELETE FROM custom_agent_skill_bindings WHERE custom_agent_id = :agentId")
                .bind("agentId", normalizedAgentId)
                .fetch()
                .rowsUpdated()
                .thenMany(Flux.fromIterable(normalized)
                        .index()
                        .concatMap(tuple -> insertBinding(normalizedAgentId, tuple.getT2(), tuple.getT1().intValue())))
                .thenMany(audit("skill_bindings_replaced", null, null, normalizedAgentId, null, Map.of("count", normalized.size()))
                        .thenMany(getAgentBindings(normalizedAgentId)));
    }

    public Mono<List<AssistantSkillInvocation>> resolveSkillInvocations(List<String> skillIds, String agentId, UUID runId) {
        return resolveSkillInvocationsUnrecorded(skillIds, agentId)
                .flatMap(skills -> recordRunSnapshots(runId, agentId, skills).thenReturn(skills));
    }

    Mono<List<AssistantSkillInvocation>> resolveSkillInvocationsUnrecorded(List<String> skillIds, String agentId) {
        List<String> normalizedSkillIds = normalizeIds(skillIds);
        return normalizedSkillIds.isEmpty()
                ? resolveAgentBindingInvocations(agentId).collectList()
                : Flux.fromIterable(normalizedSkillIds)
                .take(MAX_RUNTIME_SKILLS)
                .concatMap(id -> resolveSkillInvocationById(parseUuid(id, "skillId"), null))
                .collectList();
    }

    /**
     * Идемпотентно создаёт неизменяемую версию для проверяемого запуска, не делая её текущей.
     * База под блокировкой проверяет точную базовую версию и повтор документа.
     */
    public Mono<AssistantSkillInvocation> ensureCanaryVersion(
            UUID skillId,
            UUID versionId,
            UUID baselineVersionId,
            String skillMd,
            UUID candidateId,
            String candidateArtifactHash
    ) {
        UUID safeSkillId = Objects.requireNonNull(skillId, "skillId");
        UUID safeVersionId = Objects.requireNonNull(versionId, "versionId");
        UUID safeBaselineVersionId = Objects.requireNonNull(baselineVersionId, "baselineVersionId");
        UUID safeCandidateId = Objects.requireNonNull(candidateId, "candidateId");
        if (candidateArtifactHash == null || !candidateArtifactHash.matches("[0-9a-f]{64}")) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "candidateArtifactHash must be SHA-256"));
        }
        SkillValidationService.SkillValidation validation = validationService.validateSkillMd(skillMd);
        rejectInvalid(validation);
        String contentHash = validationService.sha256(skillMd);
        Map<String, Object> source = Map.of(
                "sourceType", "reviewed_canary",
                "candidateId", safeCandidateId.toString(),
                "candidateArtifactHash", candidateArtifactHash,
                "baselineVersionId", safeBaselineVersionId.toString());
        return databaseClient.sql("""
                        SELECT version_id
                        FROM ensure_skill_runtime_candidate_version(
                            :versionId, :skillId, :baselineVersionId, :summary, :skillMd,
                            :contentHash, :validationStatus, :validationErrors, :sourceSnapshot
                        )
                        """)
                .bind("versionId", safeVersionId)
                .bind("skillId", safeSkillId)
                .bind("baselineVersionId", safeBaselineVersionId)
                .bind("summary", "Reviewed canary candidate " + safeCandidateId)
                .bind("skillMd", skillMd)
                .bind("contentHash", contentHash)
                .bind("validationStatus", validation.status())
                .bind("validationErrors", json(validation.messages()))
                .bind("sourceSnapshot", json(source))
                .map((row, metadata) -> row.get("version_id", UUID.class))
                .one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.CONFLICT, "Canary skill version was not stored")))
                .flatMap(storedId -> safeVersionId.equals(storedId)
                        ? resolveSkillInvocationById(safeSkillId, safeVersionId)
                        : Mono.error(new ResponseStatusException(
                                HttpStatus.CONFLICT, "Canary skill version replay mismatch")))
                .flatMap(invocation -> contentHash.equals(invocation.contentHash())
                        ? Mono.just(invocation)
                        : Mono.error(new ResponseStatusException(
                                HttpStatus.CONFLICT, "Canary skill content replay mismatch")));
    }

    public Mono<Void> recordRunSnapshots(UUID runId, String agentId, List<AssistantSkillInvocation> skills) {
        if (runId == null || skills == null || skills.isEmpty()) {
            return Mono.empty();
        }
        return Flux.fromIterable(skills)
                .filter(skill -> !safe(skill.id()).isBlank() && !safe(skill.versionId()).isBlank())
                .concatMap(skill -> insertSnapshot(runId, agentId, skill))
                .then(audit("skill_used_in_run", null, null, agentId, runId, Map.of("count", skills.size())));
    }

    public Flux<SkillRunSnapshotResponse> getRunSnapshots(UUID runId) {
        return databaseClient.sql("""
                        SELECT id, run_id, custom_agent_id, skill_id, skill_version_id,
                               content_hash, truncated, applied_at
                        FROM agent_skill_run_snapshots
                        WHERE run_id = :runId
                        ORDER BY applied_at ASC
                        """)
                .bind("runId", runId)
                .map((row, metadata) -> mapSnapshot(row))
                .all();
    }

    public Mono<AssistantSkillInvocation> resolveSkillInvocationById(UUID skillId, UUID pinnedVersionId) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        SELECT
                            s.id AS skill_id,
                            s.name,
                            s.description,
                            s.status,
                            s.source_type,
                            s.source_url,
                            COALESCE(pv.id, cv.id) AS version_id,
                            COALESCE(pv.version_number, cv.version_number) AS version_number,
                            COALESCE(pv.skill_md, cv.skill_md) AS skill_md,
                            COALESCE(pv.content_hash, cv.content_hash) AS content_hash,
                            COALESCE(pv.validation_status, cv.validation_status) AS validation_status
                        FROM skills s
                        JOIN skill_versions cv ON cv.id = s.current_version_id
                        LEFT JOIN skill_versions pv ON pv.id = :pinnedVersionId AND pv.skill_id = s.id
                        WHERE s.id = :skillId
                        """)
                .bind("skillId", skillId);
        spec = bindNullable(spec, "pinnedVersionId", pinnedVersionId, UUID.class);

        Mono<ResolvedSkillRow> row = spec
                .map((resultRow, metadata) -> mapResolvedSkill(resultRow))
                .one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Навык не найден: " + skillId)));

        return row.flatMap(resolved -> {
            if (pinnedVersionId != null && !pinnedVersionId.equals(resolved.versionId())) {
                return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Закрепленная версия навыка не найдена для навыка: " + skillId));
            }
            ensureRuntimeUsable(resolved);
            return listFiles(resolved.versionId()).collectList()
                    .map(files -> toInvocation(resolved, files));
        });
    }

    private Flux<AssistantSkillInvocation> resolveAgentBindingInvocations(String agentId) {
        if (safe(agentId).isBlank()) {
            return Flux.empty();
        }
        return databaseClient.sql("""
                        SELECT skill_id, pinned_version_id
                        FROM custom_agent_skill_bindings
                        WHERE custom_agent_id = :agentId AND enabled = TRUE
                        ORDER BY sort_order ASC, created_at ASC
                        LIMIT :limit
                        """)
                .bind("agentId", safe(agentId))
                .bind("limit", MAX_RUNTIME_SKILLS)
                .map((row, metadata) -> new BindingTarget(
                        row.get("skill_id", UUID.class),
                        row.get("pinned_version_id", UUID.class)
                ))
                .all()
                .concatMap(target -> resolveSkillInvocationById(target.skillId(), target.pinnedVersionId()));
    }

    private Flux<SkillBindingResponse> listBindingsForSkill(UUID skillId) {
        return databaseClient.sql("""
                        SELECT id, custom_agent_id, skill_id, pinned_version_id, sort_order,
                               enabled, created_at, updated_at
                        FROM custom_agent_skill_bindings
                        WHERE skill_id = :skillId
                        ORDER BY custom_agent_id ASC, sort_order ASC
                        """)
                .bind("skillId", skillId)
                .map((row, metadata) -> mapBinding(row))
                .all();
    }

    private Flux<SkillFileResponse> listFiles(UUID versionId) {
        return databaseClient.sql("""
                        SELECT id, skill_version_id, path, mime_type, size_bytes, sha256,
                               content_text, is_executable
                        FROM skill_files
                        WHERE skill_version_id = :versionId
                        ORDER BY path ASC
                        """)
                .bind("versionId", versionId)
                .map((row, metadata) -> mapFile(row))
                .all();
    }

    private Mono<SkillSummaryResponse> getSummary(UUID skillId) {
        return listSkills(null, null, null, 1, 0)
                .filter(skill -> skill.id().equals(skillId))
                .next()
                .switchIfEmpty(databaseClient.sql("""
                                SELECT
                                    s.id,
                                    s.slug,
                                    s.name,
                                    s.description,
                                    s.status,
                                    s.visibility,
                                    s.source_type,
                                    s.source_url,
                                    s.source_host,
                                    s.current_version_id,
                                    s.created_at,
                                    s.updated_at,
                                    v.version_number AS current_version_number,
                                    v.content_hash,
                                    v.validation_status,
                                    COALESCE(COUNT(b.id) FILTER (WHERE b.enabled = TRUE), 0) AS attached_agents_count
                                FROM skills s
                                LEFT JOIN skill_versions v ON v.id = s.current_version_id
                                LEFT JOIN custom_agent_skill_bindings b ON b.skill_id = s.id
                                WHERE s.id = :id
                                GROUP BY s.id, v.id
                                """)
                        .bind("id", skillId)
                        .map((row, metadata) -> mapSummary(row))
                        .one())
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Навык не найден: " + skillId)));
    }

    private Mono<Void> ensureSlugAvailable(String slug, UUID currentSkillId) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("SELECT id FROM skills WHERE slug = :slug")
                .bind("slug", slug);
        return spec.map((row, metadata) -> row.get("id", UUID.class))
                .one()
                .flatMap(existingId -> currentSkillId != null && currentSkillId.equals(existingId)
                        ? Mono.<Void>empty()
                        : Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Skill slug already exists: " + slug)))
                .then();
    }

    private Mono<Void> insertVersion(
            UUID skillId,
            UUID versionId,
            int versionNumber,
            String skillMd,
            List<SkillFileRequest> files,
            String summary,
            SkillValidationService.SkillValidation validation,
            String contentHash,
            Map<String, Object> sourceSnapshot
    ) {
        return databaseClient.sql("""
                        INSERT INTO skill_versions (
                            id, skill_id, version_number, summary, skill_md, content_hash,
                            validation_status, validation_errors, source_snapshot, created_by
                        )
                        VALUES (:id, :skillId, :versionNumber, :summary, :skillMd, :contentHash,
                                :validationStatus, :validationErrors, :sourceSnapshot, 'system')
                        """)
                .bind("id", versionId)
                .bind("skillId", skillId)
                .bind("versionNumber", versionNumber)
                .bind("summary", firstNonBlank(summary, "Version " + versionNumber))
                .bind("skillMd", skillMd)
                .bind("contentHash", contentHash)
                .bind("validationStatus", validation.status())
                .bind("validationErrors", json(validation.messages()))
                .bind("sourceSnapshot", json(sourceSnapshot))
                .fetch()
                .rowsUpdated()
                .thenMany(insertFiles(versionId, files))
                .then();
    }

    private Flux<Long> insertFiles(UUID versionId, List<SkillFileRequest> files) {
        if (files == null || files.isEmpty()) {
            return Flux.empty();
        }
        return Flux.fromIterable(files)
                .filter(Objects::nonNull)
                .concatMap(file -> {
                    String path = validationService.validatePath(file.path());
                    String content = safe(file.contentText());
                    return databaseClient.sql("""
                                    INSERT INTO skill_files (
                                        id, skill_version_id, path, mime_type, size_bytes, sha256,
                                        content_text, content_blob_id, is_executable
                                    )
                                    VALUES (:id, :versionId, :path, :mimeType, :sizeBytes, :sha256,
                                            :contentText, NULL, FALSE)
                                    """)
                            .bind("id", UUID.randomUUID())
                            .bind("versionId", versionId)
                            .bind("path", path)
                            .bind("mimeType", firstNonBlank(file.mimeType(), "text/plain"))
                            .bind("sizeBytes", (long) content.getBytes(StandardCharsets.UTF_8).length)
                            .bind("sha256", validationService.sha256(content))
                            .bind("contentText", content)
                            .fetch()
                            .rowsUpdated();
                });
    }

    private Mono<Void> setCurrentVersion(UUID skillId, UUID versionId) {
        return databaseClient.sql("""
                        UPDATE skills
                        SET current_version_id = :versionId,
                            updated_by = 'system',
                            updated_at = NOW()
                        WHERE id = :skillId
                        """)
                .bind("skillId", skillId)
                .bind("versionId", versionId)
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Integer> nextVersionNumber(UUID skillId) {
        return getSummary(skillId)
                .then(databaseClient.sql("SELECT COALESCE(MAX(version_number), 0) + 1 AS next_version FROM skill_versions WHERE skill_id = :skillId")
                        .bind("skillId", skillId)
                        .map((row, metadata) -> row.get("next_version", Integer.class))
                        .one());
    }

    private Mono<SkillBindingResponse> insertBinding(String agentId, AgentSkillBindingRequest binding, int sortOrder) {
        UUID skillId = parseUuid(binding.skillId(), "skillId");
        UUID pinnedVersionId = safe(binding.pinnedVersionId()).isBlank()
                ? null
                : parseUuid(binding.pinnedVersionId(), "pinnedVersionId");
        return resolveSkillInvocationById(skillId, pinnedVersionId)
                .then(Mono.defer(() -> {
                    DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                                    INSERT INTO custom_agent_skill_bindings (
                                        id, custom_agent_id, skill_id, pinned_version_id, sort_order, enabled
                                    )
                                    VALUES (:id, :agentId, :skillId, :pinnedVersionId, :sortOrder, :enabled)
                                    """)
                            .bind("id", UUID.randomUUID())
                            .bind("agentId", agentId)
                            .bind("skillId", skillId)
                            .bind("sortOrder", sortOrder)
                            .bind("enabled", binding.enabled() == null || binding.enabled());
                    spec = bindNullable(spec, "pinnedVersionId", pinnedVersionId, UUID.class);
                    return spec.fetch().rowsUpdated();
                }))
                .then(getAgentBindings(agentId)
                        .filter(item -> item.skillId().equals(skillId))
                        .next());
    }

    private Mono<Void> insertSnapshot(UUID runId, String agentId, AssistantSkillInvocation skill) {
        UUID skillId = parseUuid(skill.id(), "skill.id");
        UUID versionId = parseUuid(skill.versionId(), "skill.versionId");
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        INSERT INTO agent_skill_run_snapshots (
                            id, run_id, custom_agent_id, skill_id, skill_version_id, content_hash, truncated
                        )
                        VALUES (:id, :runId, :agentId, :skillId, :versionId, :contentHash, FALSE)
                        """)
                .bind("id", UUID.randomUUID())
                .bind("runId", runId)
                .bind("skillId", skillId)
                .bind("versionId", versionId)
                .bind("contentHash", firstNonBlank(skill.contentHash(), validationService.sha256(skill.skillMd())));
        spec = bindNullable(spec, "agentId", safe(agentId).isBlank() ? null : safe(agentId), String.class);
        return spec.fetch()
                .rowsUpdated()
                .then();
    }

    private Mono<Void> audit(String eventType, UUID skillId, UUID versionId, String agentId, UUID runId, Map<String, Object> details) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql("""
                        INSERT INTO skill_audit_events (
                            id, event_type, skill_id, skill_version_id, custom_agent_id, run_id, details
                        )
                        VALUES (:id, :eventType, :skillId, :versionId, :agentId, :runId, :details)
                        """)
                .bind("id", UUID.randomUUID())
                .bind("eventType", eventType)
                .bind("details", json(details == null ? Map.of() : details));
        spec = bindNullable(spec, "skillId", skillId, UUID.class);
        spec = bindNullable(spec, "versionId", versionId, UUID.class);
        spec = bindNullable(spec, "agentId", safe(agentId).isBlank() ? null : safe(agentId), String.class);
        spec = bindNullable(spec, "runId", runId, UUID.class);
        return spec.fetch().rowsUpdated().then();
    }

    private List<AgentSkillBindingRequest> normalizeBindingRequests(List<AgentSkillBindingRequest> bindings) {
        if (bindings == null || bindings.isEmpty()) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        List<AgentSkillBindingRequest> normalized = new ArrayList<>();
        for (AgentSkillBindingRequest binding : bindings) {
            if (binding == null || safe(binding.skillId()).isBlank()) {
                continue;
            }
            String skillId = safe(binding.skillId());
            if (seen.add(skillId)) {
                normalized.add(binding);
            }
            if (normalized.size() >= MAX_RUNTIME_SKILLS) {
                break;
            }
        }
        return normalized;
    }

    private void ensureRuntimeUsable(ResolvedSkillRow skill) {
        if (!"active".equals(skill.status())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Skill '%s' is %s and cannot be applied.".formatted(skill.name(), skill.status()));
        }
        if ("invalid".equals(skill.validationStatus())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Skill '%s' is invalid and cannot be applied.".formatted(skill.name()));
        }
    }

    private Mono<Void> rejectArchiveIfReferencedByScheduledJob(SkillSummaryResponse skill) {
        return scheduledJobRepository.findAllByEnabledTrue()
                .filter(job -> scheduledSkillReferenceMatcher.references(skill, job))
                .next()
                .map(this::scheduledJobName)
                .flatMap(jobName -> Mono.<Void>error(new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Навык используется включенной запланированной задачей: " + jobName
                )))
                .switchIfEmpty(Mono.empty());
    }

    private String scheduledJobName(ScheduledJob job) {
        return job == null ? "неизвестная задача" : firstNonBlank(job.getName(), "ID " + job.getId());
    }

    private void rejectInvalid(SkillValidationService.SkillValidation validation) {
        if (validation.invalid()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, String.join(" ", validation.messages()));
        }
    }

    private AssistantSkillInvocation toInvocation(ResolvedSkillRow skill, List<SkillFileResponse> files) {
        List<AssistantSkillFile> invocationFiles = files.stream()
                .map(file -> new AssistantSkillFile(
                        file.path(),
                        file.mimeType(),
                        file.contentText(),
                        file.sizeBytes(),
                        file.sha256()
                ))
                .toList();
        return new AssistantSkillInvocation(
                skill.skillId().toString(),
                skill.name(),
                skill.description(),
                skill.skillMd(),
                skill.sourceUrl(),
                String.valueOf(skill.versionNumber()),
                skill.versionId().toString(),
                skill.contentHash(),
                skill.validationStatus(),
                skill.sourceType(),
                invocationFiles
        );
    }

    private SkillSummaryResponse mapSummary(Row row) {
        return new SkillSummaryResponse(
                row.get("id", UUID.class),
                row.get("slug", String.class),
                row.get("name", String.class),
                row.get("description", String.class),
                row.get("status", String.class),
                row.get("visibility", String.class),
                row.get("source_type", String.class),
                row.get("source_url", String.class),
                row.get("source_host", String.class),
                row.get("current_version_id", UUID.class),
                row.get("current_version_number", Integer.class),
                row.get("content_hash", String.class),
                row.get("validation_status", String.class),
                longValue(row.get("attached_agents_count")),
                row.get("created_at", OffsetDateTime.class),
                row.get("updated_at", OffsetDateTime.class)
        );
    }

    private SkillVersionResponse mapVersion(Row row) {
        return new SkillVersionResponse(
                row.get("id", UUID.class),
                row.get("skill_id", UUID.class),
                intValue(row.get("version_number")),
                row.get("summary", String.class),
                row.get("skill_md", String.class),
                row.get("content_hash", String.class),
                row.get("validation_status", String.class),
                jsonStringList(row.get("validation_errors")),
                row.get("created_at", OffsetDateTime.class)
        );
    }

    private SkillFileResponse mapFile(Row row) {
        return new SkillFileResponse(
                row.get("id", UUID.class),
                row.get("skill_version_id", UUID.class),
                row.get("path", String.class),
                row.get("mime_type", String.class),
                longValue(row.get("size_bytes")),
                row.get("sha256", String.class),
                row.get("content_text", String.class),
                Boolean.TRUE.equals(row.get("is_executable", Boolean.class))
        );
    }

    private SkillBindingResponse mapBinding(Row row) {
        return new SkillBindingResponse(
                row.get("id", UUID.class),
                row.get("custom_agent_id", String.class),
                row.get("skill_id", UUID.class),
                row.get("pinned_version_id", UUID.class),
                intValue(row.get("sort_order")),
                Boolean.TRUE.equals(row.get("enabled", Boolean.class)),
                row.get("created_at", OffsetDateTime.class),
                row.get("updated_at", OffsetDateTime.class)
        );
    }

    private SkillRunSnapshotResponse mapSnapshot(Row row) {
        return new SkillRunSnapshotResponse(
                row.get("id", UUID.class),
                row.get("run_id", UUID.class),
                row.get("custom_agent_id", String.class),
                row.get("skill_id", UUID.class),
                row.get("skill_version_id", UUID.class),
                row.get("content_hash", String.class),
                Boolean.TRUE.equals(row.get("truncated", Boolean.class)),
                row.get("applied_at", OffsetDateTime.class)
        );
    }

    private ResolvedSkillRow mapResolvedSkill(Row row) {
        return new ResolvedSkillRow(
                row.get("skill_id", UUID.class),
                row.get("name", String.class),
                row.get("description", String.class),
                row.get("status", String.class),
                row.get("source_type", String.class),
                row.get("source_url", String.class),
                row.get("version_id", UUID.class),
                intValue(row.get("version_number")),
                row.get("skill_md", String.class),
                row.get("content_hash", String.class),
                row.get("validation_status", String.class)
        );
    }

    private Json json(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize JSON value", e);
        }
    }

    private List<String> jsonStringList(Object value) {
        if (value == null) {
            return List.of();
        }
        String json;
        if (value instanceof Json postgresJson) {
            json = postgresJson.asString();
        } else {
            json = String.valueOf(value);
        }
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            return List.of(json);
        }
    }

    private UUID parseUuid(String value, String fieldName) {
        try {
            return UUID.fromString(safe(value));
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid UUID for " + fieldName + ": " + value);
        }
    }

    private List<String> normalizeIds(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return ids.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .distinct()
                .limit(MAX_RUNTIME_SKILLS)
                .toList();
    }

    private String normalizeSlug(String slug) {
        String normalized = validationService.slugify(slug);
        return normalized.length() > 120 ? normalized.substring(0, 120) : normalized;
    }

    private String normalizeStatus(String status) {
        String normalized = normalizeEnum(status);
        if (!List.of("active", "archived", "disabled").contains(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported skill status: " + status);
        }
        return normalized;
    }

    private String normalizeVisibility(String visibility) {
        String normalized = normalizeEnum(visibility);
        if (!List.of("workspace", "private").contains(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported skill visibility: " + visibility);
        }
        return normalized;
    }

    private String normalizeEnum(String value) {
        String normalized = safe(value).toLowerCase(Locale.ROOT);
        return normalized.isBlank() ? null : normalized;
    }

    private String normalizeQuery(String value) {
        String normalized = safe(value).toLowerCase(Locale.ROOT);
        return normalized.isBlank() ? null : "%" + normalized + "%";
    }

    private <T> DatabaseClient.GenericExecuteSpec bindNullable(
            DatabaseClient.GenericExecuteSpec spec,
            String name,
            T value,
            Class<T> type
    ) {
        return value == null ? spec.bindNull(name, type) : spec.bind(name, value);
    }

    private long longValue(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        return 0L;
    }

    private int intValue(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        return 0;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            String normalized = safe(value);
            if (!normalized.isBlank()) {
                return normalized;
            }
        }
        return "";
    }

    private String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private record ResolvedSkillRow(
            UUID skillId,
            String name,
            String description,
            String status,
            String sourceType,
            String sourceUrl,
            UUID versionId,
            int versionNumber,
            String skillMd,
            String contentHash,
            String validationStatus
    ) {
    }

    private record BindingTarget(UUID skillId, UUID pinnedVersionId) {
    }
}
