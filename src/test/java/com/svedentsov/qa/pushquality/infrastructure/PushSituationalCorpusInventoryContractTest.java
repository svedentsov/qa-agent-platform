package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PushSituationalCorpusInventoryContractTest {

    private static final Path INVENTORY = Path.of(
        "docs/plans/push-content-quality-gate/51k-situational-corpus-inventory.json"
    );
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void allSourcePairsAreInventoriedWithoutCopyingInternalText() throws Exception {
        JsonNode root = mapper.readTree(Files.readAllBytes(INVENTORY));
        assertThat(root.path("contractVersion").textValue()).isEqualTo(
            "pcqg-e13-situational-corpus-inventory-v1"
        );
        assertThat(root.path("sourceDigest").textValue()).isEqualTo(
            "1959e45255f6061c0d49ffe591a9c1813a74fbc8a19d023c280417c05fad575d"
        );
        assertThat(root.path("sourceItemCount").intValue()).isEqualTo(74);
        assertThat(root.path("textRetentionPolicy").textValue())
            .contains("source text stays");

        Set<String> ids = new HashSet<>();
        Set<String> digests = new HashSet<>();
        for (JsonNode item : root.path("sourceItems")) {
            assertThat(ids.add(item.path("sourceItemId").textValue())).isTrue();
            assertThat(digests.add(item.path("contentDigest").textValue())).isTrue();
            assertThat(item.path("contentDigest").textValue())
                .matches("[0-9a-f]{64}");
            assertThat(item.path("title").isMissingNode()).isTrue();
            assertThat(item.path("description").isMissingNode()).isTrue();
            assertThat(item.path("reviewDisposition").textValue()).isEqualTo(
                "CALIBRATION_CANDIDATE_NOT_NORMATIVE"
            );
        }
        assertThat(ids).hasSize(74);
        assertThat(digests).hasSize(74);
    }
}
