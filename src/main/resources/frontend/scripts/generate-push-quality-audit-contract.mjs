import {readFile, writeFile} from 'node:fs/promises';

const V1_PATH = new URL(
    '../../openapi/push-quality-v1.json',
    import.meta.url,
);
const AUDIT_PATH = new URL(
    '../../openapi/push-quality-audit.json',
    import.meta.url,
);
const TYPESCRIPT_PATH = new URL(
    '../src/features/push-quality/pushQualityAuditApiContract.generated.ts',
    import.meta.url,
);
const CHECK_ONLY = process.argv.includes('--check');
const AUDIT_DESCRIPTION =
    'Version-isolated audit run, row, score and LLM trace resources are included.';
const AUDIT_BASE_DESCRIPTION =
    'Typed configurable evaluator catalog, definition and prompt lifecycle, project dictionaries, immutable profile publication and version history.';
const RETIRED_TONE_OF_VOICE_TAG =
    'Push Quality Profile Tone of Voice Evaluation';
const EVALUATOR_TAG = 'Push Evaluator Library';
const EVALUATOR_TEMPLATE_TAG = 'Push Evaluator Templates';
const PROJECT_DICTIONARY_TAG = 'Push Quality Project Dictionaries';
const PROJECT_DICTIONARY_TYPES = [
    'COUNTRY_POLICY',
    'HOLIDAY_POLICY',
    'LEGAL_REFERENCE',
    'EMOJI_COMPATIBILITY_POLICY',
    'PRODUCT_CATALOG',
    'EDITORIAL_LEXICON',
    'PAIN_WORD_LIST',
    'BRAND_DICTIONARY',
    'WORD_REPLACEMENTS',
    'EXCEPTIONS',
    'EMOJI_ALLOWLIST',
];
const LEGACY_EVALUATOR_TAG = 'Push Evaluator Library V1';
const LEGACY_PROFILE_TAGS = new Map([
    ['Push Quality Profile Builder V1', 'Push Quality Profile Builder'],
]);
const AUDIT_TAGS = new Set([
    'Push Quality Runs V1',
    'Push Quality Rows V1',
    'Push Quality Score Explanation V1',
    'Push Quality Exports V1',
    'Push Quality Metrics V1',
]);

const clone = value => structuredClone(value);
const ref = name => ({$ref: `#/components/schemas/${name}`});
const pathRef = name => ({$ref: `#/components/parameters/${name}`});
const json = schema => ({
    'application/json': {schema},
});
const errors = () => ({
    400: {$ref: '#/components/responses/PushQualityError'},
    401: {$ref: '#/components/responses/PushQualityError'},
    403: {$ref: '#/components/responses/PushQualityError'},
    404: {$ref: '#/components/responses/PushQualityError'},
    409: {$ref: '#/components/responses/PushQualityError'},
    412: {$ref: '#/components/responses/PushQualityError'},
    422: {$ref: '#/components/responses/PushQualityError'},
    428: {$ref: '#/components/responses/PushQualityError'},
    429: {$ref: '#/components/responses/PushQualityError'},
    503: {$ref: '#/components/responses/PushQualityError'},
});

const parameter = (name, location, schema, required = false) => ({
    name,
    in: location,
    required,
    schema,
});
const runId = pathRef('RunId');
const rowId = pathRef('RowId');
const rowEvaluationId = pathRef('RowEvaluationId');
const stageAttemptId = pathRef('StageAttemptId');
const exportId = pathRef('ExportId');

const operation = ({
                       operationId,
                       tag,
                       parameters = [],
                       response,
                       status = '200',
                       request,
                       requestMedia = 'application/json',
                       responseMedia = 'application/json',
                   }) => ({
    operationId,
    tags: [tag],
    ...(parameters.length ? {parameters} : {}),
    ...(request ? {
        requestBody: {
            required: true,
            content: {[requestMedia]: {schema: request}},
        },
    } : {}),
    responses: {
        [status]: {
            description: 'Successful version-isolated V1 audit response.',
            ...(response ? {
                content: {[responseMedia]: {schema: response}},
            } : {}),
        },
        ...errors(),
    },
});

const auditOperations = [
    ['GET', '/api/v1/push-quality/projects', 'listPushQualityProjectsV1'],
    ['POST', '/api/v1/projects/{projectId}/push-evaluations', 'uploadPushEvaluationV1'],
    ['GET', '/api/v1/projects/{projectId}/push-evaluations', 'listPushEvaluationHistoryV1'],
    ['POST', '/api/v1/push-evaluations/{runId}/start', 'startPushEvaluationV1'],
    ['GET', '/api/v1/push-evaluations/{runId}', 'getPushEvaluationV1'],
    ['GET', '/api/v1/push-evaluations/{runId}/preview', 'getPushEvaluationDraftPreviewV1'],
    ['GET', '/api/v1/push-evaluations/{runId}/source', 'downloadPushEvaluationSourceV1'],
    ['POST', '/api/v1/push-evaluations/{runId}/cancel', 'cancelPushEvaluationV1'],
    ['POST', '/api/v1/push-evaluations/{runId}/pause', 'pausePushEvaluationV1'],
    ['POST', '/api/v1/push-evaluations/{runId}/resume', 'resumePushEvaluationV1'],
    ['DELETE', '/api/v1/push-evaluations/{runId}', 'deletePushEvaluationV1'],
    ['POST', '/api/v1/push-evaluations/{runId}/rescore', 'rescorePushEvaluationV1'],
    ['POST', '/api/v1/push-evaluations/{runId}/retry', 'retryPushEvaluationV1'],
    ['GET', '/api/v1/push-evaluations/{runId}/rows', 'listPushEvaluationRowsV1'],
    ['GET', '/api/v1/push-evaluations/{runId}/rows/{rowId}', 'getPushRowDetailV1'],
    ['GET', '/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}', 'getPushRowEvaluationDetailV1'],
    ['POST', '/api/v1/push-evaluations/{runId}/rows/{rowId}/corrected-runs', 'createCorrectedPushRunV1'],
    ['POST', '/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations', 'createPushRowEvaluationV1'],
    ['POST', '/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/retry', 'retryPushRowEvaluationV1'],
    ['POST', '/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/review', 'reviewPushRowEvaluationV1'],
    ['GET', '/api/v1/push-evaluations/{runId}/score-explanation', 'getPushScoreExplanationV1'],
    ['GET', '/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/semantic-attempts/{stageAttemptId}/exchange', 'getPushSemanticExchangeV1'],
    ['GET', '/api/v1/push-evaluations/{runId}/export', 'downloadPushAnnotatedExportV1'],
    ['GET', '/api/v1/push-evaluations/{runId}/export/summary', 'downloadPushHumanSummaryV1'],
    ['POST', '/api/v1/push-evaluations/{runId}/exports', 'createPushCorrectedExportV1'],
    ['GET', '/api/v1/push-evaluations/{runId}/exports/{exportId}', 'getPushExportStatusV1'],
    ['GET', '/api/v1/push-evaluations/{runId}/exports/{exportId}/download', 'downloadPushCorrectedExportV1'],
    ['GET', '/api/v1/push-evaluations/{runId}/dashboard', 'getPushEvaluationDashboardV1'],
    ['GET', '/api/v1/projects/{projectId}/push-evaluations/trends', 'getPushEvaluationTrendsV1'],
    ['GET', '/api/v1/projects/{projectId}/push-evaluations/compare', 'comparePushEvaluationsV1'],
];

const evaluatorOperations = [
    ['GET', '/api/v1/projects/{projectId}/push-evaluators', 'listPushEvaluators'],
    ['POST', '/api/v1/projects/{projectId}/push-evaluators', 'createPushEvaluatorDefinition'],
    ['GET', '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}', 'getPushEvaluator'],
    ['PATCH', '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}', 'updatePushEvaluatorDefinition'],
    ['DELETE', '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}', 'deletePushEvaluatorDefinition'],
    ['GET', '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/definition', 'getPushEvaluatorDefinition'],
    ['POST', '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/archive', 'archivePushEvaluatorDefinition'],
    ['POST', '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/activate', 'activatePushEvaluatorDefinition'],
    ['POST', '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/restore', 'restorePushEvaluatorDefinition'],
    ['GET', '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/executions', 'listPushEvaluatorExecutions'],
    ['GET', '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/executions/{runId}', 'getPushEvaluatorExecution'],
    ['GET', '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions', 'listPushEvaluatorPromptVersions'],
    ['GET', '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/prompt', 'getPushEvaluatorPromptVersion'],
    ['PUT', '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/prompt', 'createPushEvaluatorPromptVersion'],
    ['POST', '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/prompt', 'createInitialPushEvaluatorPromptVersion'],
    ['POST', '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/template-imports', 'importPushEvaluatorTemplateVersion'],
    ['PUT', '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/labels/{label}', 'movePushEvaluatorPromptVersionLabel'],
    ['GET', '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/usages', 'getPushEvaluatorUsages'],
    ['GET', '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{policyVersion}', 'getPushEvaluatorVersion'],
    ['GET', '/api/v1/projects/{projectId}/push-evaluator-capabilities', 'getPushEvaluatorCapabilities'],
];

const sourceToTarget = new Map([
    ['PushProjectOption', 'PushProjectOptionV1'],
    ['PushEvaluationProfile', 'PushEvaluationProfileV1Option'],
    ['PushEvaluationHistoryResponse', 'PushEvaluationHistoryResponseV1'],
    ['PushEvaluationDraftPreview', 'PushEvaluationDraftPreviewV1'],
    ['StartPushEvaluationRequest', 'StartPushEvaluationRequestV1'],
    ['PushEvaluationResponse', 'PushEvaluationResponseV1'],
    ['PushEvaluationRowsResponse', 'PushEvaluationRowsResponseV1'],
    ['PushRowDetail', 'PushRowDetailV1'],
    ['PushScoreExplanation', 'PushScoreExplanationV1'],
    ['PushSemanticExchange', 'PushSemanticExchangeV1'],
    ['PushRunCommandResponse', 'PushRunCommandResponseV1'],
    ['CorrectedPushRunRequest', 'CorrectedPushRunRequestV1'],
    ['CorrectedPushRunResponse', 'CorrectedPushRunResponseV1'],
    ['PushRowEvaluationRequest', 'PushRowEvaluationRequestV1'],
    ['PushRowEvaluationCreated', 'PushRowEvaluationCreatedV1'],
    ['PushRowReviewRequest', 'PushRowReviewRequestV1'],
    ['PushRowReviewResult', 'PushRowReviewResultV1'],
    ['PushCorrectedExportRequest', 'PushCorrectedExportRequestV1'],
    ['PushCorrectedExportCreated', 'PushCorrectedExportCreatedV1'],
    ['PushExportStatus', 'PushExportStatusV1'],
    ['PushDashboardResponse', 'PushDashboardResponseV1'],
    ['PushTrendResponse', 'PushTrendResponseV1'],
    ['PushCompareResponse', 'PushCompareResponseV1'],
    ['PushEvaluatorPlanBinding', 'PushEvaluatorPlanBindingV1'],
    ['PushEvaluatorPlanLineage', 'PushEvaluatorPlanLineageV1'],
]);

const installAuditSchemas = (v1, audit) => {
    const source = v1.components.schemas;
    const target = audit.components.schemas;
    const installed = new Map();

    const ensure = (sourceName, requestedTarget) => {
        if (installed.has(sourceName)) return installed.get(sourceName);
        const targetName = requestedTarget
            ?? sourceToTarget.get(sourceName)
            ?? `${sourceName}V1`;
        installed.set(sourceName, targetName);
        const schema = clone(source[sourceName]);
        if (!schema) throw new Error(`Missing V1 schema ${sourceName}`);

        const visit = value => {
            if (!value || typeof value !== 'object') return;
            if (typeof value.$ref === 'string'
                && value.$ref.startsWith('#/components/schemas/')) {
                const dependency = value.$ref.split('/').at(-1);
                const dependencyTarget = ensure(dependency);
                value.$ref = `#/components/schemas/${dependencyTarget}`;
            }
            Object.values(value).forEach(visit);
        };
        visit(schema);
        target[targetName] = schema;
        return targetName;
    };

    sourceToTarget.forEach((targetName, sourceName) => {
        ensure(sourceName, targetName);
    });

    const exchange = target.PushSemanticExchangeV1;
    exchange.properties.contractVersion.enum = ['push-score-explanation-v1'];
    exchange.properties.taskType = ref('PushSemanticTaskTypeV1');
    target.PushSemanticTaskTypeV1.enum = [
        'CLAIM_EXTRACT',
        'LANGUAGE_RELATION_EVALUATE',
        'TONE_SAFETY_CLASSIFY',
        'CONFIGURABLE_EVALUATOR_EXECUTE',
        'FINDING_VERIFY',
    ];
};

