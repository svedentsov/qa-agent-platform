package com.svedentsov.qa.pushquality.dataset.api;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PushDatasetUnifiedCatalogPolicyCharacterizationTest {

    private static final Path PRODUCT = Path.of(
        "docs/plans/push-content-quality-gate/50-push-quality-datasets/"
            + "00-product-scope-and-data-contract.md"
    );
    private static final Path NAVIGATION = Path.of(
        "docs/plans/push-content-quality-gate/50-push-quality-datasets/"
            + "02-frontend-navigation-and-ux.md"
    );
    private static final Path CATALOG_SERVICE = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/dataset/application/"
            + "PushDatasetCatalogService.java"
    );
    private static final Path DATASET_CONTRACTS = Path.of(
        "src/main/java/com/svedentsov/qa/pushquality/dataset/domain/"
            + "PushDatasetContracts.java"
    );
    private static final Path ROUTE = Path.of(
        "src/main/resources/frontend/src/features/push-quality/"
            + "pushDatasetRoute.ts"
    );
    private static final Path STORE = Path.of(
        "src/main/resources/frontend/src/features/push-quality/"
            + "pushDatasetMvpStore.ts"
    );
    private static final Path PAGE = Path.of(
        "src/main/resources/frontend/src/features/push-quality/"
            + "PushDatasetsPage.tsx"
    );

    @Test
    void p011ApprovesOneCanonicalGoldenIdentityWithoutPrematureMigration()
        throws IOException {
        String product = normalized(PRODUCT);

        assertThat(product)
            .contains("### P0-11: единый `/datasets` catalog identity")
            .contains("`projectId + datasetId`")
            .contains("ровно 60 independent `HELD_OUT` rows")
            .contains("Golden aggregate ID становится этим `datasetId`")
            .contains("не доказательство завершённой P1/P5 нормализации")
            .contains("не вводит translation table, dual-read или alias")
            .contains("`/datasets/golden` не является temporary redirect");
    }

    @Test
    void currentCatalogAndRouteUseAggregateIdentityWithoutGoldenPage() throws IOException {
        String catalog = Files.readString(CATALOG_SERVICE);
        String route = Files.readString(ROUTE);
        String navigation = normalized(NAVIGATION);

        assertThat(catalog)
            .contains("Golden aggregate read models")
            .contains("Candidate and published physical dataset")
            .contains("value.id(), value.materializedDatasetId()")
            .contains("value.publishedDatasetId()")
            .contains("goldenBackingIds")
            .contains("entries.put(value.id(), golden(value, subject))");
        assertThat(route)
            .contains("pathname === `${ROOT}/golden`")
            .contains("return null;")
            .contains("kind: 'catalog'")
            .contains("kind: 'dataset'")
            .contains("kind: 'item'");
        assertThat(navigation)
            .contains("`/datasets/golden` не существует как route")
            .contains("compatibility alias");
    }

    @Test
    void editableAndReplacementMatricesMatchCurrentTypedUiBoundary() throws IOException {
        String product = normalized(PRODUCT);
        String contracts = Files.readString(DATASET_CONTRACTS);
        String store = Files.readString(STORE);
        String page = Files.readString(PAGE);

        assertThat(product)
            .contains("#### Полный allowlist UI-editable полей")
            .contains("`name`, `description`, `purpose`")
            .contains("`title`, `body`, `insightTitle`, `insightDescription`")
            .contains("`overallVerdict`")
            .contains("`REVIEWED` и `ADJUDICATED` не являются свободной")
            .contains("#### Immutable values и versioned replacement")
            .contains("Создать следующую `DRAFT` revision того же dataset")
            .contains("`PQD-P0-12`");
        assertThat(contracts)
            .contains("record CreateDatasetRequest")
            .contains("record UpdateDatasetRequest")
            .contains("record CreateItemRequest")
            .contains("record UpdateItemRequest");
        assertThat(store)
            .contains("CreatePushDatasetInput = Pick<PushDataset, 'name' | 'description' | 'purpose'>")
            .contains("UpdatePushDatasetInput = Pick<PushDataset, 'name' | 'description'>")
            .contains("evaluatorExpectationsPayload")
            .contains("expectations.slice(0, 1)");
        assertThat(page)
            .contains("Назначение задаётся при создании")
            .contains("disabled={isEditing}")
            .contains("input: { name: input.name, description: input.description }");
    }

    private static String normalized(Path path) throws IOException {
        return Files.readString(path).replaceAll("\\s+", " ").trim();
    }
}
