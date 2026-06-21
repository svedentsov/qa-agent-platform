package com.svedentsov.qa.skills.api;

import com.svedentsov.qa.skills.api.dto.SkillDtos.CreateSkillRequest;
import com.svedentsov.qa.skills.api.dto.SkillDtos.CreateSkillVersionRequest;
import com.svedentsov.qa.skills.api.dto.SkillDtos.ImportCommitRequest;
import com.svedentsov.qa.skills.api.dto.SkillDtos.ImportPreviewRequest;
import com.svedentsov.qa.skills.api.dto.SkillDtos.ImportPreviewResponse;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillDetailResponse;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillRunSnapshotResponse;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillSummaryResponse;
import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillVersionResponse;
import com.svedentsov.qa.skills.api.dto.SkillDtos.UpdateSkillRequest;
import com.svedentsov.qa.skills.application.SkillImportService;
import com.svedentsov.qa.skills.application.SkillService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/skills")
@RequiredArgsConstructor
@Tag(name = "Skills", description = "Workspace SKILL.md library for custom agents")
public class SkillController {

    private final SkillService skillService;
    private final SkillImportService importService;

    @GetMapping
    @Operation(summary = "List workspace skills")
    public Flux<SkillSummaryResponse> list(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String sourceType,
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "100") int limit,
            @RequestParam(defaultValue = "0") int offset
    ) {
        return skillService.listSkills(status, sourceType, query, limit, offset);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a manual skill")
    public Mono<SkillDetailResponse> create(@Valid @RequestBody CreateSkillRequest request) {
        return skillService.createSkill(request);
    }

    @PostMapping("/import/preview")
    @Operation(summary = "Preview server-side skill import from URL")
    public Mono<ImportPreviewResponse> previewImport(@Valid @RequestBody ImportPreviewRequest request) {
        return importService.preview(request);
    }

    @PostMapping("/import/commit")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Commit a previously previewed skill import")
    public Mono<SkillDetailResponse> commitImport(@Valid @RequestBody ImportCommitRequest request) {
        return importService.commit(request);
    }

    @GetMapping("/runs/{runId}/snapshots")
    @Operation(summary = "List skills actually used by an agent run")
    public Flux<SkillRunSnapshotResponse> runSnapshots(@PathVariable UUID runId) {
        return skillService.getRunSnapshots(runId);
    }

    @GetMapping("/{skillId}")
    @Operation(summary = "Get skill detail with current version, files and bindings")
    public Mono<SkillDetailResponse> detail(@PathVariable UUID skillId) {
        return skillService.getSkill(skillId);
    }

    @PatchMapping("/{skillId}")
    @Operation(summary = "Update skill metadata")
    public Mono<SkillDetailResponse> update(@PathVariable UUID skillId, @Valid @RequestBody UpdateSkillRequest request) {
        return skillService.updateSkill(skillId, request.name(), request.description(), request.status(), request.visibility());
    }

    @PostMapping("/{skillId}/versions")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a new immutable skill version")
    public Mono<SkillDetailResponse> createVersion(
            @PathVariable UUID skillId,
            @Valid @RequestBody CreateSkillVersionRequest request
    ) {
        return skillService.createVersion(skillId, request);
    }

    @GetMapping("/{skillId}/versions")
    @Operation(summary = "List skill versions")
    public Flux<SkillVersionResponse> versions(@PathVariable UUID skillId) {
        return skillService.listVersions(skillId);
    }

    @PostMapping("/{skillId}/archive")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Archive a skill")
    public Mono<Void> archive(@PathVariable UUID skillId) {
        return skillService.archive(skillId);
    }
}
