import { readFile, writeFile } from 'node:fs/promises';

const OPENAPI_PATH = new URL(
  '../../openapi/push-quality-v1.json',
  import.meta.url,
);
const TYPESCRIPT_PATH = new URL(
  '../src/features/push-quality/pushQualityApiContract.generated.ts',
  import.meta.url,
);
const CHECK_ONLY = process.argv.includes('--check');

const API_PREFIX = '/api/v1';
const CONTRACT_VERSION = '1.10.0';
const RUN_STATUSES = [
  'UPLOADED',
  'VALIDATING',
  'EVALUATING',
  'AGGREGATING',
  'COMPLETED',
  'FAILED',
  'CANCELLED',
];

const ref = name => ({ $ref: `#/components/schemas/${name}` });
const arrayOf = items => ({ type: 'array', items });
const nullable = schema => ({ ...schema, nullable: true });
const string = (format) => ({
  type: 'string',
  ...(format ? { format } : {}),
});
const uuid = () => string('uuid');
const instant = () => string('date-time');
const integer = (extra = {}) => ({ type: 'integer', format: 'int32', ...extra });
const long = (extra = {}) => ({ type: 'integer', format: 'int64', ...extra });
const number = (extra = {}) => ({ type: 'number', format: 'double', ...extra });
const boolean = (extra = {}) => ({ type: 'boolean', ...extra });
const enumString = values => ({ type: 'string', enum: values });
const object = (properties, required = [], extra = {}) => ({
  type: 'object',
  properties,
  ...(required.length ? { required } : {}),
  additionalProperties: false,
  ...extra,
});

const pathParameter = (name, description) => ({
  name,
  in: 'path',
  required: true,
  description,
  schema: uuid(),
});
const queryParameter = (name, schema, required = false, description) => ({
  name,
  in: 'query',
  required,
  ...(description ? { description } : {}),
  schema,
});
const headerParameter = (name, required = false, description) => ({
  name,
  in: 'header',
  required,
  ...(description ? { description } : {}),
  schema: string(),
});

const historyPage = queryParameter(
  'page',
  integer({ minimum: 0, default: 0 }),
);
const historySize = queryParameter(
  'size',
  integer({ minimum: 1, maximum: 200, default: 20 }),
  false,
  'Server page size. UI choices are generated from this contract.',
);
historySize['x-ui-default'] = 50;
historySize['x-ui-page-size-options'] = [50, 100, 200];

const rowPage = queryParameter(
  'page',
  integer({ minimum: 0, default: 0 }),
);
const rowSize = queryParameter(
  'size',
  integer({ minimum: 1, maximum: 200, default: 50 }),
  false,
  'Snapshot row page size.',
);
rowSize['x-ui-default'] = 50;
rowSize['x-ui-page-size-options'] = [50, 100, 200];

const filterParameters = [
  'systemVerdict',
  'effectiveVerdict',
  'severity',
  'ruleCode',
  'claimType',
  'clusterId',
  'reviewState',
  'minimumScore',
  'maximumScore',
  'language',
  'duplicate',
  'outlier',
  'semanticState',
  'platform',
  'provider',
].map(name => queryParameter(name, string()));

const snapshotHeader = headerParameter(
  'X-Push-Snapshot-Token',
  false,
  'Opaque server-issued snapshot token.',
);
const idempotencyHeader = headerParameter(
  'Idempotency-Key',
  false,
  'Stable key for replaying one logical command.',
);
const ifMatchHeader = headerParameter(
  'If-Match',
  false,
  'Strong resource version precondition.',
);
const requiredIdempotencyHeader = headerParameter(
  'Idempotency-Key',
  true,
  'Stable key required for replaying one profile-builder command.',
);
const requiredIfMatchHeader = headerParameter(
  'If-Match',
  true,
  'Strong profile draft revision precondition.',
);
const semanticTaskTypeParameter = {
  name: 'taskType',
  in: 'path',
  required: true,
  description: 'Exact semantic task whose raw prompt is edited.',
  schema: ref('PushSemanticTaskType'),
};
const semanticTaskTypeQueryParameter = queryParameter(
  'taskType',
  ref('PushSemanticTaskType'),
  true,
  'Exact semantic task whose durable checks are listed.',
);
const profileVersionParameter = {
  name: 'version',
  in: 'path',
  required: true,
  description: 'Positive immutable profile version number.',
  schema: integer({ minimum: 1 }),
};
const profileFamilyLimit = queryParameter(
  'limit',
  integer({ minimum: 1, maximum: 200, default: 200 }),
  false,
  'Maximum number of profile families returned in one page.',
);
const profileVersionLimit = queryParameter(
  'limit',
  integer({ minimum: 1, maximum: 200, default: 25 }),
  false,
  'Maximum number of immutable profile versions returned in one page.',
);
const profilePageOffset = queryParameter(
  'offset',
  integer({ minimum: 0, default: 0 }),
  false,
  'Zero-based profile resource offset.',
);

