package com.svedentsov.qa.skills.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.skills.api.dto.SkillDtos.ImportPreviewRequest;
import com.svedentsov.qa.skills.api.dto.SkillDtos.ImportPreviewResponse;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkillImportServiceTest {

    private final SkillImportService service = new SkillImportService(
            new ObjectMapper(),
            new SkillValidationService(),
            null
    );

    @Test
    void blocksNonHttpsPreviewUrls() {
        ImportPreviewResponse response = service.preview(new ImportPreviewRequest("http://github.com/acme/repo/tree/main/skill"))
                .block();

        assertTrue(response.blocked());
        assertEquals("URL_BLOCKED", response.errorCode());
    }

    @Test
    void blocksUnsupportedHostsBeforeFetching() {
        ImportPreviewResponse response = service.preview(new ImportPreviewRequest("https://example.com/SKILL.md"))
                .block();

        assertTrue(response.blocked());
        assertEquals("UNSUPPORTED_SOURCE", response.errorCode());
    }
}