const installEvaluatorSchemas = v1 => {
    const target = v1.components.schemas;
    delete target.PushEvaluatorPolicyGroupV1;
    delete target.PushEvaluatorProfileGroupV1;
    const enumSchema = values => ({type: 'string', enum: values});
    const objectSchema = (properties, required = Object.keys(properties)) => ({
        type: 'object',
        additionalProperties: false,
        properties,
        required,
    });
    const stringArray = {type: 'array', items: {type: 'string'}};
    const digest = {type: 'string', pattern: '^[0-9a-f]{64}$'};
    const applicability = [
        'ALWAYS', 'BOTH_PARTS_PRESENT', 'CAMPAIGN_TYPE_KNOWN',
        'ADDRESS_PRESENT', 'UNFAMILIAR_TERM_PRESENT', 'CLAIM_PRESENT',
        'PROMOTION_CONTEXT', 'DISCOUNT_PRESENT', 'NUMBER_PRESENT',
        'BRAND_PRESENT', 'EMOJI_PRESENT', 'COUNTRY_POLICY_AVAILABLE',
        'HOLIDAY_REFERENCE_PRESENT', 'HEALTH_CLAIM_PRESENT',
        'ALCOHOL_REFERENCE_PRESENT', 'CULTURAL_REFERENCE_PRESENT',
        'REFERENCE_MATCH_PRESENT',
    ];
    Object.assign(target, {
        PushEvaluatorMechanismV1: enumSchema([
            'DETERMINISTIC', 'SEMANTIC', 'HYBRID', 'REFERENCE_CONTEXT',
        ]),
        PushEvaluatorAuthorityV1: enumSchema([
            'DECISION_ELIGIBLE', 'ADVISORY_ONLY', 'DEFERRED',
        ]),
        PushEvaluatorApplicabilityV1: enumSchema(applicability),
        PushEvaluatorMissingContextOutcomeV1: enumSchema([
            'NO_CONTEXT_REQUIRED', 'NOT_APPLICABLE', 'REVIEW',
            'REVIEW_FACT_CHECK', 'DEFERRED',
        ]),
        PushEvaluatorOutcomeMappingV1: enumSchema([
            'BINARY_DETERMINISTIC_100_0', 'NUMERIC_LLM_SCORE',
            'ADVISORY_NO_SCORE',
            'DEFERRED_NO_SCORE',
        ]),
        PushEvaluatorPenaltySeverityV1: enumSchema(['LOW', 'MEDIUM', 'HIGH']),
        PushEvaluatorSourceStatusV1: enumSchema([
            'RULE_MAPPED', 'ADVISORY_ONLY', 'DEFERRED', 'CONFLICT', 'SOURCE_GAP',
        ]),
        PushEvaluatorDefinitionOwnershipV1: enumSchema(['PACKAGED', 'PROJECT']),
        PushEvaluatorDefinitionLifecycleStateV1: enumSchema([
            'DRAFT', 'ACTIVE', 'ARCHIVED',
        ]),
        PushEvaluatorReferenceVersionFieldV1: enumSchema([
            'EDITORIAL_LEXICON_VERSION', 'PAIN_WORD_LIST_VERSION',
            'BRAND_DICTIONARY_VERSION', 'EMOJI_POLICY_VERSION',
            'HOLIDAY_POLICY_VERSION', 'COUNTRY_POLICY_VERSION',
            'LEGAL_REFERENCE_VERSION', 'PRODUCT_CATALOG_SNAPSHOT_ID',
        ]),
        PushEvaluatorPolicyRefV1: objectSchema({
            policyId: {type: 'string'},
            policyVersion: {type: 'string'},
            policyDigest: digest,
            ruleCatalogDigest: digest,
        }),
        PushEvaluatorVersionRefV1: objectSchema({
            policyId: {type: 'string'},
            policyVersion: {type: 'string'},
            policyDigest: digest,
            evaluatorCode: {type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,119}$'},
            evaluatorVersionId: {type: 'string', format: 'uuid', nullable: true},
            sourceTemplateVersionId: {
                type: 'string', format: 'uuid', nullable: true,
            },
            definitionDigest: digest,
        }),
        PushEvaluatorPromptModelBindingV1: objectSchema(
            {
                mode: enumSchema(['PROJECT_DEFAULT', 'PINNED']),
                modelRef: {type: 'string', maxLength: 200, nullable: true},
                bindingVersion: {type: 'string', maxLength: 80},
            },
            ['mode', 'bindingVersion'],
        ),
        PushEvaluatorPromptModelConfigurationV1: objectSchema({
            temperature: {type: 'number', minimum: 0, maximum: 2},
            maxOutputTokens: {type: 'integer', minimum: 64, maximum: 16_384},
        }),
        PushEvaluatorInputVariableV1: objectSchema({
            name: {type: 'string', pattern: '^[a-z][a-z0-9_]{0,63}$'},
            source: enumSchema([
                'TITLE', 'DESCRIPTION', 'LOCALE', 'CAMPAIGN_TYPE', 'CAMPAIGN_CONTEXT', 'PROJECT_REFERENCE',
            ]),
            required: {type: 'boolean'},
            referenceType: {
                ...enumSchema(PROJECT_DICTIONARY_TYPES),
                description: 'Required only for PROJECT_REFERENCE; absent otherwise.',
            },
            referenceVersionId: {
                type: 'string',
                format: 'uuid',
                description: 'Exact published dictionary version UUID. Required only for PROJECT_REFERENCE; absent otherwise.',
            },
        }, ['name', 'source', 'required']),
        PushEvaluatorScoreAnchorV1: objectSchema({
            value: {type: 'number', minimum: 0, maximum: 1},
            label: {type: 'string', minLength: 1, maxLength: 120},
            description: {type: 'string', minLength: 1, maxLength: 2_000},
        }),
        PushEvaluatorScoreScaleV1: objectSchema({
            scaleVersion: enumSchema([
                'push-evaluator-score-scale-v1',
                'push-evaluator-score-scale-v2',
            ]),
            direction: enumSchema(['HIGHER_IS_BETTER']),
            mode: enumSchema(['BINARY', 'CONTINUOUS']),
            allowedValues: {
                type: 'array', minItems: 0, maxItems: 21, uniqueItems: true,
                items: {type: 'number', minimum: 0, maximum: 1},
            },
            anchors: {
                type: 'array', minItems: 2, maxItems: 21,
                items: ref('PushEvaluatorScoreAnchorV1'),
            },
        }, ['scaleVersion', 'direction', 'allowedValues', 'anchors']),
        PushEvaluatorOutputConfigurationV1: objectSchema({
            schemaVersion: enumSchema([
                'configurable-evaluator-v1',
                'configurable-evaluator-score-v2',
            ]),
            allowedOutcomes: {
                type: 'array', uniqueItems: true,
                items: {type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,63}$'},
            },
            evidenceRequired: {type: 'boolean'},
            scoreScale: ref('PushEvaluatorScoreScaleV1'),
        }, ['schemaVersion', 'evidenceRequired']),
        PushEvaluatorApplicabilityConditionV1: objectSchema({
            inputName: {
                type: 'string', pattern: '^[a-z][a-z0-9_]{0,63}$',
            },
            operator: enumSchema(['PRESENT', 'EQUALS', 'ONE_OF']),
            values: {
                type: 'array', maxItems: 20, uniqueItems: true,
                items: {type: 'string', maxLength: 2_000},
            },
        }),
        PushEvaluatorApplicabilityPolicyV1: objectSchema({
            policyVersion: enumSchema([
                'push-evaluator-applicability-v1',
            ]),
            conditions: {
                type: 'array', minItems: 1, maxItems: 12,
                items: ref('PushEvaluatorApplicabilityConditionV1'),
            },
        }),
        PushEvaluatorRuntimeConfigurationV1: objectSchema({
            configurationVersion: enumSchema([
                'push-configurable-evaluator-runtime-v1',
                'push-configurable-evaluator-runtime-v2',
            ]),
            mechanism: enumSchema(['LLM', 'DETERMINISTIC']),
            inputs: {
                type: 'array', minItems: 1,
                items: ref('PushEvaluatorInputVariableV1'),
            },
            output: ref('PushEvaluatorOutputConfigurationV1'),
            failureAction: enumSchema(['MARK_FAILED', 'REVIEW', 'ABSTAIN']),
            applicabilityPolicy: ref('PushEvaluatorApplicabilityPolicyV1'),
        }, [
            'configurationVersion',
            'mechanism',
            'inputs',
            'output',
            'failureAction',
        ]),
        PushEvaluatorPromptVersionLabelV1: enumSchema(['LATEST', 'PRODUCTION']),
        PushEvaluatorPromptVersionSummaryV1: objectSchema({
            evaluatorVersionId: {type: 'string', format: 'uuid'},
            version: {type: 'integer', minimum: 1},
            baseVersionId: {type: 'string', format: 'uuid', nullable: true},
            sourceTemplateVersionId: {
                type: 'string', format: 'uuid', nullable: true,
            },
            promptDigest: digest,
            qualityState: enumSchema([
                'NEEDS_CHECK', 'DEVELOPMENT_PASSED', 'CALIBRATED',
            ]),
            modelBinding: ref('PushEvaluatorPromptModelBindingV1'),
            modelConfiguration: ref('PushEvaluatorPromptModelConfigurationV1'),
            labels: {
                type: 'array', uniqueItems: true,
                items: ref('PushEvaluatorPromptVersionLabelV1'),
            },
            current: {type: 'boolean'},
            createdBy: {type: 'string', maxLength: 255},
            createdAt: {type: 'string', format: 'date-time'},
        }),
        PushEvaluatorPromptVersionHistoryV1: objectSchema({
            contractVersion: enumSchema(['push-evaluator-prompt-contract-v2']),
            projectId: {type: 'string', format: 'uuid'},
            evaluatorCode: {type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,119}$'},
            definitionRevision: {type: 'integer', format: 'int64', minimum: 1},
            versions: {
                type: 'array', minItems: 1,
                items: ref('PushEvaluatorPromptVersionSummaryV1'),
            },
        }),
        PushEvaluatorPromptVersionV1: objectSchema({
            contractVersion: enumSchema(['push-evaluator-prompt-contract-v2']),
            projectId: {type: 'string', format: 'uuid'},
            evaluatorCode: {type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,119}$'},
            familyCode: {type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,79}$'},
            taskType: enumSchema([
                'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
                'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY',
                'CONFIGURABLE_EVALUATOR_EXECUTE',
            ]),
            definitionRevision: {type: 'integer', format: 'int64', minimum: 1},
            evaluatorVersionId: {type: 'string', format: 'uuid'},
            version: {type: 'integer', minimum: 1},
            baseVersionId: {type: 'string', format: 'uuid', nullable: true},
            sourceTemplateVersionId: {
                type: 'string', format: 'uuid', nullable: true,
            },
            promptTemplate: {type: 'string', minLength: 1, maxLength: 4_000},
            promptDigest: digest,
            qualityState: enumSchema([
                'NEEDS_CHECK', 'DEVELOPMENT_PASSED', 'CALIBRATED',
            ]),
            lintIssues: {
                type: 'array', items: ref('PushProfileV1PromptLintIssue'),
            },
            protection: ref('PushProfileV1PromptProtection'),
            modelBinding: ref('PushEvaluatorPromptModelBindingV1'),
            modelConfiguration: ref('PushEvaluatorPromptModelConfigurationV1'),
            runtimeConfiguration: ref('PushEvaluatorRuntimeConfigurationV1'),
            labels: {
                type: 'array', uniqueItems: true,
                items: ref('PushEvaluatorPromptVersionLabelV1'),
            },
            current: {type: 'boolean'},
            createdBy: {type: 'string', maxLength: 255},
            createdAt: {type: 'string', format: 'date-time'},
        }),
        UpdatePushEvaluatorPromptVersionRequestV1: objectSchema({
            promptTemplate: {type: 'string', minLength: 1, maxLength: 4_000},
            modelBinding: ref('PushEvaluatorPromptModelBindingV1'),
            modelConfiguration: ref('PushEvaluatorPromptModelConfigurationV1'),
            runtimeConfiguration: ref('PushEvaluatorRuntimeConfigurationV1'),
        }, ['promptTemplate', 'modelBinding']),
        ImportPushEvaluatorTemplateVersionRequestV1: objectSchema({
            templateVersionId: {type: 'string', format: 'uuid'},
            baseEvaluatorVersionId: {
                type: 'string', format: 'uuid', nullable: true,
            },
        }, ['templateVersionId']),
        MovePushEvaluatorPromptVersionLabelRequestV1: objectSchema({
            versionId: {type: 'string', format: 'uuid'},
        }),
        PushEvaluatorResultContractV1: objectSchema({
            valueKind: enumSchema(['CATEGORICAL', 'NUMERIC', 'ADVISORY']),
            direction: enumSchema(['HIGHER_IS_BETTER', 'NEUTRAL']),
            categories: stringArray,
            specialStates: stringArray,
            outcomeMapping: ref('PushEvaluatorOutcomeMappingV1'),
            evidenceRequired: {type: 'boolean'},
            reasoningStored: {type: 'boolean', enum: [false]},
            scoreScale: {...ref('PushEvaluatorScoreScaleV1'), nullable: true},
        }),
        PushEvaluatorUsageSummaryV1: objectSchema({
            available: {type: 'boolean'},
            publishedProfileCount: {type: 'integer', minimum: 0},
            activeDraftCount: {type: 'integer', minimum: 0},
            defaultProfileCount: {type: 'integer', minimum: 0},
            historicalPublishedProfileCount: {type: 'integer', minimum: 0},
            resolutionMode: enumSchema(['EXPLICIT', 'INHERITED_FROM_GROUP']),
            reasonCode: {type: 'string'},
        }),
        PushEvaluatorUsageRowV1: objectSchema({
            kind: enumSchema(['ACTIVE_DRAFT', 'PUBLISHED', 'HISTORICAL']),
            profileFamilyId: {type: 'string', format: 'uuid'},
            profileId: {type: 'string', format: 'uuid', nullable: true},
            draftId: {type: 'string', format: 'uuid', nullable: true},
            version: {type: 'integer', minimum: 1, nullable: true},
            profileName: {type: 'string'},
            defaultProfile: {type: 'boolean'},
            resolutionMode: enumSchema(['EXPLICIT', 'INHERITED_FROM_GROUP']),
            href: {type: 'string'},
        }),
        PushEvaluatorUsageV1: objectSchema({
            projectId: {type: 'string', format: 'uuid'},
            evaluatorCode: {type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,119}$'},
            policyVersion: {type: 'string'},
            summary: ref('PushEvaluatorUsageSummaryV1'),
            rows: {type: 'array', items: ref('PushEvaluatorUsageRowV1')},
        }),
        PushEvaluatorActionV1: objectSchema({
            code: enumSchema(['VIEW_DETAIL']),
            allowed: {type: 'boolean'},
            href: {type: 'string'},
            reasonCode: {type: 'string'},
        }),
        PushEvaluatorSummaryV1: objectSchema({
            evaluatorCode: {type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,119}$'},
            definitionOwnership: ref('PushEvaluatorDefinitionOwnershipV1'),
            lifecycleState: ref('PushEvaluatorDefinitionLifecycleStateV1'),
            definitionRevision: {type: 'integer', format: 'int64', minimum: 1},
            definitionEtag: {type: 'string'},
            familyCode: {type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,79}$'},
            label: {type: 'string'},
            description: {type: 'string'},
            mechanisms: {
                type: 'array', items: ref('PushEvaluatorMechanismV1'), minItems: 1,
            },
            resultContract: ref('PushEvaluatorResultContractV1'),
            authority: ref('PushEvaluatorAuthorityV1'),
            applicability: ref('PushEvaluatorApplicabilityV1'),
            missingContextOutcome: ref('PushEvaluatorMissingContextOutcomeV1'),
            severity: ref('PushEvaluatorPenaltySeverityV1'),
            referenceRequired: {type: 'boolean'},
            requiredReferenceTypes: {
                type: 'array',
                items: enumSchema(PROJECT_DICTIONARY_TYPES),
            },
            versionRef: ref('PushEvaluatorVersionRefV1'),
            maintainer: {type: 'string'},
            sourceStatus: ref('PushEvaluatorSourceStatusV1'),
            usageSummary: ref('PushEvaluatorUsageSummaryV1'),
            actions: {
                type: 'array', items: ref('PushEvaluatorActionV1'), minItems: 1,
            },
        }),
        PushEvaluatorFacetOptionV1: objectSchema({
            value: {type: 'string'},
            count: {type: 'integer', minimum: 0},
        }),
        PushEvaluatorFacetsV1: objectSchema(Object.fromEntries([
            'families', 'mechanisms', 'authorities',
            'applicabilities', 'sourceStatuses',
            'lifecycleStates',
        ].map(name => [name, {
            type: 'array', items: ref('PushEvaluatorFacetOptionV1'),
        }]))),
        PushEvaluatorCatalogV1: objectSchema({
            contractVersion: enumSchema(['push-evaluator-catalog-api-v1']),
            catalogVersion: enumSchema(['push-evaluator-catalog-ru-v1']),
            projectId: {type: 'string', format: 'uuid'},
            locale: enumSchema(['ru-RU']),
            generatedAt: {type: 'string', format: 'date-time'},
            currentPolicyRef: ref('PushEvaluatorPolicyRefV1'),
            total: {type: 'integer', minimum: 0},
            filteredTotal: {type: 'integer', minimum: 0},
            limit: {type: 'integer', minimum: 1, maximum: 100},
            offset: {type: 'integer', minimum: 0},
            filters: {type: 'object', additionalProperties: {type: 'string'}},
            facets: ref('PushEvaluatorFacetsV1'),
            items: {type: 'array', items: ref('PushEvaluatorSummaryV1')},
        }),
        PushEvaluatorSourceClauseRefV1: objectSchema({
            sourceClauseId: {type: 'string'},
            positiveExampleRef: {type: 'string'},
            negativeExampleRef: {type: 'string'},
            exceptionRef: {type: 'string'},
        }),
        PushEvaluatorOwnershipV1: objectSchema({
            sourceDecisionOwner: {type: 'string'},
            findingOwner: {type: 'string'},
            penaltyOwner: {type: 'string'},
        }),
        PushEvaluatorImplementationV1: objectSchema(
            {
                mechanisms: {
                    type: 'array', items: ref('PushEvaluatorMechanismV1'), minItems: 1,
                },
                deterministicImplementationVersion: {type: 'string'},
                semanticTaskType: {type: 'string'},
                promptView: {type: 'string'},
                executableCodeExposed: {type: 'boolean', enum: [false]},
            },
            [
                'mechanisms', 'deterministicImplementationVersion',
                'semanticTaskType', 'promptView', 'executableCodeExposed',
            ],
        ),
        PushEvaluatorSecurityDisclosureV1: objectSchema({
            rawPromptIncluded: {type: 'boolean', enum: [false]},
            protectedEnvelopeIncluded: {type: 'boolean', enum: [false]},
            providerPayloadIncluded: {type: 'boolean', enum: [false]},
            chainOfThoughtIncluded: {type: 'boolean', enum: [false]},
        }),
        PushEvaluatorDetailV1: objectSchema({
            summary: ref('PushEvaluatorSummaryV1'),
            contextRequirements: stringArray,
            referenceRequirements: {
                type: 'array', items: ref('PushEvaluatorReferenceVersionFieldV1'),
            },
            ownership: ref('PushEvaluatorOwnershipV1'),
            sourceClauses: {
                type: 'array', items: ref('PushEvaluatorSourceClauseRefV1'), minItems: 1,
            },
            implementation: ref('PushEvaluatorImplementationV1'),
            versionHistory: {
                type: 'array', items: ref('PushEvaluatorVersionRefV1'), minItems: 1,
            },
            securityDisclosure: ref('PushEvaluatorSecurityDisclosureV1'),
        }),
        PushEvaluatorCapabilityV1: objectSchema({
            code: enumSchema([
                'READ_LIBRARY', 'VIEW_EVALUATOR_DETAIL', 'VIEW_EVALUATOR_USAGE',
                'VIEW_RAW_EVALUATOR_PROMPT',
                'CONFIGURE_EVALUATOR_IN_PROFILE', 'CREATE_EVALUATOR',
                'EDIT_EVALUATOR', 'ARCHIVE_EVALUATOR', 'RESTORE_EVALUATOR',
                'DELETE_EVALUATOR',
            ]),
            allowed: {type: 'boolean'},
            requiredPermission: {type: 'string'},
            reasonCode: {type: 'string'},
        }),
        PushEvaluatorCapabilitiesV1: objectSchema({
            projectId: {type: 'string', format: 'uuid'},
            contractVersion: enumSchema(['push-evaluator-catalog-api-v1']),
            readOnly: {type: 'boolean'},
            operations: {
                type: 'array', items: ref('PushEvaluatorCapabilityV1'), minItems: 1,
            },
        }),
        PushEvaluatorDefinitionActionV1: objectSchema({
            code: enumSchema([
                'EDIT_METADATA', 'ACTIVATE', 'ARCHIVE', 'RESTORE', 'DELETE',
            ]),
            allowed: {type: 'boolean'},
            reasonCode: {type: 'string'},
        }),
        PushEvaluatorDeletionBlockersV1: objectSchema({
            packaged: {type: 'boolean'},
            notDraft: {type: 'boolean'},
            hasPromptDefinition: {type: 'boolean'},
            everBound: {type: 'boolean'},
            everExecuted: {type: 'boolean'},
            usageProjectionUnavailable: {type: 'boolean'},
            activeDraftCount: {type: 'integer', minimum: 0},
            publishedProfileCount: {type: 'integer', minimum: 0},
            historicalPublishedProfileCount: {type: 'integer', minimum: 0},
        }),
        PushEvaluatorDefinitionV1: objectSchema(
            {
                contractVersion: enumSchema(['push-evaluator-definition-lifecycle-v1']),
                projectId: {type: 'string', format: 'uuid'},
                evaluatorCode: {type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,119}$'},
                familyCode: {type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,79}$'},
                ownership: ref('PushEvaluatorDefinitionOwnershipV1'),
                lifecycleState: ref('PushEvaluatorDefinitionLifecycleStateV1'),
                restoreState: {
                    ...ref('PushEvaluatorDefinitionLifecycleStateV1'), nullable: true,
                },
                label: {type: 'string', maxLength: 200},
                description: {type: 'string', maxLength: 2000},
                definitionRevision: {type: 'integer', format: 'int64', minimum: 1},
                etag: {type: 'string'},
                deletionBlockers: ref('PushEvaluatorDeletionBlockersV1'),
                actions: {
                    type: 'array', items: ref('PushEvaluatorDefinitionActionV1'),
                },
                createdBy: {type: 'string', maxLength: 255},
                createdAt: {type: 'string', format: 'date-time'},
                updatedBy: {type: 'string', maxLength: 255},
                updatedAt: {type: 'string', format: 'date-time'},
                archivedBy: {type: 'string', maxLength: 255, nullable: true},
                archivedAt: {type: 'string', format: 'date-time', nullable: true},
                archiveReason: {type: 'string', maxLength: 500, nullable: true},
            },
            [
                'contractVersion', 'projectId', 'evaluatorCode', 'familyCode',
                'ownership', 'lifecycleState', 'label', 'description',
                'definitionRevision', 'etag', 'deletionBlockers', 'actions',
                'createdBy', 'createdAt', 'updatedBy', 'updatedAt',
            ],
        ),
        CreatePushEvaluatorDefinitionRequestV1: objectSchema({
            evaluatorCode: {type: 'string', pattern: '^[A-Z][A-Z0-9_]{1,119}$', maxLength: 120},
            familyCode: {type: 'string', pattern: '^[A-Z][A-Z0-9_]{1,79}$', maxLength: 80},
            label: {type: 'string', minLength: 1, maxLength: 200},
            description: {type: 'string', minLength: 1, maxLength: 2000},
        }),
        UpdatePushEvaluatorDefinitionRequestV1: objectSchema({
            label: {type: 'string', minLength: 1, maxLength: 200},
            description: {type: 'string', minLength: 1, maxLength: 2000},
        }),
        PushEvaluatorDefinitionReasonRequestV1: objectSchema({
            reason: {type: 'string', minLength: 1, maxLength: 500},
        }),
        PushEvaluatorDefinitionDeletionV1: objectSchema({
            contractVersion: enumSchema(['push-evaluator-definition-lifecycle-v1']),
            projectId: {type: 'string', format: 'uuid'},
            evaluatorCode: {type: 'string', pattern: '^[A-Z][A-Z0-9_]{1,79}$'},
            deleted: {type: 'boolean', enum: [true]},
            eventId: {type: 'string', format: 'uuid'},
            occurredAt: {type: 'string', format: 'date-time'},
        }),
        PushEvaluatorExecutionSummaryV1: objectSchema(
            {
                projectId: {type: 'string', format: 'uuid'},
                evaluatorCode: {type: 'string', pattern: '^[A-Z][A-Z0-9_]{1,79}$'},
                evaluatorVersionId: {type: 'string', format: 'uuid'},
                evaluatorVersion: {type: 'integer', minimum: 1},
                runId: {type: 'string', format: 'uuid'},
                profileId: {type: 'string', format: 'uuid'},
                profileFamilyId: {type: 'string', format: 'uuid', nullable: true},
                profileName: {type: 'string'},
                profileVersion: {type: 'integer', minimum: 1},
                familyCode: {
                    type: 'string', pattern: '^[A-Z][A-Z0-9_]{1,79}$',
                },
                mechanisms: {
                    type: 'array', minItems: 1, items: {type: 'string'},
                },
                runStatus: enumSchema([
                    'VALIDATING', 'EVALUATING', 'AGGREGATING', 'COMPLETED',
                    'FAILED', 'CANCELLED',
                ]),
                sourceState: enumSchema(['AVAILABLE', 'EXPIRED', 'DELETED']),
                outcomeState: enumSchema([
                    'NO_VIOLATIONS', 'VIOLATIONS_FOUND', 'SCORED', 'INCOMPLETE',
                    'FAILED', 'CANCELLED',
                ]),
                runVerdict: {
                    type: 'string', enum: ['PASS', 'REVIEW', 'BLOCK'], nullable: true,
                },
                totalRows: {type: 'integer', minimum: 0},
                processedRows: {type: 'integer', minimum: 0},
                findingCount: {type: 'integer', minimum: 0},
                semanticAttemptCount: {type: 'integer', minimum: 0},
                inputTokens: {type: 'integer', minimum: 0},
                outputTokens: {type: 'integer', minimum: 0},
                latencyMillis: {type: 'integer', format: 'int64', minimum: 0},
                latestSemanticAttemptId: {
                    type: 'string', format: 'uuid', nullable: true,
                },
                sharedSemanticTrace: {type: 'boolean'},
                startedAt: {type: 'string', format: 'date-time'},
                completedAt: {type: 'string', format: 'date-time', nullable: true},
                runHref: {type: 'string'},
                resultSchemaVersion: {
                    type: 'string',
                    enum: [
                        'push-evaluator-result-envelope-v1',
                        'push-evaluator-result-envelope-v2',
                    ],
                    nullable: true,
                },
                averageScore: {
                    type: 'number', minimum: 0, maximum: 1, nullable: true,
                },
                scoreCoverage: {
                    type: 'number', minimum: 0, maximum: 1, nullable: true,
                },
            },
            [
                'projectId', 'evaluatorCode', 'evaluatorVersionId',
                'evaluatorVersion', 'runId', 'profileId', 'profileName',
                'profileVersion', 'familyCode', 'mechanisms', 'runStatus', 'sourceState',
                'outcomeState', 'totalRows', 'processedRows', 'findingCount',
                'semanticAttemptCount', 'inputTokens', 'outputTokens',
                'latencyMillis', 'sharedSemanticTrace', 'startedAt', 'runHref',
            ],
        ),
        PushEvaluatorExecutionPageV1: objectSchema(
            {
                contractVersion: enumSchema(['push-evaluator-execution-history-v1']),
                projectId: {type: 'string', format: 'uuid'},
                evaluatorCode: {type: 'string', pattern: '^[A-Z][A-Z0-9_]{1,79}$'},
                items: {
                    type: 'array', items: ref('PushEvaluatorExecutionSummaryV1'),
                },
                nextCursor: {type: 'string', nullable: true},
                limit: {type: 'integer', minimum: 1, maximum: 100},
            },
            ['contractVersion', 'projectId', 'evaluatorCode', 'items', 'limit'],
        ),
        PushEvaluatorExecutionFindingV1: objectSchema({
            findingId: {type: 'string', format: 'uuid'},
            severity: {type: 'string'},
            verificationStatus: {type: 'string'},
            evidence: {nullable: true},
            details: {type: 'object', additionalProperties: true},
        }),
        PushEvaluatorExecutionRowV1: objectSchema({
            rowId: {type: 'string', format: 'uuid'},
            rowNumber: {type: 'integer', minimum: 1},
            sourceState: enumSchema(['AVAILABLE', 'EXPIRED', 'DELETED']),
            inputValues: {type: 'object', additionalProperties: true},
            result: {type: 'object', additionalProperties: true},
            findings: {
                type: 'array', items: ref('PushEvaluatorExecutionFindingV1'),
            },
        }),
        PushEvaluatorLlmExchangeV1: objectSchema({
            attemptId: {type: 'string', format: 'uuid'},
            status: {type: 'string'},
            taskType: {type: 'string'},
            model: {type: 'string'},
            promptVersion: {type: 'string'},
            llmRequestText: {type: 'string'},
            llmResponseText: {type: 'string', nullable: true},
            unavailableReason: {type: 'string', nullable: true},
            inputTokens: {type: 'integer', minimum: 0},
            outputTokens: {type: 'integer', minimum: 0},
            latencyMillis: {type: 'integer', minimum: 0},
            startedAt: {type: 'string', format: 'date-time'},
            completedAt: {type: 'string', format: 'date-time', nullable: true},
        }),
        PushEvaluatorExecutionDetailV1: objectSchema({
            contractVersion: enumSchema(['push-evaluator-execution-history-v1']),
            execution: ref('PushEvaluatorExecutionSummaryV1'),
            rows: {type: 'array', items: ref('PushEvaluatorExecutionRowV1')},
            llmExchanges: {
                type: 'array', items: ref('PushEvaluatorLlmExchangeV1'),
            },
            immutableSourceProjection: {type: 'boolean', enum: [true]},
            rawPushIncluded: {type: 'boolean', enum: [false]},
            providerPayloadIncluded: {type: 'boolean', enum: [false]},
            chainOfThoughtIncluded: {type: 'boolean', enum: [false]},
        }),
    });
};