const operations = [
  {
    operationId: 'listPushQualityProjects',
    method: 'get',
    path: '/push-quality/projects',
    tag: 'Push Quality Runs',
    response: arrayOf(ref('PushProjectOption')),
  },
  {
    operationId: 'uploadPushEvaluation',
    method: 'post',
    path: '/projects/{projectId}/push-evaluations',
    tag: 'Push Quality Runs',
    parameters: [pathParameter('projectId', 'Authorized project identifier.')],
    requestBody: {
      required: true,
      content: {
        'multipart/form-data': {
          schema: object(
            { file: { type: 'string', format: 'binary' } },
            ['file'],
          ),
        },
      },
    },
    status: '201',
    response: ref('PushEvaluationResponse'),
  },
  {
    operationId: 'listPushEvaluationHistory',
    method: 'get',
    path: '/projects/{projectId}/push-evaluations',
    tag: 'Push Quality Runs',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      historyPage,
      historySize,
    ],
    response: ref('PushEvaluationHistoryResponse'),
  },
  {
    operationId: 'listPushEvaluationProfiles',
    method: 'get',
    path: '/projects/{projectId}/push-evaluation-profiles',
    tag: 'Push Quality Runs',
    parameters: [pathParameter('projectId', 'Authorized project identifier.')],
    response: arrayOf(ref('PushEvaluationProfile')),
  },
  {
    operationId: 'getPushEvaluationProfileBuilderCatalog',
    method: 'get',
    path: '/projects/{projectId}/push-evaluation-profile-catalog',
    tag: 'Push Quality Profile Builder',
    parameters: [pathParameter('projectId', 'Authorized project identifier.')],
    response: ref('PushProfileBuilderCatalog'),
  },
  {
    operationId: 'listPushEvaluationProfileFamilies',
    method: 'get',
    path: '/projects/{projectId}/push-evaluation-profile-families',
    tag: 'Push Quality Profile Builder',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      profileFamilyLimit,
      profilePageOffset,
    ],
    response: arrayOf(ref('PushProfileFamilySummary')),
  },
  {
    operationId: 'createPushEvaluationProfileDraft',
    method: 'post',
    path: '/projects/{projectId}/push-evaluation-profile-drafts',
    tag: 'Push Quality Profile Builder',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      requiredIdempotencyHeader,
    ],
    requestBody: {
      required: true,
      content: {
        'application/json': { schema: ref('CreatePushProfileDraftRequest') },
      },
    },
    status: '201',
    response: ref('PushProfileDraft'),
  },
  {
    operationId: 'getPushEvaluationProfileDraft',
    method: 'get',
    path: '/projects/{projectId}/push-evaluation-profile-drafts/{draftId}',
    tag: 'Push Quality Profile Builder',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      pathParameter('draftId', 'Profile draft identifier.'),
    ],
    response: ref('PushProfileDraft'),
  },
  {
    operationId: 'updatePushEvaluationProfileDraft',
    method: 'patch',
    path: '/projects/{projectId}/push-evaluation-profile-drafts/{draftId}',
    tag: 'Push Quality Profile Builder',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      pathParameter('draftId', 'Profile draft identifier.'),
      requiredIfMatchHeader,
    ],
    requestBody: {
      required: true,
      content: {
        'application/json': { schema: ref('UpdatePushProfileDraftRequest') },
      },
    },
    response: ref('PushProfileDraft'),
  },
  {
    operationId: 'validatePushEvaluationProfileDraft',
    method: 'post',
    path: '/projects/{projectId}/push-evaluation-profile-drafts/{draftId}/validate',
    tag: 'Push Quality Profile Builder',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      pathParameter('draftId', 'Profile draft identifier.'),
      requiredIfMatchHeader,
      requiredIdempotencyHeader,
    ],
    response: ref('PushProfileDraft'),
  },
  {
    operationId: 'abandonPushEvaluationProfileDraft',
    method: 'post',
    path: '/projects/{projectId}/push-evaluation-profile-drafts/{draftId}'
      + '/abandon',
    tag: 'Push Quality Profile Builder',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      pathParameter('draftId', 'Profile draft identifier.'),
      requiredIfMatchHeader,
      requiredIdempotencyHeader,
    ],
    response: ref('PushProfileDraft'),
  },
  {
    operationId: 'getPushEvaluationProfileDraftPrompt',
    method: 'get',
    path: '/projects/{projectId}/push-evaluation-profile-drafts/{draftId}'
      + '/semantic-tasks/{taskType}/prompt',
    tag: 'Push Quality Profile Builder',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      pathParameter('draftId', 'Profile draft identifier.'),
      semanticTaskTypeParameter,
    ],
    response: ref('PushProfilePromptDraft'),
  },
  {
    operationId: 'updatePushEvaluationProfileDraftPrompt',
    method: 'put',
    path: '/projects/{projectId}/push-evaluation-profile-drafts/{draftId}'
      + '/semantic-tasks/{taskType}/prompt',
    tag: 'Push Quality Profile Builder',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      pathParameter('draftId', 'Profile draft identifier.'),
      semanticTaskTypeParameter,
      requiredIfMatchHeader,
    ],
    requestBody: {
      required: true,
      content: {
        'application/json': { schema: ref('UpdatePushProfilePromptRequest') },
      },
    },
    response: ref('PushProfilePromptDraft'),
  },
  {
    operationId: 'startPushProfileDevelopmentCheck',
    method: 'post',
    path: '/projects/{projectId}/push-evaluation-profile-drafts/{draftId}'
      + '/development-checks',
    tag: 'Push Quality Profile Builder',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      pathParameter('draftId', 'Profile draft identifier.'),
      idempotencyHeader,
    ],
    requestBody: {
      required: true,
      content: {
        'application/json': { schema: ref('StartPushProfileCheckRequest') },
      },
    },
    status: '202',
    response: ref('PushProfileCalibrationJob'),
  },
  {
    operationId: 'getPushProfileSyntheticPreviewCatalog',
    method: 'get',
    path: '/projects/{projectId}/push-evaluation-profile-drafts/{draftId}'
      + '/preview-examples',
    tag: 'Push Quality Profile Builder',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      pathParameter('draftId', 'Profile draft identifier.'),
    ],
    response: ref('PushProfileSyntheticPreviewCatalog'),
  },
  {
    operationId: 'previewPushEvaluationProfileDraft',
    method: 'post',
    path: '/projects/{projectId}/push-evaluation-profile-drafts/{draftId}'
      + '/preview',
    tag: 'Push Quality Profile Builder',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      pathParameter('draftId', 'Profile draft identifier.'),
      requiredIfMatchHeader,
      requiredIdempotencyHeader,
    ],
    requestBody: {
      required: true,
      content: {
        'application/json': { schema: ref('PushProfilePreviewRequest') },
      },
    },
    response: ref('PushProfilePreview'),
  },
  {
    operationId: 'startPushProfileCalibration',
    method: 'post',
    path: '/projects/{projectId}/push-evaluation-profile-drafts/{draftId}'
      + '/calibrations',
    tag: 'Push Quality Profile Builder',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      pathParameter('draftId', 'Profile draft identifier.'),
      idempotencyHeader,
    ],
    requestBody: {
      required: true,
      content: {
        'application/json': { schema: ref('StartPushProfileCheckRequest') },
      },
    },
    status: '202',
    response: ref('PushProfileCalibrationJob'),
  },
  {
    operationId: 'listPushProfileCalibrationJobs',
    method: 'get',
    path: '/projects/{projectId}/push-evaluation-profile-drafts/{draftId}'
      + '/calibrations',
    tag: 'Push Quality Profile Builder',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      pathParameter('draftId', 'Profile draft identifier.'),
      semanticTaskTypeQueryParameter,
    ],
    response: arrayOf(ref('PushProfileCalibrationJob')),
  },
  {
    operationId: 'getPushProfileCalibrationJob',
    method: 'get',
    path: '/projects/{projectId}/push-evaluation-profile-drafts/{draftId}'
      + '/calibrations/{calibrationRunId}',
    tag: 'Push Quality Profile Builder',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      pathParameter('draftId', 'Profile draft identifier.'),
      pathParameter('calibrationRunId', 'Calibration job identifier.'),
    ],
    response: ref('PushProfileCalibrationJob'),
  },
  {
    operationId: 'listPushEvaluationProfileVersions',
    method: 'get',
    path: '/projects/{projectId}/push-evaluation-profile-families/{familyId}'
      + '/versions',
    tag: 'Push Quality Profile Builder',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      pathParameter('familyId', 'Profile family identifier.'),
      profileVersionLimit,
      profilePageOffset,
    ],
    response: arrayOf(ref('PushProfileVersion')),
  },
  {
    operationId: 'getPushEvaluationProfileVersion',
    method: 'get',
    path: '/projects/{projectId}/push-evaluation-profile-families/{familyId}'
      + '/versions/{version}',
    tag: 'Push Quality Profile Builder',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      pathParameter('familyId', 'Profile family identifier.'),
      profileVersionParameter,
    ],
    response: ref('PushProfileVersionDetail'),
  },
  {
    operationId: 'publishPushEvaluationProfileDraft',
    method: 'post',
    path: '/projects/{projectId}/push-evaluation-profile-drafts/{draftId}'
      + '/publish',
    tag: 'Push Quality Profile Builder',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      pathParameter('draftId', 'Profile draft identifier.'),
      requiredIfMatchHeader,
      requiredIdempotencyHeader,
    ],
    response: ref('PushProfileVersion'),
  },
  {
    operationId: 'makeDefaultPushEvaluationProfileVersion',
    method: 'post',
    path: '/projects/{projectId}/push-evaluation-profile-families/{familyId}'
      + '/versions/{version}/make-default',
    tag: 'Push Quality Profile Builder',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      pathParameter('familyId', 'Profile family identifier.'),
      profileVersionParameter,
      requiredIdempotencyHeader,
    ],
    response: ref('PushProfileVersion'),
  },
  {
    operationId: 'retirePushEvaluationProfileVersion',
    method: 'post',
    path: '/projects/{projectId}/push-evaluation-profile-families/{familyId}'
      + '/versions/{version}/retire',
    tag: 'Push Quality Profile Builder',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      pathParameter('familyId', 'Profile family identifier.'),
      profileVersionParameter,
      requiredIdempotencyHeader,
    ],
    requestBody: {
      required: true,
      content: {
        'application/json': { schema: ref('RetirePushProfileRequest') },
      },
    },
    response: ref('PushProfileVersion'),
  },
  {
    operationId: 'startPushEvaluation',
    method: 'post',
    path: '/push-evaluations/{runId}/start',
    tag: 'Push Quality Runs',
    parameters: [
      pathParameter('runId', 'Evaluation run identifier.'),
      ifMatchHeader,
      idempotencyHeader,
    ],
    requestBody: {
      required: true,
      content: { 'application/json': { schema: ref('StartPushEvaluationRequest') } },
    },
    status: '202',
    response: ref('PushEvaluationResponse'),
  },
  {
    operationId: 'getPushEvaluation',
    method: 'get',
    path: '/push-evaluations/{runId}',
    tag: 'Push Quality Runs',
    parameters: [pathParameter('runId', 'Evaluation run identifier.')],
    response: ref('PushEvaluationResponse'),
  },
  {
    operationId: 'downloadPushEvaluationSource',
    method: 'get',
    path: '/push-evaluations/{runId}/source',
    tag: 'Push Quality Runs',
    parameters: [pathParameter('runId', 'Evaluation run identifier.')],
    mediaType: 'text/csv',
    response: { type: 'string', format: 'binary' },
  },
  {
    operationId: 'cancelPushEvaluation',
    method: 'post',
    path: '/push-evaluations/{runId}/cancel',
    tag: 'Push Quality Runs',
    parameters: [pathParameter('runId', 'Evaluation run identifier.')],
    response: ref('PushEvaluationResponse'),
  },
  {
    operationId: 'deletePushEvaluation',
    method: 'delete',
    path: '/push-evaluations/{runId}',
    tag: 'Push Quality Runs',
    parameters: [pathParameter('runId', 'Evaluation run identifier.')],
    status: '204',
    response: null,
  },
  {
    operationId: 'rescorePushEvaluation',
    method: 'post',
    path: '/push-evaluations/{runId}/rescore',
    tag: 'Push Quality Runs',
    parameters: [
      pathParameter('runId', 'Evaluation run identifier.'),
      idempotencyHeader,
    ],
    status: '202',
    response: ref('PushEvaluationResponse'),
  },
  {
    operationId: 'retryPushEvaluation',
    method: 'post',
    path: '/push-evaluations/{runId}/retry',
    tag: 'Push Quality Runs',
    parameters: [
      pathParameter('runId', 'Evaluation run identifier.'),
      idempotencyHeader,
    ],
    status: '202',
    response: ref('PushRunCommandResponse'),
  },
  {
    operationId: 'getPushScoreExplanation',
    method: 'get',
    path: '/push-evaluations/{runId}/score-explanation',
    tag: 'Push Quality Score Explanation',
    parameters: [pathParameter('runId', 'Evaluation run identifier.')],
    response: ref('PushScoreExplanation'),
  },
  {
    operationId: 'listPushEvaluationRows',
    method: 'get',
    path: '/push-evaluations/{runId}/rows',
    tag: 'Push Quality Rows',
    parameters: [
      pathParameter('runId', 'Evaluation run identifier.'),
      rowPage,
      rowSize,
      queryParameter('live', boolean({ default: false })),
      snapshotHeader,
      ...filterParameters,
    ],
    response: ref('PushEvaluationRowsResponse'),
  },
  {
    operationId: 'getPushRowDetail',
    method: 'get',
    path: '/push-evaluations/{runId}/rows/{rowId}',
    tag: 'Push Quality Rows',
    parameters: [
      pathParameter('runId', 'Evaluation run identifier.'),
      pathParameter('rowId', 'Source row identifier.'),
    ],
    response: ref('PushRowDetail'),
  },
  {
    operationId: 'getPushRowEvaluationDetail',
    method: 'get',
    path: '/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}',
    tag: 'Push Quality Rows',
    parameters: [
      pathParameter('runId', 'Evaluation run identifier.'),
      pathParameter('rowId', 'Source row identifier.'),
      pathParameter('rowEvaluationId', 'Immutable row evaluation revision.'),
    ],
    response: ref('PushRowDetail'),
  },
  {
    operationId: 'getPushSemanticExchange',
    method: 'get',
    path: '/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/semantic-attempts/{stageAttemptId}/exchange',
    tag: 'Push Quality Score Explanation',
    parameters: [
      pathParameter('runId', 'Evaluation run identifier.'),
      pathParameter('rowId', 'Source row identifier.'),
      pathParameter('rowEvaluationId', 'Immutable row evaluation revision.'),
      pathParameter('stageAttemptId', 'Bounded semantic stage attempt.'),
    ],
    response: ref('PushSemanticExchange'),
  },
  {
    operationId: 'createCorrectedPushRun',
    method: 'post',
    path: '/push-evaluations/{runId}/rows/{rowId}/corrected-runs',
    tag: 'Push Quality Rows',
    parameters: [
      pathParameter('runId', 'Evaluation run identifier.'),
      pathParameter('rowId', 'Source row identifier.'),
      ifMatchHeader,
      idempotencyHeader,
    ],
    requestBody: {
      required: true,
      content: { 'application/json': { schema: ref('CorrectedPushRunRequest') } },
    },
    status: '202',
    response: ref('CorrectedPushRunResponse'),
  },
  {
    operationId: 'createPushRowEvaluation',
    method: 'post',
    path: '/push-evaluations/{runId}/rows/{rowId}/evaluations',
    tag: 'Push Quality Rows',
    parameters: [
      pathParameter('runId', 'Evaluation run identifier.'),
      pathParameter('rowId', 'Source row identifier.'),
      ifMatchHeader,
      idempotencyHeader,
    ],
    requestBody: {
      required: true,
      content: { 'application/json': { schema: ref('PushRowEvaluationRequest') } },
    },
    status: '202',
    response: ref('PushRowEvaluationCreated'),
  },
  {
    operationId: 'retryPushRowEvaluation',
    method: 'post',
    path: '/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/retry',
    tag: 'Push Quality Rows',
    parameters: [
      pathParameter('runId', 'Evaluation run identifier.'),
      pathParameter('rowId', 'Source row identifier.'),
      pathParameter('rowEvaluationId', 'Immutable row evaluation revision.'),
      idempotencyHeader,
    ],
    status: '202',
    response: ref('PushRowEvaluationCreated'),
  },
  {
    operationId: 'reviewPushRowEvaluation',
    method: 'post',
    path: '/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/review',
    tag: 'Push Quality Rows',
    parameters: [
      pathParameter('runId', 'Evaluation run identifier.'),
      pathParameter('rowId', 'Source row identifier.'),
      pathParameter('rowEvaluationId', 'Immutable row evaluation revision.'),
      ifMatchHeader,
    ],
    requestBody: {
      required: true,
      content: { 'application/json': { schema: ref('PushRowReviewRequest') } },
    },
    response: ref('PushRowReviewResult'),
  },
  {
    operationId: 'getPushEvaluationDashboard',
    method: 'get',
    path: '/push-evaluations/{runId}/dashboard',
    tag: 'Push Quality Metrics',
    parameters: [
      pathParameter('runId', 'Evaluation run identifier.'),
      snapshotHeader,
      ...filterParameters,
    ],
    response: ref('PushDashboardResponse'),
  },
  {
    operationId: 'getPushEvaluationTrends',
    method: 'get',
    path: '/projects/{projectId}/push-evaluations/trends',
    tag: 'Push Quality Metrics',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      queryParameter('metricKey', string(), true),
      queryParameter('profileId', string()),
      queryParameter('from', instant(), true),
      queryParameter('to', instant(), true),
    ],
    response: ref('PushTrendResponse'),
  },
  {
    operationId: 'comparePushEvaluations',
    method: 'get',
    path: '/projects/{projectId}/push-evaluations/compare',
    tag: 'Push Quality Metrics',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      queryParameter('baselineRunId', uuid(), true),
      queryParameter('candidateRunId', uuid(), true),
    ],
    response: ref('PushCompareResponse'),
  },
  {
    operationId: 'downloadPushAnnotatedExport',
    method: 'get',
    path: '/push-evaluations/{runId}/export',
    tag: 'Push Quality Exports',
    parameters: [
      pathParameter('runId', 'Evaluation run identifier.'),
      queryParameter('format', enumString(['annotated_csv'])),
      snapshotHeader,
      ...filterParameters,
    ],
    mediaType: 'text/csv',
    response: { type: 'string', format: 'binary' },
  },
  {
    operationId: 'downloadPushStructuredRemediations',
    method: 'get',
    path: '/push-evaluations/{runId}/export/structured-remediations',
    tag: 'Push Quality Exports',
    parameters: [
      pathParameter('runId', 'Evaluation run identifier.'),
      snapshotHeader,
      ...filterParameters,
    ],
    response: { type: 'object', additionalProperties: true },
  },
  {
    operationId: 'downloadPushHumanSummary',
    method: 'get',
    path: '/push-evaluations/{runId}/export/summary',
    tag: 'Push Quality Exports',
    parameters: [
      pathParameter('runId', 'Evaluation run identifier.'),
      snapshotHeader,
      ...filterParameters,
    ],
    mediaType: 'text/plain',
    response: string(),
  },
  {
    operationId: 'createPushCorrectedExport',
    method: 'post',
    path: '/push-evaluations/{runId}/exports',
    tag: 'Push Quality Exports',
    parameters: [
      pathParameter('runId', 'Evaluation run identifier.'),
      idempotencyHeader,
    ],
    requestBody: {
      required: true,
      content: { 'application/json': { schema: ref('PushCorrectedExportRequest') } },
    },
    status: '202',
    response: ref('PushCorrectedExportCreated'),
  },
  {
    operationId: 'getPushExportStatus',
    method: 'get',
    path: '/push-evaluations/{runId}/exports/{exportId}',
    tag: 'Push Quality Exports',
    parameters: [
      pathParameter('runId', 'Evaluation run identifier.'),
      pathParameter('exportId', 'Corrected export job identifier.'),
    ],
    response: ref('PushExportStatus'),
  },
  {
    operationId: 'downloadPushCorrectedExport',
    method: 'get',
    path: '/push-evaluations/{runId}/exports/{exportId}/download',
    tag: 'Push Quality Exports',
    parameters: [
      pathParameter('runId', 'Evaluation run identifier.'),
      pathParameter('exportId', 'Corrected export job identifier.'),
      headerParameter('X-Export-Token'),
    ],
    mediaType: 'text/csv',
    response: { type: 'string', format: 'binary' },
  },
];

