package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.*;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.*;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.DictionaryEntry;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;

/** Cache identity is a prompt projection, not a complete private-artifact digest. */
class PushSemanticTaskInputFingerprintTest {
    private final UUID version=UUID.randomUUID(), entry=UUID.randomUUID();
    private final EvaluatorRuleGroup group=EvaluatorRuleGroup.valueOf("STYLE");

    private EvaluatorReferenceMaterial material(UUID id, String term, UUID versionId, String digest) {
        return new EvaluatorReferenceMaterial(ReferenceType.values()[0],null,null,EvaluatorReferenceSource.PROJECT,
            versionId.toString(),digest,EvaluatorReferenceContentState.AVAILABLE,1,1,false,
            List.of(new DictionaryEntry(id,term,null,null)));
    }
    private String fingerprint(String itemRef, String code, EvaluatorReferenceMaterial reference) {
        var content=new SemanticContentItem("source-item","a".repeat(64),"Заголовок","Описание",List.of());
        var item=new ConfigurableEvaluatorItem(itemRef,content.contentHash(),EvaluatorRuleCode.of(code,group),content,
            List.of(new EvidenceSpan(SemanticContentField.TITLE,0,9,"Заголовок")),List.of(reference),List.of());
        return PushSemanticTaskInputFingerprint.digest(new ConfigurableEvaluatorTaskInput(group,"version-1",List.of(item),
            null,
            com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM));
    }

    @Test void itemReferenceAndEvaluatorCodeAreCacheIdentity() {
        var reference=material(entry,"term",version,"b".repeat(64));
        var baseline=fingerprint("exact-item","TEST_RULE",reference);
        assertThat(fingerprint("other-item","TEST_RULE",reference)).isNotEqualTo(baseline);
        assertThat(fingerprint("exact-item","OTHER_RULE",reference)).isNotEqualTo(baseline);
    }

    @Test void originalUnicodeSeparatesTaskIdentityEvenWhenNormalizedContentHashMatches() {
        var decomposed = new com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent("Cafe\u0301", "Body");
        var composed = new com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent("Café", "Body");
        var hash = com.svedentsov.qa.pushquality.domain.PushContentFingerprints.normalizedContentHash(decomposed);
        assertThat(com.svedentsov.qa.pushquality.domain.PushContentFingerprints.normalizedContentHash(composed)).isEqualTo(hash);
        var fingerprints = List.of(decomposed, composed).stream().map(source -> {
            var content = new SemanticContentItem("same-source", hash, source.title(), source.description(), List.of());
            var item = new ConfigurableEvaluatorItem("same-item", hash, EvaluatorRuleCode.of("TEST_RULE", group), content,
                List.of(new EvidenceSpan(SemanticContentField.DESCRIPTION, 0, 4, "Body")));
            return PushSemanticTaskInputFingerprint.digest(new ConfigurableEvaluatorTaskInput(group, "version-1", List.of(item),
                null,
                com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM));
        }).toList();
        assertThat(fingerprints.getFirst()).isNotEqualTo(fingerprints.getLast());
    }

    @Test void referenceVersionDigestAndPromptTextAreCacheIdentity() {
        var baseline=fingerprint("exact-item","TEST_RULE",material(entry,"term",version,"b".repeat(64)));
        for(var reference:List.of(material(entry,"term",UUID.randomUUID(),"b".repeat(64)),
            material(entry,"term",version,"c".repeat(64)),material(entry,"changed",version,"b".repeat(64)))) {
            assertThat(fingerprint("exact-item","TEST_RULE",reference)).isNotEqualTo(baseline);
        }
    }

    @Test void entryIdentityNeedsSeparateAttestationEvenWhenPromptFingerprintMatches() {
        var baseline=fingerprint("exact-item","TEST_RULE",material(entry,"term",version,"b".repeat(64)));
        assertThat(fingerprint("exact-item","TEST_RULE",material(UUID.randomUUID(),"term",version,"b".repeat(64))))
            .isEqualTo(baseline);
    }

    @Test void effectiveSchemaDependsOnBatchShapeEvenWithIdenticalRuntimeAndEvaluatorVersion() {
        var content=new SemanticContentItem("source-item","a".repeat(64),"Заголовок","Описание",List.of());
        var code=EvaluatorRuleCode.of("TEST_RULE",group);
        var first=new ConfigurableEvaluatorItem("first",content.contentHash(),code,content,
            List.of(new EvidenceSpan(SemanticContentField.TITLE,0,9,"Заголовок")));
        var second=new ConfigurableEvaluatorItem("second",content.contentHash(),code,content,
            List.of(new EvidenceSpan(SemanticContentField.TITLE,0,9,"Заголовок")));
        var single=new ConfigurableEvaluatorTaskInput(group,"version-1",List.of(first),
            null,
            com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM);
        var shared=new ConfigurableEvaluatorTaskInput(group,"version-1",List.of(first,second),
            null,
            com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration.DEFAULT_LLM);
        var schemas=new PushSemanticOutputSchemaRegistry();
        assertThat(single.runtimeConfiguration()).isEqualTo(shared.runtimeConfiguration());
        assertThat(single.evaluatorVersion()).isEqualTo(shared.evaluatorVersion());
        assertThat(schemas.responseSchema(single).schemaDigest()).isNotEqualTo(schemas.responseSchema(shared).schemaDigest());
    }
}
