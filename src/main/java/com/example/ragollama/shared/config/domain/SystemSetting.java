package com.example.ragollama.shared.config.domain;

import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.domain.Persistable;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("system_settings")
public class SystemSetting implements Persistable<String> {

    @Id
    @Column("setting_key")
    private String key;

    @Column("setting_value")
    private String value;

    private String description;

    @LastModifiedDate
    private OffsetDateTime updatedAt;

    @org.springframework.data.annotation.Transient
    private boolean isNew;

    @Override
    public String getId() {
        return key;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }
}