const schemas = {
  PushRunStatus: enumString(RUN_STATUSES),
  PushProjectOption: object(
    { id: uuid(), name: string() },
    ['id', 'name'],
  ),
  PushEvaluationProfile: object(
    {
      id: uuid(),
      profileFamilyId: uuid(),
      name: string(),
      version: integer(),
      defaultProfile: boolean(),
      aiMode: enumString(['LEGACY', 'ADVISORY', 'DECISION']),
      calibrationState: enumString([
        'LEGACY', 'NEEDS_CHECK', 'CALIBRATED_AT_PUBLICATION',
      ]),
    },
    [
      'id', 'profileFamilyId', 'name', 'version', 'defaultProfile',
      'aiMode', 'calibrationState',
    ],
  ),
  PushProfilePresetCode: enumString([
    'RECOMMENDED', 'PROMO', 'SERVICE', 'WINBACK',
  ]),
  PushProfileCheckType: enumString([
    'CLAIMS', 'LANGUAGE', 'TONE', 'VERIFICATION', 'REMEDIATION',
  ]),
  PushProfileStrictness: enumString(['CAREFUL', 'BALANCED', 'STRICT']),
  PushProfileReaction: enumString(['SHOW', 'REVIEW', 'TIGHTEN']),
  PushProfileAiMode: enumString(['ADVISORY', 'DECISION']),
  PushProfileDraftStatus: enumString(['DRAFT', 'PUBLISHED', 'ABANDONED']),
  PushProfileValidationState: enumString(['DIRTY', 'VALID', 'INVALID']),
  PushProfileFamilyStatus: enumString([
    'PUBLISHED', 'DRAFT', 'ADVISORY', 'ATTENTION',
  ]),
  PushProfileIssueSeverity: enumString(['ERROR', 'WARNING']),
  PushSemanticTaskType: enumString([
    'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
    'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY', 'REMEDIATION_PLAN',
  ]),
  PushProfilePromptSource: enumString(['BUILT_IN', 'DRAFT_VERSION']),
  PushProfilePromptQualityState: enumString([
    'NEEDS_CHECK', 'DEVELOPMENT_PASSED', 'CALIBRATED',
  ]),
  PushProfileCalibrationCheckKind: enumString([
    'DEVELOPMENT', 'ACCEPTANCE',
  ]),
  PushProfileCalibrationJobStatus: enumString([
    'QUEUED', 'RUNNING', 'PASSED', 'FAILED',
  ]),
  PushProfileCalibrationExposureState: enumString([
    'NOT_APPLICABLE', 'RESERVED', 'EXPOSED',
  ]),
  PushProfileAvailabilityStatus: enumString(['PUBLISHED', 'RETIRED']),
  PushProfileScope: object({
    campaignTypes: arrayOf(string()),
    locales: arrayOf(string()),
    platforms: arrayOf(string()),
    providers: arrayOf(string()),
  }, ['campaignTypes', 'locales', 'platforms', 'providers']),
  PushProfileContentAllowances: object({
    emojiAllowed: boolean(),
    discountsAllowed: boolean(),
    freeDeliveryAllowed: boolean(),
    limitedUrgencyAllowed: boolean(),
  }, [
    'emojiAllowed', 'discountsAllowed', 'freeDeliveryAllowed',
    'limitedUrgencyAllowed',
  ]),
  PushProfileCheckStrictness: object({
    CLAIMS: ref('PushProfileStrictness'),
    LANGUAGE: ref('PushProfileStrictness'),
    TONE: ref('PushProfileStrictness'),
    VERIFICATION: ref('PushProfileStrictness'),
    REMEDIATION: ref('PushProfileStrictness'),
  }, ['CLAIMS', 'LANGUAGE', 'TONE', 'VERIFICATION', 'REMEDIATION']),
  PushProfileWeights: object({
    CLAIMS: integer({ minimum: 0, maximum: 100 }),
    LANGUAGE: integer({ minimum: 0, maximum: 100 }),
    TONE: integer({ minimum: 0, maximum: 100 }),
    VERIFICATION: integer({ minimum: 0, maximum: 100 }),
    REMEDIATION: integer({ minimum: 0, maximum: 100 }),
  }, ['CLAIMS', 'LANGUAGE', 'TONE', 'VERIFICATION', 'REMEDIATION']),
  PushProfileDecisionPolicy: object({
    weights: ref('PushProfileWeights'),
    rowThreshold: integer({ minimum: 0, maximum: 100 }),
    batchThreshold: integer({ minimum: 0, maximum: 100 }),
    reaction: ref('PushProfileReaction'),
    aiMode: ref('PushProfileAiMode'),
  }, [
    'weights', 'rowThreshold', 'batchThreshold', 'reaction', 'aiMode',
  ]),
  PushProfileForm: object({
    schemaVersion: enumString(['push-profile-builder-form-v1']),
    name: string(),
    description: string(),
    presetCode: ref('PushProfilePresetCode'),
    scope: ref('PushProfileScope'),
    allowances: ref('PushProfileContentAllowances'),
    checkStrictness: ref('PushProfileCheckStrictness'),
    decision: ref('PushProfileDecisionPolicy'),
  }, [
    'schemaVersion', 'name', 'description', 'presetCode', 'scope',
    'allowances', 'checkStrictness', 'decision',
  ]),
  PushProfileValidationIssue: object({
    severity: ref('PushProfileIssueSeverity'),
    code: string(),
    fieldPath: string(),
    message: string(),
    correction: string(),
  }, ['severity', 'code', 'fieldPath', 'message', 'correction']),
  PushProfileDraft: object({
    id: uuid(),
    projectId: uuid(),
    profileFamilyId: uuid(),
    baseProfileId: nullable(uuid()),
    status: ref('PushProfileDraftStatus'),
    revision: long(),
    form: ref('PushProfileForm'),
    validationState: ref('PushProfileValidationState'),
    validationIssues: arrayOf(ref('PushProfileValidationIssue')),
    configFingerprint: nullable(string()),
    createdBy: string(),
    createdAt: instant(),
    updatedBy: string(),
    updatedAt: instant(),
  }, [
    'id', 'projectId', 'profileFamilyId', 'baseProfileId', 'status',
    'revision', 'form', 'validationState', 'validationIssues',
    'configFingerprint', 'createdBy', 'createdAt', 'updatedBy', 'updatedAt',
  ]),
  PushProfileFamilySummary: object({
    familyId: uuid(),
    name: string(),
    description: string(),
    status: ref('PushProfileFamilyStatus'),
    publishedVersion: nullable(integer()),
    publishedProfileId: nullable(uuid()),
    draftId: nullable(uuid()),
    draftRevision: nullable(long()),
    defaultProfile: boolean(),
    calibrationLabel: string(),
    updatedAt: instant(),
    updatedBy: string(),
    auditCount: long(),
  }, [
    'familyId', 'name', 'description', 'status', 'publishedVersion',
    'publishedProfileId', 'draftId', 'draftRevision', 'defaultProfile',
    'calibrationLabel', 'updatedAt', 'updatedBy', 'auditCount',
  ]),
  PushProfileCatalogOption: object({
    code: string(),
    label: string(),
    description: string(),
  }, ['code', 'label', 'description']),
  PushProfilePresetDefinition: object({
    code: ref('PushProfilePresetCode'),
    label: string(),
    description: string(),
    effect: string(),
    reviewBias: string(),
  }, ['code', 'label', 'description', 'effect', 'reviewBias']),
  PushProfileCheckDefinition: object({
    code: ref('PushProfileCheckType'),
    taskType: string(),
    label: string(),
    description: string(),
    example: string(),
    recommended: string(),
    protectedSetting: boolean(),
  }, [
    'code', 'taskType', 'label', 'description', 'example', 'recommended',
    'protectedSetting',
  ]),
  PushProfileNumberRange: object({
    minimum: integer(),
    maximum: integer(),
    step: integer({ minimum: 1 }),
  }, ['minimum', 'maximum', 'step']),
  PushProfileScopeCatalog: object({
    campaignTypes: arrayOf(ref('PushProfileCatalogOption')),
    locales: arrayOf(ref('PushProfileCatalogOption')),
    platforms: arrayOf(ref('PushProfileCatalogOption')),
    providers: arrayOf(ref('PushProfileCatalogOption')),
  }, ['campaignTypes', 'locales', 'platforms', 'providers']),
  PushProfileBuilderCatalog: object({
    contractVersion: string(),
    catalogVersion: string(),
    formSchemaVersion: string(),
    profileSchemaVersion: string(),
    safetyEnvelopeVersion: string(),
    presets: arrayOf(ref('PushProfilePresetDefinition')),
    scope: ref('PushProfileScopeCatalog'),
    checks: arrayOf(ref('PushProfileCheckDefinition')),
    weightRange: ref('PushProfileNumberRange'),
    thresholdRange: ref('PushProfileNumberRange'),
    strictnessOptions: arrayOf(ref('PushProfileCatalogOption')),
    reactionOptions: arrayOf(ref('PushProfileCatalogOption')),
    aiModeOptions: arrayOf(ref('PushProfileCatalogOption')),
    promptVariables: arrayOf(string()),
  }, [
    'contractVersion', 'catalogVersion', 'formSchemaVersion',
    'profileSchemaVersion', 'safetyEnvelopeVersion', 'presets', 'scope',
    'checks', 'weightRange', 'thresholdRange', 'strictnessOptions',
    'reactionOptions', 'aiModeOptions', 'promptVariables',
  ]),
  CreatePushProfileDraftRequest: object({
    presetCode: ref('PushProfilePresetCode'),
    baseProfileId: nullable(uuid()),
  }, ['presetCode']),
  UpdatePushProfileDraftRequest: object({
    form: ref('PushProfileForm'),
  }, ['form']),
  PushProfilePromptLintIssue: object({
    severity: ref('PushProfileIssueSeverity'),
    code: string(),
    line: integer({ minimum: 1 }),
    column: integer({ minimum: 1 }),
    message: string(),
    correction: string(),
  }, ['severity', 'code', 'line', 'column', 'message', 'correction']),
  PushProfilePromptProtection: object({
    safetyEnvelopeVersion: string(),
    rubricVersion: string(),
    rubricDigest: string(),
    outputSchemaVersion: string(),
    outputSchemaDigest: string(),
    modelBindingVersion: string(),
    allowedVariables: arrayOf(string()),
    maximumCharacters: integer({ minimum: 1, maximum: 4000 }),
    tokenBudget: integer({ minimum: 1, maximum: 1000 }),
    immutableRules: arrayOf(string()),
  }, [
    'safetyEnvelopeVersion', 'rubricVersion', 'rubricDigest',
    'outputSchemaVersion', 'outputSchemaDigest', 'modelBindingVersion',
    'allowedVariables', 'maximumCharacters', 'tokenBudget', 'immutableRules',
  ]),
  PushProfilePromptBaseline: object({
    publishedProfileId: nullable(uuid()),
    source: ref('PushProfilePromptSource'),
    promptVersionId: nullable(uuid()),
    promptVersion: nullable(integer({ minimum: 1 })),
    builtInVersion: nullable(string()),
    promptText: string(),
    promptDigest: string(),
  }, [
    'publishedProfileId', 'source', 'promptVersionId', 'promptVersion',
    'builtInVersion', 'promptText', 'promptDigest',
  ]),
  PushProfilePromptDraft: object({
    draftId: uuid(),
    profileFamilyId: uuid(),
    taskType: ref('PushSemanticTaskType'),
    draftRevision: long({ minimum: 1 }),
    promptVersionId: nullable(uuid()),
    promptVersion: nullable(integer({ minimum: 1 })),
    basePromptVersionId: nullable(uuid()),
    source: ref('PushProfilePromptSource'),
    promptText: string(),
    promptDigest: string(),
    qualityState: ref('PushProfilePromptQualityState'),
    lintIssues: arrayOf(ref('PushProfilePromptLintIssue')),
    protection: ref('PushProfilePromptProtection'),
    baseline: ref('PushProfilePromptBaseline'),
    compiledPrompt: string(),
    updatedBy: string(),
    updatedAt: instant(),
  }, [
    'draftId', 'profileFamilyId', 'taskType', 'draftRevision',
    'promptVersionId', 'promptVersion', 'basePromptVersionId', 'source',
    'promptText', 'promptDigest', 'qualityState', 'lintIssues', 'protection',
    'baseline', 'compiledPrompt', 'updatedBy', 'updatedAt',
  ]),
  UpdatePushProfilePromptRequest: object({
    promptText: string(),
  }, ['promptText']),
  StartPushProfileCheckRequest: object({
    taskType: ref('PushSemanticTaskType'),
  }, ['taskType']),
  PushProfileCalibrationPromptBinding: object({
    taskType: ref('PushSemanticTaskType'),
    source: ref('PushProfilePromptSource'),
    promptVersionId: nullable(uuid()),
    promptVersion: nullable(integer({ minimum: 1 })),
    builtInVersion: nullable(string()),
    promptDigest: string(),
    protection: ref('PushProfilePromptProtection'),
  }, [
    'taskType', 'source', 'promptVersionId', 'promptVersion',
    'builtInVersion', 'promptDigest', 'protection',
  ]),
  PushProfileCalibrationDiagnostic: object({
    code: string(),
    count: integer({ minimum: 1 }),
  }, ['code', 'count']),
  PushProfileCalibrationAggregate: object({
    evaluatedObservations: integer({ minimum: 1 }),
    oracleMismatchCount: integer({ minimum: 0 }),
    firstAttemptSchemaSuccess: number({ minimum: 0, maximum: 1 }),
    timeoutRate: number({ minimum: 0, maximum: 1 }),
    runtimeUnavailableRate: number({ minimum: 0, maximum: 1 }),
    weightedKappa: nullable(number({ minimum: 0, maximum: 1 })),
    calibratedReliability: nullable(number({ minimum: 0, maximum: 1 })),
    inputTokens: long({ minimum: 0 }),
    outputTokens: long({ minimum: 0 }),
    p95LatencyMillis: long({ minimum: 0 }),
    reportDigest: nullable(string()),
    diagnostics: arrayOf(ref('PushProfileCalibrationDiagnostic')),
  }, [
    'evaluatedObservations', 'oracleMismatchCount',
    'firstAttemptSchemaSuccess', 'timeoutRate', 'runtimeUnavailableRate',
    'weightedKappa', 'calibratedReliability', 'inputTokens', 'outputTokens',
    'p95LatencyMillis', 'reportDigest', 'diagnostics',
  ]),
  PushProfileCalibrationJob: object({
    contractVersion: string(),
    id: uuid(),
    projectId: uuid(),
    draftId: uuid(),
    draftRevision: long({ minimum: 1 }),
    profileFamilyId: uuid(),
    kind: ref('PushProfileCalibrationCheckKind'),
    status: ref('PushProfileCalibrationJobStatus'),
    prompt: ref('PushProfileCalibrationPromptBinding'),
    modelRuntimeFingerprint: string(),
    taskFingerprint: string(),
    calibrationFingerprint: string(),
    corpusVersion: string(),
    corpusManifestDigest: string(),
    oracleVersion: string(),
    locale: string(),
    exposureState: ref('PushProfileCalibrationExposureState'),
    completed: integer({ minimum: 0 }),
    total: integer({ minimum: 1 }),
    aggregate: nullable(ref('PushProfileCalibrationAggregate')),
    failureCode: nullable(string()),
    requestedBy: string(),
    requestedAt: instant(),
    startedAt: nullable(instant()),
    completedAt: nullable(instant()),
    reportExpiresAt: nullable(instant()),
  }, [
    'contractVersion', 'id', 'projectId', 'draftId', 'draftRevision',
    'profileFamilyId', 'kind', 'status', 'prompt',
    'modelRuntimeFingerprint', 'taskFingerprint', 'calibrationFingerprint',
    'corpusVersion', 'corpusManifestDigest', 'oracleVersion', 'locale',
    'exposureState', 'completed', 'total', 'aggregate', 'failureCode',
    'requestedBy', 'requestedAt', 'startedAt', 'completedAt',
    'reportExpiresAt',
  ]),
  PushProfilePreviewMode: enumString(['SYNTHETIC', 'PRIVATE']),
  PushProfilePreviewSeverity: enumString([
    'INFO', 'WARNING', 'IMPORTANT',
  ]),
  PushProfilePreviewDifferenceDirection: enumString([
    'MORE_ATTENTION', 'LESS_ATTENTION', 'NO_CHANGE',
  ]),
  PushProfilePreviewRequest: object({
    mode: ref('PushProfilePreviewMode'),
    syntheticExampleId: nullable(string()),
    title: nullable(string()),
    description: nullable(string()),
  }, ['mode']),
  PushProfilePreviewSource: object({
    title: string(),
    description: string(),
  }, ['title', 'description']),
  PushProfilePreviewExpectedFinding: object({
    code: string(),
    label: string(),
  }, ['code', 'label']),
  PushProfileSyntheticExample: object({
    id: string(),
    name: string(),
    source: ref('PushProfilePreviewSource'),
    expectedFindings: arrayOf(ref('PushProfilePreviewExpectedFinding')),
  }, ['id', 'name', 'source', 'expectedFindings']),
  PushProfileSyntheticPreviewCatalog: object({
    contractVersion: string(),
    catalogVersion: string(),
    draftId: uuid(),
    draftRevision: long({ minimum: 1 }),
    examples: arrayOf(ref('PushProfileSyntheticExample')),
    disclaimer: string(),
  }, [
    'contractVersion', 'catalogVersion', 'draftId', 'draftRevision',
    'examples', 'disclaimer',
  ]),
  PushProfilePreviewFinding: object({
    code: string(),
    label: string(),
    severity: ref('PushProfilePreviewSeverity'),
    explanation: string(),
    settingPath: string(),
    settingLabel: string(),
  }, [
    'code', 'label', 'severity', 'explanation', 'settingPath',
    'settingLabel',
  ]),
  PushProfilePreviewSettingEffect: object({
    settingPath: string(),
    label: string(),
    explanation: string(),
  }, ['settingPath', 'label', 'explanation']),
  PushProfilePreviewDifference: object({
    direction: ref('PushProfilePreviewDifferenceDirection'),
    scoreDelta: integer({ minimum: -100, maximum: 100 }),
    findingCountDelta: integer({ minimum: -100, maximum: 100 }),
    summary: string(),
  }, ['direction', 'scoreDelta', 'findingCountDelta', 'summary']),
  PushProfilePrivateInputLifecycle: object({
    encrypted: boolean(),
    expiresAt: instant(),
    deletedAt: instant(),
  }, ['encrypted', 'expiresAt', 'deletedAt']),
  PushProfilePreview: object({
    contractVersion: string(),
    id: uuid(),
    mode: ref('PushProfilePreviewMode'),
    catalogVersion: string(),
    syntheticExampleId: nullable(string()),
    draftId: uuid(),
    draftRevision: long({ minimum: 1 }),
    source: nullable(ref('PushProfilePreviewSource')),
    expectedFindings: arrayOf(ref('PushProfilePreviewExpectedFinding')),
    score: integer({ minimum: 0, maximum: 100 }),
    needsAttention: boolean(),
    resultLabel: string(),
    findings: arrayOf(ref('PushProfilePreviewFinding')),
    settingEffects: arrayOf(ref('PushProfilePreviewSettingEffect')),
    differenceFromBase: ref('PushProfilePreviewDifference'),
    analysisCoverage: string(),
    aiPromptExecution: boolean(),
    privateInput: nullable(ref('PushProfilePrivateInputLifecycle')),
    disclaimer: string(),
    evaluatedAt: instant(),
  }, [
    'contractVersion', 'id', 'mode', 'catalogVersion',
    'syntheticExampleId', 'draftId', 'draftRevision', 'source',
    'expectedFindings', 'score', 'needsAttention', 'resultLabel',
    'findings', 'settingEffects', 'differenceFromBase',
    'analysisCoverage', 'aiPromptExecution', 'privateInput', 'disclaimer',
    'evaluatedAt',
  ]),
  PushProfilePromptSnapshot: object({
    checkType: ref('PushProfileCheckType'),
    source: ref('PushProfilePromptSource'),
    promptVersionId: nullable(uuid()),
    promptVersion: nullable(integer({ minimum: 1 })),
    builtInVersion: nullable(string()),
    promptDigest: string(),
    qualityState: ref('PushProfilePromptQualityState'),
    protection: ref('PushProfilePromptProtection'),
  }, [
    'checkType', 'source', 'promptVersionId', 'promptVersion',
    'builtInVersion', 'promptDigest', 'qualityState', 'protection',
  ]),
  PushProfileVersion: object({
    profileFamilyId: uuid(),
    profileId: uuid(),
    version: integer({ minimum: 1 }),
    name: string(),
    description: string(),
    availabilityStatus: ref('PushProfileAvailabilityStatus'),
    profileSchemaVersion: string(),
    configFingerprint: string(),
    aiMode: ref('PushProfileAiMode'),
    defaultProfile: boolean(),
    exactPromptLineage: boolean(),
    prompts: arrayOf(ref('PushProfilePromptSnapshot')),
    publishedBy: string(),
    publishedAt: instant(),
    retiredBy: nullable(string()),
    retiredAt: nullable(instant()),
    retirementReasonCode: nullable(string()),
  }, [
    'profileFamilyId', 'profileId', 'version', 'name', 'description',
    'availabilityStatus', 'profileSchemaVersion', 'configFingerprint',
    'aiMode', 'defaultProfile', 'exactPromptLineage', 'prompts',
    'publishedBy', 'publishedAt', 'retiredBy', 'retiredAt',
    'retirementReasonCode',
  ]),
  PushProfilePromptContent: object({
    metadata: ref('PushProfilePromptSnapshot'),
    promptText: string(),
  }, ['metadata', 'promptText']),
  PushProfileVersionDetail: object({
    version: ref('PushProfileVersion'),
    contentAvailable: boolean(),
    unavailableReasonCode: nullable(string()),
    form: nullable(ref('PushProfileForm')),
    prompts: arrayOf(ref('PushProfilePromptContent')),
  }, [
    'version', 'contentAvailable', 'unavailableReasonCode', 'form', 'prompts',
  ]),
  RetirePushProfileRequest: object({
    reasonCode: string(),
  }, ['reasonCode']),
  PushEvaluationHistoryItem: object({
    runId: uuid(),
    sourceSha256: string(),
    sourceState: string(),
    status: ref('PushRunStatus'),
    progress: number(),
    totalRows: integer(),
    processedRows: integer(),
    inputTokens: long(),
    outputTokens: long(),
    totalTokens: long(),
    durationMillis: long(),
    totalScore: nullable(number()),
    verdict: nullable(string()),
    runType: string(),
    createdAt: instant(),
    startedAt: nullable(instant()),
    updatedAt: instant(),
    completedAt: nullable(instant()),
    statusUrl: string(),
    resultUrl: string(),
  }, [
    'runId', 'sourceSha256', 'sourceState', 'status', 'progress',
    'totalRows', 'processedRows', 'inputTokens', 'outputTokens',
    'totalTokens', 'durationMillis', 'totalScore', 'verdict', 'runType',
    'createdAt', 'startedAt', 'updatedAt', 'completedAt', 'statusUrl',
    'resultUrl',
  ]),
  PushEvaluationHistoryResponse: object({
    projectId: uuid(),
    page: integer(),
    size: integer(),
    totalItems: long(),
    totalPages: long(),
    items: arrayOf(ref('PushEvaluationHistoryItem')),
  }, ['projectId', 'page', 'size', 'totalItems', 'totalPages', 'items']),
  PushSourceRowContent: object({
    title: string(),
    description: string(),
  }, ['title', 'description']),
  PushEvaluationRow: object({
    rowId: uuid(),
    rowNumber: integer(),
    systemVerdict: nullable(string()),
    effectiveVerdict: nullable(string()),
    qualityScore: nullable(number()),
    maxSeverity: nullable(string()),
    requiresHumanReview: boolean(),
    clusterId: nullable(string()),
    clusterSize: integer(),
    semanticNearDuplicate: boolean(),
    semanticState: string(),
    reviewState: string(),
    sourceState: enumString(['AVAILABLE', 'EXPIRED']),
    contentVisibility: enumString(['FULL', 'MASKED', 'EXPIRED']),
    maskedUserId: string(),
    content: nullable(ref('PushSourceRowContent')),
    rowVersion: long(),
    reviewVersion: long(),
    initialRowEvaluationId: nullable(uuid()),
    latestRowEvaluationId: nullable(uuid()),
    latestRevisionNumber: nullable(integer()),
    latestRevisionStatus: nullable(string()),
    updatedAt: instant(),
    detailUrl: string(),
  }, [
    'rowId', 'rowNumber', 'systemVerdict', 'effectiveVerdict',
    'qualityScore', 'maxSeverity', 'requiresHumanReview', 'clusterId',
    'clusterSize', 'semanticNearDuplicate', 'semanticState', 'reviewState',
    'sourceState', 'contentVisibility', 'maskedUserId', 'content',
    'rowVersion', 'reviewVersion',
    'initialRowEvaluationId', 'latestRowEvaluationId',
    'latestRevisionNumber', 'latestRevisionStatus', 'updatedAt', 'detailUrl',
  ]),
  PushEvaluationRowsResponse: object({
    runId: uuid(),
    page: integer(),
    size: integer(),
    totalItems: long(),
    totalPages: long(),
    runDecisionVersion: nullable(long()),
    reviewCutoff: nullable(instant()),
    dataWatermark: nullable(instant()),
    filtersFingerprint: nullable(string()),
    appliedFilters: { type: 'object', additionalProperties: true },
    snapshotTokenHashReference: nullable(string()),
    isCurrent: nullable(boolean()),
    items: arrayOf(ref('PushEvaluationRow')),
  }, [
    'runId', 'page', 'size', 'totalItems', 'totalPages',
    'runDecisionVersion', 'reviewCutoff', 'dataWatermark',
    'filtersFingerprint', 'appliedFilters', 'snapshotTokenHashReference',
    'isCurrent', 'items',
  ]),
  PushColumnMapping: object({
    userId: string(),
    title: string(),
    description: string(),
  }, ['userId', 'title', 'description']),
  StartPushEvaluationRequest: object({
    columnMapping: ref('PushColumnMapping'),
    evaluationProfileId: uuid(),
    campaignType: string(),
    locale: string(),
    platform: string(),
    providerProfileId: uuid(),
    campaignContext: nullable(string()),
    referenceSnapshotId: nullable(uuid()),
  }, [
    'columnMapping', 'evaluationProfileId', 'campaignType', 'locale',
    'platform', 'providerProfileId',
  ]),
  PushEvaluationResponse: object({
    runId: uuid(),
    projectId: uuid(),
    status: ref('PushRunStatus'),
    evaluationStarted: boolean(),
    sourceSha256: string(),
    sourceState: string(),
    progress: number(),
    totalRows: integer(),
    processedRows: integer(),
    etag: string(),
    statusUrl: string(),
  }, [
    'runId', 'projectId', 'status', 'evaluationStarted', 'sourceSha256',
    'sourceState', 'progress', 'totalRows', 'processedRows', 'etag',
    'statusUrl',
  ], { additionalProperties: true }),
  PushRunCommandResponse: object({
    runId: uuid(),
    command: string(),
    runStatus: ref('PushRunStatus'),
    jobStatus: nullable(string()),
    checkpointRowNumber: nullable(integer()),
    reasonCode: nullable(string()),
    occurredAt: instant(),
    statusUrl: string(),
  }, [
    'runId', 'command', 'runStatus', 'jobStatus', 'checkpointRowNumber',
    'reasonCode', 'occurredAt', 'statusUrl',
  ]),
  CorrectedPushRunRequest: object({
    rowEvaluationId: uuid(),
    reason: string(),
  }, ['rowEvaluationId', 'reason']),
  CorrectedPushRunResponse: object({
    runId: uuid(),
    parentRunId: uuid(),
    rootRunId: uuid(),
    runType: string(),
    evaluationScope: string(),
    changedOriginRowId: uuid(),
    status: ref('PushRunStatus'),
    replayed: boolean(),
    statusUrl: string(),
  }, [
    'runId', 'parentRunId', 'rootRunId', 'runType', 'evaluationScope',
    'changedOriginRowId', 'status', 'replayed', 'statusUrl',
  ]),
  PushRowEvaluationRequest: object({
    mode: enumString(['SAME_CONTENT', 'EDITED_CONTENT']),
    semanticCachePolicy: enumString(['ALLOW_REUSE', 'BYPASS']),
    title: nullable(string()),
    description: nullable(string()),
    reason: string(),
  }, ['mode', 'semanticCachePolicy', 'reason']),
  PushRowEvaluationCreated: object({
    rowEvaluationId: uuid(),
    sourceRunId: uuid(),
    sourceRowId: uuid(),
    originRowId: uuid(),
    parentRowEvaluationId: nullable(uuid()),
    revisionNumber: integer(),
    status: string(),
    contributesToBatchVerdict: boolean(),
    semanticCachePolicy: string(),
    cacheStatus: string(),
    statusUrl: string(),
    etag: string(),
  }, [
    'rowEvaluationId', 'sourceRunId', 'sourceRowId', 'originRowId',
    'parentRowEvaluationId', 'revisionNumber', 'status',
    'contributesToBatchVerdict', 'semanticCachePolicy', 'cacheStatus',
    'statusUrl', 'etag',
  ]),
  PushRowReviewRequest: object({
    action: enumString([
      'ACCEPT_FINDING',
      'DISMISS_FINDING',
      'APPROVE_ROW',
      'BLOCK_ROW',
    ]),
    findingId: nullable(uuid()),
    reason: string(),
    manualDraftHash: nullable(string()),
  }, ['action', 'reason']),
  PushRowReviewResult: object({}, [], { additionalProperties: true }),
  PushScoreVerdictBreakdown: object({
    verdict: enumString(['PASS', 'WARN', 'REVIEW', 'BLOCK']),
    rowCount: integer({ minimum: 0 }),
  }, ['verdict', 'rowCount']),
  PushScoreDimensionBreakdown: object({
    code: string(),
    weightPercent: number({ minimum: 0, maximum: 100 }),
    averageScore: nullable(number({ minimum: 0, maximum: 100 })),
    averageContribution: nullable(number({ minimum: 0, maximum: 100 })),
  }, [
    'code', 'weightPercent', 'averageScore', 'averageContribution',
  ]),
  PushScoreSemanticUsage: object({
    attemptCount: integer({ minimum: 0 }),
    completedAttemptCount: integer({ minimum: 0 }),
    inputTokens: long({ minimum: 0 }),
    outputTokens: long({ minimum: 0 }),
    latencyMillis: long({ minimum: 0 }),
  }, [
    'attemptCount', 'completedAttemptCount', 'inputTokens', 'outputTokens',
    'latencyMillis',
  ]),
  PushScoreExplanation: object({
    contractVersion: enumString(['push-score-explanation-v1']),
    runId: uuid(),
    projectId: uuid(),
    runStatus: ref('PushRunStatus'),
    totalScore: nullable(number({ minimum: 0, maximum: 100 })),
    recomputedTotalScore: nullable(number({ minimum: 0, maximum: 100 })),
    totalsMatch: boolean(),
    verdict: nullable(enumString(['PASS', 'WARN', 'REVIEW', 'BLOCK'])),
    formulaCode: enumString(['AVERAGE_INCLUDED_ROW_SOFT_SCORE']),
    roundingScale: integer({ minimum: 0 }),
    roundingMode: enumString(['HALF_UP']),
    scoreSum: number({ minimum: 0 }),
    includedRowCount: integer({ minimum: 0 }),
    excludedRowCount: integer({ minimum: 0 }),
    totalRowCount: integer({ minimum: 0 }),
    partialFailureCount: integer({ minimum: 0 }),
    minimumRowScore: nullable(number({ minimum: 0, maximum: 100 })),
    maximumRowScore: nullable(number({ minimum: 0, maximum: 100 })),
    verdicts: arrayOf(ref('PushScoreVerdictBreakdown')),
    dimensions: arrayOf(ref('PushScoreDimensionBreakdown')),
    scoreDefinitionVersion: string(),
    thresholdVersion: string(),
    hardGatePolicyVersion: string(),
    versionsConsistent: boolean(),
    semanticUsage: ref('PushScoreSemanticUsage'),
    llmTraceAccess: boolean(),
  }, [
    'contractVersion', 'runId', 'projectId', 'runStatus', 'totalScore',
    'recomputedTotalScore', 'totalsMatch', 'verdict', 'formulaCode',
    'roundingScale', 'roundingMode', 'scoreSum', 'includedRowCount',
    'excludedRowCount', 'totalRowCount', 'partialFailureCount',
    'minimumRowScore', 'maximumRowScore', 'verdicts', 'dimensions',
    'scoreDefinitionVersion', 'thresholdVersion', 'hardGatePolicyVersion',
    'versionsConsistent', 'semanticUsage', 'llmTraceAccess',
  ]),
  PushTraceContentState: enumString([
    'AVAILABLE', 'NOT_PRODUCED', 'EXPIRED', 'UNAVAILABLE',
  ]),
  PushLlmMessage: object({
    role: enumString(['system', 'user']),
    content: string(),
  }, ['role', 'content']),
  PushLlmRequestSnapshot: object({
    provider: string(),
    model: string(),
    messages: arrayOf(ref('PushLlmMessage')),
    maximumOutputTokens: integer({ minimum: 1 }),
    responseSchemaName: string(),
    responseSchema: { type: 'object', additionalProperties: true },
    runtimeOptions: { type: 'object', additionalProperties: true },
    toolsEnabled: boolean(),
    providerStorageEnabled: boolean(),
    inputDigest: string(),
    envelopeDigest: string(),
    securedRequestDigest: string(),
  }, [
    'provider', 'model', 'messages', 'maximumOutputTokens',
    'responseSchemaName', 'responseSchema', 'runtimeOptions', 'toolsEnabled',
    'providerStorageEnabled', 'inputDigest', 'envelopeDigest',
    'securedRequestDigest',
  ]),
  PushLlmResponseSnapshot: object({
    representation: enumString(['NORMALIZED_ACCEPTED_TYPED_RESULT']),
    schemaVersion: string(),
    payload: { type: 'object', additionalProperties: true },
    outputFingerprint: string(),
  }, [
    'representation', 'schemaVersion', 'payload', 'outputFingerprint',
  ]),
  PushSemanticExchange: object({
    contractVersion: enumString(['push-score-explanation-v1']),
    runId: uuid(),
    rowId: uuid(),
    rowEvaluationId: uuid(),
    stageAttemptId: uuid(),
    taskType: ref('PushSemanticTaskType'),
    attemptNumber: integer({ minimum: 1 }),
    attemptStatus: string(),
    failureReasonCode: nullable(string()),
    startedAt: instant(),
    completedAt: nullable(instant()),
    retentionDeadline: instant(),
    requestState: ref('PushTraceContentState'),
    requestReasonCode: nullable(string()),
    request: nullable(ref('PushLlmRequestSnapshot')),
    responseState: ref('PushTraceContentState'),
    responseReasonCode: nullable(string()),
    response: nullable(ref('PushLlmResponseSnapshot')),
    rawProviderResponseStored: boolean(),
    reasoningStored: boolean(),
  }, [
    'contractVersion', 'runId', 'rowId', 'rowEvaluationId',
    'stageAttemptId', 'taskType', 'attemptNumber', 'attemptStatus',
    'failureReasonCode', 'startedAt', 'completedAt', 'retentionDeadline',
    'requestState', 'requestReasonCode', 'request', 'responseState',
    'responseReasonCode', 'response', 'rawProviderResponseStored',
    'reasoningStored',
  ]),
  PushRowDetail: object({}, [], { additionalProperties: true }),
  PushDashboardResponse: object({}, [], { additionalProperties: true }),
  PushTrendResponse: object({}, [], { additionalProperties: true }),
  PushCompareResponse: object({}, [], { additionalProperties: true }),
  PushCorrectedExportSelection: object({
    rowId: uuid(),
    rowEvaluationId: uuid(),
  }, ['rowId', 'rowEvaluationId']),
  PushCorrectedExportRequest: object({
    format: enumString(['CORRECTED_CSV']),
    selections: arrayOf(ref('PushCorrectedExportSelection')),
  }, ['format', 'selections']),
  PushCorrectedExportCreated: object({
    exportId: uuid(),
    status: string(),
    downloadToken: string(),
    statusUrl: string(),
    downloadUrl: nullable(string()),
  }, ['exportId', 'status', 'downloadToken', 'statusUrl', 'downloadUrl']),
  PushExportStatus: object({
    exportId: uuid(),
    runId: uuid(),
    exportType: string(),
    status: string(),
    selectionFingerprint: string(),
    reportFingerprint: nullable(string()),
    artifactBytes: long(),
    rowCount: integer(),
    failureCode: nullable(string()),
    manifestMetadata: { type: 'object', additionalProperties: true },
    attemptCount: integer(),
    createdAt: instant(),
    completedAt: nullable(instant()),
    expiresAt: instant(),
    downloadUrl: nullable(string()),
  }, [
    'exportId', 'runId', 'exportType', 'status', 'selectionFingerprint',
    'reportFingerprint', 'artifactBytes', 'rowCount', 'failureCode',
    'manifestMetadata', 'attemptCount', 'createdAt', 'completedAt',
    'expiresAt', 'downloadUrl',
  ]),
  PushQualityProblem: object({
    type: string('uri'),
    title: string(),
    status: integer(),
    detail: string(),
    instance: nullable(string('uri')),
    code: nullable(string()),
  }, ['title', 'status', 'detail']),
};

