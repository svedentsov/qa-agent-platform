package com.svedentsov.qa.shared.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.dto.PromptUsageDto;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.Test;
import org.springframework.core.convert.TypeDescriptor;
import org.springframework.core.convert.support.GenericConversionService;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class R2dbcPersistenceConfigTest {

    @Test
    @SuppressWarnings("unchecked")
    void r2dbcConversionsReadAndWritePromptUsagesJson() {
        PromptUsageDto usage = new PromptUsageDto(
                UUID.randomUUID(),
                "Helper",
                Map.of("target", "chat"),
                "abc123",
                "insert"
        );
        GenericConversionService conversionService = new GenericConversionService();
        new R2dbcPersistenceConfig(new ObjectMapper())
                .r2dbcCustomConversions()
                .registerConvertersIn(conversionService);

        TypeDescriptor promptUsageListType = TypeDescriptor.collection(
                List.class,
                TypeDescriptor.valueOf(PromptUsageDto.class)
        );

        Json json = (Json) conversionService.convert(
                List.of(usage),
                promptUsageListType,
                TypeDescriptor.valueOf(Json.class)
        );
        assertNotNull(json);

        List<PromptUsageDto> restored = (List<PromptUsageDto>) conversionService.convert(
                json,
                TypeDescriptor.valueOf(Json.class),
                promptUsageListType
        );

        assertEquals(List.of(usage), restored);
    }
}
