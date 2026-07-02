package com.svedentsov.qa.skills.application;

import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillFileRequest;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkillValidationServiceTest {

    private final SkillValidationService service = new SkillValidationService();

    @Test
    void validatesSkillMdAndExtractsMetadata() {
        String skillMd = """
                ---
                name: review-helper
                description: Use for strict reviews.
                version: 2
                ---

                # Review Helper

                ## Instructions
                Check edge cases.
                """;

        SkillValidationService.SkillValidation validation = service.validateSkillMd(skillMd);
        SkillValidationService.ParsedSkillMetadata metadata = service.parseMetadata(skillMd, "fallback");

        assertEquals("valid", validation.status());
        assertEquals("review-helper", metadata.name());
        assertEquals("Use for strict reviews.", metadata.description());
        assertEquals("2", metadata.version());
    }

    @Test
    void warnsWhenSkillDoesNotExplainWhenToUse() {
        SkillValidationService.SkillValidation validation = service.validateSkillMd("# Review\n\nDo things.");

        assertEquals("warning", validation.status());
        assertTrue(validation.messages().getFirst().contains("условиями применения"));
    }

    @Test
    void rejectsUnsafeMarkdownAndPaths() {
        SkillValidationService.SkillValidation validation = service.validateSkillMd("# Bad\n\n<script>alert(1)</script>");

        assertEquals("invalid", validation.status());
        assertTrue(validation.messages().getFirst().contains("небезопасный HTML"));
        ResponseStatusException traversal = assertThrows(ResponseStatusException.class, () -> service.validateFiles(List.of(
                new SkillFileRequest("../secret.txt", "text/plain", "secret", false)
        )));
        assertTrue(traversal.getReason().contains("Небезопасный путь вспомогательного файла"));
        ResponseStatusException backslash = assertThrows(ResponseStatusException.class, () -> service.validateFiles(List.of(
                new SkillFileRequest("nested\\secret.txt", "text/plain", "secret", false)
        )));
        assertTrue(backslash.getReason().contains("Небезопасный путь вспомогательного файла"));
    }
}