const installEvaluatorTemplateSchemas = v1 => {
    const target = v1.components.schemas;
    const enumSchema = values => ({type: 'string', enum: values});
    const objectSchema = (properties, required = Object.keys(properties)) => ({
        type: 'object',
        additionalProperties: false,
        properties,
        required,
    });
    const digest = {type: 'string', pattern: '^[0-9a-f]{64}$'};
    const uuid = {type: 'string', format: 'uuid'};
    const instant = {type: 'string', format: 'date-time'};
    const nullableUuid = {...uuid, nullable: true};
    const textList = {
        type: 'array',
        maxItems: 64,
        items: {type: 'string', minLength: 1, maxLength: 2_000},
    };

    Object.assign(target, {
        PushEvaluatorTemplateLifecycleV1: enumSchema([
            'DRAFT', 'ACTIVE', 'ARCHIVED',
        ]),
        PushEvaluatorTemplateEvidenceV1: objectSchema({
            field: enumSchema(['title', 'description']),
            exactExcerpt: {type: 'string', minLength: 1, maxLength: 512},
        }),
        PushEvaluatorTemplateExampleV1: objectSchema({
            kind: enumSchema([
                'COMPLIANT', 'VIOLATION', 'NEAR_MISS', 'EXCEPTION',
                'MISSING_CONTEXT', 'GOOD', 'BAD', 'BOUNDARY',
                'REFERENCE', 'MISSING_REFERENCE',
            ]),
            title: {type: 'string', minLength: 1, maxLength: 1_024},
            description: {type: 'string', minLength: 1, maxLength: 2_048},
            context: {
                type: 'object',
                additionalProperties: {type: 'string', maxLength: 2_000},
            },
            expectedOutcome: {...enumSchema([
                'COMPLIANT', 'MINOR_DEVIATION', 'MAJOR_DEVIATION',
                'VIOLATION', 'REVIEW', 'ABSTAIN',
            ]), nullable: true},
            expectedReasonCodes: {
                type: 'array', maxItems: 8,
                items: enumSchema([
                    'RULE_COMPLIANT', 'MINOR_DEVIATION_OBSERVED',
                    'MAJOR_DEVIATION_OBSERVED', 'RULE_VIOLATION_OBSERVED',
                    'MANUAL_REVIEW_REQUIRED',
                ]),
            },
            expectedEvidence: {
                type: 'array', maxItems: 2,
                items: ref('PushEvaluatorTemplateEvidenceV1'),
            },
            expectedScore: {
                type: 'number', minimum: 0, maximum: 1, nullable: true,
            },
            expectedReason: {
                type: 'string', minLength: 1, maxLength: 1_000, nullable: true,
            },
        }),
        PushEvaluatorNumericRubricV1: objectSchema({
            rubricVersion: enumSchema(['push-evaluator-numeric-rubric-v1']),
            judgeRole: {type: 'string', minLength: 1, maxLength: 1_000},
            metricDefinition: {type: 'string', minLength: 1, maxLength: 2_000},
            allowedInputs: {...textList, minItems: 1},
            procedure: {...textList, minItems: 1},
            highScoreCriteria: {...textList, minItems: 1},
            lowScoreCriteria: {...textList, minItems: 1},
            reasonPolicy: {type: 'string', minLength: 1, maxLength: 1_000},
            evidencePolicy: {type: 'string', minLength: 1, maxLength: 1_000},
        }),
        PushEvaluatorTemplateMissingContextDecisionsV1: objectSchema({
            noContextRequired: {type: 'string', minLength: 1, maxLength: 1_000},
            notApplicable: {type: 'string', minLength: 1, maxLength: 1_000},
            review: {type: 'string', minLength: 1, maxLength: 1_000},
            reviewFactCheck: {type: 'string', minLength: 1, maxLength: 1_000},
            deferred: {type: 'string', minLength: 1, maxLength: 1_000},
        }),
        PushEvaluatorTemplateRendererConfigurationV1: objectSchema({
            configurationVersion: enumSchema([
                'push-evaluator-template-renderer-configuration-v1',
                'push-evaluator-template-renderer-configuration-v2',
            ]),
            promptTemplate: {type: 'string', minLength: 1, maxLength: 12_000},
            listItemTemplate: {type: 'string', minLength: 1, maxLength: 500},
            emptyListText: {type: 'string', minLength: 1, maxLength: 500},
            exampleTemplate: {type: 'string', minLength: 1, maxLength: 4_000},
            contextEntryTemplate: {type: 'string', minLength: 1, maxLength: 1_000},
            evidenceTemplate: {type: 'string', minLength: 1, maxLength: 1_000},
            missingContextDecisions: ref(
                'PushEvaluatorTemplateMissingContextDecisionsV1',
            ),
            anchorTemplate: {
                type: 'string', minLength: 1, maxLength: 1_000, nullable: true,
            },
        }),
        PushEvaluatorTemplateContentV1: objectSchema({
            contentVersion: enumSchema([
                'push-evaluator-template-content-v1',
                'push-evaluator-template-content-v2',
                'push-evaluator-template-content-v3',
            ]),
            objective: {type: 'string', minLength: 1, maxLength: 2_000},
            applicability: textList,
            violationCriteria: {...textList, minItems: 1},
            compliantCriteria: {...textList, minItems: 1},
            exclusions: textList,
            exceptions: textList,
            requiredContext: textList,
            requiredReferenceTypes: {
                type: 'array',
                uniqueItems: true,
                items: enumSchema(PROJECT_DICTIONARY_TYPES),
            },
            missingContextOutcome: enumSchema([
                'NO_CONTEXT_REQUIRED', 'NOT_APPLICABLE', 'REVIEW',
                'REVIEW_FACT_CHECK', 'DEFERRED',
            ]),
            examples: {
                type: 'array', maxItems: 8,
                items: ref('PushEvaluatorTemplateExampleV1'),
            },
            rendererConfiguration: {
                ...ref('PushEvaluatorTemplateRendererConfigurationV1'),
                nullable: true,
            },
            numericRubric: {
                ...ref('PushEvaluatorNumericRubricV1'),
                nullable: true,
            },
        }, [
            'contentVersion',
            'objective',
            'applicability',
            'violationCriteria',
            'compliantCriteria',
            'exclusions',
            'exceptions',
            'requiredContext',
            'missingContextOutcome',
            'examples',
        ]),
        PushEvaluatorTemplateDefinitionSummaryV1: objectSchema({
            evaluatorCode: {
                type: 'string', pattern: '^[A-Z][A-Z0-9_]{1,119}$',
            },
            familyCode: {
                type: 'string', pattern: '^[A-Z][A-Z0-9_]{1,79}$',
            },
            label: {type: 'string', minLength: 1, maxLength: 200},
            description: {type: 'string', minLength: 1, maxLength: 2_000},
            lifecycleState: ref('PushEvaluatorTemplateLifecycleV1'),
            definitionRevision: {type: 'integer', format: 'int64', minimum: 1},
            currentVersionId: nullableUuid,
            productionVersionId: nullableUuid,
            updatedAt: instant,
        }),
        PushEvaluatorTemplateVersionSummaryV1: objectSchema({
            versionId: uuid,
            version: {type: 'integer', minimum: 1},
            baseVersionId: nullableUuid,
            contentDigest: digest,
            promptDigest: digest,
            current: {type: 'boolean'},
            production: {type: 'boolean'},
            createdBy: {type: 'string', minLength: 1, maxLength: 255},
            createdAt: instant,
        }),
        PushEvaluatorTemplateVersionV1: objectSchema({
            contractVersion: enumSchema(['push-evaluator-template-contract-v1']),
            evaluatorCode: {
                type: 'string', pattern: '^[A-Z][A-Z0-9_]{1,119}$',
            },
            familyCode: {
                type: 'string', pattern: '^[A-Z][A-Z0-9_]{1,79}$',
            },
            label: {type: 'string', minLength: 1, maxLength: 200},
            description: {type: 'string', minLength: 1, maxLength: 2_000},
            lifecycleState: ref('PushEvaluatorTemplateLifecycleV1'),
            definitionRevision: {type: 'integer', format: 'int64', minimum: 1},
            versionId: uuid,
            version: {type: 'integer', minimum: 1},
            baseVersionId: nullableUuid,
            content: ref('PushEvaluatorTemplateContentV1'),
            compiledPrompt: {type: 'string', minLength: 1, maxLength: 16_384},
            contentDigest: digest,
            promptDigest: digest,
            modelConfiguration: ref('PushEvaluatorPromptModelConfigurationV1'),
            runtimeConfiguration: ref('PushEvaluatorRuntimeConfigurationV1'),
            lintIssues: {
                type: 'array', maxItems: 128,
                items: ref('PushProfileV1PromptLintIssue'),
            },
            current: {type: 'boolean'},
            production: {type: 'boolean'},
            createdBy: {type: 'string', minLength: 1, maxLength: 255},
            createdAt: instant,
        }),
        PushEvaluatorTemplateDetailV1: objectSchema({
            contractVersion: enumSchema(['push-evaluator-template-contract-v1']),
            definition: ref('PushEvaluatorTemplateDefinitionSummaryV1'),
            versions: {
                type: 'array', maxItems: 10_000,
                items: ref('PushEvaluatorTemplateVersionSummaryV1'),
            },
        }),
        PushEvaluatorTemplateCatalogV1: objectSchema({
            contractVersion: enumSchema(['push-evaluator-template-contract-v1']),
            templates: {
                type: 'array', maxItems: 10_000,
                items: ref('PushEvaluatorTemplateDefinitionSummaryV1'),
            },
        }),
        PushEvaluatorTemplatePreviewV1: objectSchema({
            contractVersion: enumSchema(['push-evaluator-template-contract-v1']),
            content: ref('PushEvaluatorTemplateContentV1'),
            compiledPrompt: {type: 'string', minLength: 1, maxLength: 16_384},
            contentDigest: digest,
            promptDigest: digest,
            lintIssues: {
                type: 'array', maxItems: 128,
                items: ref('PushProfileV1PromptLintIssue'),
            },
        }),
        CreatePushEvaluatorTemplateRequestV1: objectSchema({
            evaluatorCode: {
                type: 'string', pattern: '^[A-Z][A-Z0-9_]{1,119}$',
            },
            familyCode: {
                type: 'string', pattern: '^[A-Z][A-Z0-9_]{1,79}$',
            },
            label: {type: 'string', minLength: 1, maxLength: 200},
            description: {type: 'string', minLength: 1, maxLength: 2_000},
        }),
        PreviewPushEvaluatorTemplateRequestV1: objectSchema({
            content: ref('PushEvaluatorTemplateContentV1'),
            runtimeConfiguration: ref('PushEvaluatorRuntimeConfigurationV1'),
        }),
        CreatePushEvaluatorTemplateVersionRequestV1: objectSchema({
            baseVersionId: nullableUuid,
            content: ref('PushEvaluatorTemplateContentV1'),
            modelConfiguration: ref('PushEvaluatorPromptModelConfigurationV1'),
            runtimeConfiguration: ref('PushEvaluatorRuntimeConfigurationV1'),
        }),
        MovePushEvaluatorTemplateLabelRequestV1: objectSchema({
            versionId: uuid,
        }),
        ActivatePushEvaluatorTemplateRequestV1: objectSchema({
            versionId: uuid,
        }),
    });
};

