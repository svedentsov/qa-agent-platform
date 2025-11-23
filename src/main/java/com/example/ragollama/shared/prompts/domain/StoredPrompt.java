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
    @JsonIgnore
    @Builder.Default
    private boolean isNew = false; // По умолчанию считаем существующим, если загружаем из БД

    @Override
    public String getId() {
        return name;
    }

    @Override
    @JsonIgnore
    public boolean isNew() {
        return isNew;
    }

    // Статический метод-фабрика для создания новой сущности, которая должна быть вставлена (INSERT)
    public static StoredPrompt createNew(String name, String content) {
        StoredPrompt prompt = new StoredPrompt();
        prompt.setName(name);
        prompt.setContent(content);
        prompt.setNew(true);
        return prompt;
    }

    // Статический метод для обновления
    public static StoredPrompt forUpdate(String name, String content) {
        StoredPrompt prompt = new StoredPrompt();
        prompt.setName(name);
        prompt.setContent(content);
        prompt.setNew(false);
        return prompt;
    }
}
