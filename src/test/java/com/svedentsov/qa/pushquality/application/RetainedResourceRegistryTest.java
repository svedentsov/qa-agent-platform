package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.RetainedResourceRegistry
        .DeadlineOwner;
import com.svedentsov.qa.pushquality.application.RetainedResourceRegistry
        .DeletionOwner;
import com.svedentsov.qa.pushquality.application.RetainedResourceRegistry
        .OrphanScanner;
import com.svedentsov.qa.pushquality.application.RetainedResourceRegistry
        .ResourceKind;
import com.svedentsov.qa.pushquality.application.RetainedResourceRegistry
        .StorageOwner;
import org.junit.jupiter.api.Test;

import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class RetainedResourceRegistryTest {

    @Test
    void assignsExactlyOneCompleteOwnerSetToEveryResourceKind() {
        var descriptors = RetainedResourceRegistry.descriptors();

        assertThat(descriptors).hasSize(ResourceKind.values().length);
        assertThat(descriptors.stream().collect(Collectors.groupingBy(
                RetainedResourceRegistry.Descriptor::kind,
                Collectors.counting()
        ))).allSatisfy((kind, count) -> assertThat(count)
                .as(kind.name())
                .isOne());
        assertThat(descriptors).allSatisfy(descriptor -> {
            assertThat(descriptor.owner()).isNotNull();
            assertThat(descriptor.deadline()).isNotNull();
            assertThat(descriptor.deleter()).isNotNull();
            assertThat(descriptor.orphanScanner()).isNotNull();
        });
    }

    @Test
    void semanticInputAndResultShareOneDurableLifecycleOwner() {
        for (ResourceKind kind : new ResourceKind[]{
                ResourceKind.SEMANTIC_BATCH_INPUT,
                ResourceKind.SEMANTIC_STAGE_RESULT
        }) {
            var descriptor = RetainedResourceRegistry.require(kind);
            assertThat(descriptor.owner())
                    .isEqualTo(StorageOwner.PUSH_SEMANTIC_PRIVATE_STORE);
            assertThat(descriptor.deadline())
                    .isEqualTo(DeadlineOwner.SEMANTIC_ARTIFACT_MANIFEST);
            assertThat(descriptor.deleter())
                    .isEqualTo(DeletionOwner.SEMANTIC_RETENTION_PROCESSOR);
            assertThat(descriptor.orphanScanner())
                    .isEqualTo(OrphanScanner.SEMANTIC_NAMESPACE_SCANNER);
        }
    }
}