const installParameters = v1 => {
    Object.assign(v1.components.parameters, {
        RunId: parameter('runId', 'path', {type: 'string', format: 'uuid'}, true),
        RowId: parameter('rowId', 'path', {type: 'string', format: 'uuid'}, true),
        RowEvaluationId: parameter(
            'rowEvaluationId',
            'path',
            {type: 'string', format: 'uuid'},
            true,
        ),
        StageAttemptId: parameter(
            'stageAttemptId',
            'path',
            {type: 'string', format: 'uuid'},
            true,
        ),
        ExportId: parameter(
            'exportId',
            'path',
            {type: 'string', format: 'uuid'},
            true,
        ),
        EvaluatorCode: parameter(
            'evaluatorCode',
            'path',
            {type: 'string', pattern: '^[A-Z][A-Z0-9_]{1,119}$'},
            true,
        ),
        EvaluatorPolicyVersion: parameter(
            'policyVersion',
            'path',
            {type: 'string', minLength: 1, maxLength: 160},
            true,
        ),
    });
};

const installEvaluatorPaths = v1 => {
    const project = pathRef('ProjectId');
    const evaluatorCode = pathRef('EvaluatorCode');
    const policyVersion = pathRef('EvaluatorPolicyVersion');
    const promptVersionId = parameter(
        'versionId',
        'path',
        {type: 'string', format: 'uuid'},
        true,
    );
    const ifMatch = parameter(
        'If-Match',
        'header',
        {type: 'string'},
        true,
    );
    const idempotency = parameter(
        'Idempotency-Key',
        'header',
        {type: 'string', minLength: 8, maxLength: 200},
        true,
    );
    const stringFilter = name => parameter(name, 'query', {type: 'string'});
    const filters = [
        stringFilter('q'),
        stringFilter('familyCode'),
        stringFilter('mechanism'),
        stringFilter('authority'),
        stringFilter('applicability'),
        parameter('lifecycle', 'query', {
            type: 'string',
            enum: ['CURRENT', 'ACTIVE', 'DRAFT', 'ARCHIVED', 'ALL'],
            default: 'CURRENT',
        }),
        parameter('sort', 'query', {
            type: 'string',
            enum: ['POLICY_ORDER', 'NAME', 'FAMILY', 'METHOD', 'SEVERITY_AUTHORITY'],
            default: 'POLICY_ORDER',
        }),
    ];
    filters.push(parameter(
        'referenceRequired',
        'query',
        {type: 'boolean'},
    ));
    const limit = parameter(
        'limit',
        'query',
        {type: 'integer', minimum: 1, maximum: 100, default: 100},
    );
    const offset = parameter(
        'offset',
        'query',
        {type: 'integer', minimum: 0, default: 0},
    );
    Object.assign(v1.paths, {
        '/api/v1/projects/{projectId}/push-evaluators': {
            get: operation({
                operationId: 'listPushEvaluators',
                tag: EVALUATOR_TAG,
                parameters: [project, ...filters, limit, offset],
                response: ref('PushEvaluatorCatalogV1'),
            }),
            post: operation({
                operationId: 'createPushEvaluatorDefinition',
                tag: EVALUATOR_TAG,
                parameters: [project, idempotency],
                request: ref('CreatePushEvaluatorDefinitionRequestV1'),
                response: ref('PushEvaluatorDefinitionV1'),
                status: '201',
            }),
        },
        '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}': {
            get: operation({
                operationId: 'getPushEvaluator',
                tag: EVALUATOR_TAG,
                parameters: [project, evaluatorCode],
                response: ref('PushEvaluatorDetailV1'),
            }),
            patch: operation({
                operationId: 'updatePushEvaluatorDefinition',
                tag: EVALUATOR_TAG,
                parameters: [project, evaluatorCode, ifMatch, idempotency],
                request: ref('UpdatePushEvaluatorDefinitionRequestV1'),
                response: ref('PushEvaluatorDefinitionV1'),
            }),
            delete: operation({
                operationId: 'deletePushEvaluatorDefinition',
                tag: EVALUATOR_TAG,
                parameters: [
                    project, evaluatorCode, ifMatch, idempotency,
                    parameter('reason', 'query', {
                        type: 'string', minLength: 1, maxLength: 500,
                    }, true),
                ],
                response: ref('PushEvaluatorDefinitionDeletionV1'),
            }),
        },
        '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/definition': {
            get: operation({
                operationId: 'getPushEvaluatorDefinition',
                tag: EVALUATOR_TAG,
                parameters: [project, evaluatorCode],
                response: ref('PushEvaluatorDefinitionV1'),
            }),
        },
        '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/archive': {
            post: operation({
                operationId: 'archivePushEvaluatorDefinition',
                tag: EVALUATOR_TAG,
                parameters: [project, evaluatorCode, ifMatch, idempotency],
                request: ref('PushEvaluatorDefinitionReasonRequestV1'),
                response: ref('PushEvaluatorDefinitionV1'),
            }),
        },
        '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/activate': {
            post: operation({
                operationId: 'activatePushEvaluatorDefinition',
                tag: EVALUATOR_TAG,
                parameters: [project, evaluatorCode, ifMatch, idempotency],
                response: ref('PushEvaluatorDefinitionV1'),
            }),
        },
        '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/restore': {
            post: operation({
                operationId: 'restorePushEvaluatorDefinition',
                tag: EVALUATOR_TAG,
                parameters: [project, evaluatorCode, ifMatch, idempotency],
                response: ref('PushEvaluatorDefinitionV1'),
            }),
        },
        '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/executions': {
            get: operation({
                operationId: 'listPushEvaluatorExecutions',
                tag: EVALUATOR_TAG,
                parameters: [
                    project, evaluatorCode,
                    parameter('version', 'query', {type: 'integer', minimum: 1}),
                    parameter('status', 'query', {
                        type: 'string', enum: [
                            'VALIDATING', 'EVALUATING', 'AGGREGATING', 'COMPLETED',
                            'FAILED', 'CANCELLED',
                        ],
                    }),
                    parameter('profileId', 'query', {type: 'string', format: 'uuid'}),
                    parameter('runId', 'query', {type: 'string', format: 'uuid'}),
                    parameter('from', 'query', {type: 'string', format: 'date-time'}),
                    parameter('to', 'query', {type: 'string', format: 'date-time'}),
                    parameter('cursor', 'query', {type: 'string'}),
                    parameter('limit', 'query', {
                        type: 'integer', minimum: 1, maximum: 100, default: 25,
                    }),
                ],
                response: ref('PushEvaluatorExecutionPageV1'),
            }),
        },
        '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/executions/{runId}': {
            get: operation({
                operationId: 'getPushEvaluatorExecution',
                tag: EVALUATOR_TAG,
                parameters: [project, evaluatorCode, runId],
                response: ref('PushEvaluatorExecutionDetailV1'),
            }),
        },
        '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions': {
            get: operation({
                operationId: 'listPushEvaluatorPromptVersions',
                tag: EVALUATOR_TAG,
                parameters: [project, evaluatorCode],
                response: ref('PushEvaluatorPromptVersionHistoryV1'),
            }),
        },
        '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/prompt': {
            get: operation({
                operationId: 'getPushEvaluatorPromptVersion',
                tag: EVALUATOR_TAG,
                parameters: [project, evaluatorCode, promptVersionId],
                response: ref('PushEvaluatorPromptVersionV1'),
            }),
            put: operation({
                operationId: 'createPushEvaluatorPromptVersion',
                tag: EVALUATOR_TAG,
                parameters: [
                    project, evaluatorCode, promptVersionId, ifMatch, idempotency,
                ],
                request: ref('UpdatePushEvaluatorPromptVersionRequestV1'),
                response: ref('PushEvaluatorPromptVersionV1'),
                status: '201',
            }),
        },
        '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/prompt': {
            post: operation({
                operationId: 'createInitialPushEvaluatorPromptVersion',
                tag: EVALUATOR_TAG,
                parameters: [project, evaluatorCode, ifMatch, idempotency],
                request: ref('UpdatePushEvaluatorPromptVersionRequestV1'),
                response: ref('PushEvaluatorPromptVersionV1'),
                status: '201',
            }),
        },
        '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/template-imports': {
            post: operation({
                operationId: 'importPushEvaluatorTemplateVersion',
                tag: EVALUATOR_TAG,
                parameters: [project, evaluatorCode, ifMatch, idempotency],
                request: ref('ImportPushEvaluatorTemplateVersionRequestV1'),
                response: ref('PushEvaluatorPromptVersionV1'),
                status: '201',
            }),
        },
        '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/labels/{label}': {
            put: operation({
                operationId: 'movePushEvaluatorPromptVersionLabel',
                tag: EVALUATOR_TAG,
                parameters: [
                    project, evaluatorCode,
                    parameter(
                        'label', 'path',
                        ref('PushEvaluatorPromptVersionLabelV1'), true,
                    ),
                    ifMatch,
                ],
                request: ref('MovePushEvaluatorPromptVersionLabelRequestV1'),
                response: ref('PushEvaluatorPromptVersionHistoryV1'),
            }),
        },
        '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/usages': {
            get: operation({
                operationId: 'getPushEvaluatorUsages',
                tag: EVALUATOR_TAG,
                parameters: [project, evaluatorCode],
                response: ref('PushEvaluatorUsageV1'),
            }),
        },
        '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{policyVersion}': {
            get: operation({
                operationId: 'getPushEvaluatorVersion',
                tag: EVALUATOR_TAG,
                parameters: [project, evaluatorCode, policyVersion],
                response: ref('PushEvaluatorDetailV1'),
            }),
        },
        '/api/v1/projects/{projectId}/push-evaluator-capabilities': {
            get: operation({
                operationId: 'getPushEvaluatorCapabilities',
                tag: EVALUATOR_TAG,
                parameters: [project],
                response: ref('PushEvaluatorCapabilitiesV1'),
            }),
        },
    });
};

