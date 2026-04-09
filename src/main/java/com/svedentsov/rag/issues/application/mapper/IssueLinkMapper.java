package com.svedentsov.rag.issues.application.mapper;

import com.svedentsov.rag.issues.api.dto.IssueLinkDto;
import com.svedentsov.rag.issues.domain.entity.IssueLink;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;

/**
 * Маппер для связей задач.
 */
@Mapper(componentModel = "spring")
public interface IssueLinkMapper {

    @Mapping(target = "createdAt", qualifiedByName = "offsetToLocal")
    IssueLinkDto toDto(IssueLink entity);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "createdAt", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    IssueLink toEntity(IssueLinkDto dto);

    @Named("offsetToLocal")
    default LocalDateTime offsetToLocal(OffsetDateTime offsetDateTime) {
        return offsetDateTime != null ? offsetDateTime.toLocalDateTime() : null;
    }
}
