package com.svedentsov.qa.ingestion;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ContentExtractionServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void extractContentConvertsIsolatedParserXhtmlToMarkdown() throws Exception {
        Path docx = tempDir.resolve("formatted.docx");
        Files.writeString(docx, "untrusted binary placeholder");
        ContentExtractionService service = new ContentExtractionService((path, mimeType) -> """
                <html><body>
                  <h1>Release checklist</h1>
                  <p>Run <strong>smoke</strong> and <em>regression</em></p>
                  <table>
                    <tr><th>Area</th><th>Owner</th></tr>
                    <tr><td>API</td><td>QA</td></tr>
                  </table>
                </body></html>
                """);

        String content = service.extractContent(
                docx,
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        );

        assertThat(content).contains("# Release checklist");
        assertThat(content).contains("Run **smoke** and *regression*");
        assertThat(content).contains("| Area | Owner |");
        assertThat(content).contains("| API | QA |");
    }

    @Test
    void extractContentConvertsJsonWithHtmlBreaksToFencedCodeBlock() throws Exception {
        Path json = tempDir.resolve("payload.txt");
        Files.writeString(json, "{<br>\"header\": {<br>\"evtType\": \"BusinessEvent\"<br>}<br>}");
        ContentExtractionService service = new ContentExtractionService((path, mimeType) -> {
            throw new AssertionError("Plain text must not be sent to the document parser");
        });

        String content = service.extractContent(json, "text/plain");

        assertThat(content).startsWith("```json");
        assertThat(content).contains("\"evtType\": \"BusinessEvent\"");
        assertThat(content).doesNotContain("<br>");
        assertThat(content).endsWith("```");
    }

    @Test
    void extractContentKeepsDocxTableCellBreaksCompatibleWithMarkdownTransformer() throws Exception {
        Path docx = tempDir.resolve("table-cell-breaks.docx");
        Files.writeString(docx, "untrusted binary placeholder");
        ContentExtractionService service = new ContentExtractionService((path, mimeType) -> """
                <html><body><table>
                  <tr><th>Payload</th></tr>
                  <tr><td><p>{</p><p>"evtType": "BusinessEvent"</p><p>}</p></td></tr>
                </table></body></html>
                """);

        String content = service.extractContent(
                docx,
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        );

        assertThat(content).contains("{\\n\"evtType\": \"BusinessEvent\"\\n}");
        assertThat(content).doesNotContain("<br>");
    }
}