const installEvaluatorTemplatePaths = v1 => {
    const evaluatorCode = pathRef('EvaluatorCode');
    const versionId = parameter(
        'versionId',
        'path',
        {type: 'string', format: 'uuid'},
        true,
    );
    const label = parameter(
        'label',
        'path',
        ref('PushEvaluatorPromptVersionLabelV1'),
        true,
    );
    const ifMatch = parameter(
        'If-Match',
        'header',
        {type: 'string'},
        true,
    );
    const idempotency = parameter(
        'Idempotency-Key',
        'header',
        {type: 'string', minLength: 1, maxLength: 200},
        true,
    );

    Object.assign(v1.paths, {
        '/api/v1/push-evaluator-templates': {
            get: operation({
                operationId: 'listPushEvaluatorTemplates',
                tag: EVALUATOR_TEMPLATE_TAG,
                response: ref('PushEvaluatorTemplateCatalogV1'),
            }),
            post: operation({
                operationId: 'createPushEvaluatorTemplate',
                tag: EVALUATOR_TEMPLATE_TAG,
                parameters: [idempotency],
                request: ref('CreatePushEvaluatorTemplateRequestV1'),
                response: ref('PushEvaluatorTemplateDetailV1'),
                status: '201',
            }),
        },
        '/api/v1/push-evaluator-templates/{evaluatorCode}': {
            get: operation({
                operationId: 'getPushEvaluatorTemplate',
                tag: EVALUATOR_TEMPLATE_TAG,
                parameters: [evaluatorCode],
                response: ref('PushEvaluatorTemplateDetailV1'),
            }),
        },
        '/api/v1/push-evaluator-templates/{evaluatorCode}/versions/{versionId}': {
            get: operation({
                operationId: 'getPushEvaluatorTemplateVersion',
                tag: EVALUATOR_TEMPLATE_TAG,
                parameters: [evaluatorCode, versionId],
                response: ref('PushEvaluatorTemplateVersionV1'),
            }),
        },
        '/api/v1/push-evaluator-templates/{evaluatorCode}/preview': {
            post: operation({
                operationId: 'previewPushEvaluatorTemplate',
                tag: EVALUATOR_TEMPLATE_TAG,
                parameters: [evaluatorCode],
                request: ref('PreviewPushEvaluatorTemplateRequestV1'),
                response: ref('PushEvaluatorTemplatePreviewV1'),
            }),
        },
        '/api/v1/push-evaluator-templates/{evaluatorCode}/versions': {
            post: operation({
                operationId: 'createPushEvaluatorTemplateVersion',
                tag: EVALUATOR_TEMPLATE_TAG,
                parameters: [evaluatorCode, ifMatch, idempotency],
                request: ref('CreatePushEvaluatorTemplateVersionRequestV1'),
                response: ref('PushEvaluatorTemplateVersionV1'),
                status: '201',
            }),
        },
        '/api/v1/push-evaluator-templates/{evaluatorCode}/labels/{label}': {
            put: operation({
                operationId: 'movePushEvaluatorTemplateLabel',
                tag: EVALUATOR_TEMPLATE_TAG,
                parameters: [evaluatorCode, label, ifMatch],
                request: ref('MovePushEvaluatorTemplateLabelRequestV1'),
                response: ref('PushEvaluatorTemplateDetailV1'),
            }),
        },
        '/api/v1/push-evaluator-templates/{evaluatorCode}/activate': {
            post: operation({
                operationId: 'activatePushEvaluatorTemplate',
                tag: EVALUATOR_TEMPLATE_TAG,
                parameters: [evaluatorCode, ifMatch],
                request: ref('ActivatePushEvaluatorTemplateRequestV1'),
                response: ref('PushEvaluatorTemplateDetailV1'),
            }),
        },
    });
};

