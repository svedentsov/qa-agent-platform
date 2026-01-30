package com.example.ragollama.shared.prompts.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.annotation.Transient;
import org.springframework.data.domain.Persistable;
import org.springframework.data.relational.core.mapping.Table;

import java.time.OffsetDateTime;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("stored_prompts")
public class StoredPrompt implements Persistable<String> {

    @Id
    private String name;

    private String content;

    @LastModifiedDate
    private OffsetDateTime updatedAt;

    @Transient
    @Builder.Default
    private boolean isNew = false;

    @Override
    @JsonIgnore
    public String getId() {
        return name;
    }

    @Override
    @JsonIgnore
    public boolean isNew() {
        return isNew;
    }

    public static StoredPrompt createNew(String name, String content) {
        return StoredPrompt.builder()
                .name(name)
                .content(content)
                .isNew(true)
                .build();
    }

    public static StoredPrompt forUpdate(String name, String content) {
        return StoredPrompt.builder()
                .name(name)
                .content(content)
                .isNew(false)
                .build();
    }
}