const errorStatuses = ['400', '401', '403', '404', '409', '412', '428', '429', '503'];

const successResponse = operation => {
  if (operation.response === null) {
    return { description: 'Command completed without a response body.' };
  }
  const mediaType = operation.mediaType ?? 'application/json';
  return {
    description: 'Successful response.',
    content: {
      [mediaType]: { schema: operation.response },
    },
  };
};

const buildOpenApi = () => {
  const paths = {};
  for (const operation of operations) {
    const fullPath = `${API_PREFIX}${operation.path}`;
    paths[fullPath] ??= {};
    if (paths[fullPath][operation.method]) {
      throw new Error(`Duplicate route ${operation.method.toUpperCase()} ${fullPath}`);
    }
    const responses = {
      [operation.status ?? '200']: successResponse(operation),
    };
    for (const status of errorStatuses) {
      responses[status] = { $ref: '#/components/responses/PushQualityError' };
    }
    paths[fullPath][operation.method] = {
      operationId: operation.operationId,
      tags: [operation.tag],
      summary: operation.operationId,
      ...(operation.parameters?.length
        ? { parameters: operation.parameters }
        : {}),
      ...(operation.requestBody ? { requestBody: operation.requestBody } : {}),
      responses,
    };
  }

  return {
    openapi: '3.0.3',
    info: {
      title: 'QA Agent Platform Push Content Offline Quality Gate API',
      version: CONTRACT_VERSION,
      description: 'Versioned Run, Row, Export, Metrics and Profile Builder HTTP contract.',
      'x-push-quality-contract-version': 1,
    },
    security: [
      { sessionCookie: [] },
      { bearerAuth: [] },
    ],
    tags: [
      { name: 'Push Quality Runs' },
      { name: 'Push Quality Rows' },
      { name: 'Push Quality Exports' },
      { name: 'Push Quality Metrics' },
      { name: 'Push Quality Profile Builder' },
      { name: 'Push Quality Score Explanation' },
    ],
    paths,
    components: {
      securitySchemes: {
        sessionCookie: {
          type: 'apiKey',
          in: 'cookie',
          name: 'QA_AGENT_SESSION',
        },
        bearerAuth: {
          type: 'http',
          scheme: 'bearer',
          bearerFormat: 'JWT',
        },
      },
      responses: {
        PushQualityError: {
          description: 'Stable JSON problem response.',
          content: {
            'application/json': { schema: ref('PushQualityProblem') },
          },
        },
      },
      parameters: {
        HistoryPage: historyPage,
        HistorySize: historySize,
        RowsPage: rowPage,
        RowsSize: rowSize,
      },
      schemas,
    },
  };
};

