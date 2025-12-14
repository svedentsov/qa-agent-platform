package com.example.ragollama.crawler.confluence.tool;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.stereotype.Component;

import java.util.stream.Collectors;

@Component
public class ConfluenceToMarkdownConverter {

    public String convert(String xhtml) {
        if (xhtml == null || xhtml.isBlank()) return "";

        Document doc = Jsoup.parseBodyFragment(xhtml);

        // 1. Обработка макросов кода
        doc.select("ac|structured-macro[ac:name=code]").forEach(macro -> {
            String codeContent = macro.select("ac|plain-text-body").text();
            String language = "";
            Element langParam = macro.select("ac|parameter[ac:name=language]").first();
            if (langParam != null) {
                language = langParam.text();
            }
            macro.replaceWith(new Element("pre").text("\n```" + language + "\n" + codeContent + "\n```\n"));
        });

        // 2. Обработка таблиц в Markdown
        doc.select("table").forEach(table -> {
            StringBuilder mdTable = new StringBuilder("\n");
            Elements rows = table.select("tr");

            if (!rows.isEmpty()) {
                Element headerRow = rows.get(0);
                String headerLine = headerRow.select("th, td").stream()
                        .map(cell -> "| " + cell.text() + " ")
                        .collect(Collectors.joining()) + "|";
                mdTable.append(headerLine).append("\n");

                String separator = headerRow.select("th, td").stream()
                        .map(c -> "|---")
                        .collect(Collectors.joining()) + "|";
                mdTable.append(separator).append("\n");

                for (int i = 1; i < rows.size(); i++) {
                    String dataLine = rows.get(i).select("td").stream()
                            .map(cell -> "| " + cell.text() + " ")
                            .collect(Collectors.joining()) + "|";
                    mdTable.append(dataLine).append("\n");
                }
            }
            table.replaceWith(new Element("div").text(mdTable.toString()));
        });

        // 3. Заголовки
        for (int i = 1; i <= 6; i++) {
            String hash = "#".repeat(i);
            doc.select("h" + i).forEach(h -> h.prepend("\n" + hash + " "));
        }

        // Очистка служебных тегов
        doc.select("ac|*").remove();
        doc.select("ri|*").remove();

        doc.outputSettings(new Document.OutputSettings().prettyPrint(false));

        return doc.body().html()
                .replaceAll("<br\\s*/?>", "\n")
                .replaceAll("</p>", "\n\n")
                .replaceAll("<[^>]+>", "")
                .replaceAll("&nbsp;", " ")
                .replaceAll("&lt;", "<")
                .replaceAll("&gt;", ">")
                .replaceAll("&amp;", "&")
                .trim();
    }
}
