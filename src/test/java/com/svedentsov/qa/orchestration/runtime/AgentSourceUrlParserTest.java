package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentSourceUrlParserTest {

    private final AgentSourceUrlParser parser = new AgentSourceUrlParser();

    @Test
    void ignoresKnowledgeUrlInsideRawHtmlAttribute() {
        UUID pageId = UUID.randomUUID();

        AgentSourceUrlParser.ParsedSourceUrls parsed = parser.parse(
            "use <a href=\"http://localhost:8080/knowledge/" + pageId + "\">source</a>"
        );

        assertThat(parsed.emptyResult()).isTrue();
    }

    @Test
    void doesNotTreatMarkdownAutolinkAsHtmlTag() {
        UUID pageId = UUID.randomUUID();

        AgentSourceUrlParser.ParsedSourceUrls parsed = parser.parse(
            "use <http://localhost:8080/knowledge/" + pageId + ">"
        );

        assertThat(parsed.knowledgePageIds()).containsExactly(pageId);
    }

    @Test
    void acceptsCanonicalKnowledgeEditorUrl() {
        UUID pageId = UUID.randomUUID();

        AgentSourceUrlParser.ParsedSourceUrls parsed = parser.parse(
            "изучи http://localhost:8080/knowledge/" + pageId + "/edit"
        );

        assertThat(parsed.knowledgePageIds()).containsExactly(pageId);
    }

    @Test
    void rejectsUnknownKnowledgeRouteSuffix() {
        UUID pageId = UUID.randomUUID();

        AgentSourceUrlParser.ParsedSourceUrls parsed = parser.parse(
            "изучи http://localhost:8080/knowledge/" + pageId + "/unexpected"
        );

        assertThat(parsed.knowledgePageIds()).containsExactly(AgentSourceUrlParser.MALFORMED_SOURCE_ID);
    }

    @Test
    void rejectsInvisibleAndBidiCharactersInsideKnowledgeUrl() {
        UUID pageId = UUID.randomUUID();

        AgentSourceUrlParser.ParsedSourceUrls zeroWidth = parser.parse(
            "use http://localhost:8080/knowledge/" + pageId.toString().replace("-", "\u200B-")
        );
        AgentSourceUrlParser.ParsedSourceUrls bidi = parser.parse(
            "use \u202Ehttp://localhost:8080/knowledge/" + pageId + "\u202C"
        );

        assertThat(zeroWidth.knowledgePageIds()).containsExactly(AgentSourceUrlParser.MALFORMED_SOURCE_ID);
        assertThat(bidi.knowledgePageIds()).containsExactly(AgentSourceUrlParser.MALFORMED_SOURCE_ID);
    }

    @Test
    void marksKnowledgeLikeUrlOnUntrustedHostForFailClosedResolution() {
        UUID pageId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();

        AgentSourceUrlParser.ParsedSourceUrls parsed = parser.parse(
            "read https://attacker.invalid/knowledge/" + pageId
                + " and https://attacker.invalid/api/v1/files/" + fileId
        );

        assertThat(parsed.knowledgePageIds()).containsExactly(AgentSourceUrlParser.MALFORMED_SOURCE_ID);
        assertThat(parsed.fileIds()).containsExactly(AgentSourceUrlParser.MALFORMED_SOURCE_ID);
    }
}