const quote = value => JSON.stringify(value);
const identifier = value => /^[A-Za-z_$][A-Za-z0-9_$]*$/.test(value)
  ? value
  : quote(value);

const schemaToTypeScript = (schema) => {
  if (!schema) return 'unknown';
  if (schema.nullable) {
    const { nullable: _ignored, ...nonNullable } = schema;
    return `${schemaToTypeScript(nonNullable)} | null`;
  }
  if (schema.$ref) return schema.$ref.split('/').at(-1);
  if (schema.oneOf) {
    return schema.oneOf.map(schemaToTypeScript).join(' | ');
  }
  if (schema.enum) return schema.enum.map(quote).join(' | ');
  if (schema.format === 'binary') return 'Blob';
  if (schema.type === 'string') return 'string';
  if (schema.type === 'integer' || schema.type === 'number') return 'number';
  if (schema.type === 'boolean') return 'boolean';
  if (schema.type === 'array') return `Array<${schemaToTypeScript(schema.items)}>`;
  if (schema.type === 'object' || schema.properties) {
    const required = new Set(schema.required ?? []);
    const fields = Object.entries(schema.properties ?? {}).map(([name, value]) => (
      `  ${identifier(name)}${required.has(name) ? '' : '?'}: ${schemaToTypeScript(value)};`
    ));
    if (schema.additionalProperties === true) {
      fields.push('  [key: string]: unknown;');
    } else if (schema.additionalProperties && typeof schema.additionalProperties === 'object') {
      fields.push(`  [key: string]: ${schemaToTypeScript(schema.additionalProperties)};`);
    }
    return fields.length ? `{\n${fields.join('\n')}\n}` : 'Record<string, unknown>';
  }
  return 'unknown';
};

