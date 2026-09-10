package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.PushInput;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** The input-only CSV boundary shared by dataset execution and mapping preview. */
public final class PushDatasetInputCsvWriter {
    public static final String VERSION = "push-dataset-input-csv-v1";

    private PushDatasetInputCsvWriter() { }

    public static byte[] write(List<PushInput> inputs) {
        StringBuilder csv = new StringBuilder(
            "id,insight_title,insight_description,push_title,push_text\r\n"
        );
        for (PushInput input : Objects.requireNonNull(inputs, "inputs")) {
            Objects.requireNonNull(input, "input");
            csv.append(quoted(subject(input)))
                .append(',').append(quoted(input.insightTitle()))
                .append(',').append(quoted(input.insightDescription()))
                .append(',').append(quoted(input.title()))
                .append(',').append(quoted(input.body()))
                .append("\r\n");
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String subject(PushInput input) {
        if (input.id() != null && !input.id().isBlank()) return input.id();
        String group = input.subjectGroupKey();
        if (group == null || group.isBlank()) return null;
        return "dataset-" + UUID.nameUUIDFromBytes(
            ("push-dataset-subject:" + group).getBytes(StandardCharsets.UTF_8)
        );
    }

    private static String quoted(String value) {
        return '"' + (value == null ? "" : value).replace("\"", "\"\"") + '"';
    }
}
