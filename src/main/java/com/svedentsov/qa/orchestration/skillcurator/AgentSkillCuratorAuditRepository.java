package com.svedentsov.qa.orchestration.skillcurator;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import java.util.UUID;

/**
 * R2DBC-репозиторий audit-событий Agent Skill Curator.
 */
public interface AgentSkillCuratorAuditRepository extends ReactiveCrudRepository<AgentSkillCuratorAuditEvent, UUID> {
}