const responseSchema = (operation) => {
  const success = Object.entries(operation.responses)
    .find(([status]) => /^2\d\d$/.test(status));
  if (!success) return null;
  const content = success[1].content ?? {};
  return Object.values(content)[0]?.schema ?? null;
};

const requestSchema = (operation) => {
  const content = operation.requestBody?.content ?? {};
  return Object.values(content)[0]?.schema ?? null;
};

const parameterObjectType = (parameters, location) => {
  const selected = (parameters ?? []).filter(parameter => parameter.in === location);
  if (!selected.length) return null;
  const fields = selected.map(parameter => (
    `    ${identifier(parameter.name)}${parameter.required ? '' : '?'}: `
      + `${schemaToTypeScript(parameter.schema)};`
  ));
  return `{\n${fields.join('\n')}\n  }`;
};

const operationRequestType = (operation) => {
  const fields = [];
  for (const location of ['path', 'query', 'header']) {
    const type = parameterObjectType(operation.parameters, location);
    if (!type) continue;
    const property = location === 'header' ? 'headers' : location;
    const hasRequired = operation.parameters
      .some(parameter => parameter.in === location && parameter.required);
    fields.push(`  ${property}${hasRequired ? '' : '?'}: ${type};`);
  }
  const body = requestSchema(operation);
  if (body) {
    fields.push(
      `  body${operation.requestBody.required ? '' : '?'}: ${schemaToTypeScript(body)};`,
    );
  }
  return fields.length ? `{\n${fields.join('\n')}\n}` : 'Record<never, never>';
};

