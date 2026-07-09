package com.svedentsov.qa.orchestration.doctor;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

/**
 * Задает локальный контракт Agent Doctor Audit Event Repository для контура диагностики Agent Doctor.
 */
public interface AgentDoctorAuditEventRepository extends ReactiveCrudRepository<AgentDoctorAuditEvent, UUID> {
    Flux<AgentDoctorAuditEvent> findByDiagnosisIdOrderByCreatedAtDesc(UUID diagnosisId);
}
