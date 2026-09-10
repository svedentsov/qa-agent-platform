package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushContentFingerprints;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenIsolationEvidence.Projection;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class PushGoldenIsolationEvidenceParityTest {
    private static final UUID PROJECT = UUID.fromString("aaaaaaaa-1111-2222-3333-bbbbbbbbbbbb");

    @Test
    void projectionsMatchProductionFingerprintsAndJacksonRoundTrip() throws Exception {
        var content = new NormalizedContent(" Ёж Café 😀 ", "Цена 99 https://example.test", "東京", "e\u0301 Один");
        var evidence = PushGoldenIsolationEvidenceBuilder.build(PROJECT, content);
        assertProjection(evidence.full(), content);
        assertProjection(evidence.push(), new NormalizedContent(content.title(), content.description(), null, null));
        assertProjection(evidence.insight(), new NormalizedContent("", "", content.insightTitle(), content.insightDescription()));
        var mapper = new ObjectMapper();
        var copy = mapper.readValue(mapper.writeValueAsBytes(evidence), PushGoldenIsolationEvidence.class);
        assertThat(PushGoldenIsolationEvidenceBuilder.verify(copy)).isEqualTo(evidence);
        assertThat(evidence.fullContentHash()).isEqualTo(evidence.full().exact());
        var absent = PushGoldenIsolationEvidenceBuilder.build(PROJECT, new NormalizedContent("", "😀 !!!", null, null));
        assertThat(absent.insight()).isNull();
        assertThat(absent.full()).isEqualTo(absent.push());
        assertThat(absent.full().nearFeatureIds()).isEmpty();
        assertThat(PushGoldenIsolationEvidenceBuilder.verify(mapper.readValue(
            mapper.writeValueAsBytes(absent), PushGoldenIsolationEvidence.class))).isEqualTo(absent);
    }

    @Test
    void canonicalDigestIgnoresSetOrderAndRejectsCorruptionVersionsAndWrongProject() {
        var evidence = PushGoldenIsolationEvidenceBuilder.build(PROJECT,
            new NormalizedContent("one two three", "four five", null, null));
        List<String> reversed = new ArrayList<>(evidence.full().nearFeatureIds());
        Collections.reverse(reversed);
        Projection reordered = withFeatures(evidence.full(), new LinkedHashSet<>(reversed));
        assertThat(PushGoldenIsolationEvidenceBuilder.verify(copy(evidence, PROJECT,
            evidence.algorithmBundleVersion(), evidence.evidenceHash(), reordered, reordered))).isEqualTo(evidence);
        reject(copy(evidence, UUID.randomUUID(), evidence.algorithmBundleVersion(), evidence.evidenceHash(), evidence.full(), evidence.push()));
        reject(copy(evidence, PROJECT, "future-v999", evidence.evidenceHash(), evidence.full(), evidence.push()));
        reject(copy(evidence, PROJECT, evidence.algorithmBundleVersion(), "0".repeat(64), evidence.full(), evidence.push()));
        Projection corrupt = withFeatures(evidence.full(), Set.of("plaintext-token"));
        reject(copy(evidence, PROJECT, evidence.algorithmBundleVersion(), evidence.evidenceHash(), corrupt, corrupt));
        Projection changed = withFeatures(evidence.full(), Set.of("0".repeat(64)));
        reject(copy(evidence, PROJECT, evidence.algorithmBundleVersion(), evidence.evidenceHash(), changed, changed));
        reject(copy(evidence, PROJECT, evidence.algorithmBundleVersion(), evidence.evidenceHash(), null, evidence.push()));
        reject(copy(evidence, PROJECT, evidence.algorithmBundleVersion(), evidence.evidenceHash(),
            withFeatures(evidence.full(), null), evidence.push()));
        reject(copy(evidence, PROJECT, evidence.algorithmBundleVersion(), evidence.evidenceHash(), evidence.full(), changed));
        Set<String> tooMany = new HashSet<>();
        for (int i = 0; i <= PushGoldenIsolationEvidenceBuilder.MAX_NEAR_FEATURES; i++) {
            String suffix = Integer.toHexString(i);
            tooMany.add("0".repeat(64 - suffix.length()) + suffix);
        }
        Projection oversized = withFeatures(evidence.full(), tooMany);
        reject(copy(evidence, PROJECT, evidence.algorithmBundleVersion(), evidence.evidenceHash(), oversized, oversized));
        assertThatIllegalArgumentException().isThrownBy(() -> PushGoldenIsolationEvidenceBuilder.build(PROJECT,
            new NormalizedContent("x".repeat(PushGoldenIsolationEvidenceBuilder.MAX_FIELD_CHARACTERS + 1), "", null, null)))
            .withMessage("GOLDEN_ISOLATION_EVIDENCE_INVALID");
        assertThat(PushGoldenIsolationEvidenceBuilder.nearFeatureIds(UUID.randomUUID(),
            new NormalizedContent("one two three", "four five", null, null)))
            .doesNotContainAnyElementsOf(evidence.full().nearFeatureIds());
    }

    @Test
    void fullPushAndInsightHashedFeaturesPreserveJaccardAndPrefixIndexIncludingExactThreshold() {
        List<NormalizedContent> originals = new ArrayList<>();
        // A 20-feature cycle and its 17-feature prefix have Jaccard exactly 0.85.
        originals.add(contentForEachProjection("t0 t1 t2 t3 t4 t5 t6 t7 t8 t9 t0"));
        originals.add(contentForEachProjection("t0 t1 t2 t3 t4 t5 t6 t7 t8"));
        originals.add(contentForEachProjection("😀 !!!"));
        originals.add(contentForEachProjection("Ёж CAFÉ 東京 e\u0301"));
        originals.add(contentForEachProjection("ёж café 東京 é"));
        originals.add(new NormalizedContent("t0 t1 t2 t3 t4 t5 t6 t7 t8 t9 t0", "", null, null));
        originals.add(new NormalizedContent("t0 t1 t2 t3 t4 t5 t6 t7 t8", "", null, null));
        Random random = new Random(805L);
        for (int i = 0; i < 80; i++) {
            StringBuilder text = new StringBuilder();
            for (int j = 0; j < 3 + random.nextInt(20); j++) text.append(" слово").append(random.nextInt(20));
            originals.add(new NormalizedContent(text.toString(), "", "Инсайт " + i, text.toString()));
        }
        for (int selection = 0; selection < 3; selection++) {
            List<NormalizedContent> projected = new ArrayList<>();
            for (NormalizedContent content : originals) projected.add(select(content, selection));
            List<Set<String>> plain = projected.stream().map(PushGoldenOverlapFingerprint::features).toList();
            List<Set<String>> hashed = projected.stream()
                .map(value -> PushGoldenIsolationEvidenceBuilder.nearFeatureIds(PROJECT, value)).toList();
            var plainIndex = new PushGoldenOverlapIndex(plain);
            var hashedIndex = new PushGoldenOverlapIndex(hashed);
            if (selection != 0) {
                assertThat(PushGoldenOverlapFingerprint.similarity(plain.get(0), plain.get(1))).isEqualTo(0.85);
                assertThat(hashedIndex.matches(hashed.get(1))).containsEntry(0, 0.85);
            } else {
                assertThat(PushGoldenOverlapFingerprint.similarity(plain.get(5), plain.get(6))).isEqualTo(0.85);
                assertThat(hashedIndex.matches(hashed.get(6))).containsEntry(5, 0.85);
            }
            for (int query = 0; query < projected.size(); query++) {
                assertThat(hashed.get(query)).hasSameSizeAs(plain.get(query));
                Map<Integer, Double> exhaustive = new HashMap<>();
                for (int document = 0; document < projected.size(); document++) {
                    double expected = PushGoldenOverlapFingerprint.similarity(plain.get(query), plain.get(document));
                    assertThat(PushGoldenOverlapFingerprint.similarity(hashed.get(query), hashed.get(document))).isEqualTo(expected);
                    if (expected >= 0.85) exhaustive.put(document, expected);
                }
                assertThat(plainIndex.matches(plain.get(query))).isEqualTo(exhaustive);
                assertThat(hashedIndex.matches(hashed.get(query))).isEqualTo(exhaustive);
            }
        }
    }

    private static NormalizedContent contentForEachProjection(String text) {
        return new NormalizedContent(text, "", text, "!");
    }

    private static NormalizedContent select(NormalizedContent content, int selection) {
        return switch (selection) {
            case 0 -> content;
            case 1 -> new NormalizedContent(content.title(), content.description(), null, null);
            default -> new NormalizedContent("", "", content.insightTitle(), content.insightDescription());
        };
    }

    private static void assertProjection(Projection actual, NormalizedContent content) {
        assertThat(actual.exact()).isEqualTo(PushContentFingerprints.normalizedContentHash(content));
        assertThat(actual.normalized()).isEqualTo(PushGoldenOverlapFingerprint.normalizedHash(content));
        assertThat(actual.semantic()).isEqualTo(PushGoldenIsolationFingerprint.semanticFingerprint(content));
        assertThat(actual.template()).isEqualTo(PushGoldenIsolationFingerprint.templateFamilyFingerprint(content));
        assertThat(actual.nearFeatureIds()).isEqualTo(PushGoldenIsolationEvidenceBuilder.nearFeatureIds(PROJECT, content));
    }

    private static Projection withFeatures(Projection source, Set<String> features) {
        return new Projection(source.exact(), source.normalized(), source.semantic(), source.template(), features);
    }

    private static PushGoldenIsolationEvidence copy(PushGoldenIsolationEvidence source, UUID project,
        String version, String hash, Projection full, Projection push) {
        return new PushGoldenIsolationEvidence(project, source.fullContentHash(), version, hash, full, push, source.insight());
    }

    private static void reject(PushGoldenIsolationEvidence evidence) {
        assertThatIllegalArgumentException().isThrownBy(() -> PushGoldenIsolationEvidenceBuilder.verify(evidence))
            .withMessage("GOLDEN_ISOLATION_EVIDENCE_INVALID");
    }
}