const installProjectDictionaryPaths = v1 => {
    v1.components.schemas.ProjectDictionaryType = {
        type: 'string',
        enum: PROJECT_DICTIONARY_TYPES,
    };
    const project = pathRef('ProjectId');
    const draftId = parameter(
        'draftId',
        'path',
        {type: 'string', format: 'uuid'},
        true,
    );
    const dictionaryType = parameter(
        'type',
        'path',
        ref('ProjectDictionaryType'),
        true,
    );
    const versionId = parameter(
        'versionId',
        'path',
        {type: 'string', format: 'uuid'},
        true,
    );
    const ifMatch = parameter(
        'If-Match',
        'header',
        {type: 'string'},
        true,
    );
    const idempotency = parameter(
        'Idempotency-Key',
        'header',
        {type: 'string', minLength: 1, maxLength: 200},
        true,
    );

    Object.keys(v1.paths)
        .filter(path => path.includes('/tone-of-voice/project-reference'))
        .forEach(path => delete v1.paths[path]);

    Object.assign(v1.paths, {
        '/api/v1/projects/{projectId}/push-project-dictionaries': {
            get: operation({
                operationId: 'listPushProjectDictionaries',
                tag: PROJECT_DICTIONARY_TAG,
                parameters: [project],
                response: {
                    type: 'array', items: ref('ProjectDictionaryTypeState'),
                },
            }),
        },
        '/api/v1/projects/{projectId}/push-project-dictionary-drafts': {
            post: operation({
                operationId: 'createPushProjectDictionaryDraft',
                tag: PROJECT_DICTIONARY_TAG,
                parameters: [project, idempotency],
                request: ref('CreateProjectDictionaryDraftRequest'),
                response: ref('ProjectDictionaryDraft'),
                status: '201',
            }),
        },
        '/api/v1/projects/{projectId}/push-project-dictionary-drafts/{draftId}': {
            get: operation({
                operationId: 'getPushProjectDictionaryDraft',
                tag: PROJECT_DICTIONARY_TAG,
                parameters: [project, draftId],
                response: ref('ProjectDictionaryDraft'),
            }),
            patch: operation({
                operationId: 'updatePushProjectDictionaryDraft',
                tag: PROJECT_DICTIONARY_TAG,
                parameters: [project, draftId, ifMatch],
                request: ref('UpdateProjectDictionaryDraftRequest'),
                response: ref('ProjectDictionaryDraft'),
            }),
        },
        '/api/v1/projects/{projectId}/push-project-dictionary-drafts/{draftId}/publish': {
            post: operation({
                operationId: 'publishPushProjectDictionaryDraft',
                tag: PROJECT_DICTIONARY_TAG,
                parameters: [project, draftId, ifMatch, idempotency],
                response: ref('PublishedProjectDictionaryVersion'),
                status: '201',
            }),
        },
        '/api/v1/projects/{projectId}/push-project-dictionary-versions/{type}': {
            get: operation({
                operationId: 'listPushProjectDictionaryVersions',
                tag: PROJECT_DICTIONARY_TAG,
                parameters: [project, dictionaryType],
                response: {
                    type: 'array', items: ref('PublishedProjectDictionaryVersion'),
                },
            }),
        },
        '/api/v1/projects/{projectId}/push-project-dictionary-versions/{type}/{versionId}': {
            get: operation({
                operationId: 'getPushProjectDictionaryVersion',
                tag: PROJECT_DICTIONARY_TAG,
                parameters: [project, dictionaryType, versionId],
                response: ref('PublishedProjectDictionaryVersion'),
            }),
        },
    });
};

const installProjectDictionaryMetadata = v1 => {
    const state = v1.components.schemas.ProjectDictionaryTypeState;
    if (!state) throw new Error('Missing ProjectDictionaryTypeState schema');
    state.properties.editor = {
        type: 'string',
        enum: ['CHIPS', 'TWO_COLUMN_TABLE'],
    };
    state.required = [...new Set([...(state.required ?? []), 'editor'])];
};

const moveProfileBuilderPathsToV1 = v1 => {
    Object.entries(v1.paths)
        .filter(([path]) => path.startsWith(
            '/api/v1/projects/{projectId}/push-evaluation-profile',
        ) || path.startsWith('/api/v1/projects/{projectId}/tone-of-voice/'))
        .forEach(([path, item]) => {
            const canonical = path.replace('/api/v1/', '/api/v1/');
            v1.paths[canonical] = item;
            delete v1.paths[path];
        });
};

const renameProfileBuilderOperationIdsToV1 = v1 => {
    Object.entries(v1.paths)
        .filter(([path]) => path.startsWith(
            '/api/v1/projects/{projectId}/push-evaluation-profile',
        ))
        .forEach(([, pathItem]) => {
            Object.values(pathItem).forEach(operation => {
                if (!operation || typeof operation !== 'object'
                    || typeof operation.operationId !== 'string') return;
                operation.operationId = operation.operationId
                    .replace('PushEvaluationProfileV1', 'PushEvaluationProfileV1')
                    .replace('PushProfileV1', 'PushProfileV1');
            });
        });
};

