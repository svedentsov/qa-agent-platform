package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .DisplayBand;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .DisplayRoundingMode;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .EvaluatorWeight;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .MissingResultPolicy;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .Reducer;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .RoundingPolicy;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreFormulaDefinition;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreFormulaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreGroup;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_PROFILE_EDIT;
import static com.svedentsov.qa.pushquality.domain
    .PushNumericScoringContracts.FORMULA_ENGINE_VERSION;
import static com.svedentsov.qa.pushquality.domain
    .PushNumericScoringContracts.FORMULA_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain
    .PushNumericScoringContracts.FORMULA_SNAPSHOT_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushScoreFormulaPreviewServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID VERSION_A = UUID.fromString(
        "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID VERSION_B = UUID.fromString(
        "20000000-0000-0000-0000-000000000002"
    );

    private PushProjectScopeAuthorizer authorizer;
    private PermissionDecisionService permissions;
    private PushProfilePublicationCompiler compiler;
    private PushScoreFormulaPreviewService service;

    @BeforeEach
    void setUp() {
        authorizer = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        compiler = mock(PushProfilePublicationCompiler.class);
        service = new PushScoreFormulaPreviewService(
            authorizer,
            permissions,
            compiler
        );
        when(authorizer.requireProjectAccess(PROJECT_ID)).thenReturn(
            Mono.just(RequestIdentity.authenticated(
                "user@example.test",
                "user-id",
                List.of(),
                List.of(PUSH_QUALITY_PROFILE_EDIT),
                List.of(PROJECT_ID.toString()),
                List.of()
            ))
        );
        when(permissions.require(PUSH_QUALITY_PROFILE_EDIT))
            .thenReturn(Mono.empty());
    }

    @Test
    void returnsExactDigestGroupAndEvaluatorContributions() {
        ScoreFormulaDefinition definition = definition();
        ScoreFormulaSnapshot snapshot = new ScoreFormulaSnapshot(
            FORMULA_SNAPSHOT_VERSION,
            FORMULA_ENGINE_VERSION,
            definition,
            "a".repeat(64)
        );
        when(compiler.compileScoreFormula(definition)).thenReturn(snapshot);

        StepVerifier.create(service.preview(
                PROJECT_ID,
                definition,
                Map.of(
                    "CHECK_A", BigDecimal.ONE,
                    "CHECK_B", new BigDecimal("0.25")
                )
            ))
            .assertNext(result -> {
                assertThat(result.formulaDigest()).isEqualTo("a".repeat(64));
                assertThat(result.score()).isEqualByComparingTo("0.625");
                assertThat(result.displayScore()).isEqualByComparingTo("62.5");
                assertThat(result.groups()).singleElement().satisfies(group -> {
                    assertThat(group.score()).isEqualByComparingTo("0.625");
                    assertThat(group.weightedContribution())
                        .isEqualByComparingTo("0.625");
                });
                assertThat(result.evaluators())
                    .extracting(value -> value.weightedContribution())
                    .containsExactly(
                        new BigDecimal("0.5"),
                        new BigDecimal("0.125")
                    );
            })
            .verifyComplete();

        verify(authorizer).requireProjectAccess(PROJECT_ID);
        verify(permissions).require(PUSH_QUALITY_PROFILE_EDIT);
    }

    static ScoreFormulaDefinition definition() {
        return new ScoreFormulaDefinition(
            FORMULA_SCHEMA_VERSION,
            Reducer.WEIGHTED_MEAN,
            List.of(new ScoreGroup("QUALITY", "Quality", 100, 0)),
            List.of(
                new EvaluatorWeight("CHECK_A", VERSION_A, "QUALITY", 50),
                new EvaluatorWeight("CHECK_B", VERSION_B, "QUALITY", 50)
            ),
            MissingResultPolicy.EXCLUDE_WITH_COVERAGE,
            BigDecimal.ONE,
            List.of(
                new DisplayBand(
                    "LOW",
                    "Low",
                    BigDecimal.ZERO,
                    new BigDecimal("0.5"),
                    "quality-low"
                ),
                new DisplayBand(
                    "GOOD",
                    "Good",
                    new BigDecimal("0.5"),
                    BigDecimal.ONE,
                    "quality-good"
                )
            ),
            new RoundingPolicy(DisplayRoundingMode.HALF_UP, 1)
        );
    }
}
