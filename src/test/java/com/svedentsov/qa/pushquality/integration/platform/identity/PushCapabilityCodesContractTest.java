package com.svedentsov.qa.pushquality.integration.platform.identity;

import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.pushquality.application.port.identity.PushCapabilityCodes;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PushCapabilityCodesContractTest {

    private static final List<String> PUSH_CAPABILITY_CODES = List.of(
        PushCapabilityCodes.PROFILE_READ,
        PushCapabilityCodes.PROFILE_EDIT,
        PushCapabilityCodes.PROFILE_PUBLISH,
        PushCapabilityCodes.LLM_TRACE_READ,
        PushCapabilityCodes.EVALUATION_READ,
        PushCapabilityCodes.DICTIONARY_EDIT,
        PushCapabilityCodes.PROMPT_EDIT,
        PushCapabilityCodes.EVALUATOR_CREATE,
        PushCapabilityCodes.EVALUATOR_EDIT,
        PushCapabilityCodes.EVALUATOR_ARCHIVE,
        PushCapabilityCodes.EVALUATOR_RESTORE,
        PushCapabilityCodes.EVALUATOR_DELETE,
        PushCapabilityCodes.ANNOTATE
    );

    @Test
    void everyPushCapabilityCodeIsDefinedByTheIamCatalog() {
        assertThat(PUSH_CAPABILITY_CODES).doesNotHaveDuplicates();
        assertThat(IamPermissionCatalog.codes()).containsAll(PUSH_CAPABILITY_CODES);
    }
}