const installAuditPaths = v1 => {
    const runs = 'Push Quality Runs V1';
    const rows = 'Push Quality Rows V1';
    const score = 'Push Quality Score Explanation V1';
    const exports = 'Push Quality Exports V1';
    const metrics = 'Push Quality Metrics V1';
    const project = pathRef('ProjectId');
    const page = parameter('page', 'query', {
        type: 'integer', minimum: 0, default: 0,
    });
    const historySize = parameter('size', 'query', {
        type: 'integer', minimum: 1, maximum: 200, default: 20,
    });
    const rowSize = parameter('size', 'query', {
        type: 'integer', minimum: 1, maximum: 200, default: 50,
    });
    const live = parameter('live', 'query', {
        type: 'boolean', default: false,
    });
    const snapshot = parameter(
        'X-Push-Snapshot-Token',
        'header',
        {type: 'string'},
    );
    const ifMatch = parameter('If-Match', 'header', {type: 'string'});
    const idempotency = parameter(
        'Idempotency-Key',
        'header',
        {type: 'string', maxLength: 200},
    );
    const annotatedFormat = parameter(
        'format',
        'query',
        {type: 'string', enum: ['annotated_csv'], default: 'annotated_csv'},
    );
    const exportToken = parameter(
        'X-Export-Token',
        'header',
        {type: 'string'},
    );
    const filters = [
        'systemVerdict', 'effectiveVerdict', 'severity', 'ruleCode',
        'claimType', 'clusterId', 'reviewState', 'minimumScore',
        'maximumScore', 'language', 'duplicate', 'outlier', 'semanticState',
        'platform', 'provider',
    ].map(name => parameter(name, 'query', {type: 'string'}));

    Object.assign(v1.paths, {
        '/api/v1/push-quality/projects': {
            get: operation({
                operationId: 'listPushQualityProjectsV1',
                tag: runs,
                response: {type: 'array', items: ref('PushProjectOptionV1')},
            }),
        },
        '/api/v1/projects/{projectId}/push-evaluations': {
            get: operation({
                operationId: 'listPushEvaluationHistoryV1',
                tag: runs,
                parameters: [project, page, historySize],
                response: ref('PushEvaluationHistoryResponseV1'),
            }),
            post: operation({
                operationId: 'uploadPushEvaluationV1',
                tag: runs,
                parameters: [project],
                status: '201',
                requestMedia: 'multipart/form-data',
                request: {
                    type: 'object',
                    additionalProperties: false,
                    properties: {file: {type: 'string', format: 'binary'}},
                    required: ['file'],
                },
                response: ref('PushEvaluationResponseV1'),
            }),
        },
        '/api/v1/push-evaluations/{runId}/start': {
            post: operation({
                operationId: 'startPushEvaluationV1',
                tag: runs,
                parameters: [runId, ifMatch, idempotency],
                status: '202',
                request: ref('StartPushEvaluationRequestV1'),
                response: ref('PushEvaluationResponseV1'),
            }),
        },
        '/api/v1/push-evaluations/{runId}': {
            get: operation({
                operationId: 'getPushEvaluationV1',
                tag: runs,
                parameters: [runId],
                response: ref('PushEvaluationResponseV1'),
            }),
            delete: operation({
                operationId: 'deletePushEvaluationV1',
                tag: runs,
                parameters: [runId],
                status: '204',
            }),
        },
        '/api/v1/push-evaluations/{runId}/preview': {
            get: operation({
                operationId: 'getPushEvaluationDraftPreviewV1',
                tag: runs,
                parameters: [runId],
                response: ref('PushEvaluationDraftPreviewV1'),
            }),
        },
        '/api/v1/push-evaluations/{runId}/source': {
            get: operation({
                operationId: 'downloadPushEvaluationSourceV1',
                tag: runs,
                parameters: [runId],
                responseMedia: 'text/csv',
                response: {type: 'string', format: 'binary'},
            }),
        },
        '/api/v1/push-evaluations/{runId}/cancel': {
            post: operation({
                operationId: 'cancelPushEvaluationV1',
                tag: runs,
                parameters: [runId],
                response: ref('PushEvaluationResponseV1'),
            }),
        },
        '/api/v1/push-evaluations/{runId}/pause': {
            post: operation({
                operationId: 'pausePushEvaluationV1',
                tag: runs,
                parameters: [runId],
                response: ref('PushEvaluationResponseV1'),
            }),
        },
        '/api/v1/push-evaluations/{runId}/resume': {
            post: operation({
                operationId: 'resumePushEvaluationV1',
                tag: runs,
                parameters: [runId],
                response: ref('PushEvaluationResponseV1'),
            }),
        },
        '/api/v1/push-evaluations/{runId}/rescore': {
            post: operation({
                operationId: 'rescorePushEvaluationV1',
                tag: runs,
                parameters: [runId, idempotency],
                status: '202',
                response: ref('PushEvaluationResponseV1'),
            }),
        },
        '/api/v1/push-evaluations/{runId}/retry': {
            post: operation({
                operationId: 'retryPushEvaluationV1',
                tag: runs,
                parameters: [runId, idempotency],
                status: '202',
                response: ref('PushRunCommandResponseV1'),
            }),
        },
        '/api/v1/push-evaluations/{runId}/rows': {
            get: operation({
                operationId: 'listPushEvaluationRowsV1',
                tag: rows,
                parameters: [runId, page, rowSize, live, snapshot, ...filters],
                response: ref('PushEvaluationRowsResponseV1'),
            }),
        },
        '/api/v1/push-evaluations/{runId}/rows/{rowId}': {
            get: operation({
                operationId: 'getPushRowDetailV1',
                tag: rows,
                parameters: [runId, rowId],
                response: ref('PushRowDetailV1'),
            }),
        },
        '/api/v1/push-evaluations/{runId}/rows/{rowId}/corrected-runs': {
            post: operation({
                operationId: 'createCorrectedPushRunV1',
                tag: rows,
                parameters: [runId, rowId, ifMatch, idempotency],
                status: '202',
                request: ref('CorrectedPushRunRequestV1'),
                response: ref('CorrectedPushRunResponseV1'),
            }),
        },
        '/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations': {
            post: operation({
                operationId: 'createPushRowEvaluationV1',
                tag: rows,
                parameters: [runId, rowId, ifMatch, idempotency],
                status: '202',
                request: ref('PushRowEvaluationRequestV1'),
                response: ref('PushRowEvaluationCreatedV1'),
            }),
        },
        '/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}': {
            get: operation({
                operationId: 'getPushRowEvaluationDetailV1',
                tag: rows,
                parameters: [runId, rowId, rowEvaluationId],
                response: ref('PushRowDetailV1'),
            }),
        },
        '/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/retry': {
            post: operation({
                operationId: 'retryPushRowEvaluationV1',
                tag: rows,
                parameters: [runId, rowId, rowEvaluationId, idempotency],
                status: '202',
                response: ref('PushRowEvaluationCreatedV1'),
            }),
        },
        '/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/review': {
            post: operation({
                operationId: 'reviewPushRowEvaluationV1',
                tag: rows,
                parameters: [runId, rowId, rowEvaluationId, ifMatch],
                request: ref('PushRowReviewRequestV1'),
                response: ref('PushRowReviewResultV1'),
            }),
        },
        '/api/v1/push-evaluations/{runId}/score-explanation': {
            get: operation({
                operationId: 'getPushScoreExplanationV1',
                tag: score,
                parameters: [runId],
                response: ref('PushScoreExplanationV1'),
            }),
        },
        '/api/v1/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/semantic-attempts/{stageAttemptId}/exchange': {
            get: operation({
                operationId: 'getPushSemanticExchangeV1',
                tag: score,
                parameters: [runId, rowId, rowEvaluationId, stageAttemptId],
                response: ref('PushSemanticExchangeV1'),
            }),
        },
        '/api/v1/push-evaluations/{runId}/export': {
            get: operation({
                operationId: 'downloadPushAnnotatedExportV1',
                tag: exports,
                parameters: [runId, annotatedFormat, snapshot, ...filters],
                responseMedia: 'text/csv',
                response: {type: 'string', format: 'binary'},
            }),
        },
        '/api/v1/push-evaluations/{runId}/export/summary': {
            get: operation({
                operationId: 'downloadPushHumanSummaryV1',
                tag: exports,
                parameters: [runId, snapshot, ...filters],
                responseMedia: 'text/plain',
                response: {type: 'string', format: 'binary'},
            }),
        },
        '/api/v1/push-evaluations/{runId}/exports': {
            post: operation({
                operationId: 'createPushCorrectedExportV1',
                tag: exports,
                parameters: [runId, idempotency],
                status: '202',
                request: ref('PushCorrectedExportRequestV1'),
                response: ref('PushCorrectedExportCreatedV1'),
            }),
        },
        '/api/v1/push-evaluations/{runId}/exports/{exportId}': {
            get: operation({
                operationId: 'getPushExportStatusV1',
                tag: exports,
                parameters: [runId, exportId],
                response: ref('PushExportStatusV1'),
            }),
        },
        '/api/v1/push-evaluations/{runId}/exports/{exportId}/download': {
            get: operation({
                operationId: 'downloadPushCorrectedExportV1',
                tag: exports,
                parameters: [runId, exportId, exportToken],
                responseMedia: 'text/csv',
                response: {type: 'string', format: 'binary'},
            }),
        },
        '/api/v1/push-evaluations/{runId}/dashboard': {
            get: operation({
                operationId: 'getPushEvaluationDashboardV1',
                tag: metrics,
                parameters: [runId, snapshot, ...filters],
                response: ref('PushDashboardResponseV1'),
            }),
        },
        '/api/v1/projects/{projectId}/push-evaluations/compare': {
            get: operation({
                operationId: 'comparePushEvaluationsV1',
                tag: metrics,
                parameters: [
                    project,
                    parameter('baselineRunId', 'query', {type: 'string', format: 'uuid'}, true),
                    parameter('candidateRunId', 'query', {type: 'string', format: 'uuid'}, true),
                ],
                response: ref('PushCompareResponseV1'),
            }),
        },
        '/api/v1/projects/{projectId}/push-evaluations/trends': {
            get: operation({
                operationId: 'getPushEvaluationTrendsV1',
                tag: metrics,
                parameters: [
                    project,
                    parameter('metricKey', 'query', {type: 'string'}, true),
                    parameter('profileId', 'query', {type: 'string'}),
                    parameter('from', 'query', {type: 'string', format: 'date-time'}, true),
                    parameter('to', 'query', {type: 'string', format: 'date-time'}, true),
                ],
                response: ref('PushTrendResponseV1'),
            }),
        },
    });
};

const quote = value => JSON.stringify(value);
const identifier = value => /^[A-Za-z_$][A-Za-z0-9_$]*$/.test(value)
    ? value
    : quote(value);
const schemaToTypeScript = schema => {
    if (!schema) return 'unknown';
    if (schema.nullable) {
        const {nullable: _ignored, ...plain} = schema;
        return `${schemaToTypeScript(plain)} | null`;
    }
    if (schema.$ref) return schema.$ref.split('/').at(-1);
    if (schema.oneOf) return schema.oneOf.map(schemaToTypeScript).join(' | ');
    if (schema.anyOf) return schema.anyOf.map(schemaToTypeScript).join(' | ');
    if (schema.allOf) return schema.allOf.map(schemaToTypeScript).join(' & ');
    if (schema.enum) return schema.enum.map(quote).join(' | ');
    if (schema.format === 'binary') return 'Blob';
    if (schema.type === 'string') return 'string';
    if (schema.type === 'integer' || schema.type === 'number') return 'number';
    if (schema.type === 'boolean') return 'boolean';
    if (schema.type === 'array') {
        return `Array<${schemaToTypeScript(schema.items)}>`;
    }
    if (schema.type === 'object' || schema.properties) {
        const required = new Set(schema.required ?? []);
        const fields = Object.entries(schema.properties ?? {}).map(
            ([name, value]) => `  ${identifier(name)}${required.has(name) ? '' : '?'}: ${schemaToTypeScript(value)};`,
        );
        if (schema.additionalProperties && schema.additionalProperties !== false) {
            fields.push(`  [key: string]: ${schemaToTypeScript(schema.additionalProperties)};`);
        }
        return fields.length ? `{\n${fields.join('\n')}\n}` : 'Record<string, unknown>';
    }
    return 'unknown';
};

const generatedOperationSet = new Set([
    ...auditOperations,
    ...evaluatorOperations,
].map(value => value[2]));
const generateTypeScript = v1 => {
    const schemaTypes = Object.entries(v1.components.schemas)
        .map(([name, schema]) => `export type ${name} = ${schemaToTypeScript(schema)};`)
        .join('\n\n');
    const operations = [];
    v1.paths && Object.entries(v1.paths).forEach(([path, item]) => {
        Object.entries(item).forEach(([method, value]) => {
            if (!value?.operationId || !generatedOperationSet.has(value.operationId)) return;
            const success = Object.entries(value.responses)
                .find(([status]) => /^2\d\d$/.test(status))?.[1];
            const requestMediaType = value.requestBody
                ? Object.keys(value.requestBody.content)[0]
                : null;
            const responseMediaType = success?.content
                ? Object.keys(success.content)[0]
                : null;
            operations.push({
                operationId: value.operationId,
                method: method.toUpperCase(),
                path,
                requestMediaType,
                responseMediaType,
            });
        });
    });
    operations.sort((left, right) => left.operationId.localeCompare(right.operationId));
    return `// Generated by scripts/generate-push-quality-audit-contract.mjs. Do not edit.\n`
        + `export const PUSH_QUALITY_AUDIT_API_VERSION = ${quote(v1.info.version)} as const;\n\n`
        + `${schemaTypes}\n\n`
        + `export const PUSH_QUALITY_AUDIT_OPERATIONS = ${JSON.stringify(
            Object.fromEntries(operations.map(value => [value.operationId, {
                method: value.method,
                path: value.path,
                requestMediaType: value.requestMediaType,
                responseMediaType: value.responseMediaType,
            }])),
            null,
            2,
        )} as const;\n\n`
        + `export type PushQualityAuditOperationId = keyof typeof PUSH_QUALITY_AUDIT_OPERATIONS;\n\n`
        + `export const pushQualityAuditOperationPath = (\n`
        + `  operationId: PushQualityAuditOperationId,\n`
        + `  parameters: Record<string, string> = {},\n`
        + `): string => PUSH_QUALITY_AUDIT_OPERATIONS[operationId].path.replace(\n`
        + `  /\\{([^}]+)\\}/g,\n`
        + `  (_placeholder, name: string) => {\n`
        + `    const value = parameters[name];\n`
        + `    if (value === undefined) throw new Error(\`Missing path parameter \${name} for \${operationId}\`);\n`
        + `    return encodeURIComponent(value);\n`
        + `  },\n`
        + `);\n`;
};

