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

        // 1. Обработка макросов кода (Confluence Code Block)
        // Они выглядят как <ac:structured-macro ac:name="code">...
        doc.select("ac|structured-macro[ac:name=code]").forEach(macro -> {
            String codeContent = macro.select("ac|plain-text-body").text();
            // Пытаемся найти язык
            String language = "";
            Element langParam = macro.select("ac|parameter[ac:name=language]").first();
            if (langParam != null) {
                language = langParam.text();
            }
            macro.replaceWith(new Element("pre").text("```" + language + "\n" + codeContent + "\n```"));
        });

        // 2. Обработка таблиц
        // Преобразуем HTML таблицы в Markdown-подобный вид (упрощенно)
        doc.select("table").forEach(table -> {
            StringBuilder mdTable = new StringBuilder("\n");
            Elements rows = table.select("tr");

            // Обработка заголовков
            if (!rows.isEmpty()) {
                Element headerRow = rows.get(0);
                String headerLine = headerRow.select("th, td").stream()
                        .map(cell -> "| " + cell.text() + " ")
                        .collect(Collectors.joining()) + "|";
                mdTable.append(headerLine).append("\n");

                // Разделитель
                String separator = headerRow.select("th, td").stream()
                        .map(c -> "|---")
                        .collect(Collectors.joining()) + "|";
                mdTable.append(separator).append("\n");

                // Данные
                for (int i = 1; i < rows.size(); i++) {
                    String dataLine = rows.get(i).select("td").stream()
                            .map(cell -> "| " + cell.text() + " ")
                            .collect(Collectors.joining()) + "|";
                    mdTable.append(dataLine).append("\n");
                }
            }
            table.replaceWith(new Element("div").text(mdTable.toString()));
        });

        // 3. Обработка заголовков
        for (int i = 1; i <= 6; i++) {
            String hash = "#".repeat(i);
            doc.select("h" + i).forEach(h -> h.prepend(hash + " "));
        }

        // 4. Очистка от служебных тегов Confluence
        doc.select("ac|*").remove(); // Удаляем остальные макросы
        doc.select("ri|*").remove(); // Удаляем ссылки на ресурсы

        // Финальная зачистка: preserveLineBreaks делает текст читаемым
        doc.outputSettings(new Document.OutputSettings().prettyPrint(false));

        // Jsoup.text() склеивает все в одну строку. Используем html() с заменой <br> и <p>
        String html = doc.body().html();

        return html
                .replaceAll("<br\\s*/?>", "\n")
                .replaceAll("</p>", "\n\n")
                .replaceAll("<[^>]+>", "") // Удаляем все оставшиеся теги
                .replaceAll("&nbsp;", " ")
                .replaceAll("&lt;", "<")
                .replaceAll("&gt;", ">")
                .replaceAll("&amp;", "&")
                .trim();
    }
}
