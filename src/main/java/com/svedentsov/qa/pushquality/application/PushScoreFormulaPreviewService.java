package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .FormulaPreviewEvaluator;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .FormulaPreviewGroup;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreFormulaDefinition;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreFormulaPreview;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreFormulaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushNumericScoringContracts
    .ScoreGroup;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog
    .PUSH_QUALITY_PROFILE_EDIT;
import static com.svedentsov.qa.pushquality.domain
    .PushNumericScoringContracts.FORMULA_PREVIEW_VERSION;

/**
 * Authorized server-side preview for the profile formula editor.
 */
@Service
public final class PushScoreFormulaPreviewService {

    private final PushProjectScopeAuthorizer projectAuthorizer;
    private final PermissionDecisionService permissions;
    private final PushProfilePublicationCompiler compiler;

    public PushScoreFormulaPreviewService(
        PushProjectScopeAuthorizer projectAuthorizer,
        PermissionDecisionService permissions,
        PushProfilePublicationCompiler compiler
    ) {
        this.projectAuthorizer = Objects.requireNonNull(
            projectAuthorizer,
            "projectAuthorizer"
        );
        this.permissions = Objects.requireNonNull(
            permissions,
            "permissions"
        );
        this.compiler = Objects.requireNonNull(compiler, "compiler");
    }

    public Mono<ScoreFormulaPreview> preview(
        UUID projectId,
        ScoreFormulaDefinition definition,
        Map<String, BigDecimal> evaluatorScores
    ) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(evaluatorScores, "evaluatorScores");
        return projectAuthorizer.requireProjectAccess(projectId)
            .flatMap(ignored -> permissions.require(
                PUSH_QUALITY_PROFILE_EDIT
            ))
            .then(Mono.fromSupplier(() -> calculate(
                definition,
                evaluatorScores
            )));
    }

    private ScoreFormulaPreview calculate(
        ScoreFormulaDefinition definition,
        Map<String, BigDecimal> evaluatorScores
    ) {
        ScoreFormulaSnapshot formula = compiler.compileScoreFormula(
            definition
        );
        var result = PushNumericScoreFormulaEngine.calculatePreview(
            formula,
            evaluatorScores
        );
        Map<String, ScoreGroup> groups = definition.groups().stream()
            .collect(java.util.stream.Collectors.toMap(
                ScoreGroup::groupId,
                group -> group
            ));
        return new ScoreFormulaPreview(
            FORMULA_PREVIEW_VERSION,
            result.engineVersion(),
            result.formulaDigest(),
            result.score(),
            result.displayScore(),
            result.bandCode(),
            result.groups().stream().map(group -> {
                ScoreGroup definitionGroup = groups.get(group.groupId());
                BigDecimal contribution = group.score().multiply(
                    BigDecimal.valueOf(definitionGroup.weight())
                ).movePointLeft(2).stripTrailingZeros();
                BigDecimal display = group.score()
                    .multiply(BigDecimal.valueOf(100))
                    .setScale(
                        definition.roundingPolicy().displayScale(),
                        definition.roundingPolicy().javaMode()
                    );
                return new FormulaPreviewGroup(
                    group.groupId(),
                    definitionGroup.label(),
                    group.configuredWeight(),
                    group.score(),
                    display,
                    contribution
                );
            }).toList(),
            result.evaluatorContributions().stream().map(contribution ->
                new FormulaPreviewEvaluator(
                    contribution.evaluatorCode(),
                    contribution.evaluatorVersionId(),
                    contribution.groupId(),
                    contribution.rawScore(),
                    contribution.effectiveWeight(),
                    contribution.weightedContribution()
                )
            ).toList()
        );
    }
}
