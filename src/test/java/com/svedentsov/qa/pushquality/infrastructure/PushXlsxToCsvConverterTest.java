package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushUploadSource;
import com.svedentsov.qa.pushquality.domain.PushCsvContractException;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import reactor.core.publisher.Flux;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushXlsxToCsvConverterTest {

    private static final List<String> SHARED_STRINGS = List.of(
        "id",
        "insight_title",
        "insight_description",
        "push_title",
        "push_text",
        "Категория",
        "deeplink",
        "Column1",
        "Интерес к чаю",
        "Пользователь несколько раз смотрел чай",
        "Чай со скидкой",
        "Для вас, сегодня",
        "promo",
        "app://catalog/tea",
        "notes"
    );

    @Test
    void convertsSharedStringsAndTrimsExpandedHeaderOnlyColumns()
        throws Exception {
        byte[] xlsx = workbook(dataWorksheet(false));

        byte[] csv = new PushXlsxToCsvConverter().convert(xlsx);
        Preflight preflight = new ApacheCommonsPushCsvParser().preflight(
            new ByteArrayInputStream(csv)
        );

        assertThat(preflight.totalRows()).isEqualTo(1);
        assertThat(preflight.headers()).containsExactly(
            "id",
            "insight_title",
            "insight_description",
            "push_title",
            "push_text",
            "Категория",
            "deeplink"
        );
        assertThat(preflight.previewRows().getFirst())
            .containsEntry("id", "3305742")
            .containsEntry("push_text", "Для вас, сегодня")
            .containsEntry("deeplink", "app://catalog/tea")
            .doesNotContainKey("Column1");
    }

    @Test
    void normalizerFeedsXlsxIntoTheExistingCsvPreflight() throws Exception {
        byte[] xlsx = workbook(dataWorksheet(false));
        PushUploadSource source = new PushUploadSource(
            "pushes.xlsx",
            Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(xlsx))
        );

        PushUploadSource normalized = new XlsxAwarePushUploadNormalizer()
            .normalize(source)
            .block();
        DataBuffer buffer = DataBufferUtils.join(
            Flux.from(normalized.content())
        ).block();
        byte[] csv;
        try {
            csv = new byte[buffer.readableByteCount()];
            buffer.read(csv);
        } finally {
            DataBufferUtils.release(buffer);
        }

        Preflight preflight = new ApacheCommonsPushCsvParser().preflight(
            new ByteArrayInputStream(csv)
        );
        assertThat(preflight.totalRows()).isEqualTo(1);
        assertThat(preflight.headers()).hasSize(7);
    }

    @Test
    void preservesARealCustomHeaderEvenWhenItsColumnIsEmpty() throws Exception {
        String worksheet = dataWorksheet(false).replace(
            sharedCell("XFD1", 7),
            sharedCell("H1", 14) + sharedCell("XFD1", 7)
        );

        byte[] csv = new PushXlsxToCsvConverter().convert(
            workbook(worksheet)
        );
        Preflight preflight = new ApacheCommonsPushCsvParser().preflight(
            new ByteArrayInputStream(csv)
        );

        assertThat(preflight.headers()).containsExactly(
            "id",
            "insight_title",
            "insight_description",
            "push_title",
            "push_text",
            "Категория",
            "deeplink",
            "notes"
        );
        assertThat(preflight.previewRows().getFirst())
            .containsEntry("notes", "");
    }

    @Test
    void rejectsFormulaCellsInsteadOfExecutingThem() throws Exception {
        byte[] xlsx = workbook(dataWorksheet(true));

        assertThatThrownBy(() -> new PushXlsxToCsvConverter().convert(xlsx))
            .isInstanceOf(PushCsvContractException.class)
            .extracting(error -> ((PushCsvContractException) error).code())
            .isEqualTo("XLSX_FORMULA_UNSUPPORTED");
    }

    private static byte[] workbook(String worksheet) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            entry(zip, "[Content_Types].xml", """
                <?xml version="1.0" encoding="UTF-8"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                  <Default Extension="xml" ContentType="application/xml"/>
                  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
                  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                  <Override PartName="/xl/sharedStrings.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml"/>
                </Types>
                """);
            entry(zip, "xl/workbook.xml", """
                <?xml version="1.0" encoding="UTF-8"?>
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                    xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <sheets><sheet name="Input" sheetId="1" r:id="rId1"/></sheets>
                </workbook>
                """);
            entry(zip, "xl/_rels/workbook.xml.rels", """
                <?xml version="1.0" encoding="UTF-8"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                </Relationships>
                """);
            entry(zip, "xl/sharedStrings.xml", sharedStrings());
            entry(zip, "xl/worksheets/sheet1.xml", worksheet);
        }
        return bytes.toByteArray();
    }

    private static String dataWorksheet(boolean formula) {
        String pushTitleCell = formula
            ? "<c r=\"D2\"><f>1+1</f><v>2</v></c>"
            : sharedCell("D2", 10);
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <dimension ref="A1:XFD2"/>
              <sheetData>
                <row r="1" spans="1:16384">
                  %s%s%s%s%s%s%s%s
                </row>
                <row r="2">
                  <c r="A2"><v>3305742</v></c>%s%s%s%s%s%s
                </row>
              </sheetData>
            </worksheet>
            """.formatted(
            sharedCell("A1", 0),
            sharedCell("B1", 1),
            sharedCell("C1", 2),
            sharedCell("D1", 3),
            sharedCell("E1", 4),
            sharedCell("F1", 5),
            sharedCell("G1", 6),
            sharedCell("XFD1", 7),
            sharedCell("B2", 8),
            sharedCell("C2", 9),
            pushTitleCell,
            sharedCell("E2", 11),
            sharedCell("F2", 12),
            sharedCell("G2", 13)
        );
    }

    private static String sharedStrings() {
        StringBuilder xml = new StringBuilder("""
            <?xml version="1.0" encoding="UTF-8"?>
            <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
            """);
        SHARED_STRINGS.forEach(value -> xml
            .append("<si><t>")
            .append(escape(value))
            .append("</t></si>"));
        return xml.append("</sst>").toString();
    }

    private static String sharedCell(String reference, int index) {
        return "<c r=\"" + reference + "\" t=\"s\"><v>"
            + index + "</v></c>";
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;");
    }

    private static void entry(
        ZipOutputStream zip,
        String name,
        String content
    ) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