const canonicalizeProfileSchemaNames = openApi => {
    const schemas = openApi.components.schemas;
    const rename = name => name.startsWith('PushProfileV1')
        ? `PushProfile${name.slice('PushProfileV1'.length)}`
        : name;

    Object.keys(schemas).forEach(name => {
        const canonical = rename(name);
        if (canonical !== name) {
            schemas[canonical] = schemas[name];
            delete schemas[name];
        }
    });

    const responses = openApi.components.responses;
    Object.keys(responses).forEach(name => {
        const canonical = rename(name);
        if (canonical !== name) {
            responses[canonical] = responses[name];
            delete responses[name];
        }
    });

    const rewriteReferences = value => {
        if (Array.isArray(value)) {
            value.forEach(rewriteReferences);
            return;
        }
        if (!value || typeof value !== 'object') return;
        if (typeof value.$ref === 'string') {
            value.$ref = value.$ref.replace(
                '#/components/schemas/PushProfileV1',
                '#/components/schemas/PushProfile',
            ).replace(
                '#/components/responses/PushProfileV1',
                '#/components/responses/PushProfile',
            );
        }
        Object.values(value).forEach(rewriteReferences);
    };
    rewriteReferences(openApi);
};

const installProfileSchemaCompatibilityAliases = openApi => {
    const schemas = openApi.components.schemas;
    Object.keys(schemas)
        .filter(name => name.startsWith('PushProfile')
            && !name.startsWith('PushProfileV1'))
        .forEach(name => {
            const legacy = `PushProfileV1${name.slice('PushProfile'.length)}`;
            schemas[legacy] ??= schemas[name];
        });
};

const removeRetiredPublicSurface = openApi => {
    const retiredPaths = [
        '/api/v1/projects/{projectId}/push-evaluation-profile-drafts/{draftId}/tone-of-voice/sample-previews',
        '/api/v1/projects/{projectId}/push-evaluation-profile-drafts/{draftId}/tone-of-voice/calibration-jobs/development',
        '/api/v1/projects/{projectId}/push-evaluation-profile-drafts/{draftId}/tone-of-voice/calibration-jobs/full',
        '/api/v1/projects/{projectId}/push-evaluation-profile-drafts/{draftId}/tone-of-voice/calibration-jobs',
        '/api/v1/projects/{projectId}/push-evaluation-profile-drafts/{draftId}/tone-of-voice/calibration-jobs/{jobId}',
        '/api/v1/projects/{projectId}/push-evaluation-profile-drafts/{draftId}/tone-of-voice/calibration-jobs/{jobId}/report',
        '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/development-check',
        '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/calibration-jobs/full',
        '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/calibration-jobs',
        '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/calibration-jobs/{jobId}',
        '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/calibration-jobs/{jobId}/report',
        '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/versions/{versionId}/calibration-jobs/{jobId}/activate',
    ];
    retiredPaths.forEach(path => delete openApi.paths[path]);

    const retiredSchemas = [
        'PushToneOfVoiceSampleContextV1',
        'PushToneOfVoiceSamplePreviewRequestV1',
        'PushToneOfVoiceRuleEvidenceV1',
        'PushToneOfVoiceSamplePreviewRuleV1',
        'PushToneOfVoiceCalibrationStateV1',
        'PushToneOfVoiceSamplePreviewV1',
        'PushToneOfVoiceCalibrationFingerprintV1',
        'PushToneOfVoiceCalibrationPromptBindingV1',
        'PushToneOfVoiceCalibrationFailureCountV1',
        'PushToneOfVoiceDevelopmentSummaryV1',
        'PushToneOfVoiceRuleMetricsV1',
        'PushToneOfVoiceFamilyCalibrationReportV1',
        'PushToneOfVoiceCalibrationReportV1',
        'PushToneOfVoiceCalibrationJobV1',
        'PushToneOfVoiceCalibrationBindingV1',
        'PushEvaluatorCalibrationStateV1',
        'PushEvaluatorDevelopmentCheckFailureCountV1',
        'PushEvaluatorDevelopmentCheckV1',
        'PushEvaluatorRulePromptCardSummaryV1',
        'PushProfileEvaluationCode',
        'PushProfileTaskType',
        'PushProfileEvaluation',
        'PushProfileEnabledControl',
        'PushProfileWeightControl',
        'PushProfileOption',
        'PushProfileStrictnessControl',
        'PushProfileRuleGroup',
        'PushProfileApplicability',
        'PushProfileDefaults',
        'PushProfileMissingContext',
        'PushProfileToneOfVoiceBuilder',
        'PushProfileReferenceCatalog',
        'PushProfileRawPromptCatalog',
        'PushProfileEvaluationSetting',
        'PushProfileApplicabilityCondition',
        'PushProfileApplicabilitySettings',
        'PushProfileContextDefault',
        'PushProfileCentralReferenceBinding',
        'PushProfileProjectReferenceBinding',
        'PushProfileToneOfVoiceSettings',
        'PushProfileUpdateToneOfVoicePromptRequest',
        'PushProfileRawPromptBundle',
        'PushProfileCompiledPromptPreview',
        'PushProfileToneOfVoicePrompt',
        'PushProfilePromptBinding',
        'PushProfileCentralReferenceSnapshot',
        'PushProfileProjectReferenceSnapshot',
        'PushProfilePromptContent',
        'PushProfileRuleOverride',
        'PushProfileRuleSelection',
    ];
    retiredSchemas.forEach(name => delete openApi.components.schemas[name]);
    delete openApi.components.parameters.ToneOfVoiceCalibrationJobId;
    delete openApi.components.responses.PushProfilePromptOk;

    const capability = openApi.components.schemas.PushProfileOperationCapability;
    if (capability) {
        capability.properties.code.enum = [
            'READ_CATALOG',
            'EDIT_PROFILE',
            'PUBLISH_PROFILE',
            'EDIT_PROJECT_DICTIONARIES',
        ];
    }
    const capabilities = openApi.components.schemas.PushProfileCapabilities;
    if (capabilities) {
        capabilities.properties.operations.minItems = 4;
        capabilities.properties.operations.maxItems = 4;
    }

    const score = openApi.components.schemas.PushProfileScoreBinding;
    if (score) {
        score.properties.scorePolicyVersion = score.properties
            .toneOfVoiceScorePolicyVersion ?? score.properties.scorePolicyVersion;
        score.properties.scorePolicyDigest = score.properties
            .toneOfVoiceScorePolicyDigest ?? score.properties.scorePolicyDigest;
        delete score.properties.toneOfVoiceScorePolicyVersion;
        delete score.properties.toneOfVoiceScorePolicyDigest;
        delete score.properties.requestedAiMode;
        delete score.properties.calibrationState;
        score.required = score.required
            .filter(name => ![
                'toneOfVoiceScorePolicyVersion',
                'toneOfVoiceScorePolicyDigest',
                'requestedAiMode',
                'calibrationState',
                'scorePolicyVersion',
                'scorePolicyDigest',
            ].includes(name));
        score.required.splice(4, 0, 'scorePolicyVersion', 'scorePolicyDigest');
        score.properties.weights = {
            type: 'object',
            minProperties: 1,
            maxProperties: 128,
            additionalProperties: {
                type: 'integer',
                minimum: 0,
                maximum: 100,
            },
        };
    }

    const version = openApi.components.schemas.PushProfileVersion;
    if (version) {
        delete version.properties.prompts;
        version.required = version.required.filter(name => name !== 'prompts');
    }
    const detail = openApi.components.schemas.PushProfileVersionDetail;
    if (detail) {
        [
            'centralReferences',
            'projectReferences',
            'promptContents',
            'toneOfVoiceCalibration',
        ].forEach(name => delete detail.properties[name]);
        detail.required = detail.required.filter(name => ![
            'centralReferences',
            'projectReferences',
            'promptContents',
            'toneOfVoiceCalibration',
        ].includes(name));
    }
};

const main = async () => {
    const v1 = JSON.parse(await readFile(V1_PATH, 'utf8'));
    const original = await readFile(AUDIT_PATH, 'utf8');
    const audit = JSON.parse(original);
    audit.info.title = 'QA Agent Platform Push Quality Audit API';
    audit.info.description = `${AUDIT_BASE_DESCRIPTION} ${AUDIT_DESCRIPTION}`;
    audit.info.version = '1.0.0';
    audit.info['x-push-quality-contract-version'] = 1;
    audit.tags = audit.tags.map(tag => ({
        ...tag,
        name: LEGACY_PROFILE_TAGS.get(tag.name) ?? tag.name,
    }));
    audit.tags = [
        ...audit.tags.filter(tag => !AUDIT_TAGS.has(tag.name)
            && tag.name !== EVALUATOR_TAG
            && tag.name !== EVALUATOR_TEMPLATE_TAG
            && tag.name !== PROJECT_DICTIONARY_TAG
            && tag.name !== LEGACY_EVALUATOR_TAG
            && tag.name !== RETIRED_TONE_OF_VOICE_TAG),
        {name: 'Push Quality Runs V1'},
        {name: 'Push Quality Rows V1'},
        {name: 'Push Quality Score Explanation V1'},
        {name: 'Push Quality Exports V1'},
        {name: 'Push Quality Metrics V1'},
        {name: EVALUATOR_TAG},
        {name: EVALUATOR_TEMPLATE_TAG},
        {name: PROJECT_DICTIONARY_TAG},
    ];
    // The original audit document may carry generated names from before the
    // public V1 contract was normalized. Regeneration must remove, not retain,
    // those obsolete component schemas.
    Object.keys(audit.components.schemas)
        .filter(name => name.startsWith('PushV4EvaluatorPlan'))
        .forEach(name => delete audit.components.schemas[name]);
    installProfileSchemaCompatibilityAliases(audit);
    installAuditSchemas(v1, audit);
    installEvaluatorSchemas(audit);
    installEvaluatorTemplateSchemas(audit);
    installProjectDictionaryMetadata(audit);
    installParameters(audit);
    moveProfileBuilderPathsToV1(audit);
    // The canonical profile list belongs to push-quality-v1.json. Do not keep
    // the former audit-copy operation in this auxiliary contract.
    delete audit.paths['/api/v1/projects/{projectId}/push-evaluation-profiles'];
    delete audit.paths[
        '/api/v1/push-evaluations/{runId}/export/structured-remediations'
    ];
    installAuditPaths(audit);
    renameProfileBuilderOperationIdsToV1(audit);
    Object.values(audit.paths).forEach(pathItem =>
        Object.values(pathItem).forEach(operation => {
            if (operation?.tags) {
                operation.tags = operation.tags.map(tag =>
                    LEGACY_PROFILE_TAGS.get(tag) ?? tag
                );
            }
        })
    );
    Object.keys(audit.paths)
        .filter(path => path.startsWith('/api/v1/projects/{projectId}/push-evaluators')
            || path === '/api/v1/projects/{projectId}/push-evaluator-capabilities')
        .forEach(path => delete audit.paths[path]);
    installEvaluatorPaths(audit);
    installEvaluatorTemplatePaths(audit);
    installProjectDictionaryPaths(audit);
    canonicalizeProfileSchemaNames(audit);
    removeRetiredPublicSurface(audit);
    const specText = `${JSON.stringify(audit, null, 2)}\n`;
    const typescriptText = generateTypeScript(audit);
    if (CHECK_ONLY) {
        if (original !== specText) {
            throw new Error('push-quality-audit.json is stale; run generate:push-quality-audit');
        }
        const generated = await readFile(TYPESCRIPT_PATH, 'utf8');
        if (generated !== typescriptText) {
            throw new Error('pushQualityAuditApiContract.generated.ts is stale');
        }
        return;
    }
    await writeFile(AUDIT_PATH, specText, 'utf8');
    await writeFile(TYPESCRIPT_PATH, typescriptText, 'utf8');
};

await main();
