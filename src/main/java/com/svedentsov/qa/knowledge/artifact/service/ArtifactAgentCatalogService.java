package com.svedentsov.qa.knowledge.artifact.service;

import com.svedentsov.qa.knowledge.artifact.domain.AgentTemplate;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactSkill;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactSkillVersion;
import com.svedentsov.qa.knowledge.artifact.domain.ArtifactValidator;
import com.svedentsov.qa.knowledge.artifact.dto.AgentTemplateDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactContractDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactSkillDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactSkillVersionDto;
import com.svedentsov.qa.knowledge.artifact.dto.ArtifactValidatorDto;
import com.svedentsov.qa.knowledge.artifact.dto.CreateAgentTemplateRequest;
import com.svedentsov.qa.knowledge.artifact.dto.UpsertArtifactSkillRequest;
import com.svedentsov.qa.knowledge.artifact.dto.UpsertArtifactValidatorRequest;
import com.svedentsov.qa.knowledge.artifact.repository.AgentTemplateRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactContractRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactSkillVersionRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactSkillRepository;
import com.svedentsov.qa.knowledge.artifact.repository.ArtifactValidatorRepository;
import com.svedentsov.qa.shared.exception.ResourceNotFoundException;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ArtifactAgentCatalogService {

    private final AgentTemplateRepository templateRepository;
    private final ArtifactSkillRepository skillRepository;
    private final ArtifactSkillVersionRepository skillVersionRepository;
    private final ArtifactValidatorRepository validatorRepository;
    private final ArtifactContractRepository contractRepository;
    private final SecurityContextAccessor securityContextAccessor;
    private final ArtifactJsonMapper jsonMapper;
    private final ArtifactDtoMapper dtoMapper;
    private final DatabaseClient databaseClient;

    public Flux<AgentTemplateDto> listTemplates() {
        return templateRepository.findEnabledOrderByName()
                .flatMap(this::toTemplateDtoWithBindings);
    }

    public Mono<AgentTemplateDto> getTemplate(UUID templateId) {
        return templateRepository.findById(templateId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Шаблон артефактного агента не найден: " + templateId)))
                .flatMap(this::toTemplateDtoWithBindings);
    }

    @Transactional
    public Mono<AgentTemplateDto> createTemplate(CreateAgentTemplateRequest request) {
        return securityContextAccessor.getCurrentUsername()
                .flatMap(actor -> {
                    AgentTemplate template = AgentTemplate.builder()
                            .key(normalizeKey(request.key()))
                            .name(required(request.name(), "name"))
                            .description(required(request.description(), "description"))
                            .artifactType(required(request.artifactType(), "artifactType"))
                            .artifactContractId(request.artifactContractId())
                            .inputPolicyJson(jsonMapper.toJson(defaultMap(request.inputPolicy())))
                            .reviewPolicyJson(jsonMapper.toJson(defaultMap(request.reviewPolicy())))
                            .publishPolicyJson(jsonMapper.toJson(defaultMap(request.publishPolicy())))
                            .enabled(request.enabled() == null || request.enabled())
                            .scopeType(hasText(request.scopeType()) ? request.scopeType() : AgentTemplate.SCOPE_GLOBAL)
                            .spaceId(request.spaceId())
                            .projectId(request.projectId())
                            .createdBy(actor)
                            .build();
                    return templateRepository.save(template);
                })
                .flatMap(template -> syncTemplateBindings(template.getId(), request)
                        .thenReturn(template))
                .flatMap(this::toTemplateDtoWithBindings);
    }

    @Transactional
    public Mono<AgentTemplateDto> updateTemplate(UUID templateId, CreateAgentTemplateRequest request) {
        return templateRepository.findById(templateId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Шаблон артефактного агента не найден: " + templateId)))
                .flatMap(template -> {
                    if (hasText(request.key())) {
                        template.setKey(normalizeKey(request.key()));
                    }
                    if (hasText(request.name())) {
                        template.setName(request.name().trim());
                    }
                    if (request.description() != null) {
                        template.setDescription(request.description().trim());
                    }
                    if (hasText(request.artifactType())) {
                        template.setArtifactType(request.artifactType().trim());
                    }
                    if (request.artifactContractId() != null) {
                        template.setArtifactContractId(request.artifactContractId());
                    }
                    if (request.inputPolicy() != null) {
                        template.setInputPolicyJson(jsonMapper.toJson(defaultMap(request.inputPolicy())));
                    }
                    if (request.reviewPolicy() != null) {
                        template.setReviewPolicyJson(jsonMapper.toJson(defaultMap(request.reviewPolicy())));
                    }
                    if (request.publishPolicy() != null) {
                        template.setPublishPolicyJson(jsonMapper.toJson(defaultMap(request.publishPolicy())));
                    }
                    if (request.enabled() != null) {
                        template.setEnabled(request.enabled());
                    }
                    if (hasText(request.scopeType())) {
                        template.setScopeType(request.scopeType().trim().toUpperCase(Locale.ROOT));
                    }
                    if (request.spaceId() != null) {
                        template.setSpaceId(request.spaceId());
                    }
                    if (request.projectId() != null) {
                        template.setProjectId(request.projectId());
                    }
                    return templateRepository.save(template);
                })
                .flatMap(template -> syncTemplateBindings(template.getId(), request)
                        .thenReturn(template))
                .flatMap(this::toTemplateDtoWithBindings);
    }

    public Flux<ArtifactSkillDto> listSkills() {
        return skillRepository.findActiveOrderByName()
                .flatMap(this::toSkillDtoWithLatest);
    }

    public Flux<ArtifactSkillVersionDto> listSkillVersions(UUID skillId) {
        return skillRepository.findById(skillId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Навык артефакта не найден: " + skillId)))
                .flatMapMany(skill -> skillVersionRepository.findBySkillIdOrderByCreatedAtDesc(skill.getId()))
                .map(dtoMapper::toDto);
    }

    @Transactional
    public Mono<ArtifactSkillDto> createSkill(UpsertArtifactSkillRequest request) {
        ArtifactSkill skill = ArtifactSkill.builder()
                .key(normalizeKey(request.key()))
                .name(required(request.name(), "name"))
                .description(required(request.description(), "description"))
                .skillType(required(request.skillType(), "skillType").toUpperCase(Locale.ROOT))
                .inputContractJson(jsonMapper.toJson(defaultMap(request.inputContract())))
                .outputContractJson(jsonMapper.toJson(defaultMap(request.outputContract())))
                .status(defaultStatus(request.status(), "EXPERIMENTAL"))
                .scopeType(defaultScope(request.scopeType()))
                .spaceId(request.spaceId())
                .projectId(request.projectId())
                .build();
        return skillRepository.save(skill)
                .flatMap(saved -> upsertSkillVersion(saved, request).then(toSkillDtoWithLatest(saved)));
    }

    @Transactional
    public Mono<ArtifactSkillDto> updateSkill(UUID skillId, UpsertArtifactSkillRequest request) {
        return skillRepository.findById(skillId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Навык артефакта не найден: " + skillId)))
                .flatMap(skill -> {
                    if (hasText(request.key())) {
                        skill.setKey(normalizeKey(request.key()));
                    }
                    if (hasText(request.name())) {
                        skill.setName(request.name().trim());
                    }
                    if (request.description() != null) {
                        skill.setDescription(request.description().trim());
                    }
                    if (hasText(request.skillType())) {
                        skill.setSkillType(request.skillType().trim().toUpperCase(Locale.ROOT));
                    }
                    if (request.inputContract() != null) {
                        skill.setInputContractJson(jsonMapper.toJson(defaultMap(request.inputContract())));
                    }
                    if (request.outputContract() != null) {
                        skill.setOutputContractJson(jsonMapper.toJson(defaultMap(request.outputContract())));
                    }
                    if (hasText(request.status())) {
                        skill.setStatus(request.status().trim().toUpperCase(Locale.ROOT));
                    }
                    if (hasText(request.scopeType())) {
                        skill.setScopeType(defaultScope(request.scopeType()));
                    }
                    if (request.spaceId() != null) {
                        skill.setSpaceId(request.spaceId());
                    }
                    if (request.projectId() != null) {
                        skill.setProjectId(request.projectId());
                    }
                    return skillRepository.save(skill);
                })
                .flatMap(saved -> upsertSkillVersion(saved, request).then(toSkillDtoWithLatest(saved)));
    }

    public Mono<Void> disableSkill(UUID skillId) {
        return skillRepository.findById(skillId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Навык артефакта не найден: " + skillId)))
                .flatMap(skill -> {
                    skill.setStatus("DISABLED");
                    return skillRepository.save(skill);
                })
                .then();
    }

    public Flux<ArtifactValidatorDto> listValidators() {
        return validatorRepository.findActiveOrderByName()
                .map(dtoMapper::toDto);
    }

    public Mono<ArtifactValidatorDto> createValidator(UpsertArtifactValidatorRequest request) {
        ArtifactValidator validator = ArtifactValidator.builder()
                .key(normalizeKey(request.key()))
                .name(required(request.name(), "name"))
                .description(required(request.description(), "description"))
                .validatorType(required(request.validatorType(), "validatorType").toUpperCase(Locale.ROOT))
                .severity(defaultStatus(request.severity(), "MEDIUM"))
                .blocking(Boolean.TRUE.equals(request.blocking()))
                .ruleConfigJson(jsonMapper.toJson(defaultMap(request.ruleConfig())))
                .inputContractJson(jsonMapper.toJson(defaultMap(request.inputContract())))
                .status(defaultStatus(request.status(), "EXPERIMENTAL"))
                .scopeType(defaultScope(request.scopeType()))
                .spaceId(request.spaceId())
                .projectId(request.projectId())
                .build();
        return validatorRepository.save(validator)
                .map(dtoMapper::toDto);
    }

    public Mono<ArtifactValidatorDto> updateValidator(UUID validatorId, UpsertArtifactValidatorRequest request) {
        return validatorRepository.findById(validatorId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Проверка артефакта не найдена: " + validatorId)))
                .flatMap(validator -> {
                    if (hasText(request.key())) {
                        validator.setKey(normalizeKey(request.key()));
                    }
                    if (hasText(request.name())) {
                        validator.setName(request.name().trim());
                    }
                    if (request.description() != null) {
                        validator.setDescription(request.description().trim());
                    }
                    if (hasText(request.validatorType())) {
                        validator.setValidatorType(request.validatorType().trim().toUpperCase(Locale.ROOT));
                    }
                    if (hasText(request.severity())) {
                        validator.setSeverity(request.severity().trim().toUpperCase(Locale.ROOT));
                    }
                    if (request.blocking() != null) {
                        validator.setBlocking(request.blocking());
                    }
                    if (request.ruleConfig() != null) {
                        validator.setRuleConfigJson(jsonMapper.toJson(defaultMap(request.ruleConfig())));
                    }
                    if (request.inputContract() != null) {
                        validator.setInputContractJson(jsonMapper.toJson(defaultMap(request.inputContract())));
                    }
                    if (hasText(request.status())) {
                        validator.setStatus(request.status().trim().toUpperCase(Locale.ROOT));
                    }
                    if (hasText(request.scopeType())) {
                        validator.setScopeType(defaultScope(request.scopeType()));
                    }
                    if (request.spaceId() != null) {
                        validator.setSpaceId(request.spaceId());
                    }
                    if (request.projectId() != null) {
                        validator.setProjectId(request.projectId());
                    }
                    return validatorRepository.save(validator);
                })
                .map(dtoMapper::toDto);
    }

    public Mono<Void> disableValidator(UUID validatorId) {
        return validatorRepository.findById(validatorId)
                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Проверка артефакта не найдена: " + validatorId)))
                .flatMap(validator -> {
                    validator.setStatus("DISABLED");
                    return validatorRepository.save(validator);
                })
                .then();
    }

    public Flux<ArtifactContractDto> listContracts() {
        return contractRepository.findActiveOrderByArtifactType()
                .map(dtoMapper::toDto);
    }

    private Mono<AgentTemplateDto> toTemplateDtoWithBindings(AgentTemplate template) {
        return Mono.zip(
                        skillRepository.findEnabledByTemplateId(template.getId())
                                .map(ArtifactSkill::getKey)
                                .collectList(),
                        validatorRepository.findEnabledByTemplateId(template.getId())
                                .map(ArtifactValidator::getKey)
                                .collectList()
                )
                .map(tuple -> dtoMapper.toDto(template, tuple.getT1(), tuple.getT2()));
    }

    private Mono<Void> syncTemplateBindings(UUID templateId, CreateAgentTemplateRequest request) {
        return Mono.when(
                syncTemplateSkills(templateId, request.skillKeys()),
                syncTemplateValidators(templateId, request.validatorKeys())
        ).then();
    }

    private Mono<Void> syncTemplateSkills(UUID templateId, List<String> skillKeys) {
        if (skillKeys == null) {
            return Mono.empty();
        }
        return databaseClient.sql("DELETE FROM agent_template_skills WHERE template_id = :templateId")
                .bind("templateId", templateId)
                .fetch()
                .rowsUpdated()
                .thenMany(Flux.fromIterable(skillKeys)
                        .filter(this::hasText)
                        .map(this::normalizeKey)
                        .distinct()
                        .index()
                        .concatMap(tuple -> skillRepository.findByKey(tuple.getT2())
                                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Навык артефакта не найден: " + tuple.getT2())))
                                .flatMap(skill -> insertTemplateSkill(templateId, skill, Math.toIntExact(tuple.getT1() * 10L)))))
                .then();
    }

    private Mono<Void> insertTemplateSkill(UUID templateId, ArtifactSkill skill, int sortOrder) {
        return skillVersionRepository.findLatestActiveBySkillId(skill.getId())
                .flatMap(version -> databaseClient.sql("""
                                INSERT INTO agent_template_skills (template_id, skill_id, skill_version_id, sort_order, enabled)
                                VALUES (:templateId, :skillId, :versionId, :sortOrder, TRUE)
                                ON CONFLICT (template_id, skill_id)
                                DO UPDATE SET
                                    skill_version_id = EXCLUDED.skill_version_id,
                                    sort_order = EXCLUDED.sort_order,
                                    enabled = EXCLUDED.enabled
                                """)
                        .bind("templateId", templateId)
                        .bind("skillId", skill.getId())
                        .bind("versionId", version.getId())
                        .bind("sortOrder", sortOrder)
                        .fetch()
                        .rowsUpdated()
                        .then())
                .switchIfEmpty(databaseClient.sql("""
                                INSERT INTO agent_template_skills (template_id, skill_id, sort_order, enabled)
                                VALUES (:templateId, :skillId, :sortOrder, TRUE)
                                ON CONFLICT (template_id, skill_id)
                                DO UPDATE SET
                                    sort_order = EXCLUDED.sort_order,
                                    enabled = EXCLUDED.enabled
                                """)
                        .bind("templateId", templateId)
                        .bind("skillId", skill.getId())
                        .bind("sortOrder", sortOrder)
                        .fetch()
                        .rowsUpdated()
                        .then());
    }

    private Mono<Void> syncTemplateValidators(UUID templateId, List<String> validatorKeys) {
        if (validatorKeys == null) {
            return Mono.empty();
        }
        return databaseClient.sql("DELETE FROM agent_template_validators WHERE template_id = :templateId")
                .bind("templateId", templateId)
                .fetch()
                .rowsUpdated()
                .thenMany(Flux.fromIterable(validatorKeys)
                        .filter(this::hasText)
                        .map(this::normalizeKey)
                        .distinct()
                        .index()
                        .concatMap(tuple -> validatorRepository.findByKey(tuple.getT2())
                                .switchIfEmpty(Mono.error(new ResourceNotFoundException("Проверка артефакта не найдена: " + tuple.getT2())))
                                .flatMap(validator -> insertTemplateValidator(templateId, validator, Math.toIntExact(tuple.getT1() * 10L)))))
                .then();
    }

    private Mono<Void> insertTemplateValidator(UUID templateId, ArtifactValidator validator, int sortOrder) {
        return databaseClient.sql("""
                        INSERT INTO agent_template_validators (template_id, validator_id, sort_order, enabled)
                        VALUES (:templateId, :validatorId, :sortOrder, TRUE)
                        ON CONFLICT (template_id, validator_id)
                        DO UPDATE SET
                            sort_order = EXCLUDED.sort_order,
                            enabled = EXCLUDED.enabled
                        """)
                .bind("templateId", templateId)
                .bind("validatorId", validator.getId())
                .bind("sortOrder", sortOrder)
                .fetch()
                .rowsUpdated()
                .then();
    }

    private Map<String, Object> defaultMap(Map<String, Object> value) {
        return value == null ? Map.of() : value;
    }

    private Mono<Void> upsertSkillVersion(ArtifactSkill skill, UpsertArtifactSkillRequest request) {
        if (request == null || !hasSkillVersionChanges(request)) {
            return Mono.empty();
        }
        String version = hasText(request.version()) ? request.version().trim() : "1.0.0";
        return skillVersionRepository.findBySkillIdAndVersion(skill.getId(), version)
                .flatMap(skillVersion -> saveSkillVersion(skillVersion, skill, request))
                .switchIfEmpty(Mono.defer(() -> {
                    if (!hasText(request.instruction())) {
                        return Mono.error(new IllegalArgumentException("Для новой версии навыка обязательна инструкция."));
                    }
                    ArtifactSkillVersion skillVersion = ArtifactSkillVersion.builder()
                            .skillId(skill.getId())
                            .version(version)
                            .instruction(request.instruction().trim())
                            .build();
                    return saveSkillVersion(skillVersion, skill, request);
                }))
                .then();
    }

    private Mono<ArtifactSkillVersion> saveSkillVersion(
            ArtifactSkillVersion skillVersion,
            ArtifactSkill skill,
            UpsertArtifactSkillRequest request) {

        if (hasText(request.instruction())) {
            skillVersion.setInstruction(request.instruction().trim());
        }
        if (request.examples() != null) {
            skillVersion.setExamplesJson(jsonMapper.toJson(request.examples()));
        }
        if (request.tests() != null) {
            skillVersion.setTestsJson(jsonMapper.toJson(request.tests()));
        }
        if (request.changelog() != null) {
            skillVersion.setChangelog(request.changelog().trim());
        }
        skillVersion.setStatus(skill.getStatus());
        return skillVersionRepository.save(skillVersion);
    }

    private boolean hasSkillVersionChanges(UpsertArtifactSkillRequest request) {
        return hasText(request.instruction())
                || request.examples() != null
                || request.tests() != null
                || request.changelog() != null;
    }

    private Mono<ArtifactSkillDto> toSkillDtoWithLatest(ArtifactSkill skill) {
        return skillVersionRepository.findLatestActiveBySkillId(skill.getId())
                .map(version -> dtoMapper.toDto(skill, version))
                .defaultIfEmpty(dtoMapper.toDto(skill));
    }

    private String defaultStatus(String value, String fallback) {
        return hasText(value) ? value.trim().toUpperCase(Locale.ROOT) : fallback;
    }

    private String defaultScope(String value) {
        return hasText(value) ? value.trim().toUpperCase(Locale.ROOT) : AgentTemplate.SCOPE_GLOBAL;
    }

    private String normalizeKey(String key) {
        String normalized = required(key, "key")
                .trim()
                .toLowerCase(Locale.ROOT)
                .replace('_', '-')
                .replace(' ', '-');
        if (!normalized.matches("^[a-z][a-z0-9-]*$")) {
            throw new IllegalArgumentException("Ключ должен соответствовать шаблону ^[a-z][a-z0-9-]*$");
        }
        return normalized;
    }

    private String required(String value, String field) {
        if (!hasText(value)) {
            throw new IllegalArgumentException("Обязательное поле не заполнено: " + field);
        }
        return value.trim();
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
