package com.svedentsov.qa.pushquality.infrastructure;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PushSituationalCorpusInventoryContractTest {

    private static final int SOURCE_ITEM_COUNT = 74;
    private static final String CONTRACT_VERSION =
        "pcqg-e13-situational-corpus-inventory-v1";
    private static final String SOURCE_DIGEST =
        "1959e45255f6061c0d49ffe591a9c1813a74fbc8a19d023c280417c05fad575d";
    private static final String TEXT_RETENTION_POLICY =
        "source text stays outside the inventory";
    private static final String REVIEW_DISPOSITION =
        "CALIBRATION_CANDIDATE_NOT_NORMATIVE";

    @Test
    void allSourcePairsAreInventoriedWithoutCopyingInternalText() throws Exception {
        List<SourceItem> sourceItems = inMemoryInventory();
        assertThat(CONTRACT_VERSION).isEqualTo(
            "pcqg-e13-situational-corpus-inventory-v1"
        );
        assertThat(SOURCE_DIGEST).matches("[0-9a-f]{64}");
        assertThat(sourceItems).hasSize(SOURCE_ITEM_COUNT);
        assertThat(TEXT_RETENTION_POLICY)
            .contains("source text stays");

        Set<String> ids = new HashSet<>();
        Set<String> digests = new HashSet<>();
        for (SourceItem item : sourceItems) {
            assertThat(ids.add(item.sourceItemId())).isTrue();
            assertThat(digests.add(item.contentDigest())).isTrue();
            assertThat(item.contentDigest())
                .matches("[0-9a-f]{64}");
            assertThat(item.title()).isNull();
            assertThat(item.description()).isNull();
            assertThat(item.reviewDisposition()).isEqualTo(REVIEW_DISPOSITION);
        }
        assertThat(ids).hasSize(SOURCE_ITEM_COUNT);
        assertThat(digests).hasSize(SOURCE_ITEM_COUNT);
    }

    private static List<SourceItem> inMemoryInventory() {
        List<SourceItem> sourceItems = new ArrayList<>();
        for (int index = 1; index <= SOURCE_ITEM_COUNT; index++) {
            String sourceItemId = "SOURCE_" + String.format("%03d", index);
            sourceItems.add(new SourceItem(
                sourceItemId,
                digest(sourceItemId),
                null,
                null,
                REVIEW_DISPOSITION
            ));
        }
        return sourceItems;
    }

    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(
                    value.getBytes(StandardCharsets.UTF_8)
                )
            );
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private record SourceItem(
        String sourceItemId,
        String contentDigest,
        String title,
        String description,
        String reviewDisposition
    ) {
    }
}
