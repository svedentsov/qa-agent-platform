package com.svedentsov.qa.orchestration.runtime.source.tool;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class SourceToolContentRepositoryTest {

    @Test
    void liveAclPredicateIncludesRevocableSpaceMembership() throws Exception {
        Class<?> aclSql = Class.forName(
                "com.svedentsov.qa.orchestration.runtime.source.tool.SourceToolContentRepository$AclSql"
        );
        var factory = aclSql.getDeclaredMethod(
                "from",
                com.svedentsov.qa.shared.security.RequestIdentity.class
        );
        factory.setAccessible(true);
        Object value = factory.invoke(null, com.svedentsov.qa.shared.security.RequestIdentity.authenticated(
                "member", java.util.UUID.randomUUID().toString(), java.util.List.of(), java.util.List.of(),
                java.util.List.of(), java.util.List.of()
        ));
        var predicate = aclSql.getDeclaredMethod("predicate");
        predicate.setAccessible(true);

        assertThat((String) predicate.invoke(value))
                .contains("knowledge_space_memberships", "membership.revoked_at IS NULL");
    }

    @Test
    void utf8BoundNeverSplitsCodePointsOrExceedsByteAndCharacterBudgets() {
        String value = "A😀Б-C";

        String byBytes = SourceToolContentRepository.truncateUtf8(value, 5, 10);
        String byCharacters = SourceToolContentRepository.truncateUtf8(value, 100, 2);

        assertThat(byBytes).isEqualTo("A😀");
        assertThat(byBytes.getBytes(StandardCharsets.UTF_8)).hasSize(5);
        assertThat(byCharacters).isEqualTo("A😀");
        assertThat(byCharacters.codePointCount(0, byCharacters.length())).isEqualTo(2);
    }
}
