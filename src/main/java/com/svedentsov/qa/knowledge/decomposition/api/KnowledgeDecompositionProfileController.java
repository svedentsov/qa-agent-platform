package com.svedentsov.qa.knowledge.decomposition.api;

import com.svedentsov.qa.knowledge.decomposition.dto.CloneKnowledgeDecompositionProfileRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.CreateKnowledgeDecompositionProfileRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.CreateKnowledgeDecompositionProfileVersionRequest;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionProfileDto;
import com.svedentsov.qa.knowledge.decomposition.dto.KnowledgeDecompositionProfileVersionDto;
import com.svedentsov.qa.knowledge.decomposition.dto.UpdateKnowledgeDecompositionProfileRequest;
import com.svedentsov.qa.knowledge.decomposition.service.KnowledgeDecompositionProfileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/knowledge/decomposition-profiles")
@RequiredArgsConstructor
@Tag(name = "Профили декомпозиции знаний", description = "Версионируемые профили OpenAI-ready декомпозиции знаний")
public class KnowledgeDecompositionProfileController {

    private final KnowledgeDecompositionProfileService service;

    @GetMapping
    @Operation(summary = "Получить список профилей декомпозиции")
    public Flux<KnowledgeDecompositionProfileDto> listProfiles() {
        return service.listProfiles();
    }

    @GetMapping("/{profileId}")
    @Operation(summary = "Получить профиль декомпозиции")
    public Mono<KnowledgeDecompositionProfileDto> getProfile(@PathVariable UUID profileId) {
        return service.getProfile(profileId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Создать профиль декомпозиции")
    public Mono<KnowledgeDecompositionProfileDto> createProfile(
            @RequestHeader(value = "X-User-Id") String actor,
            @Valid @RequestBody CreateKnowledgeDecompositionProfileRequest request) {

        return service.createProfile(request, actor);
    }

    @PutMapping("/{profileId}")
    @Operation(summary = "Обновить metadata профиля декомпозиции")
    public Mono<KnowledgeDecompositionProfileDto> updateProfile(
            @PathVariable UUID profileId,
            @RequestHeader(value = "X-User-Id") String actor,
            @Valid @RequestBody UpdateKnowledgeDecompositionProfileRequest request) {

        return service.updateProfile(profileId, request, actor);
    }

    @PostMapping("/{profileId}/clone")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Клонировать профиль декомпозиции")
    public Mono<KnowledgeDecompositionProfileDto> cloneProfile(
            @PathVariable UUID profileId,
            @RequestHeader(value = "X-User-Id") String actor,
            @RequestBody(required = false) CloneKnowledgeDecompositionProfileRequest request) {

        return service.cloneProfile(profileId, request, actor);
    }

    @GetMapping("/{profileId}/versions")
    @Operation(summary = "Получить версии профиля декомпозиции")
    public Flux<KnowledgeDecompositionProfileVersionDto> listVersions(@PathVariable UUID profileId) {
        return service.listVersions(profileId);
    }

    @PostMapping("/{profileId}/versions")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Создать версию профиля декомпозиции")
    public Mono<KnowledgeDecompositionProfileDto> createVersion(
            @PathVariable UUID profileId,
            @RequestHeader(value = "X-User-Id") String actor,
            @RequestBody CreateKnowledgeDecompositionProfileVersionRequest request) {

        return service.createVersion(profileId, request, actor);
    }

    @PostMapping("/{profileId}/versions/{versionId}/publish")
    @Operation(summary = "Опубликовать версию профиля декомпозиции")
    public Mono<KnowledgeDecompositionProfileDto> publishVersion(
            @PathVariable UUID profileId,
            @RequestHeader(value = "X-User-Id") String actor,
            @PathVariable UUID versionId) {

        return service.publishVersion(profileId, versionId, actor);
    }

    @DeleteMapping("/{profileId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "РЈРґР°Р»Р°С‚СЊ РїСЂРѕС„РёР»СЏ РґРµРєРѕРјРїРѕР·РёС†РёРё")
    public Mono<Void> deleteProfile(
            @PathVariable UUID profileId,
            @RequestHeader(value = "X-User-Id") String actor) {

        return service.deleteProfile(profileId, actor);
    }
}
