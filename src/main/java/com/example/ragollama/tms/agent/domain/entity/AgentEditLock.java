package com.example.ragollama.tms.agent.domain.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_edit_locks")
public class AgentEditLock {

    @Id
    private UUID id;

    private UUID testCaseId;

    // Lock owner
    private String agentName;
    private String lockType; // EDIT, VIEW

    // Lock details
    private String lockToken;
    private OffsetDateTime expiresAt;

    // Lock context
    private String[] lockedFields;
    private String lockReason;

    private OffsetDateTime createdAt;
}
