package com.svedentsov.qa.ingestion;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ContentExtractionServiceTest {

    private final ContentExtractionService service = new ContentExtractionService();

    @TempDir
    Path tempDir;

    @Test
    void extractContentConvertsDocxFormattingToMarkdown() throws Exception {
        Path docx = tempDir.resolve("formatted.docx");

        try (XWPFDocument document = new XWPFDocument();
             OutputStream output = Files.newOutputStream(docx)) {
            XWPFParagraph heading = document.createParagraph();
            heading.setStyle("Heading1");
            heading.createRun().setText("Release checklist");

            XWPFParagraph paragraph = document.createParagraph();
            paragraph.createRun().setText("Run ");

            XWPFRun bold = paragraph.createRun();
            bold.setBold(true);
            bold.setText("smoke");

            paragraph.createRun().setText(" and ");

            XWPFRun italic = paragraph.createRun();
            italic.setItalic(true);
            italic.setText("regression");

            XWPFTable table = document.createTable(2, 2);
            table.getRow(0).getCell(0).setText("Area");
            table.getRow(0).getCell(1).setText("Owner");
            table.getRow(1).getCell(0).setText("API");
            table.getRow(1).getCell(1).setText("QA");

            document.write(output);
        }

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

        String content = service.extractContent(json, "text/plain");

        assertThat(content).startsWith("```json");
        assertThat(content).contains("\"evtType\": \"BusinessEvent\"");
        assertThat(content).doesNotContain("<br>");
        assertThat(content).endsWith("```");
    }

    @Test
    void extractContentKeepsDocxTableCellBreaksCompatibleWithMarkdownTransformer() throws Exception {
        Path docx = tempDir.resolve("table-cell-breaks.docx");

        try (XWPFDocument document = new XWPFDocument();
             OutputStream output = Files.newOutputStream(docx)) {
            XWPFTable table = document.createTable(2, 1);
            table.getRow(0).getCell(0).setText("Payload");

            XWPFTableCell cell = table.getRow(1).getCell(0);
            cell.removeParagraph(0);
            cell.addParagraph().createRun().setText("{");
            cell.addParagraph().createRun().setText("\"evtType\": \"BusinessEvent\"");
            cell.addParagraph().createRun().setText("}");

            document.write(output);
        }

        String content = service.extractContent(
                docx,
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        );

        assertThat(content).contains("{\\n\"evtType\": \"BusinessEvent\"\\n}");
        assertThat(content).doesNotContain("<br>");
    }
}
