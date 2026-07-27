package com.svedentsov.qa.issues.application.service;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class IssueChatDefectPrivilegeMigrationContractTest {

    @Test
    void migrationExtendsOwnerOnlyReconciliationWithExactRuntimeAllowlist() throws Exception {
        String sql = Files.readString(Path.of(
                "src/main/resources/db/migration/"
                        + "V464__Reconcile_chat_issue_defect_function_privileges.sql"
        ));

        assertThat(sql)
                .contains("reconcile_application_security_definer_privileges_v430")
                .contains("SECURITY INVOKER")
                .contains("prepare_agent_chat_issue_defect_preview")
                .contains("confirm_agent_chat_issue_defect_preview")
                .contains("PERFORM public.reconcile_application_security_definer_privileges_v430()")
                .contains("REVOKE ALL ON FUNCTION %s FROM PUBLIC")
                .contains("GRANT EXECUTE ON FUNCTION %s TO qa_runtime")
                .contains("has_function_privilege(")
                .contains("protected_role = 'qa_runtime'")
                .contains("SELECT reconcile_application_security_definer_privileges()")
                .doesNotContain("\nSECURITY DEFINER\n");
    }
}
