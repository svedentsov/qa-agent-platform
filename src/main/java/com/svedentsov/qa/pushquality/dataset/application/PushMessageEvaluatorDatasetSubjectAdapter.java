package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.FieldKind;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.InputField;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.VersionedSubjectSchema;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.reference;

/** The first production adapter for the common dataset catalog and workspace. */
@Component
public final class PushMessageEvaluatorDatasetSubjectAdapter
    implements VersionedDatasetSubjectAdapter {

    public static final String SUBJECT_TYPE = "PUSH_MESSAGE_EVALUATOR";
    public static final int ADAPTER_VERSION = 1;

    private static final VersionedSubjectSchema SCHEMA = new VersionedSubjectSchema(
        SUBJECT_TYPE,
        ADAPTER_VERSION,
        reference("push-dataset-input-v1", 1),
        reference("push-message-expected-output", 1),
        reference("push-dataset-oracle-v1", 1),
        reference("push-message-metrics", 1),
        List.of(
            new InputField("title", FieldKind.TEXT, true, 32_768),
            new InputField("body", FieldKind.TEXTAREA, true, 32_768),
            new InputField("insightTitle", FieldKind.TEXT, false, 32_768),
            new InputField("insightDescription", FieldKind.TEXTAREA, false, 32_768)
        )
    );

    @Override
    public VersionedSubjectSchema subjectSchema() {
        return SCHEMA;
    }
}
