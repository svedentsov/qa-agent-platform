package com.svedentsov.qa.agentops.domain.alerting.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Table("alert_notifications")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AlertNotification {

    @Id
    private UUID id;

    @Column("alert_id")
    private UUID alertId;

    @Column("channel")
    private String channel;

    @Column("recipient")
    private String recipient;

    @Column("status")
    private String status;

    @Column("error_message")
    private String errorMessage;

    @Column("sent_at")
    private OffsetDateTime sentAt;
}