const generateTypeScript = (openApi) => {
  const operationEntries = [];
  for (const [path, pathItem] of Object.entries(openApi.paths)) {
    for (const method of ['get', 'post', 'put', 'patch', 'delete']) {
      const operation = pathItem[method];
      if (!operation) continue;
      const success = Object.entries(operation.responses)
        .find(([status]) => /^2\d\d$/.test(status));
      operationEntries.push({
        operationId: operation.operationId,
        method: method.toUpperCase(),
        path,
        requestMediaType: Object.keys(operation.requestBody?.content ?? {})[0] ?? null,
        responseMediaType: success
          ? Object.keys(success[1].content ?? {})[0] ?? null
          : null,
        parameters: operation.parameters ?? [],
        requestBody: operation.requestBody,
        responses: operation.responses,
      });
    }
  }

  const history = openApi.components.parameters.HistorySize;
  const rows = openApi.components.parameters.RowsSize;
  const pageLimits = {
    history: {
      serverDefault: history.schema.default,
      uiDefault: history['x-ui-default'],
      max: history.schema.maximum,
      options: history['x-ui-page-size-options'],
    },
    rows: {
      serverDefault: rows.schema.default,
      uiDefault: rows['x-ui-default'],
      max: rows.schema.maximum,
      options: rows['x-ui-page-size-options'],
    },
    profileFamilies: {
      serverDefault: profileFamilyLimit.schema.default,
      max: profileFamilyLimit.schema.maximum,
    },
    profileVersions: {
      serverDefault: profileVersionLimit.schema.default,
      max: profileVersionLimit.schema.maximum,
    },
  };

  const schemaTypes = Object.entries(openApi.components.schemas)
    .map(([name, schema]) => `export type ${name} = ${schemaToTypeScript(schema)};`)
    .join('\n\n');
  const operationMetadata = operationEntries.map(operation => (
    `  ${operation.operationId}: { method: ${quote(operation.method)}, path: `
      + `${quote(operation.path)}, requestMediaType: ${quote(operation.requestMediaType)}, `
      + `responseMediaType: ${quote(operation.responseMediaType)} },`
  )).join('\n');
  const requestMap = operationEntries.map(operation => (
    `  ${operation.operationId}: ${operationRequestType(operation)};`
  )).join('\n');
  const responseMap = operationEntries.map(operation => (
    `  ${operation.operationId}: ${schemaToTypeScript(responseSchema(operation))};`
  )).join('\n');

  return `// Generated by scripts/generate-push-quality-api-contract.mjs. Do not edit.\n`
    + `export const PUSH_QUALITY_API_PREFIX = ${quote(API_PREFIX)} as const;\n`
    + `export const PUSH_QUALITY_API_VERSION = ${quote(openApi.info.version)} as const;\n\n`
    + `export const PUSH_QUALITY_PAGE_LIMITS = ${JSON.stringify(pageLimits, null, 2)} as const;\n\n`
    + `${schemaTypes}\n\n`
    + `export const PUSH_QUALITY_OPERATIONS = {\n${operationMetadata}\n} as const;\n\n`
    + `export type PushQualityOperationId = keyof typeof PUSH_QUALITY_OPERATIONS;\n\n`
    + `export type PushQualityRequestByOperation = {\n${requestMap}\n};\n\n`
    + `export type PushQualityResponseByOperation = {\n${responseMap}\n};\n\n`
    + `export type PushQualityTransportRequest = {\n`
    + `  operationId: PushQualityOperationId;\n`
    + `  method: string;\n`
    + `  path: string;\n`
    + `  query?: Record<string, unknown>;\n`
    + `  headers?: Record<string, unknown>;\n`
    + `  body?: unknown;\n`
    + `  requestMediaType: string | null;\n`
    + `  responseMediaType: string | null;\n`
    + `};\n\n`
    + `export type PushQualityTransport = <TResponse>(\n`
    + `  request: PushQualityTransportRequest,\n`
    + `) => Promise<TResponse>;\n\n`
    + `export const pushQualityOperationPath = (\n`
    + `  operationId: PushQualityOperationId,\n`
    + `  pathParameters: Record<string, string | number> = {},\n`
    + `): string => {\n`
    + `  const template = PUSH_QUALITY_OPERATIONS[operationId].path;\n`
    + `  return template.replace(/\\{([^}]+)\\}/g, (_match, name: string) => {\n`
    + `    const value = pathParameters[name];\n`
    + `    if (value === undefined || value === null || value === '') {\n`
    + `      throw new Error(\`Missing path parameter \${name} for \${operationId}\`);\n`
    + `    }\n`
    + `    return encodeURIComponent(String(value));\n`
    + `  });\n`
    + `};\n\n`
    + `export const pushQualityOperationEndpoint = (\n`
    + `  operationId: PushQualityOperationId,\n`
    + `  pathParameters: Record<string, string | number> = {},\n`
    + `): string => pushQualityOperationPath(operationId, pathParameters)\n`
    + `  .slice(PUSH_QUALITY_API_PREFIX.length);\n\n`
    + `export const createPushQualityContractClient = (\n`
    + `  transport: PushQualityTransport,\n`
    + `) => ({\n`
    + `  request: <TOperation extends PushQualityOperationId>(\n`
    + `    operationId: TOperation,\n`
    + `    request: PushQualityRequestByOperation[TOperation],\n`
    + `  ): Promise<PushQualityResponseByOperation[TOperation]> => {\n`
    + `    const operation = PUSH_QUALITY_OPERATIONS[operationId];\n`
    + `    const input = request as {\n`
    + `      path?: Record<string, string | number>;\n`
    + `      query?: Record<string, unknown>;\n`
    + `      headers?: Record<string, unknown>;\n`
    + `      body?: unknown;\n`
    + `    };\n`
    + `    return transport<PushQualityResponseByOperation[TOperation]>({\n`
    + `      operationId,\n`
    + `      method: operation.method,\n`
    + `      path: pushQualityOperationPath(operationId, input.path),\n`
    + `      query: input.query,\n`
    + `      headers: input.headers,\n`
    + `      body: input.body,\n`
    + `      requestMediaType: operation.requestMediaType,\n`
    + `      responseMediaType: operation.responseMediaType,\n`
    + `    });\n`
    + `  },\n`
    + `});\n`;
};

