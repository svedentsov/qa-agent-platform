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
const CONTRACT_VERSION = '2.4.0';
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
const stringPathParameter = (name, description, schema = string()) => ({
  name,
  in: 'path',
  required: true,
  description,
  schema,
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
historySize['x-ui-page-size-options'] = [10, 50, 100, 200];

const rowPage = queryParameter(
  'page',
  integer({ minimum: 0, default: 0 }),
);
const rowSize = queryParameter(
  'size',
  integer({ minimum: 1, maximum: 200, default: 20 }),
  false,
  'Snapshot row page size.',
);
rowSize['x-ui-default'] = 10;
rowSize['x-ui-page-size-options'] = [10, 20, 50, 100, 200];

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
    operationId: 'getPushEvaluationProfileV1Catalog',
    method: 'get',
    path: '/projects/{projectId}/push-evaluation-profile-catalog',
    tag: 'Push Quality Profile Builder',
    parameters: [pathParameter('projectId', 'Authorized project identifier.')],
    response: ref('PushProfileCatalog'),
  },
  {
    operationId: 'getPushEvaluationProfileV1Capabilities',
    method: 'get',
    path: '/projects/{projectId}/push-evaluation-profile-capabilities',
    tag: 'Push Quality Profile Builder',
    parameters: [pathParameter('projectId', 'Authorized project identifier.')],
    response: ref('PushProfileCapabilities'),
  },
  {
    operationId: 'listPushProfileV1Families',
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
    operationId: 'createRecommendedPushProfileV1Draft',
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
    operationId: 'createPushProfileV1VersionDraft',
    method: 'post',
    path: '/projects/{projectId}/push-evaluation-profile-families/{familyId}'
      + '/versions/{version}/drafts',
    tag: 'Push Quality Profile Builder',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      pathParameter('familyId', 'Profile family identifier.'),
      profileVersionParameter,
      requiredIdempotencyHeader,
    ],
    status: '201',
    response: ref('PushProfileDraft'),
  },
  {
    operationId: 'getPushProfileV1Draft',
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
    operationId: 'updatePushProfileV1Draft',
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
    operationId: 'previewPushProfileScoreFormula',
    method: 'post',
    path: '/projects/{projectId}/push-evaluation-profile-score-formula/preview',
    tag: 'Push Quality Profile Builder',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
    ],
    requestBody: {
      required: true,
      content: {
        'application/json': { schema: ref('PreviewPushScoreFormulaRequest') },
      },
    },
    response: ref('PushScoreFormulaPreview'),
  },
  {
    operationId: 'validatePushProfileV1Draft',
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
    operationId: 'abandonPushProfileV1Draft',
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
    operationId: 'listPushProfileV1Versions',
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
    operationId: 'getPushProfileV1Version',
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
    operationId: 'publishPushProfileV1Draft',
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
    operationId: 'publishExactSuccessorAndMakeDefaultPushProfileV1Draft',
    method: 'post',
    path: '/projects/{projectId}/push-evaluation-profile-drafts/{draftId}'
      + '/publish-exact-successor-and-make-default',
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
        'application/json': {
          schema: ref('PublishExactSuccessorAndMakeDefaultRequest'),
        },
      },
    },
    response: ref('PushProfileVersion'),
  },
  {
    operationId: 'makeDefaultPushProfileV1Version',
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
    operationId: 'retirePushProfileV1Version',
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
    operationId: 'getPushEvaluationDraftPreview',
    method: 'get',
    path: '/push-evaluations/{runId}/preview',
    tag: 'Push Quality Runs',
    parameters: [pathParameter('runId', 'Evaluation run identifier.')],
    response: ref('PushEvaluationDraftPreview'),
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
    operationId: 'pausePushEvaluation',
    method: 'post',
    path: '/push-evaluations/{runId}/pause',
    tag: 'Push Quality Runs',
    parameters: [pathParameter('runId', 'Evaluation run identifier.')],
    response: ref('PushEvaluationResponse'),
  },
  {
    operationId: 'resumePushEvaluation',
    method: 'post',
    path: '/push-evaluations/{runId}/resume',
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
    operationId: 'getPushEvaluatorResultsSummary',
    method: 'get',
    path: '/push-evaluations/{runId}/evaluator-results/summary',
    tag: 'Push Quality Rows',
    parameters: [pathParameter('runId', 'Evaluation run identifier.')],
    response: ref('PushEvaluatorResultsSummary'),
  },
  {
    operationId: 'getPushEvaluatorTriageMatrix',
    method: 'get',
    path: '/push-evaluations/{runId}/evaluator-results/triage-matrix',
    tag: 'Push Quality Rows',
    parameters: [
      pathParameter('runId', 'Evaluation run identifier.'),
      queryParameter(
        'evaluatorCodes',
        arrayOf({ ...string(), maxLength: 120 }),
        false,
        'Evaluator columns to include. Repeat the query parameter for each code.',
      ),
      rowPage,
      queryParameter(
        'size',
        integer({ minimum: 1, maximum: 50, default: 25 }),
        false,
        'Source-row page size for the bounded triage matrix.',
      ),
    ],
    response: ref('PushEvaluatorTriageMatrixPage'),
  },
  {
    operationId: 'getPushQualityCalendar',
    method: 'get',
    path: '/projects/{projectId}/push-evaluations/calendar',
    tag: 'Push Quality Calendar',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      queryParameter(
        'windowDays',
        integer({ enum: [7, 30, 90], default: 90 }),
      ),
      queryParameter(
        'timeZone',
        { ...string(), default: 'Europe/Moscow' },
      ),
      queryParameter(
        'runScope',
        enumString(['batch', 'all', 'corrections']),
      ),
      queryParameter(
        'metric',
        enumString([
          'overall-score',
          'review-block-rate',
          'near-duplicate-rate',
          'execution-completeness',
        ]),
      ),
      headerParameter(
        'If-None-Match',
        false,
        'Previously returned calendar snapshot token.',
      ),
    ],
    response: ref('PushQualityCalendarResponse'),
  },
  {
    operationId: 'getPushQualityInvestigation',
    method: 'get',
    path: '/projects/{projectId}/push-evaluations/investigation',
    tag: 'Push Quality Investigation',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      queryParameter(
        'windowDays',
        integer({ enum: [7, 30, 90], default: 90 }),
      ),
      queryParameter(
        'runScope',
        { ...enumString(['batch', 'all', 'corrections']), default: 'batch' },
      ),
      queryParameter('candidateRunId', uuid()),
      queryParameter(
        'baselineMode',
        {
          ...enumString(['previous-compatible', 'explicit']),
          default: 'previous-compatible',
        },
      ),
      queryParameter('baselineRunId', uuid()),
      queryParameter(
        'hierarchy',
        { ...enumString(['macro', 'formula']), default: 'macro' },
      ),
      queryParameter(
        'metric',
        {
          ...enumString(['delta', 'score', 'coverage', 'state']),
          default: 'delta',
        },
      ),
      headerParameter(
        'If-None-Match',
        false,
        'Previously returned investigation snapshot token.',
      ),
    ],
    response: ref('PushQualityInvestigationResponse'),
  },
  {
    operationId: 'listPushQualityInvestigationAffectedRows',
    method: 'get',
    path: '/projects/{projectId}/push-evaluations/investigation'
      + '/selections/{selectionId}/rows',
    tag: 'Push Quality Investigation',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      stringPathParameter(
        'selectionId',
        'Opaque server-owned selection identifier.',
        { ...string(), pattern: '^[0-9a-f]{64}$' },
      ),
      queryParameter(
        'snapshotToken',
        { ...string(), pattern: '^[0-9a-f]{64}$' },
        true,
        'Snapshot token returned by getPushQualityInvestigation.',
      ),
      queryParameter('page', integer({ minimum: 0, default: 0 })),
      queryParameter(
        'size',
        integer({ minimum: 1, maximum: 100, default: 25 }),
      ),
      queryParameter(
        'sort',
        {
          ...enumString(['attention-first', 'row-number-asc']),
          default: 'attention-first',
        },
      ),
    ],
    response: ref('PushQualityInvestigationAffectedRowsResponse'),
  },
  {
    operationId: 'getPushProblemAssociations',
    method: 'get',
    path: '/projects/{projectId}/push-evaluations/problem-associations',
    tag: 'Push Quality Problem Associations',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      queryParameter('from', instant()),
      queryParameter('to', instant()),
      queryParameter(
        'windowDays',
        integer({ minimum: 1, maximum: 366, default: 90 }),
      ),
      queryParameter('segmentId', { ...string(), maxLength: 160 }),
      queryParameter('profileId', uuid()),
      queryParameter('source', { ...string(), maxLength: 500 }),
      queryParameter('runTypes', arrayOf(enumString([
        'INITIAL', 'FULL_RESCORE',
      ]))),
      queryParameter('rowVerdicts', arrayOf(enumString([
        'PASS', 'REVIEW', 'BLOCK',
      ]))),
      queryParameter(
        'problemMode',
        enumString(['LOW_SCORE_OR_FINDING']),
      ),
      queryParameter(
        'minimumSupportRows',
        integer({ minimum: 1, maximum: 100000, default: 10 }),
      ),
      queryParameter(
        'minimumSupportRuns',
        integer({ minimum: 1, maximum: 10000, default: 3 }),
      ),
      queryParameter('includeLowSupport', boolean({ default: true })),
    ],
    response: ref('PushProblemAssociationsResponse'),
  },
  {
    operationId: 'listPushProblemAssociationOccurrences',
    method: 'get',
    path: '/projects/{projectId}/push-evaluations/problem-associations'
      + '/pairs/{leftEvaluatorCode}/{rightEvaluatorCode}/occurrences',
    tag: 'Push Quality Problem Associations',
    parameters: [
      pathParameter('projectId', 'Authorized project identifier.'),
      stringPathParameter(
        'leftEvaluatorCode',
        'Canonical left evaluator code.',
        { ...string(), pattern: '^[A-Z][A-Z0-9_]{0,119}$' },
      ),
      stringPathParameter(
        'rightEvaluatorCode',
        'Canonical right evaluator code.',
        { ...string(), pattern: '^[A-Z][A-Z0-9_]{0,119}$' },
      ),
      queryParameter(
        'snapshotToken',
        { ...string(), pattern: '^[0-9a-f]{64}$' },
        true,
      ),
      queryParameter('page', integer({ minimum: 0, default: 0 })),
      queryParameter(
        'size',
        integer({ minimum: 1, maximum: 100, default: 25 }),
      ),
      queryParameter('sort', enumString(['LATEST_DESC'])),
    ],
    response: ref('PushProblemAssociationOccurrencesResponse'),
  },
  {
    operationId: 'listAllPushEvaluatorResultRows',
    method: 'get',
    path: '/push-evaluations/{runId}/evaluator-results/rows',
    tag: 'Push Quality Rows',
    parameters: [
      pathParameter('runId', 'Evaluation run identifier.'),
      queryParameter('query', { ...string(), maxLength: 200 }),
      queryParameter('evaluatorCode', { ...string(), maxLength: 120 }),
      queryParameter(
        'evaluatorCodes',
        arrayOf({ ...string(), maxLength: 120 }),
        false,
        'Evaluator codes to include. Repeat the query parameter for each code.',
      ),
      queryParameter(
        'excludedEvaluatorCodes',
        arrayOf({ ...string(), maxLength: 120 }),
        false,
        'Evaluator codes to exclude. Repeat the query parameter for each code.',
      ),
      queryParameter('status', enumString([
        'COMPLETED',
        'ABSTAINED',
        'SKIPPED',
        'UNAVAILABLE',
        'FAILED',
        'NOT_CALCULATED',
      ])),
      queryParameter('minimumScore', number({ minimum: 0, maximum: 100 })),
      queryParameter('maximumScore', number({ minimum: 0, maximum: 100 })),
      queryParameter('sort', {
        ...enumString([
          'ROW_NUMBER',
          'TITLE',
          'DESCRIPTION',
          'INSIGHT_TITLE',
          'INSIGHT_DESCRIPTION',
          'USER_ID',
          'EVALUATOR_NAME',
          'FAMILY_CODE',
          'STATUS',
          'SCORE',
          'EVALUATOR_GROUP_SCORE',
          'ROW_SCORE',
          'REASON',
          'EVALUATOR_CODE',
          'EVALUATOR_DESCRIPTION',
        ]),
        default: 'ROW_NUMBER',
      }),
      queryParameter('descending', boolean({ default: false })),
      rowPage,
      rowSize,
    ],
    response: ref('PushAllEvaluatorRowsPage'),
  },
  {
    operationId: 'listPushEvaluatorResultRows',
    method: 'get',
    path: '/push-evaluations/{runId}/evaluator-results/{evaluatorCode}/rows',
    tag: 'Push Quality Rows',
    parameters: [
      pathParameter('runId', 'Evaluation run identifier.'),
      {
        name: 'evaluatorCode',
        in: 'path',
        required: true,
        description: 'Exact evaluator code selected from the run profile.',
        schema: { ...string(), maxLength: 120 },
      },
      rowPage,
      rowSize,
    ],
    response: ref('PushEvaluatorRowsPage'),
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
    operationId: 'cancelPushRowEvaluation',
    method: 'post',
    path: '/push-evaluations/{runId}/rows/{rowId}/evaluations/{rowEvaluationId}/cancel',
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
      queryParameter(
        'format',
        enumString(['annotated_csv', 'evaluator_results_csv']),
      ),
      snapshotHeader,
      ...filterParameters,
    ],
    mediaType: 'text/csv',
    response: { type: 'string', format: 'binary' },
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
    },
    [
      'id', 'profileFamilyId', 'name', 'version', 'defaultProfile',
      'aiMode',
    ],
  ),
  PushProfilePresetCode: enumString([
    'RECOMMENDED', 'PROMO', 'SERVICE', 'WINBACK',
  ]),
  PushProfileDraftStatus: enumString(['DRAFT', 'PUBLISHED', 'ABANDONED']),
  PushProfileValidationState: enumString(['DIRTY', 'VALID', 'INVALID']),
  PushProfileFamilyStatus: enumString([
    'DRAFT', 'PUBLISHED', 'RETIRED', 'ABANDONED',
  ]),
  PushProfileIssueSeverity: enumString(['ERROR', 'WARNING']),
  PushSemanticTaskType: enumString([
    'CLAIM_EXTRACT', 'LANGUAGE_RELATION_EVALUATE',
    'TONE_SAFETY_CLASSIFY', 'FINDING_VERIFY',
    'CONFIGURABLE_EVALUATOR_EXECUTE',
  ]),
  PushProfileAvailabilityStatus: enumString(['PUBLISHED', 'RETIRED']),
  PushProfileContentAllowances: object({
    emojiAllowed: boolean(),
    discountsAllowed: boolean(),
    freeDeliveryAllowed: boolean(),
    limitedUrgencyAllowed: boolean(),
  }, [
    'emojiAllowed', 'discountsAllowed', 'freeDeliveryAllowed',
    'limitedUrgencyAllowed',
  ]),
  PushProfileEvaluatorBinding: object({
    evaluatorCode: {
      type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,119}$',
    },
    evaluatorVersionId: uuid(),
    referenceBindings: {
      type: 'object',
      description: 'Exact project dictionary version UUID by required reference type.',
      additionalProperties: uuid(),
    },
  }, ['evaluatorCode', 'evaluatorVersionId']),
  PushScoreGroup: object({
    groupId: { type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,79}$' },
    label: { type: 'string', minLength: 1, maxLength: 160 },
    weight: integer({ minimum: 1, maximum: 100 }),
    order: integer({ minimum: 0, maximum: 99 }),
  }, ['groupId', 'label', 'weight', 'order']),
  PushEvaluatorScoreWeight: object({
    evaluatorCode: {
      type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,119}$',
    },
    evaluatorVersionId: uuid(),
    groupId: { type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,79}$' },
    weight: integer({ minimum: 1, maximum: 100 }),
  }, [
    'evaluatorCode', 'evaluatorVersionId', 'groupId', 'weight',
  ]),
  PushScoreDisplayBand: object({
    bandCode: { type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,79}$' },
    label: { type: 'string', minLength: 1, maxLength: 160 },
    lowerInclusive: number({ minimum: 0, maximum: 1 }),
    upperExclusive: number({ minimum: 0, maximum: 1 }),
    colorToken: {
      type: 'string', pattern: '^[a-z][a-z0-9-]*$', maxLength: 80,
    },
  }, [
    'bandCode', 'label', 'lowerInclusive', 'upperExclusive', 'colorToken',
  ]),
  PushScoreRoundingPolicy: object({
    mode: enumString(['HALF_UP']),
    displayScale: integer({ minimum: 0, maximum: 3 }),
  }, ['mode', 'displayScale']),
  PushScoreFormulaDefinition: object({
    schemaVersion: enumString(['push-profile-score-formula-v2']),
    reducer: enumString(['WEIGHTED_MEAN']),
    groups: {
      type: 'array', minItems: 1, maxItems: 20, uniqueItems: true,
      items: ref('PushScoreGroup'),
    },
    evaluatorWeights: {
      type: 'array', minItems: 1, maxItems: 120, uniqueItems: true,
      items: ref('PushEvaluatorScoreWeight'),
    },
    missingResultPolicy: enumString([
      'EXCLUDE_WITH_COVERAGE', 'NO_SCORE_IF_INCOMPLETE',
    ]),
    minimumCoverage: number({ exclusiveMinimum: 0, maximum: 1 }),
    displayBands: {
      type: 'array', minItems: 1, maxItems: 10,
      items: ref('PushScoreDisplayBand'),
    },
    roundingPolicy: ref('PushScoreRoundingPolicy'),
  }, [
    'schemaVersion', 'reducer', 'groups', 'evaluatorWeights',
    'missingResultPolicy', 'minimumCoverage', 'displayBands',
    'roundingPolicy',
  ]),
  PushScoreFormulaSnapshot: object({
    snapshotVersion: enumString(['push-profile-score-formula-snapshot-v1']),
    engineVersion: enumString(['push-weighted-group-score-v1']),
    definition: ref('PushScoreFormulaDefinition'),
    formulaDigest: { type: 'string', pattern: '^[0-9a-f]{64}$' },
  }, [
    'snapshotVersion', 'engineVersion', 'definition', 'formulaDigest',
  ]),
  PreviewPushScoreFormulaRequest: object({
    formula: ref('PushScoreFormulaDefinition'),
    evaluatorScores: {
      type: 'object', minProperties: 1, maxProperties: 120,
      additionalProperties: number({ minimum: 0, maximum: 1 }),
    },
  }, ['formula', 'evaluatorScores']),
  PushScoreFormulaPreviewGroup: object({
    groupId: { type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,79}$' },
    label: { type: 'string', minLength: 1, maxLength: 160 },
    configuredWeight: integer({ minimum: 1, maximum: 100 }),
    score: number({ minimum: 0, maximum: 1 }),
    displayScore: number({ minimum: 0, maximum: 100 }),
    weightedContribution: number({ minimum: 0, maximum: 1 }),
  }, [
    'groupId', 'label', 'configuredWeight', 'score', 'displayScore',
    'weightedContribution',
  ]),
  PushScoreFormulaPreviewEvaluator: object({
    evaluatorCode: {
      type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,119}$',
    },
    evaluatorVersionId: uuid(),
    groupId: { type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,79}$' },
    rawScore: number({ minimum: 0, maximum: 1 }),
    effectiveWeight: number({ minimum: 0, maximum: 1 }),
    weightedContribution: number({ minimum: 0, maximum: 1 }),
  }, [
    'evaluatorCode', 'evaluatorVersionId', 'groupId', 'rawScore',
    'effectiveWeight', 'weightedContribution',
  ]),
  PushScoreFormulaPreview: object({
    contractVersion: enumString(['push-score-formula-preview-v1']),
    engineVersion: enumString(['push-weighted-group-score-v1']),
    formulaDigest: { type: 'string', pattern: '^[0-9a-f]{64}$' },
    score: number({ minimum: 0, maximum: 1 }),
    displayScore: number({ minimum: 0, maximum: 100 }),
    bandCode: { type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,79}$' },
    groups: {
      type: 'array', minItems: 1, maxItems: 20,
      items: ref('PushScoreFormulaPreviewGroup'),
    },
    evaluators: {
      type: 'array', minItems: 1, maxItems: 120,
      items: ref('PushScoreFormulaPreviewEvaluator'),
    },
  }, [
    'contractVersion', 'engineVersion', 'formulaDigest', 'score',
    'displayScore', 'bandCode', 'groups', 'evaluators',
  ]),
  PushProfileForm: object({
    schemaVersion: enumString(['push-evaluation-profile-v1']),
    name: { type: 'string', maxLength: 160 },
    description: nullable({ type: 'string', maxLength: 1000 }),
    preset: ref('PushProfilePresetCode'),
    allowances: ref('PushProfileContentAllowances'),
    evaluatorBindings: {
      type: 'array', uniqueItems: true,
      items: ref('PushProfileEvaluatorBinding'),
    },
    scoreFormula: ref('PushScoreFormulaDefinition'),
  }, [
    'schemaVersion', 'name', 'description', 'preset',
    'allowances', 'evaluatorBindings',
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
    'id', 'projectId', 'profileFamilyId', 'status',
    'revision', 'form', 'validationState', 'validationIssues',
    'configFingerprint', 'createdBy', 'createdAt', 'updatedBy', 'updatedAt',
  ]),
  PushProfileFamilySummary: object({
    profileFamilyId: uuid(),
    name: { type: 'string', maxLength: 160 },
    description: nullable({ type: 'string', maxLength: 1000 }),
    status: ref('PushProfileFamilyStatus'),
    draftId: nullable(uuid()),
    draftRevision: nullable(long({ minimum: 1 })),
    latestProfileId: nullable(uuid()),
    latestVersion: nullable(integer({ minimum: 1 })),
    defaultProfile: boolean(),
    createdAt: instant(),
    updatedAt: instant(),
    updatedBy: { type: 'string', maxLength: 255 },
  }, [
    'profileFamilyId', 'name', 'description', 'status', 'draftId',
    'draftRevision', 'latestProfileId', 'latestVersion', 'defaultProfile',
    'createdAt', 'updatedAt', 'updatedBy',
  ]),
  PushProfileCatalog: object({
    contractVersion: enumString(['push-quality-profile-api-v1']),
    catalogVersion: enumString(['push-profile-catalog-ru-v1']),
    formSchemaVersion: enumString(['push-profile-builder-form-v1']),
    profileSchemaVersion: enumString(['push-evaluation-profile-v1']),
    readOnly: boolean({ enum: [true] }),
    arbitraryJsonAccepted: boolean({ enum: [false] }),
  }, [
    'contractVersion', 'catalogVersion', 'formSchemaVersion',
    'profileSchemaVersion', 'readOnly', 'arbitraryJsonAccepted',
  ]),
  PushProfileOperationCode: enumString([
    'READ_CATALOG', 'EDIT_PROFILE', 'PUBLISH_PROFILE',
    'EDIT_PROJECT_DICTIONARIES',
  ]),
  PushProfileOperationCapability: object({
    code: ref('PushProfileOperationCode'),
    implemented: boolean(),
    permissionRegistered: boolean(),
    authorized: boolean(),
    allowed: boolean(),
    requiredPermission: string(),
    reasonCode: string(),
  }, [
    'code', 'implemented', 'permissionRegistered', 'authorized', 'allowed',
    'requiredPermission', 'reasonCode',
  ]),
  PushProfileCapabilities: object({
    projectId: uuid(),
    contractVersion: enumString(['push-quality-profile-api-v1']),
    profileSchemaVersion: enumString(['push-evaluation-profile-v1']),
    readOnly: boolean({ enum: [false] }),
    operations: {
      type: 'array', minItems: 4, maxItems: 4,
      items: ref('PushProfileOperationCapability'),
    },
  }, [
    'projectId', 'contractVersion', 'profileSchemaVersion', 'readOnly',
    'operations',
  ]),
  CreatePushProfileDraftRequest: object({
    presetCode: ref('PushProfilePresetCode'),
  }, ['presetCode']),
  UpdatePushProfileDraftRequest: object({
    form: ref('PushProfileForm'),
  }, ['form']),
  PushProfileReferenceVersions: object({
    editorialLexiconVersion: string(),
    painWordListVersion: string(),
    brandDictionaryVersion: string(),
    emojiPolicyVersion: string(),
    holidayPolicyVersion: string(),
    countryPolicyVersion: string(),
    legalReferenceVersion: string(),
    productCatalogSnapshotId: string(),
  }, [
    'editorialLexiconVersion', 'painWordListVersion',
    'brandDictionaryVersion', 'emojiPolicyVersion',
    'holidayPolicyVersion', 'countryPolicyVersion',
    'legalReferenceVersion', 'productCatalogSnapshotId',
  ]),
  PushProfilePolicyBinding: object({
    policyId: { type: 'string', maxLength: 160 },
    policyVersion: { type: 'string', maxLength: 160 },
    policyStatus: { type: 'string', maxLength: 80 },
    sourceDigest: { type: 'string', pattern: '^[0-9a-f]{64}$' },
    sourceCoverageDigest: { type: 'string', pattern: '^[0-9a-f]{64}$' },
    policyDigest: { type: 'string', pattern: '^[0-9a-f]{64}$' },
    ruleCatalogDigest: { type: 'string', pattern: '^[0-9a-f]{64}$' },
    referenceVersions: ref('PushProfileReferenceVersions'),
  }, [
    'policyId', 'policyVersion', 'policyStatus', 'sourceDigest',
    'sourceCoverageDigest', 'policyDigest', 'ruleCatalogDigest',
    'referenceVersions',
  ]),
  PushProfileScoreBinding: object({
    definitionVersion: { type: 'string', maxLength: 160 },
    definitionDigest: { type: 'string', pattern: '^[0-9a-f]{64}$' },
    reducerVersion: { type: 'string', maxLength: 160 },
    formulaCode: { type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,99}$' },
    scorePolicyVersion: { type: 'string', maxLength: 160 },
    scorePolicyDigest: { type: 'string', pattern: '^[0-9a-f]{64}$' },
    weights: {
      type: 'object', minProperties: 1, maxProperties: 128,
      additionalProperties: integer({ minimum: 1, maximum: 100 }),
    },
    rowThreshold: integer({ minimum: 0, maximum: 100 }),
    batchThreshold: integer({ minimum: 0, maximum: 100 }),
    reaction: enumString(['SHOW']),
    scoreFormula: ref('PushScoreFormulaSnapshot'),
  }, [
    'definitionVersion', 'definitionDigest', 'reducerVersion',
    'formulaCode', 'scorePolicyVersion', 'scorePolicyDigest', 'weights',
    'rowThreshold', 'batchThreshold', 'reaction',
  ]),
  PushProfileVersion: object({
    profileFamilyId: uuid(),
    profileId: uuid(),
    version: integer({ minimum: 1 }),
    name: { type: 'string', maxLength: 160 },
    description: nullable({ type: 'string', maxLength: 1000 }),
    availabilityStatus: ref('PushProfileAvailabilityStatus'),
    defaultProfile: boolean(),
    configFingerprint: { type: 'string', pattern: '^[0-9a-f]{64}$' },
    policy: ref('PushProfilePolicyBinding'),
    score: ref('PushProfileScoreBinding'),
    publishedBy: { type: 'string', maxLength: 255 },
    publishedAt: instant(),
    retiredBy: nullable({ type: 'string', maxLength: 255 }),
    retiredAt: nullable(instant()),
    retirementReasonCode: nullable({
      type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,99}$',
    }),
  }, [
    'profileFamilyId', 'profileId', 'version', 'name', 'description',
    'availabilityStatus', 'defaultProfile', 'configFingerprint',
    'policy', 'score',
    'publishedBy', 'publishedAt', 'retiredBy', 'retiredAt',
    'retirementReasonCode',
  ]),
  PushProfileVersionDetail: object({
    version: ref('PushProfileVersion'),
    form: ref('PushProfileForm'),
    formFingerprint: { type: 'string', pattern: '^[0-9a-f]{64}$' },
  }, [
    'version', 'form', 'formFingerprint',
  ]),
  PushExactSuccessorEvaluatorHeadExpectation: object({
    evaluatorCode: {
      type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,99}$',
    },
    evaluatorVersionId: uuid(),
    policyVersion: { type: 'string', minLength: 1, maxLength: 160 },
  }, [
    'evaluatorCode', 'evaluatorVersionId', 'policyVersion',
  ]),
  PublishExactSuccessorAndMakeDefaultRequest: object({
    expectedSourceProfileId: uuid(),
    expectedSourceVersion: integer({ minimum: 1 }),
    expectedSourceSnapshotDigest: {
      type: 'string', pattern: '^[0-9a-f]{64}$',
    },
    expectedSourceDefault: boolean(),
    expectedTargetVersion: integer({ minimum: 1 }),
    expectedActiveEvaluatorCount: integer({ minimum: 1 }),
    expectedActiveEvaluatorCatalogDigest: {
      type: 'string', pattern: '^[0-9a-f]{64}$',
    },
    expectedActiveEvaluatorHeads: {
      type: 'array',
      minItems: 1,
      maxItems: 500,
      items: ref('PushExactSuccessorEvaluatorHeadExpectation'),
    },
  }, [
    'expectedSourceProfileId',
    'expectedSourceVersion',
    'expectedSourceSnapshotDigest',
    'expectedSourceDefault',
    'expectedTargetVersion',
    'expectedActiveEvaluatorCount',
    'expectedActiveEvaluatorCatalogDigest',
    'expectedActiveEvaluatorHeads',
  ]),
  RetirePushProfileRequest: object({
    reasonCode: string(),
  }, ['reasonCode']),
  PushEvaluationHistoryItem: object({
    runId: uuid(),
    sourceSha256: string(),
    sourceFilename: nullable(string()),
    sourceState: string(),
    status: ref('PushRunStatus'),
    progress: number(),
    totalRows: integer(),
    processedRows: integer(),
    completedChecks: long(),
    totalChecks: long(),
    inputTokens: long(),
    outputTokens: long(),
    totalTokens: long(),
    llmCallCount: long(),
    llmAverageLatencyMillis: long(),
    llmTimingCallCount: long(),
    llmAverageInputProcessingMillis: nullable(long()),
    llmAverageOutputProcessingMillis: nullable(long()),
    llmAverageInputTokensPerSecond: nullable(number()),
    llmAverageOutputTokensPerSecond: nullable(number()),
    llmLifecycleTimingCallCount: long(),
    llmAverageProviderTotalMillis: nullable(long()),
    llmAverageProviderLoadMillis: nullable(long()),
    llmMaximumProviderLoadMillis: nullable(long()),
    llmAverageEffectiveInputMillis: nullable(long()),
    llmAverageWarmInputMillis: nullable(long()),
    llmEffectiveInputTokensPerSecond: nullable(number()),
    llmWarmInputTokensPerSecond: nullable(number()),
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
    'totalRows', 'processedRows', 'completedChecks', 'totalChecks',
    'inputTokens', 'outputTokens',
    'totalTokens', 'llmCallCount', 'llmAverageLatencyMillis',
    'llmTimingCallCount', 'llmAverageInputProcessingMillis',
    'llmAverageOutputProcessingMillis',
    'llmAverageInputTokensPerSecond',
    'llmAverageOutputTokensPerSecond',
    'llmLifecycleTimingCallCount',
    'llmAverageProviderTotalMillis',
    'llmAverageProviderLoadMillis',
    'llmMaximumProviderLoadMillis',
    'llmAverageEffectiveInputMillis',
    'llmAverageWarmInputMillis',
    'llmEffectiveInputTokensPerSecond',
    'llmWarmInputTokensPerSecond',
    'durationMillis', 'totalScore', 'verdict', 'runType',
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
    insightTitle: nullable(string()),
    insightDescription: nullable(string()),
  }, ['title', 'description', 'insightTitle', 'insightDescription']),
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
    contentVisibility: enumString(['FULL', 'EXPIRED']),
    id: nullable(string()),
    content: nullable(ref('PushSourceRowContent')),
    rowVersion: long(),
    reviewVersion: long(),
    initialRowEvaluationId: nullable(uuid()),
    latestRowEvaluationId: nullable(uuid()),
    latestRevisionNumber: nullable(integer()),
    latestRevisionStatus: nullable(string()),
    inputTokens: long({ minimum: 0 }),
    outputTokens: long({ minimum: 0 }),
    processingDurationMillis: long({ minimum: 0 }),
    completedChecks: integer({ minimum: 0 }),
    totalChecks: integer({ minimum: 0 }),
    updatedAt: instant(),
    detailUrl: string(),
  }, [
    'rowId', 'rowNumber', 'systemVerdict', 'effectiveVerdict',
    'qualityScore', 'maxSeverity', 'requiresHumanReview', 'clusterId',
    'clusterSize', 'semanticNearDuplicate', 'semanticState', 'reviewState',
    'sourceState', 'contentVisibility', 'id', 'content',
    'rowVersion', 'reviewVersion',
    'initialRowEvaluationId', 'latestRowEvaluationId',
    'latestRevisionNumber', 'latestRevisionStatus',
    'inputTokens', 'outputTokens', 'processingDurationMillis',
    'completedChecks', 'totalChecks', 'updatedAt', 'detailUrl',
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
  PushEvaluatorResultSummaryItem: object({
    evaluatorCode: string(),
    evaluatorName: string(),
    evaluatorDescription: nullable(string()),
    familyCode: string(),
    scoreGroupId: string(),
    executionMechanism: {
      ...enumString(['LLM', 'DETERMINISTIC']),
      description: 'Run-pinned evaluator execution mechanism. Missing values '
        + 'from legacy responses must be interpreted as LLM.',
    },
    expectedRows: integer({ minimum: 0 }),
    observedRows: integer({ minimum: 0 }),
    scoredRows: integer({ minimum: 0 }),
    notApplicableRows: integer({ minimum: 0 }),
    failedRows: integer({ minimum: 0 }),
    missingRows: integer({ minimum: 0 }),
    coveragePercent: number({ minimum: 0, maximum: 100 }),
    averageScore: nullable(number({ minimum: 0, maximum: 100 })),
    inputTokens: long({ minimum: 0 }),
    outputTokens: long({ minimum: 0 }),
    processingDurationMillis: long({ minimum: 0 }),
    usageAvailable: boolean({
      description: 'True only when every evaluator-attributed attempt has '
        + 'membership and confirmed token usage. Consumers must hide usage '
        + 'values when false.',
    }),
    status: enumString(['COMPLETED', 'PARTIAL', 'NOT_CALCULATED']),
  }, [
    'evaluatorCode', 'evaluatorName', 'evaluatorDescription',
    'familyCode', 'scoreGroupId', 'expectedRows', 'observedRows',
    'scoredRows', 'notApplicableRows', 'failedRows', 'missingRows',
    'coveragePercent', 'averageScore', 'inputTokens', 'outputTokens',
    'processingDurationMillis', 'usageAvailable', 'status',
  ]),
  PushEvaluatorResultsSummary: object({
    runId: uuid(),
    totalRows: integer({ minimum: 0 }),
    totalEvaluators: integer({ minimum: 0 }),
    items: arrayOf(ref('PushEvaluatorResultSummaryItem')),
  }, ['runId', 'totalRows', 'totalEvaluators', 'items']),
  PushEvaluatorRow: object({
    rowId: uuid(),
    rowEvaluationId: nullable(uuid()),
    rowNumber: integer({ minimum: 1 }),
    id: nullable(string()),
    content: nullable(ref('PushSourceRowContent')),
    status: enumString([
      'COMPLETED',
      'ABSTAINED',
      'SKIPPED',
      'UNAVAILABLE',
      'FAILED',
      'NOT_CALCULATED',
    ]),
    score: nullable(number({ minimum: 0, maximum: 100 })),
    reason: nullable({ ...string(), maxLength: 4000 }),
    inputTokens: long({ minimum: 0 }),
    outputTokens: long({ minimum: 0 }),
    processingDurationMillis: long({ minimum: 0 }),
    usageAvailable: boolean(),
    detailUrl: string(),
  }, [
    'rowId', 'rowEvaluationId', 'rowNumber', 'id', 'content',
    'status', 'score', 'reason', 'inputTokens', 'outputTokens',
    'processingDurationMillis', 'usageAvailable', 'detailUrl',
  ]),
  PushEvaluatorRowsPage: object({
    runId: uuid(),
    page: integer({ minimum: 0 }),
    size: integer({ minimum: 1 }),
    totalItems: long({ minimum: 0 }),
    totalPages: long({ minimum: 0 }),
    items: arrayOf(ref('PushEvaluatorRow')),
  }, [
    'runId', 'page', 'size', 'totalItems', 'totalPages', 'items',
  ]),
  PushEvaluatorTriageMatrixColumn: object({
    evaluatorOrdinal: integer({ minimum: 1 }),
    evaluatorCode: string(),
    evaluatorName: string(),
    evaluatorDescription: nullable(string()),
    familyCode: string(),
    scoreGroupId: string(),
    expectedRows: integer({ minimum: 0 }),
    observedRows: integer({ minimum: 0 }),
    scoredRows: integer({ minimum: 0 }),
    notApplicableRows: integer({ minimum: 0 }),
    failedRows: integer({ minimum: 0 }),
    missingRows: integer({ minimum: 0 }),
    coveragePercent: number({ minimum: 0, maximum: 100 }),
    averageScore: nullable(number({ minimum: 0, maximum: 100 })),
    status: enumString(['COMPLETED', 'PARTIAL', 'NOT_CALCULATED']),
  }, [
    'evaluatorOrdinal', 'evaluatorCode', 'evaluatorName',
    'evaluatorDescription', 'familyCode', 'scoreGroupId',
    'expectedRows', 'observedRows', 'scoredRows',
    'notApplicableRows', 'failedRows', 'missingRows',
    'coveragePercent', 'averageScore', 'status',
  ]),
  PushEvaluatorTriageMatrixCell: object({
    evaluatorOrdinal: integer({ minimum: 1 }),
    evaluatorCode: string(),
    resultPresence: enumString(['PRESENT', 'ABSENT']),
    status: enumString([
      'COMPLETED',
      'ABSTAINED',
      'SKIPPED',
      'UNAVAILABLE',
      'FAILED',
      'NOT_CALCULATED',
    ]),
    score: nullable(number({ minimum: 0, maximum: 100 })),
    hasEvidence: boolean(),
  }, [
    'evaluatorOrdinal', 'evaluatorCode', 'resultPresence',
    'status', 'score', 'hasEvidence',
  ]),
  PushEvaluatorTriageMatrixRow: object({
    row: ref('PushEvaluationRow'),
    attentionCount: long({ minimum: 0 }),
    worstNumericScore: nullable(number({ minimum: 0, maximum: 100 })),
    cells: arrayOf(ref('PushEvaluatorTriageMatrixCell')),
  }, [
    'row', 'attentionCount', 'worstNumericScore', 'cells',
  ]),
  PushEvaluatorTriageMatrixPage: object({
    runId: uuid(),
    page: integer({ minimum: 0 }),
    size: integer({ minimum: 1, maximum: 50 }),
    totalItems: long({ minimum: 0 }),
    totalPages: long({ minimum: 0 }),
    statusCountScope: enumString(['PAGE_VISIBLE_EVALUATORS']),
    attentionPolicyVersion: enumString(['push-triage-attention-v1']),
    attentionScoreBelow: number({ minimum: 0, maximum: 100 }),
    statusCounts: arrayOf(ref('PushEvaluatorRowStatusCount')),
    columns: arrayOf(ref('PushEvaluatorTriageMatrixColumn')),
    items: arrayOf(ref('PushEvaluatorTriageMatrixRow')),
  }, [
    'runId', 'page', 'size', 'totalItems', 'totalPages',
    'statusCountScope', 'attentionPolicyVersion', 'attentionScoreBelow',
    'statusCounts', 'columns', 'items',
  ]),
  PushProblemAssociationSnapshot: object({
    token: { ...string(), pattern: '^[0-9a-f]{64}$' },
    generatedAt: instant(),
    dataWatermark: instant(),
    expiresAt: instant(),
  }, ['token', 'generatedAt', 'dataWatermark', 'expiresAt']),
  PushProblemAssociationSelection: object({
    from: instant(),
    to: instant(),
    segmentId: nullable(string()),
    profileId: nullable(uuid()),
    source: nullable(string()),
    runTypes: arrayOf(enumString(['INITIAL', 'FULL_RESCORE'])),
    rowVerdicts: arrayOf(enumString(['PASS', 'REVIEW', 'BLOCK'])),
    minimumSupportRows: integer({ minimum: 1 }),
    minimumSupportRuns: integer({ minimum: 1 }),
    includeLowSupport: boolean(),
  }, [
    'from', 'to', 'segmentId', 'profileId', 'source', 'runTypes',
    'rowVerdicts', 'minimumSupportRows', 'minimumSupportRuns',
    'includeLowSupport',
  ]),
  PushProblemAssociationPopulation: object({
    foundRuns: integer({ minimum: 0 }),
    includedRuns: integer({ minimum: 0 }),
    excludedRuns: integer({ minimum: 0 }),
    rowObservations: long({ minimum: 0 }),
    observedResults: long({ minimum: 0 }),
    eligibleResults: long({ minimum: 0 }),
    expectedResults: long({ minimum: 0 }),
    evaluatorCount: integer({ minimum: 0 }),
  }, [
    'foundRuns', 'includedRuns', 'excludedRuns', 'rowObservations',
    'observedResults', 'eligibleResults', 'expectedResults',
    'evaluatorCount',
  ]),
  PushProblemAssociationComparability: object({
    status: enumString(['COMPARABLE', 'UNKNOWN', 'NO_DATA']),
    segmentId: nullable(string()),
    configurationFingerprint: nullable(string()),
    excludedRunReasonCounts: object({}, [], {
      additionalProperties: long({ minimum: 0 }),
    }),
  }, [
    'status', 'segmentId', 'configurationFingerprint',
    'excludedRunReasonCounts',
  ]),
  PushProblemAssociationPolicy: object({
    version: enumString(['push-evaluator-problem-signal-v1']),
    mode: enumString(['LOW_SCORE_OR_FINDING']),
    scoreBelow: number({ minimum: 0, maximum: 100 }),
    thresholdSource: enumString(['ANALYTICS_POLICY']),
    rowVerdictUsage: enumString(['FILTER_ONLY']),
    unscoredTreatment: enumString(['EXCLUDED']),
  }, [
    'version', 'mode', 'scoreBelow', 'thresholdSource',
    'rowVerdictUsage', 'unscoredTreatment',
  ]),
  PushProblemAssociationMetricScale: object({
    type: enumString(['FIXED', 'POPULATION_STEPS', 'FIXED_AROUND_ONE']),
    boundaries: arrayOf(number()),
  }, ['type', 'boundaries']),
  PushProblemAssociationScales: object({
    jaccard: ref('PushProblemAssociationMetricScale'),
    count: ref('PushProblemAssociationMetricScale'),
    lift: ref('PushProblemAssociationMetricScale'),
  }, ['jaccard', 'count', 'lift']),
  PushProblemAssociationSupportRange: object({
    minimum: integer({ minimum: 1 }),
    maximum: integer({ minimum: 1 }),
    defaultValue: integer({ minimum: 1 }),
  }, ['minimum', 'maximum', 'defaultValue']),
  PushQualityCalendarMetricBand: object({
    id: enumString(['risk', 'watch', 'good', 'excellent']),
    fromInclusive: nullable(number()),
    toExclusive: nullable(number()),
    label: string(),
  }, ['id', 'fromInclusive', 'toExclusive', 'label']),
  PushQualityCalendarMetricDefinition: object({
    id: enumString([
      'overall-score',
      'review-block-rate',
      'near-duplicate-rate',
      'execution-completeness',
    ]),
    label: string(),
    unit: enumString(['SCORE', 'PERCENT']),
    direction: enumString(['HIGHER_IS_BETTER', 'LOWER_IS_BETTER']),
    precision: integer({ minimum: 0, maximum: 4 }),
    denominatorLabel: string(),
    bands: arrayOf(ref('PushQualityCalendarMetricBand')),
    regressionThreshold: number(),
  }, [
    'id', 'label', 'unit', 'direction', 'precision',
    'denominatorLabel', 'bands', 'regressionThreshold',
  ]),
  PushQualityCalendarMetricValue: object({
    status: enumString(['AVAILABLE', 'PARTIAL', 'N/A', 'EMPTY']),
    value: nullable(number()),
    numerator: nullable(long({ minimum: 0 })),
    denominator: nullable(long({ minimum: 0 })),
    band: enumString(['risk', 'watch', 'good', 'excellent', 'missing']),
    reasonCode: nullable(string()),
  }, [
    'status', 'value', 'numerator', 'denominator', 'band', 'reasonCode',
  ]),
  PushQualityCalendarSignal: object({
    code: string(),
    severity: enumString(['informative', 'warning', 'danger']),
    label: string(),
    count: integer({ minimum: 1 }),
  }, ['code', 'severity', 'label', 'count']),
  PushQualityCalendarRun: object({
    runId: uuid(),
    sourceFilename: nullable(string()),
    status: ref('PushRunStatus'),
    runType: enumString(['INITIAL', 'FULL_RESCORE', 'ROW_CORRECTION']),
    occurredAt: instant(),
    totalRows: integer({ minimum: 0 }),
    processedRows: integer({ minimum: 0 }),
    completedChecks: long({ minimum: 0 }),
    totalChecks: long({ minimum: 0 }),
    totalScore: nullable(number({ minimum: 0, maximum: 100 })),
    verdict: nullable(enumString(['PASS', 'WARN', 'REVIEW', 'BLOCK'])),
    segment: nullable(string()),
    metric: ref('PushQualityCalendarMetricValue'),
    delta: nullable(number()),
    comparisonStatus: enumString([
      'COMPARABLE', 'NO_BASELINE', 'INCOMPATIBLE', 'NOT_AVAILABLE',
    ]),
    comparisonReasons: arrayOf(string()),
    resultUrl: string(),
  }, [
    'runId', 'sourceFilename', 'status', 'runType', 'occurredAt',
    'totalRows', 'processedRows', 'completedChecks', 'totalChecks',
    'totalScore', 'verdict', 'segment', 'metric', 'delta',
    'comparisonStatus', 'comparisonReasons', 'resultUrl',
  ]),
  PushQualityCalendarDay: object({
    date: string('date'),
    cadenceState: enumString(['OBSERVED', 'NO_RUN']),
    runCount: integer({ minimum: 0 }),
    completedRunCount: integer({ minimum: 0 }),
    activeRunCount: integer({ minimum: 0 }),
    failedRunCount: integer({ minimum: 0 }),
    segmentCount: integer({ minimum: 0 }),
    primaryRunId: nullable(uuid()),
    metric: ref('PushQualityCalendarMetricValue'),
    signals: arrayOf(ref('PushQualityCalendarSignal')),
    runs: arrayOf(ref('PushQualityCalendarRun')),
  }, [
    'date', 'cadenceState', 'runCount', 'completedRunCount',
    'activeRunCount', 'failedRunCount', 'segmentCount', 'primaryRunId',
    'metric', 'signals', 'runs',
  ]),
  PushQualityCalendarWeekdaySummary: object({
    dayOfWeek: enumString([
      'MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY',
      'FRIDAY', 'SATURDAY', 'SUNDAY',
    ]),
    daysWithRuns: integer({ minimum: 0 }),
    runs: integer({ minimum: 0 }),
    averageValue: nullable(number()),
    reviewDays: integer({ minimum: 0 }),
    blockDays: integer({ minimum: 0 }),
    coverageWarningDays: integer({ minimum: 0 }),
  }, [
    'dayOfWeek', 'daysWithRuns', 'runs', 'averageValue',
    'reviewDays', 'blockDays', 'coverageWarningDays',
  ]),
  PushQualityCalendarAnomaly: object({
    date: string('date'),
    code: string(),
    severity: enumString(['warning', 'danger']),
    label: string(),
    runId: uuid(),
    segment: nullable(string()),
    delta: nullable(number()),
    additionalReasons: integer({ minimum: 0 }),
  }, [
    'date', 'code', 'severity', 'label', 'runId', 'segment', 'delta',
    'additionalReasons',
  ]),
  PushQualityCalendarWindow: object({
    from: string('date'),
    to: string('date'),
    timeZone: string(),
    weekStartsOn: enumString(['MONDAY']),
  }, ['from', 'to', 'timeZone', 'weekStartsOn']),
  PushQualityCalendarAppliedFilters: object({
    runScope: enumString(['batch', 'all', 'corrections']),
    metric: enumString([
      'overall-score',
      'review-block-rate',
      'near-duplicate-rate',
      'execution-completeness',
    ]),
  }, ['runScope', 'metric']),
  PushQualityCalendarCounts: object({
    runs: integer({ minimum: 0 }),
    daysWithRuns: integer({ minimum: 0 }),
    anomalyDays: integer({ minimum: 0 }),
    activeRuns: integer({ minimum: 0 }),
  }, ['runs', 'daysWithRuns', 'anomalyDays', 'activeRuns']),
  PushQualityCalendarCapabilities: object({
    expectedCadence: boolean(),
    profileFilter: boolean(),
    formulaGroups: boolean(),
    uiMacroGroups: boolean(),
    metrics: arrayOf(string()),
  }, [
    'expectedCadence', 'profileFilter', 'formulaGroups',
    'uiMacroGroups', 'metrics',
  ]),
  PushQualityCalendarResponse: object({
    schemaVersion: enumString(['push-quality-calendar-v1']),
    anomalyPolicyVersion: enumString(['push-quality-calendar-anomaly-v1']),
    snapshotToken: string(),
    projectId: uuid(),
    generatedAt: instant(),
    dataWatermark: instant(),
    window: ref('PushQualityCalendarWindow'),
    appliedFilters: ref('PushQualityCalendarAppliedFilters'),
    metricDefinition: ref('PushQualityCalendarMetricDefinition'),
    days: arrayOf(ref('PushQualityCalendarDay')),
    weekdaySummary: arrayOf(ref('PushQualityCalendarWeekdaySummary')),
    anomalies: arrayOf(ref('PushQualityCalendarAnomaly')),
    counts: ref('PushQualityCalendarCounts'),
    capabilities: ref('PushQualityCalendarCapabilities'),
    completeness: enumString(['COMPLETE', 'PARTIAL']),
    completenessReasons: arrayOf(string()),
  }, [
    'schemaVersion', 'anomalyPolicyVersion', 'snapshotToken', 'projectId',
    'generatedAt', 'dataWatermark', 'window', 'appliedFilters',
    'metricDefinition', 'days', 'weekdaySummary', 'anomalies', 'counts',
    'capabilities', 'completeness', 'completenessReasons',
  ]),
  PushQualityInvestigationSnapshot: object({
    token: { ...string(), pattern: '^[0-9a-f]{64}$' },
    generatedAt: instant(),
    dataWatermark: instant(),
    expiresAt: instant(),
    isCurrent: boolean(),
  }, [
    'token', 'generatedAt', 'dataWatermark', 'expiresAt', 'isCurrent',
  ]),
  PushQualityInvestigationCapabilities: object({
    export: boolean(),
    sourcePreview: boolean(),
    explicitBaseline: boolean(),
    profileFilter: boolean(),
    modelFilter: boolean(),
    formulaGroups: boolean(),
    uiMacroGroups: boolean(),
  }, [
    'export', 'sourcePreview', 'explicitBaseline', 'profileFilter',
    'modelFilter', 'formulaGroups', 'uiMacroGroups',
  ]),
  PushQualityInvestigationSelection: object({
    windowDays: integer({ enum: [7, 30, 90] }),
    from: instant(),
    to: instant(),
    runScope: enumString(['batch', 'all', 'corrections']),
    baselineMode: enumString(['previous-compatible', 'explicit']),
    hierarchy: enumString(['macro', 'formula']),
    metric: enumString(['delta', 'score', 'coverage', 'state']),
    candidateRunId: nullable(uuid()),
    baselineRunId: nullable(uuid()),
    populationCompatibilityStatus: enumString([
      'COMPATIBLE', 'DIFFERENT', 'NO_BASELINE',
    ]),
    populationCompatibilityReason: nullable(string()),
  }, [
    'windowDays', 'from', 'to', 'runScope', 'baselineMode',
    'hierarchy', 'metric', 'candidateRunId', 'baselineRunId',
    'populationCompatibilityStatus', 'populationCompatibilityReason',
  ]),
  PushQualityInvestigationSummaryFact: object({
    code: string(),
    severity: enumString(['danger', 'warning', 'informative', 'neutral']),
    runId: nullable(uuid()),
    baselineRunId: nullable(uuid()),
    nodeId: nullable(string()),
    parameters: object({}, [], { additionalProperties: string() }),
  }, [
    'code', 'severity', 'runId', 'baselineRunId', 'nodeId', 'parameters',
  ]),
  PushQualityInvestigationMetricValue: object({
    status: enumString([
      'AVAILABLE', 'PARTIAL', 'N_A', 'NOT_CALCULATED', 'FAILED',
    ]),
    value: nullable(number({ minimum: 0, maximum: 100 })),
  }, ['status', 'value']),
  PushQualityInvestigationCounterMetric: object({
    status: enumString([
      'AVAILABLE', 'PARTIAL', 'N_A', 'NOT_CALCULATED', 'FAILED',
    ]),
    numerator: long({ minimum: 0 }),
    denominator: long({ minimum: 0 }),
    percent: nullable(number({ minimum: 0, maximum: 100 })),
    denominatorCode: string(),
  }, [
    'status', 'numerator', 'denominator', 'percent', 'denominatorCode',
  ]),
  PushQualityInvestigationRun: object({
    runId: uuid(),
    shortLabel: string(),
    occurredAt: instant(),
    completedAt: nullable(instant()),
    sourceFilename: nullable(string()),
    sourceState: enumString(['AVAILABLE', 'EXPIRED', 'DELETED']),
    runType: enumString(['INITIAL', 'FULL_RESCORE', 'ROW_CORRECTION']),
    status: ref('PushRunStatus'),
    systemBatchVerdict: nullable(enumString([
      'PASS', 'WARN', 'REVIEW', 'BLOCK',
    ])),
    effectiveBatchVerdict: nullable(enumString([
      'PASS', 'WARN', 'REVIEW', 'BLOCK',
    ])),
    score: ref('PushQualityInvestigationMetricValue'),
    formulaCoverage: ref('PushQualityInvestigationCounterMetric'),
    executionCompleteness: ref('PushQualityInvestigationCounterMetric'),
    configFingerprint: nullable({
      ...string(),
      pattern: '^[0-9a-f]{64}$',
    }),
    populationFingerprint: nullable({
      ...string(),
      pattern: '^[0-9a-f]{64}$',
    }),
    segmentId: string(),
    profileId: nullable(uuid()),
    profileVersion: nullable(integer({ minimum: 1 })),
    baselineRunId: nullable(uuid()),
    populationCompatibilityStatus: enumString([
      'COMPATIBLE', 'DIFFERENT', 'NO_BASELINE',
    ]),
    populationCompatibilityReason: nullable(string()),
    resultUrl: string(),
  }, [
    'runId', 'shortLabel', 'occurredAt', 'completedAt',
    'sourceFilename', 'sourceState', 'runType', 'status',
    'systemBatchVerdict', 'effectiveBatchVerdict', 'score',
    'formulaCoverage', 'executionCompleteness', 'configFingerprint',
    'populationFingerprint', 'segmentId', 'profileId', 'profileVersion',
    'baselineRunId', 'populationCompatibilityStatus',
    'populationCompatibilityReason', 'resultUrl',
  ]),
  PushQualityInvestigationSegment: object({
    segmentId: string(),
    runIds: arrayOf(uuid()),
    reasonCode: string(),
  }, ['segmentId', 'runIds', 'reasonCode']),
  PushQualityInvestigationCell: object({
    runId: uuid(),
    metricStatus: enumString([
      'AVAILABLE', 'PARTIAL', 'N_A', 'NOT_CALCULATED', 'FAILED',
    ]),
    score: nullable(number({ minimum: 0, maximum: 100 })),
    delta: nullable(number({ minimum: -100, maximum: 100 })),
    populationCompatibilityStatus: enumString([
      'COMPATIBLE', 'DIFFERENT', 'NO_BASELINE',
    ]),
    metricComparabilityStatus: enumString([
      'COMPARABLE', 'INCOMPATIBLE', 'NO_BASELINE',
    ]),
    coverageNumerator: long({ minimum: 0 }),
    coverageDenominator: long({ minimum: 0 }),
    coverageCode: string(),
    executionStatus: enumString([
      'COMPLETED', 'PARTIAL', 'NOT_CALCULATED', 'FAILED',
    ]),
    systemVerdict: nullable(enumString([
      'PASS', 'WARN', 'REVIEW', 'BLOCK',
    ])),
    effectiveVerdict: nullable(enumString([
      'PASS', 'WARN', 'REVIEW', 'BLOCK',
    ])),
    frozenVersion: nullable(string()),
    affectedRowCount: nullable(long({ minimum: 0 })),
    anomalyIds: arrayOf(string()),
    selectionId: string(),
  }, [
    'runId', 'metricStatus', 'score', 'delta',
    'populationCompatibilityStatus', 'metricComparabilityStatus',
    'coverageNumerator', 'coverageDenominator', 'coverageCode',
    'executionStatus', 'systemVerdict', 'effectiveVerdict',
    'frozenVersion', 'affectedRowCount', 'anomalyIds', 'selectionId',
  ]),
  PushQualityInvestigationHierarchyRow: object({
    nodeId: string(),
    nodeType: enumString([
      'MACRO_GROUP', 'FAMILY', 'SCORE_GROUP', 'EVALUATOR',
    ]),
    parentNodeId: nullable(string()),
    code: string(),
    name: string(),
    depth: integer({ minimum: 0, maximum: 2 }),
    hasChildren: boolean(),
    cells: arrayOf(ref('PushQualityInvestigationCell')),
  }, [
    'nodeId', 'nodeType', 'parentNodeId', 'code', 'name', 'depth',
    'hasChildren', 'cells',
  ]),
  PushQualityInvestigationAnomaly: object({
    anomalyId: string(),
    type: enumString([
      'REGRESSION', 'COVERAGE_LOSS', 'EXECUTION_INCOMPLETE',
      'NEW_HARD_GATE', 'FREQUENT_REVIEW', 'VERSION_CHANGE',
      'FAILED_RUN', 'SOURCE_EXPIRED',
    ]),
    severity: enumString(['danger', 'warning', 'informative', 'neutral']),
    rank: integer({ minimum: 1 }),
    rankReasonCode: string(),
    titleCode: string(),
    parameters: object({}, [], { additionalProperties: string() }),
    runId: uuid(),
    baselineRunId: nullable(uuid()),
    nodeId: nullable(string()),
    evaluatorCode: nullable(string()),
    metric: nullable(enumString([
      'score', 'coverage', 'execution-completeness', 'version', 'state',
    ])),
    value: nullable(number()),
    delta: nullable(number({ minimum: -100, maximum: 100 })),
    denominator: nullable(long({ minimum: 0 })),
    populationCompatibilityStatus: enumString([
      'COMPATIBLE', 'DIFFERENT', 'NO_BASELINE',
    ]),
    metricComparabilityStatus: enumString([
      'COMPARABLE', 'INCOMPATIBLE', 'NO_BASELINE',
    ]),
    affectedRowCount: nullable(long({ minimum: 0 })),
    selectionId: nullable(string()),
    navigationTarget: string(),
  }, [
    'anomalyId', 'type', 'severity', 'rank', 'rankReasonCode',
    'titleCode', 'parameters', 'runId', 'baselineRunId', 'nodeId',
    'evaluatorCode', 'metric', 'value', 'delta', 'denominator',
    'populationCompatibilityStatus', 'metricComparabilityStatus',
    'affectedRowCount', 'selectionId', 'navigationTarget',
  ]),
  PushQualityInvestigationLegends: object({
    metricStatuses: arrayOf(enumString([
      'AVAILABLE', 'PARTIAL', 'N_A', 'NOT_CALCULATED', 'FAILED',
    ])),
    comparisonStatuses: arrayOf(enumString([
      'COMPARABLE', 'INCOMPATIBLE', 'NO_BASELINE',
    ])),
    anomalyTypes: arrayOf(enumString([
      'REGRESSION', 'COVERAGE_LOSS', 'EXECUTION_INCOMPLETE',
      'NEW_HARD_GATE', 'FREQUENT_REVIEW', 'VERSION_CHANGE',
      'FAILED_RUN', 'SOURCE_EXPIRED',
    ])),
  }, ['metricStatuses', 'comparisonStatuses', 'anomalyTypes']),
  PushQualityInvestigationResponse: object({
    contractVersion: enumString(['push-quality-investigation-v1']),
    anomalyPolicyVersion: enumString([
      'push-quality-investigation-anomaly-v1',
    ]),
    snapshot: ref('PushQualityInvestigationSnapshot'),
    capabilities: ref('PushQualityInvestigationCapabilities'),
    selection: ref('PushQualityInvestigationSelection'),
    summaryFacts: arrayOf(ref('PushQualityInvestigationSummaryFact')),
    runs: {
      ...arrayOf(ref('PushQualityInvestigationRun')),
      maxItems: 16,
    },
    segments: arrayOf(ref('PushQualityInvestigationSegment')),
    hierarchyRows: arrayOf(ref('PushQualityInvestigationHierarchyRow')),
    anomalies: arrayOf(ref('PushQualityInvestigationAnomaly')),
    legends: ref('PushQualityInvestigationLegends'),
  }, [
    'contractVersion', 'anomalyPolicyVersion', 'snapshot',
    'capabilities', 'selection', 'summaryFacts', 'runs', 'segments',
    'hierarchyRows', 'anomalies', 'legends',
  ]),
  PushQualityInvestigationAffectedSelection: object({
    selectionId: string(),
    runId: uuid(),
    nodeId: string(),
    nodeType: enumString([
      'MACRO_GROUP', 'FAMILY', 'SCORE_GROUP', 'EVALUATOR',
    ]),
    evaluatorCodes: {
      ...arrayOf(string()),
      minItems: 1,
    },
    policyCode: enumString(['push-quality-investigation-affected-v1']),
  }, [
    'selectionId', 'runId', 'nodeId', 'nodeType', 'evaluatorCodes',
    'policyCode',
  ]),
  PushQualityInvestigationAffectedResult: object({
    evaluatorCode: string(),
    rowEvaluationId: nullable(uuid()),
    status: enumString([
      'COMPLETED', 'ABSTAINED', 'SKIPPED', 'UNAVAILABLE', 'FAILED',
      'NOT_CALCULATED',
    ]),
    score: nullable(number({ minimum: 0, maximum: 100 })),
    reasonSummary: nullable({ ...string(), maxLength: 500 }),
    hasEvidence: boolean(),
    rank: integer({ minimum: 1 }),
    rowDetailUrl: nullable(string()),
  }, [
    'evaluatorCode', 'rowEvaluationId', 'status', 'score',
    'reasonSummary', 'hasEvidence', 'rank', 'rowDetailUrl',
  ]),
  PushQualityInvestigationAffectedRow: object({
    rowId: uuid(),
    rowNumber: integer({ minimum: 1 }),
    rowEvaluationId: nullable(uuid()),
    systemVerdict: nullable(enumString([
      'PASS', 'WARN', 'REVIEW', 'BLOCK',
    ])),
    effectiveVerdict: nullable(enumString([
      'PASS', 'WARN', 'REVIEW', 'BLOCK',
    ])),
    sourceState: enumString(['AVAILABLE', 'EXPIRED', 'DELETED']),
    contentVisibility: enumString(['AVAILABLE', 'EXPIRED', 'DELETED']),
    sourcePreviewAllowed: boolean(),
    sourcePreview: nullable({ ...string(), maxLength: 4000 }),
    results: {
      ...arrayOf(ref('PushQualityInvestigationAffectedResult')),
      minItems: 1,
    },
  }, [
    'rowId', 'rowNumber', 'rowEvaluationId', 'systemVerdict',
    'effectiveVerdict', 'sourceState', 'contentVisibility',
    'sourcePreviewAllowed', 'sourcePreview', 'results',
  ]),
  PushQualityInvestigationAffectedRowsResponse: object({
    contractVersion: enumString(['push-quality-investigation-v1']),
    snapshotToken: { ...string(), pattern: '^[0-9a-f]{64}$' },
    selection: ref('PushQualityInvestigationAffectedSelection'),
    page: integer({ minimum: 0 }),
    size: integer({ minimum: 1, maximum: 100 }),
    totalItems: long({ minimum: 0 }),
    totalPages: long({ minimum: 0 }),
    items: arrayOf(ref('PushQualityInvestigationAffectedRow')),
  }, [
    'contractVersion', 'snapshotToken', 'selection', 'page', 'size',
    'totalItems', 'totalPages', 'items',
  ]),
  PushProblemAssociationSupportRules: object({
    rows: ref('PushProblemAssociationSupportRange'),
    runs: ref('PushProblemAssociationSupportRange'),
  }, ['rows', 'runs']),
  PushProblemAssociationEvaluator: object({
    ordinal: integer({ minimum: 0 }),
    evaluatorCode: string(),
    evaluatorName: string(),
    evaluatorDescription: nullable(string()),
    evaluatorVersion: integer({ minimum: 0 }),
    evaluatorFingerprint: string(),
    familyCode: string(),
    scoreGroupId: string(),
    uiMacroGroupCode: string(),
    eligibleRows: long({ minimum: 0 }),
    problemRows: long({ minimum: 0 }),
    problemPrevalence: nullable(number({ minimum: 0, maximum: 1 })),
  }, [
    'ordinal', 'evaluatorCode', 'evaluatorName',
    'evaluatorDescription', 'evaluatorVersion', 'evaluatorFingerprint',
    'familyCode', 'scoreGroupId', 'uiMacroGroupCode', 'eligibleRows',
    'problemRows', 'problemPrevalence',
  ]),
  PushProblemAssociationPair: object({
    leftOrdinal: integer({ minimum: 0 }),
    rightOrdinal: integer({ minimum: 1 }),
    eligibleRows: long({ minimum: 0 }),
    leftProblemRows: long({ minimum: 0 }),
    rightProblemRows: long({ minimum: 0 }),
    coAffectedRows: long({ minimum: 0 }),
    unionProblemRows: long({ minimum: 0 }),
    coProblemRate: nullable(number({ minimum: 0, maximum: 1 })),
    jaccard: nullable(number({ minimum: 0, maximum: 1 })),
    lift: nullable(number({ minimum: 0 })),
    supportRuns: integer({ minimum: 0 }),
    latestOccurrenceAt: nullable(instant()),
    lowSupport: boolean(),
  }, [
    'leftOrdinal', 'rightOrdinal', 'eligibleRows', 'leftProblemRows',
    'rightProblemRows', 'coAffectedRows', 'unionProblemRows',
    'coProblemRate', 'jaccard', 'lift', 'supportRuns',
    'latestOccurrenceAt', 'lowSupport',
  ]),
  PushProblemAssociationRankedPair: object({
    leftOrdinal: integer({ minimum: 0 }),
    rightOrdinal: integer({ minimum: 1 }),
    rank: integer({ minimum: 1 }),
  }, ['leftOrdinal', 'rightOrdinal', 'rank']),
  PushProblemAssociationClusterCapability: object({
    available: boolean(),
    algorithm: nullable(string()),
    version: nullable(string()),
    items: arrayOf({ type: 'object', additionalProperties: true }),
  }, ['available', 'algorithm', 'version', 'items']),
  PushProblemAssociationFacetOption: object({
    id: string(),
    label: string(),
    runCount: integer({ minimum: 0 }),
    latestAt: nullable(instant()),
    configurationFingerprint: nullable(string()),
  }, [
    'id', 'label', 'runCount', 'latestAt', 'configurationFingerprint',
  ]),
  PushProblemAssociationFacets: object({
    segments: arrayOf(ref('PushProblemAssociationFacetOption')),
    profiles: arrayOf(ref('PushProblemAssociationFacetOption')),
    sources: arrayOf(ref('PushProblemAssociationFacetOption')),
    runTypes: arrayOf(ref('PushProblemAssociationFacetOption')),
  }, ['segments', 'profiles', 'sources', 'runTypes']),
  PushProblemAssociationCapabilities: object({
    clusters: boolean(),
    aggregateExport: boolean(),
  }, ['clusters', 'aggregateExport']),
  PushProblemAssociationsResponse: object({
    contractVersion: enumString(['push-evaluator-problem-associations-v1']),
    projectId: uuid(),
    snapshot: ref('PushProblemAssociationSnapshot'),
    selection: ref('PushProblemAssociationSelection'),
    population: ref('PushProblemAssociationPopulation'),
    comparability: ref('PushProblemAssociationComparability'),
    problemPolicy: ref('PushProblemAssociationPolicy'),
    scales: ref('PushProblemAssociationScales'),
    supportRules: ref('PushProblemAssociationSupportRules'),
    evaluators: arrayOf(ref('PushProblemAssociationEvaluator')),
    pairs: arrayOf(ref('PushProblemAssociationPair')),
    rankedPairs: arrayOf(ref('PushProblemAssociationRankedPair')),
    clusters: ref('PushProblemAssociationClusterCapability'),
    facets: ref('PushProblemAssociationFacets'),
    capabilities: ref('PushProblemAssociationCapabilities'),
  }, [
    'contractVersion', 'projectId', 'snapshot', 'selection',
    'population', 'comparability', 'problemPolicy', 'scales',
    'supportRules', 'evaluators', 'pairs', 'rankedPairs', 'clusters',
    'facets', 'capabilities',
  ]),
  PushProblemAssociationOccurrenceResult: object({
    resultPresence: enumString(['PRESENT', 'ABSENT']),
    status: string(),
    score: nullable(number({ minimum: 0, maximum: 100 })),
    scoreScaleVersion: enumString(['push-score-0-100-v1']),
    problemThreshold: number({ minimum: 0, maximum: 100 }),
    problemBasis: arrayOf(enumString(['LOW_SCORE', 'FINDING', 'HARD_GATE'])),
    reason: nullable(string()),
    hasEvidence: boolean(),
    rowEvaluationId: nullable(uuid()),
  }, [
    'resultPresence', 'status', 'score', 'scoreScaleVersion',
    'problemThreshold', 'problemBasis', 'reason', 'hasEvidence',
    'rowEvaluationId',
  ]),
  PushProblemAssociationRunRollup: object({
    runId: uuid(),
    sourceFilename: string(),
    completedAt: instant(),
    coAffectedRows: long({ minimum: 0 }),
    eligibleRows: long({ minimum: 0 }),
    coProblemRate: nullable(number({ minimum: 0, maximum: 1 })),
  }, [
    'runId', 'sourceFilename', 'completedAt', 'coAffectedRows',
    'eligibleRows', 'coProblemRate',
  ]),
  PushProblemAssociationOccurrence: object({
    runId: uuid(),
    sourceFilename: string(),
    completedAt: instant(),
    rowId: uuid(),
    rowNumber: integer({ minimum: 1 }),
    contentVisibility: string(),
    systemVerdict: nullable(string()),
    effectiveVerdict: nullable(string()),
    leftResult: ref('PushProblemAssociationOccurrenceResult'),
    rightResult: ref('PushProblemAssociationOccurrenceResult'),
  }, [
    'runId', 'sourceFilename', 'completedAt', 'rowId', 'rowNumber',
    'contentVisibility', 'systemVerdict', 'effectiveVerdict',
    'leftResult', 'rightResult',
  ]),
  PushProblemAssociationOccurrencesResponse: object({
    contractVersion: enumString(['push-evaluator-problem-associations-v1']),
    projectId: uuid(),
    snapshotToken: string(),
    pair: ref('PushProblemAssociationPair'),
    leftEvaluator: ref('PushProblemAssociationEvaluator'),
    rightEvaluator: ref('PushProblemAssociationEvaluator'),
    page: integer({ minimum: 0 }),
    size: integer({ minimum: 1, maximum: 100 }),
    totalItems: long({ minimum: 0 }),
    totalPages: long({ minimum: 0 }),
    runs: arrayOf(ref('PushProblemAssociationRunRollup')),
    leftExcludedStatusCounts: object({}, [], {
      additionalProperties: long({ minimum: 0 }),
    }),
    rightExcludedStatusCounts: object({}, [], {
      additionalProperties: long({ minimum: 0 }),
    }),
    items: arrayOf(ref('PushProblemAssociationOccurrence')),
  }, [
    'contractVersion', 'projectId', 'snapshotToken', 'pair',
    'leftEvaluator', 'rightEvaluator', 'page', 'size', 'totalItems',
    'totalPages', 'runs', 'leftExcludedStatusCounts',
    'rightExcludedStatusCounts', 'items',
  ]),
  PushAllEvaluatorRow: object({
    rowId: uuid(),
    rowEvaluationId: nullable(uuid()),
    rowNumber: integer({ minimum: 1 }),
    id: nullable(string()),
    content: nullable(ref('PushSourceRowContent')),
    evaluatorCode: string(),
    evaluatorName: string(),
    evaluatorDescription: nullable(string()),
    familyCode: string(),
    status: enumString([
      'COMPLETED',
      'ABSTAINED',
      'SKIPPED',
      'UNAVAILABLE',
      'FAILED',
      'NOT_CALCULATED',
    ]),
    score: nullable(number({ minimum: 0, maximum: 100 })),
    reason: nullable({ ...string(), maxLength: 4000 }),
    evaluatorGroupCount: long({ minimum: 1 }),
    evaluatorGroupAverageScore: nullable(number({
      minimum: 0,
      maximum: 100,
    })),
    rowGroupCount: long({ minimum: 1 }),
    rowScore: nullable(number({
      minimum: 0,
      maximum: 100,
    })),
    detailUrl: string(),
  }, [
    'rowId', 'rowEvaluationId', 'rowNumber', 'id', 'content',
    'evaluatorCode', 'evaluatorName', 'evaluatorDescription', 'familyCode',
    'status', 'score', 'reason',
    'evaluatorGroupCount', 'evaluatorGroupAverageScore',
    'rowGroupCount', 'rowScore', 'detailUrl',
  ]),
  PushEvaluatorRowStatusCount: object({
    status: enumString([
      'COMPLETED',
      'ABSTAINED',
      'SKIPPED',
      'UNAVAILABLE',
      'FAILED',
      'NOT_CALCULATED',
    ]),
    count: long({ minimum: 0 }),
  }, ['status', 'count']),
  PushAllEvaluatorRowsPage: object({
    runId: uuid(),
    page: integer({ minimum: 0 }),
    size: integer({ minimum: 1 }),
    totalItems: long({ minimum: 0 }),
    totalPages: long({ minimum: 0 }),
    statusCounts: arrayOf(ref('PushEvaluatorRowStatusCount')),
    items: arrayOf(ref('PushAllEvaluatorRow')),
  }, [
    'runId', 'page', 'size', 'totalItems', 'totalPages',
    'statusCounts', 'items',
  ]),
  PushPreflightError: object({
    code: string(),
    field: nullable(string()),
    message: string(),
  }, ['code', 'field', 'message']),
  PushColumnMapping: object({
    id: nullable(string()),
    insightTitle: nullable(string()),
    insightDescription: nullable(string()),
    pushTitle: string(),
    pushText: string(),
  }, [
    'pushTitle', 'pushText',
  ]),
  PushColumnMappingProposal: object({
    id: nullable(string()),
    insightTitle: nullable(string()),
    insightDescription: nullable(string()),
    pushTitle: nullable(string()),
    pushText: nullable(string()),
  }, [
    'id', 'insightTitle', 'insightDescription', 'pushTitle', 'pushText',
  ]),
  PushEvaluationDraftPreview: object({
    status: string(),
    encoding: string(),
    delimiter: string(),
    headers: arrayOf(string()),
    totalRows: integer(),
    previewRowLimit: integer(),
    previewRows: arrayOf({
      type: 'object',
      additionalProperties: string(),
    }),
    inputSchemaVersion: enumString(['push-candidate-row-v2']),
    requiredHeaders: arrayOf(string()),
    ignoredHeaders: arrayOf(string()),
    proposedColumnMapping: ref('PushColumnMappingProposal'),
    errors: arrayOf(ref('PushPreflightError')),
  }, [
    'status', 'encoding', 'delimiter', 'headers', 'totalRows',
    'previewRowLimit', 'previewRows', 'inputSchemaVersion',
    'requiredHeaders', 'ignoredHeaders', 'errors',
    'proposedColumnMapping',
  ]),
  StartPushEvaluationRequest: object({
    columnMapping: ref('PushColumnMapping'),
    evaluationProfileId: uuid(),
    campaignContext: nullable({ type: 'string', maxLength: 2000 }),
    referenceSnapshotId: nullable(uuid()),
  }, [
    'evaluationProfileId',
  ]),
  PushEvaluatorPlanBinding: object({
    evaluatorCode: string(),
    evaluatorVersionId: uuid(),
    evaluatorVersion: integer({ minimum: 1 }),
    familyCode: string(),
    taskType: string(),
  }, [
    'evaluatorCode', 'evaluatorVersionId', 'evaluatorVersion',
    'familyCode', 'taskType',
  ]),
  PushEvaluatorPlanLineage: object({
    profileId: uuid(),
    profileFamilyId: uuid(),
    profileVersion: integer({ minimum: 1 }),
    publicationVersion: string(),
    executionPlanDigest: string({ pattern: '^[0-9a-f]{64}$' }),
    bindings: arrayOf(ref('PushEvaluatorPlanBinding')),
  }, [
    'profileId', 'profileFamilyId', 'profileVersion',
    'publicationVersion', 'executionPlanDigest', 'bindings',
  ]),
  PushEvaluationResponse: object({
    runId: uuid(),
    projectId: uuid(),
    status: ref('PushRunStatus'),
    evaluationStarted: boolean(),
    sourceSha256: string(),
    sourceFilename: nullable(string()),
    sourceState: string(),
    progress: number(),
    totalRows: integer(),
    processedRows: integer(),
    evaluatorPlan: nullable(ref('PushEvaluatorPlanLineage')),
    etag: string(),
    statusUrl: string(),
  }, [
    'runId', 'projectId', 'status', 'evaluationStarted', 'sourceSha256',
    'sourceState', 'progress', 'totalRows', 'processedRows', 'evaluatorPlan', 'etag',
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
    insightTitle: nullable(string()),
    insightDescription: nullable(string()),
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
  PushNumericScoreGroupBreakdown: object({
    groupId: { type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,79}$' },
    label: { type: 'string', minLength: 1, maxLength: 160 },
    configuredWeightPercent: integer({ minimum: 1, maximum: 100 }),
    effectiveWeight: nullable(number({ minimum: 0, maximum: 1 })),
    score: nullable(number({ minimum: 0, maximum: 1 })),
    displayScore: nullable(number({ minimum: 0, maximum: 100 })),
    weightedContribution: nullable(number({ minimum: 0, maximum: 1 })),
    coverage: nullable(number({ minimum: 0, maximum: 1 })),
    applicableWeight: number({ minimum: 0, maximum: 1 }),
    completedWeight: number({ minimum: 0, maximum: 1 }),
    failedWeight: number({ minimum: 0, maximum: 1 }),
    notApplicableWeight: number({ minimum: 0, maximum: 1 }),
    scoredRowCount: integer({ minimum: 0 }),
  }, [
    'groupId', 'label', 'configuredWeightPercent', 'effectiveWeight',
    'score', 'displayScore', 'weightedContribution', 'coverage',
    'applicableWeight', 'completedWeight', 'failedWeight',
    'notApplicableWeight', 'scoredRowCount',
  ]),
  PushNumericScoreBreakdown: object({
    breakdownVersion: enumString(['push-numeric-score-breakdown-v1']),
    formulaSchemaVersion: enumString(['push-profile-score-formula-v2']),
    formulaSnapshotVersion: enumString([
      'push-profile-score-formula-snapshot-v1',
    ]),
    engineVersion: enumString(['push-weighted-group-score-v1']),
    formulaDigest: { type: 'string', pattern: '^[0-9a-f]{64}$' },
    scoreState: enumString(['COMPLETE', 'INCOMPLETE', 'UNAVAILABLE']),
    score: nullable(number({ minimum: 0, maximum: 1 })),
    displayScore: nullable(number({ minimum: 0, maximum: 100 })),
    coverage: nullable(number({ minimum: 0, maximum: 1 })),
    expectedWeight: number({ minimum: 0, maximum: 1 }),
    applicableWeight: number({ minimum: 0, maximum: 1 }),
    completedWeight: number({ minimum: 0, maximum: 1 }),
    failedWeight: number({ minimum: 0, maximum: 1 }),
    notApplicableWeight: number({ minimum: 0, maximum: 1 }),
    bandCode: nullable({
      type: 'string', pattern: '^[A-Z][A-Z0-9_]{0,79}$',
    }),
    missingResultPolicy: enumString([
      'EXCLUDE_WITH_COVERAGE', 'NO_SCORE_IF_INCOMPLETE',
    ]),
    minimumCoverage: number({ exclusiveMinimum: 0, maximum: 1 }),
    totalRowCount: integer({ minimum: 1 }),
    scoredRowCount: integer({ minimum: 0 }),
    incompleteRowCount: integer({ minimum: 0 }),
    unavailableRowCount: integer({ minimum: 0 }),
    groups: arrayOf(ref('PushNumericScoreGroupBreakdown')),
  }, [
    'breakdownVersion', 'formulaSchemaVersion', 'formulaSnapshotVersion',
    'engineVersion', 'formulaDigest', 'scoreState', 'score',
    'displayScore', 'coverage', 'expectedWeight', 'applicableWeight',
    'completedWeight', 'failedWeight', 'notApplicableWeight', 'bandCode',
    'missingResultPolicy', 'minimumCoverage', 'totalRowCount',
    'scoredRowCount', 'incompleteRowCount', 'unavailableRowCount', 'groups',
  ]),
  PushScoreExplanation: object({
    contractVersion: enumString([
      'push-score-explanation-v1', 'push-score-explanation-v2',
    ]),
    runId: uuid(),
    projectId: uuid(),
    runStatus: ref('PushRunStatus'),
    totalScore: nullable(number({ minimum: 0, maximum: 100 })),
    recomputedTotalScore: nullable(number({ minimum: 0, maximum: 100 })),
    totalsMatch: boolean(),
    verdict: nullable(enumString(['PASS', 'WARN', 'REVIEW', 'BLOCK'])),
    formulaCode: enumString([
      'AVERAGE_INCLUDED_ROW_SOFT_SCORE', 'push-weighted-group-score-v1',
    ]),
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
    numericScore: nullable(ref('PushNumericScoreBreakdown')),
  }, [
    'contractVersion', 'runId', 'projectId', 'runStatus', 'totalScore',
    'recomputedTotalScore', 'totalsMatch', 'verdict', 'formulaCode',
    'roundingScale', 'roundingMode', 'scoreSum', 'includedRowCount',
    'excludedRowCount', 'totalRowCount', 'partialFailureCount',
    'minimumRowScore', 'maximumRowScore', 'verdicts', 'dimensions',
    'scoreDefinitionVersion', 'thresholdVersion', 'hardGatePolicyVersion',
    'versionsConsistent', 'semanticUsage', 'llmTraceAccess', 'numericScore',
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
    body: { type: 'object', additionalProperties: true },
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
    'provider', 'model', 'messages', 'body', 'maximumOutputTokens',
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
    llmRequestText: nullable(string()),
    responseState: ref('PushTraceContentState'),
    responseReasonCode: nullable(string()),
    response: nullable(ref('PushLlmResponseSnapshot')),
    llmResponseText: nullable(string()),
    llmResponseUnavailableReason: nullable(string()),
    rawProviderResponseStored: boolean({ enum: [false] }),
    reasoningStored: boolean({ enum: [false] }),
  }, [
    'contractVersion', 'runId', 'rowId', 'rowEvaluationId',
    'stageAttemptId', 'taskType', 'attemptNumber', 'attemptStatus',
    'failureReasonCode', 'startedAt', 'completedAt', 'retentionDeadline',
    'requestState', 'requestReasonCode', 'request', 'llmRequestText',
    'responseState', 'responseReasonCode', 'response', 'llmResponseText',
    'llmResponseUnavailableReason', 'rawProviderResponseStored',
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
      { name: 'Push Quality Calendar' },
      { name: 'Push Quality Investigation' },
      { name: 'Push Quality Problem Associations' },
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
if (operations.length !== 57 || new Set(operationIds).size !== operations.length) {
  throw new Error('Push Quality contract must contain exactly 57 unique operations');
}
const openApiText = `${JSON.stringify(openApi, null, 2)}\n`;
const typescriptText = generateTypeScript(openApi);

await verifyOrWrite(OPENAPI_PATH, openApiText, 'Push Quality OpenAPI');
await verifyOrWrite(TYPESCRIPT_PATH, typescriptText, 'Push Quality TypeScript contract');

process.stdout.write(
  `${CHECK_ONLY ? 'Verified' : 'Generated'} Push Quality API contract: `
    + `${operations.length} operations, version ${CONTRACT_VERSION}.\n`,
);
