package com.example.ragollama.integrations.domain;

import io.r2dbc.postgresql.codec.Json;
import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("integrations")
public class IntegrationConfig {

    @Id
    private UUID id;

    private String name;
    private IntegrationType type;
    private String baseUrl;
    private String description;

    private AuthMethod authMethod;
    private String username;

    @Column("encrypted_token")
    private String encryptedToken;

    private String syncFrequency;
    private Integer maxArtifacts;
    private LocalDate syncStartDate;

    private boolean isActive;
    private String accessRoles;

    @Column("custom_params")
    private Json customParams;

    // Поле для связи с коллекцией базы знаний
    @Column("target_collection_id")
    private UUID targetCollectionId;

    @CreatedDate
    private OffsetDateTime createdAt;

    @LastModifiedDate
    private OffsetDateTime updatedAt;

    public enum IntegrationType {
        JIRA, CONFLUENCE, GITHUB, JENKINS, CUSTOM
    }

    public enum AuthMethod {
        BASIC, BEARER, API_KEY, OAUTH2, NONE
    }
}