const verifyOrWrite = async (path, expected, label) => {
  if (!CHECK_ONLY) {
    await writeFile(path, expected, 'utf8');
    return;
  }
  let actual;
  try {
    actual = await readFile(path, 'utf8');
  } catch {
    throw new Error(`${label} is missing; run npm run generate:push-quality-api`);
  }
  const normalizeLineEndings = value => value.replace(/\r\n?/g, '\n');
  if (normalizeLineEndings(actual) !== normalizeLineEndings(expected)) {
    throw new Error(`${label} is stale; run npm run generate:push-quality-api`);
  }
};

const openApi = buildOpenApi();
const operationIds = operations.map(operation => operation.operationId);
if (operations.length !== 49 || new Set(operationIds).size !== operations.length) {
  throw new Error('Push Quality contract must contain exactly 49 unique operations');
}
const openApiText = `${JSON.stringify(openApi, null, 2)}\n`;
const typescriptText = generateTypeScript(openApi);

await verifyOrWrite(OPENAPI_PATH, openApiText, 'Push Quality OpenAPI');
await verifyOrWrite(TYPESCRIPT_PATH, typescriptText, 'Push Quality TypeScript contract');

process.stdout.write(
  `${CHECK_ONLY ? 'Verified' : 'Generated'} Push Quality API contract: `
    + `${operations.length} operations, version ${CONTRACT_VERSION}.\n`,
);
