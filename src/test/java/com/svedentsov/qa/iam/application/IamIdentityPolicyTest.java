package com.svedentsov.qa.iam.application;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IamIdentityPolicyTest {

    private final IamIdentityNormalizer normalizer = new IamIdentityNormalizer();
    private final IamPasswordPolicy passwordPolicy = new IamPasswordPolicy();

    @Test
    void normalizesNfcUsernameAndInternationalEmailDeterministically() {
        assertThat(normalizer.normalizeUsername("  QA.Admin  ")).isEqualTo("qa.admin");
        assertThat(normalizer.normalizeEmail("User@пример.рф"))
                .isEqualTo("user@xn--e1afmkfd.xn--p1ai");
        assertThat(normalizer.normalizeLogin(" QA@LOCAL ")).isEqualTo("qa@local");
    }

    @Test
    void rejectsAmbiguousWhitespaceAndWeakOrIdentityDerivedPasswords() {
        assertThatThrownBy(() -> normalizer.normalizeUsername("qa admin"))
                .isInstanceOf(IamValidationException.class);
        assertThatThrownBy(() -> passwordPolicy.validate("Short1!", "qa", null))
                .isInstanceOf(IamValidationException.class);
        assertThatThrownBy(() -> passwordPolicy.validate(
                "Qa.Admin-is-here-9!", "qa.admin", null
        )).isInstanceOf(IamValidationException.class);
        assertThatThrownBy(() -> passwordPolicy.validate(
                "Password-123456!", "unrelated-user", null
        )).isInstanceOf(IamValidationException.class);
        assertThatThrownBy(() -> passwordPolicy.validate(
                "111111111111111", "unrelated-user", null
        )).isInstanceOf(IamValidationException.class);

        passwordPolicy.validate("Safe-Credential-42!", "qa.admin", "qa@example.test");
    }

    @Test
    void acceptsLongUnicodePassphrasesWithoutCompositionRules() {
        passwordPolicy.validate("длинная фраза для входа", "qa.admin", "qa@example.test");
        passwordPolicy.validate("correct horse battery staple", "qa.admin", "qa@example.test");

        assertThatThrownBy(() -> passwordPolicy.validate(
                "abcdefghijklmn", "qa.admin", "qa@example.test"
        )).isInstanceOf(IamValidationException.class);
    }

    @Test
    void permitsOnlyExplicitAdminLocalBootstrapToBypassPasswordPolicy() {
        passwordPolicy.validateBootstrap("admin", "admin", "admin@localhost.test", true);

        assertThatThrownBy(() -> passwordPolicy.validateBootstrap(
                "admin", "admin", "admin@localhost.test", false
        )).isInstanceOf(IamValidationException.class);
        assertThatThrownBy(() -> passwordPolicy.validateBootstrap(
                "admin", "another-admin", "admin@localhost.test", true
        )).isInstanceOf(IamValidationException.class);
        assertThatThrownBy(() -> passwordPolicy.validateBootstrap(
                "root", "admin", "admin@localhost.test", true
        )).isInstanceOf(IamValidationException.class);
    }

    @Test
    void generatedTemporaryCredentialAlwaysMeetsStructuralPolicy() {
        String credential = new TemporaryCredentialGenerator().generate();
        assertThat(credential).hasSize(24);
        passwordPolicy.validate(credential, "unrelated-user", "unrelated@example.test");
    }
}
