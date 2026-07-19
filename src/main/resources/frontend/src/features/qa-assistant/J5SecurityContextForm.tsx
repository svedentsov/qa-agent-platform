import React, { useEffect, useMemo, useRef, useState } from 'react';
import { FileCheck2, RefreshCw, ShieldCheck } from 'lucide-react';
import { v4 as uuidv4 } from 'uuid';
import type {
  J5AccessPolicyInput,
  J5CodeInput,
  J5EndpointSensitivity,
  J5HttpMethod,
  J5OpenApiInput,
  J5SecurityContextCapture,
  J5SecurityContextClaim,
  J5SecurityContextKind,
  J5SecurityContextRequest,
  J5SecurityProfile,
  J5SecurityScope,
  J5SecurityStoredSource,
  J5SecurityUiClient,
} from './types';
export type {
  J5AccessPolicyInput,
  J5CodeInput,
  J5DangerousApprovalDecisionRequest,
  J5DangerousApprovalState,
  J5DangerousApprovalView,
  J5EndpointSensitivity,
  J5HttpMethod,
  J5OpenApiInput,
  J5SecurityContextCapture,
  J5SecurityContextClaim,
  J5SecurityContextKind,
  J5SecurityContextRequest,
  J5SecurityProfile,
  J5SecurityScope,
  J5SecurityStoredSource,
  J5SecurityUiClient,
} from './types';
import styles from './QaAssistantPanel.module.css';

type J5SecurityContextRequestWithoutKey = {
  profileId: string;
  mode: 'STORED_SOURCE';
  sourceId: string;
} | {
  profileId: string;
  mode: 'INLINE';
  sourceLabel: string;
  openApi: J5OpenApiInput;
  code: J5CodeInput;
  accessPolicy: J5AccessPolicyInput;
};

export const J5_CONTEXT_KINDS: J5SecurityContextKind[] = [
  'OPENAPI_SNAPSHOT',
  'CODE_SNAPSHOT',
  'ACCESS_POLICY',
  'ALLOWED_ENVIRONMENT',
];

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const ZERO_UUID = '00000000-0000-0000-0000-000000000000';
const HASH_PATTERN = /^[0-9a-f]{64}$/;
const COMMIT_PATTERN = /^([0-9a-f]{40}|[0-9a-f]{64})$/;
const TOKEN_PATTERN = /^[A-Za-z0-9][A-Za-z0-9._:/-]*$/;
const HTTP_METHODS = new Set(['GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'HEAD', 'OPTIONS']);
const SENSITIVITIES = new Set(['PUBLIC', 'AUTHENTICATED', 'SENSITIVE']);
const RULE_EFFECTS = new Set(['ALLOW', 'DENY']);
const RESOURCE_BOUNDARIES = new Set(['NONE', 'OWN_RESOURCE', 'TENANT_RESOURCE', 'ANY_RESOURCE']);
const CERTAINTIES = new Set(['CONFIRMED', 'HYPOTHESIS']);
const CRITICALITIES = new Set(['LOW', 'MEDIUM', 'HIGH', 'CRITICAL']);
const EVIDENCE_KINDS = new Set(['CODE_RULE', 'POLICY_RULE', 'RULE_INFERENCE']);

const exactUuid = (value: unknown) => (
  typeof value === 'string' && value !== ZERO_UUID && UUID_PATTERN.test(value)
);

const scopeKey = (scope: J5SecurityScope) => [
  scope.tenantId, scope.projectId, scope.sessionId, scope.workspaceId,
].join('|');

const object = (value: unknown): value is Record<string, unknown> => (
  Boolean(value) && typeof value === 'object' && !Array.isArray(value)
);

const exactKeys = (value: Record<string, unknown>, expected: string[]) => {
  const actual = Object.keys(value).sort();
  const exact = [...expected].sort();
  return actual.length === exact.length && actual.every((key, index) => key === exact[index]);
};

const text = (value: unknown, maximum: number) => (
  typeof value === 'string' && value.trim() && value.trim().length <= maximum
    ? value.trim()
    : ''
);

const token = (value: unknown, maximum: number) => {
  const result = text(value, maximum);
  return result && TOKEN_PATTERN.test(result) ? result : '';
};

const uniqueTextArray = (value: unknown, maximum: number): string[] | null => {
  if (!Array.isArray(value) || value.length > maximum) return null;
  const result = value.map((item) => token(item, 256));
  if (result.some((item) => !item) || new Set(result).size !== result.length) return null;
  return result;
};

const containsForbiddenText = (value: unknown): boolean => {
  if (typeof value === 'string') {
    const lower = value.toLowerCase();
    return [
      'http://', 'https://', 'jdbc:', 'password=', 'password:', 'secret=', 'secret:',
      'token=', 'token:', 'api_key=', 'api-key=', 'authorization:', 'bearer ',
    ]
      .some((part) => lower.includes(part));
  }
  if (Array.isArray(value)) return value.some(containsForbiddenText);
  return object(value) && Object.values(value).some(containsForbiddenText);
};

const parseObject = (raw: string, label: string) => {
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!object(parsed) || containsForbiddenText(parsed)) throw new Error();
    return parsed;
  } catch {
    throw new Error(`${label}: требуется один JSON-объект без адресов исполнителя и секретов`);
  }
};

const parseOpenApi = (raw: string): J5OpenApiInput => {
  const value = parseObject(raw, 'Описание API');
  const specificationId = token(value.specificationId, 200);
  const specificationVersion = token(value.specificationVersion, 120);
  if (!exactKeys(value, ['specificationId', 'specificationVersion', 'endpoints'])
    || !specificationId
    || !specificationVersion
    || !Array.isArray(value.endpoints)
    || value.endpoints.length < 1 || value.endpoints.length > 20_000) {
    throw new Error('Описание API не соответствует серверной форме');
  }
  const operationIds = new Set<string>();
  const endpoints: J5OpenApiInput['endpoints'] = [];
  for (const endpoint of value.endpoints) {
    if (!object(endpoint) || !exactKeys(endpoint, [
      'operationId', 'pathTemplate', 'method', 'sensitivity', 'requestSchemaHash',
      'responseSchemaHash', 'pathParameters', 'resourceIdentifierParameters',
    ])) throw new Error('Описание API содержит неполную операцию');
    const operationId = token(endpoint.operationId, 200);
    const pathTemplate = text(endpoint.pathTemplate, 1_000);
    const requestHash = typeof endpoint.requestSchemaHash === 'string'
      ? endpoint.requestSchemaHash.trim() : '';
    const responseHash = text(endpoint.responseSchemaHash, 64);
    const method = String(endpoint.method) as J5HttpMethod;
    const sensitivity = String(endpoint.sensitivity) as J5EndpointSensitivity;
    const pathParameters = uniqueTextArray(endpoint.pathParameters, 128);
    const resourceParameters = uniqueTextArray(endpoint.resourceIdentifierParameters, 128);
    if (!operationId || operationIds.has(operationId) || !pathTemplate.startsWith('/')
      || !HTTP_METHODS.has(method)
      || !SENSITIVITIES.has(sensitivity)
      || (requestHash && !HASH_PATTERN.test(requestHash))
      || !HASH_PATTERN.test(responseHash)
      || !pathParameters || !resourceParameters
      || resourceParameters.some((parameter) => !pathParameters.includes(parameter))) {
      throw new Error('Описание API содержит недопустимую операцию, путь или хеш схемы');
    }
    operationIds.add(operationId);
    endpoints.push({
      operationId,
      pathTemplate,
      method,
      sensitivity,
      requestSchemaHash: requestHash,
      responseSchemaHash: responseHash,
      pathParameters,
      resourceIdentifierParameters: resourceParameters,
    });
  }
  return { specificationId, specificationVersion, endpoints };
};

const parseCode = (raw: string): J5CodeInput => {
  const value = parseObject(raw, 'Снимок кода');
  const repositoryId = token(value.repositoryId, 256);
  const commitHash = text(value.commitHash, 64);
  if (!exactKeys(value, ['repositoryId', 'commitHash', 'files'])
    || !repositoryId
    || !COMMIT_PATTERN.test(commitHash)
    || !Array.isArray(value.files) || value.files.length < 1 || value.files.length > 50_000) {
    throw new Error('Снимок кода не соответствует серверной форме');
  }
  const paths = new Set<string>();
  const files: J5CodeInput['files'] = [];
  for (const file of value.files) {
    if (!object(file) || !exactKeys(file, ['path', 'contentHash'])) {
      throw new Error('Снимок кода содержит неполную запись файла');
    }
    const path = text(file.path, 1_000);
    const contentHash = text(file.contentHash, 64);
    if (!path || path.startsWith('/') || path.includes('..') || paths.has(path)
      || !HASH_PATTERN.test(contentHash)) {
      throw new Error('Снимок кода содержит недопустимый путь или хеш файла');
    }
    paths.add(path);
    files.push({ path, contentHash });
  }
  return { repositoryId, commitHash, files };
};

const parseAccessPolicy = (raw: string): J5AccessPolicyInput => {
  const value = parseObject(raw, 'Правила доступа');
  const unknownOperationIds = uniqueTextArray(value.unknownOperationIds, 20_000);
  if (!exactKeys(value, ['rules', 'unknownOperationIds']) || !unknownOperationIds
    || !Array.isArray(value.rules) || value.rules.length < 1 || value.rules.length > 50_000) {
    throw new Error('Правила доступа не соответствуют серверной форме');
  }
  const ruleIds = new Set<string>();
  const rules: J5AccessPolicyInput['rules'] = [];
  for (const rule of value.rules) {
    if (!object(rule) || !exactKeys(rule, [
      'ruleId', 'operationId', 'effect', 'principal', 'resourceBoundary',
      'certainty', 'criticality', 'evidenceKind',
    ])) throw new Error('Правила доступа содержат неполное правило');
    const ruleId = token(rule.ruleId, 200);
    const operationId = token(rule.operationId, 200);
    const effect = String(rule.effect) as J5AccessPolicyInput['rules'][number]['effect'];
    const principal = token(rule.principal, 160);
    const resourceBoundary = String(rule.resourceBoundary) as J5AccessPolicyInput['rules'][number]['resourceBoundary'];
    const certainty = String(rule.certainty) as J5AccessPolicyInput['rules'][number]['certainty'];
    const criticality = String(rule.criticality) as J5AccessPolicyInput['rules'][number]['criticality'];
    const evidence = String(rule.evidenceKind) as J5AccessPolicyInput['rules'][number]['evidenceKind'];
    const certaintyMatchesEvidence = (certainty === 'CONFIRMED'
      && (evidence === 'CODE_RULE' || evidence === 'POLICY_RULE'))
      || (certainty === 'HYPOTHESIS' && evidence === 'RULE_INFERENCE');
    if (!ruleId || ruleIds.has(ruleId) || !operationId
      || !RULE_EFFECTS.has(effect) || !principal
      || !RESOURCE_BOUNDARIES.has(resourceBoundary)
      || !CERTAINTIES.has(certainty) || !CRITICALITIES.has(criticality)
      || !EVIDENCE_KINDS.has(evidence) || !certaintyMatchesEvidence) {
      throw new Error('Правила доступа содержат недопустимое правило');
    }
    ruleIds.add(ruleId);
    rules.push({
      ruleId,
      operationId,
      effect,
      principal,
      resourceBoundary,
      certainty,
      criticality,
      evidenceKind: evidence,
    });
  }
  return { rules, unknownOperationIds };
};

const validateProfiles = (value: unknown): J5SecurityProfile[] => {
  if (!Array.isArray(value) || value.length === 0) throw new Error('Сервер не вернул профили безопасной среды');
  const result = value.map((item) => {
    if (!object(item) || !exactKeys(item, ['profileId', 'label', 'inlineInputAllowed'])
      || !token(item.profileId, 80) || !text(item.label, 240)
      || typeof item.inlineInputAllowed !== 'boolean') {
      throw new Error('Сервер вернул неполный профиль безопасной среды');
    }
    return {
      profileId: token(item.profileId, 80),
      label: text(item.label, 240),
      inlineInputAllowed: item.inlineInputAllowed,
    };
  });
  if (new Set(result.map((item) => item.profileId)).size !== result.length) {
    throw new Error('Сервер вернул повторяющиеся профили безопасной среды');
  }
  return result;
};

const validateSources = (value: unknown): J5SecurityStoredSource[] => {
  if (!Array.isArray(value)) throw new Error('Сервер не вернул список сохранённых материалов');
  const result = value.map((item) => {
    if (!object(item) || !exactKeys(item, ['sourceId', 'label', 'observedAt'])
      || !exactUuid(text(item.sourceId, 36)) || !text(item.label, 240)
      || !Number.isFinite(Date.parse(String(item.observedAt)))) {
      throw new Error('Сервер вернул неполный сохранённый материал');
    }
    return {
      sourceId: text(item.sourceId, 36),
      label: text(item.label, 240),
      observedAt: String(item.observedAt),
    };
  });
  if (new Set(result.map((item) => item.sourceId)).size !== result.length) {
    throw new Error('Сервер вернул повторяющиеся сохранённые материалы');
  }
  return result;
};

const validateCapture = (
  value: unknown,
  scope: J5SecurityScope,
  profile: J5SecurityProfile,
  mode: 'INLINE' | 'STORED_SOURCE',
  expectedSourceId: string | null,
  expectedSourceLabel: string,
) => {
  if (!object(value) || !exactKeys(value, [
    'captureId', 'workspaceId', 'status', 'profile', 'inputMode', 'sourceId',
    'sourceLabel', 'requestedBy', 'contextClaims', 'createdAt', 'completedAt',
  ])) {
    throw new Error('Сервер вернул снимок для другой области, профиля или источника');
  }
  const capture = value as unknown as J5SecurityContextCapture;
  if (!object(capture.profile) || !exactKeys(capture.profile as unknown as Record<string, unknown>, [
    'profileId', 'label', 'inlineInputAllowed',
  ]) || !exactUuid(capture.captureId) || capture.workspaceId !== scope.workspaceId
    || capture.status !== 'SUCCEEDED' || capture.inputMode !== mode
    || capture.profile.profileId !== profile.profileId || capture.profile.label !== profile.label
    || capture.profile.inlineInputAllowed !== profile.inlineInputAllowed
    || capture.sourceId !== expectedSourceId || capture.sourceLabel !== expectedSourceLabel
    || text(capture.requestedBy, 160) !== capture.requestedBy
    || !Number.isFinite(Date.parse(capture.createdAt))
    || !Number.isFinite(Date.parse(capture.completedAt))
    || Date.parse(capture.completedAt) < Date.parse(capture.createdAt)) {
    throw new Error('Сервер вернул снимок для другой области, профиля или источника');
  }
  const claims = capture.contextClaims;
  const exactClaims = Array.isArray(claims) && claims.every((claim) => (
    object(claim) && exactKeys(claim as unknown as Record<string, unknown>, [
      'kind', 'artifactRef', 'evidenceReceiptRef', 'schemaVersion',
    ])
  ));
  const kinds = exactClaims ? claims.map((claim) => claim.kind).sort() : [];
  const expectedKinds = [...J5_CONTEXT_KINDS].sort();
  if (!exactClaims || claims.length !== 4 || kinds.join('|') !== expectedKinds.join('|')
    || claims.some((claim) => claim.schemaVersion !== 1
      || !exactUuid(claim.artifactRef)
      || !exactUuid(claim.evidenceReceiptRef)
      || claim.artifactRef === claim.evidenceReceiptRef)
    || new Set([
      capture.captureId,
      ...claims.flatMap((claim) => [claim.artifactRef, claim.evidenceReceiptRef]),
    ]).size !== 9) {
    throw new Error('Сервер не подтвердил ровно четыре независимых исходных материала J5');
  }
  return capture;
};

export interface J5SecurityContextFormProps {
  scope: J5SecurityScope;
  client: J5SecurityUiClient;
  disabled?: boolean;
  onContextChange: (claims: J5SecurityContextClaim[]) => void;
}

export const J5SecurityContextForm: React.FC<J5SecurityContextFormProps> = ({
  scope,
  client,
  disabled = false,
  onContextChange,
}) => {
  const exactScopeKey = scopeKey(scope);
  const [profiles, setProfiles] = useState<J5SecurityProfile[]>([]);
  const [sources, setSources] = useState<J5SecurityStoredSource[]>([]);
  const [profileId, setProfileId] = useState('');
  const [mode, setMode] = useState<'INLINE' | 'STORED_SOURCE'>('STORED_SOURCE');
  const [sourceId, setSourceId] = useState('');
  const [sourceLabel, setSourceLabel] = useState('');
  const [openApiJson, setOpenApiJson] = useState('');
  const [codeJson, setCodeJson] = useState('');
  const [accessPolicyJson, setAccessPolicyJson] = useState('');
  const [capture, setCapture] = useState<J5SecurityContextCapture | null>(null);
  const [loadingCatalogs, setLoadingCatalogs] = useState(false);
  const [loadingCapture, setLoadingCapture] = useState(false);
  const [error, setError] = useState('');
  const [reloadSequence, setReloadSequence] = useState(0);
  const catalogRequest = useRef(0);
  const captureRequest = useRef(0);
  const currentScope = useRef(exactScopeKey);
  const callback = useRef(onContextChange);
  const pending = useRef<{ fingerprint: string; request: J5SecurityContextRequest } | null>(null);
  const capturedFingerprint = useRef('');

  callback.current = onContextChange;
  currentScope.current = exactScopeKey;

  const selectedProfile = useMemo(
    () => profiles.find((profile) => profile.profileId === profileId) || null,
    [profileId, profiles],
  );
  const selectedSource = useMemo(
    () => sources.find((source) => source.sourceId === sourceId) || null,
    [sourceId, sources],
  );

  useEffect(() => {
    const request = ++catalogRequest.current;
    ++captureRequest.current;
    const requestedScopeKey = exactScopeKey;
    const requestedScope = { ...scope };
    setLoadingCatalogs(true);
    setCapture(null);
    setProfiles([]);
    setSources([]);
    setError('');
    pending.current = null;
    capturedFingerprint.current = '';
    callback.current([]);
    Promise.all([
      client.findJ5SecurityProfiles(requestedScope),
      client.findJ5SecuritySources(requestedScope),
    ]).then(([profileResponse, sourceResponse]) => {
      if (request !== catalogRequest.current || requestedScopeKey !== currentScope.current) return;
      const exactProfiles = validateProfiles(profileResponse);
      const exactSources = validateSources(sourceResponse);
      setProfiles(exactProfiles);
      setSources(exactSources);
      setProfileId(exactProfiles[0].profileId);
      setSourceId(exactSources[0]?.sourceId || '');
      setMode(exactSources.length > 0 ? 'STORED_SOURCE'
        : exactProfiles[0].inlineInputAllowed ? 'INLINE' : 'STORED_SOURCE');
    }).catch((failure) => {
      if (request !== catalogRequest.current || requestedScopeKey !== currentScope.current) return;
      setError(failure instanceof Error ? failure.message : 'Не удалось получить серверные профили и материалы');
    }).finally(() => {
      if (request === catalogRequest.current && requestedScopeKey === currentScope.current) {
        setLoadingCatalogs(false);
      }
    });
    return () => { catalogRequest.current += 1; };
    // Объект области может меняться, но повтор нужен только при изменении точных координат.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [client, exactScopeKey, reloadSequence]);

  const invalidate = () => {
    ++captureRequest.current;
    setCapture(null);
    setError('');
    setLoadingCapture(false);
    pending.current = null;
    capturedFingerprint.current = '';
    callback.current([]);
  };

  const prepare = async () => {
    const profile = selectedProfile;
    if (!profile) {
      setError('Выберите серверный профиль безопасной среды');
      return;
    }
    let requestWithoutKey: J5SecurityContextRequestWithoutKey;
    let expectedSourceId: string | null;
    let expectedSourceLabel: string;
    try {
      if (mode === 'STORED_SOURCE') {
        if (!selectedSource) throw new Error('Выберите сохранённый серверный материал');
        requestWithoutKey = { profileId: profile.profileId, mode, sourceId: selectedSource.sourceId };
        expectedSourceId = selectedSource.sourceId;
        expectedSourceLabel = selectedSource.label;
      } else {
        if (!profile.inlineInputAllowed) throw new Error('Выбранный серверный профиль не разрешает ручной ввод материалов');
        const label = text(sourceLabel, 240);
        if (!label) throw new Error('Укажите понятное название комплекта материалов');
        if (containsForbiddenText(label)) {
          throw new Error('Название комплекта не должно содержать адрес исполнителя или секрет');
        }
        requestWithoutKey = {
          profileId: profile.profileId,
          mode,
          sourceLabel: label,
          openApi: parseOpenApi(openApiJson),
          code: parseCode(codeJson),
          accessPolicy: parseAccessPolicy(accessPolicyJson),
        };
        expectedSourceId = null;
        expectedSourceLabel = label;
      }
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Проверьте исходные материалы J5');
      return;
    }
    const fingerprint = JSON.stringify([exactScopeKey, requestWithoutKey]);
    if (capture && capturedFingerprint.current === fingerprint) return;
    if (!pending.current || pending.current.fingerprint !== fingerprint) {
      pending.current = {
        fingerprint,
        request: {
          ...requestWithoutKey,
          idempotencyKey: `j5-security-context-${uuidv4()}`,
        } as J5SecurityContextRequest,
      };
    }
    const operation = ++captureRequest.current;
    const requestedScopeKey = exactScopeKey;
    setLoadingCapture(true);
    setError('');
    try {
      const response = await client.createJ5SecurityContext(scope, pending.current.request);
      if (operation !== captureRequest.current || requestedScopeKey !== currentScope.current) return;
      const exact = validateCapture(
        response, scope, profile, mode, expectedSourceId, expectedSourceLabel,
      );
      setCapture(exact);
      capturedFingerprint.current = fingerprint;
      pending.current = null;
      callback.current(exact.contextClaims);
    } catch (failure) {
      if (operation !== captureRequest.current || requestedScopeKey !== currentScope.current) return;
      setError(failure instanceof Error ? failure.message : 'Не удалось подготовить исходные материалы J5');
    } finally {
      if (operation === captureRequest.current && requestedScopeKey === currentScope.current) {
        setLoadingCapture(false);
      }
    }
  };

  return (
    <section className={styles.card} aria-label="Исходные материалы проверки API и доступа J5">
      <div className={styles.cardTitle}>
        <ShieldCheck size={18} />
        <div>
          <h3>Что проверять в API и правилах доступа?</h3>
          <span>Сервер подготовит четыре неизменяемых материала и сам добавит разрешённую изолированную среду.</span>
        </div>
      </div>
      <div className={styles.approvalActions}>
        <button
          type="button"
          className={styles.secondary}
          onClick={() => setReloadSequence((value) => value + 1)}
          disabled={disabled || loadingCatalogs || loadingCapture}
        >
          <RefreshCw size={15} /> {loadingCatalogs ? 'Получаем профили…' : 'Обновить профили и материалы'}
        </button>
      </div>
      <label className={styles.field}>
        <span>Серверный профиль безопасной среды</span>
        <select
          aria-label="Серверный профиль безопасной среды J5"
          value={profileId}
          onChange={(event) => {
            const next = profiles.find((profile) => profile.profileId === event.target.value);
            setProfileId(event.target.value);
            if (!next?.inlineInputAllowed) setMode('STORED_SOURCE');
            invalidate();
          }}
          disabled={disabled || loadingCatalogs || loadingCapture}
        >
          {profiles.map((profile) => <option key={profile.profileId} value={profile.profileId}>{profile.label}</option>)}
        </select>
      </label>
      <fieldset className={styles.intentPicker} disabled={disabled || loadingCatalogs || loadingCapture}>
        <legend>Источник описания API, кода и правил</legend>
        <label className={mode === 'STORED_SOURCE' ? styles.intentActive : styles.intent}>
          <input
            type="radio"
            name="j5-source-mode"
            checked={mode === 'STORED_SOURCE'}
            onChange={() => { setMode('STORED_SOURCE'); invalidate(); }}
          />
          <span><strong>Сохранённый материал</strong><small>Сервер прочитает ранее зарегистрированный комплект.</small></span>
        </label>
        <label className={mode === 'INLINE' ? styles.intentActive : styles.intent}>
          <input
            type="radio"
            name="j5-source-mode"
            checked={mode === 'INLINE'}
            disabled={!selectedProfile?.inlineInputAllowed}
            onChange={() => { setMode('INLINE'); invalidate(); }}
          />
          <span><strong>Ввести JSON вручную</strong><small>Доступно только в разрешающем это серверном профиле.</small></span>
        </label>
      </fieldset>
      {mode === 'STORED_SOURCE' ? (
        <label className={styles.field}>
          <span>Сохранённый комплект материалов</span>
          <select
            aria-label="Сохранённый комплект материалов J5"
            value={sourceId}
            onChange={(event) => { setSourceId(event.target.value); invalidate(); }}
            disabled={disabled || loadingCatalogs || loadingCapture}
          >
            <option value="">Выберите материал</option>
            {sources.map((source) => (
              <option key={source.sourceId} value={source.sourceId}>
                {source.label} · {new Date(source.observedAt).toLocaleString('ru-RU')}
              </option>
            ))}
          </select>
        </label>
      ) : (
        <>
          <label className={styles.field}>
            <span>Название комплекта материалов</span>
            <input
              aria-label="Название комплекта материалов J5"
              value={sourceLabel}
              onChange={(event) => { setSourceLabel(event.target.value); invalidate(); }}
              disabled={disabled || loadingCapture}
            />
          </label>
          <label className={styles.field}>
            <span>Описание API — JSON с specificationId, specificationVersion и endpoints</span>
            <textarea
              aria-label="Описание API JSON J5"
              value={openApiJson}
              onChange={(event) => { setOpenApiJson(event.target.value); invalidate(); }}
              disabled={disabled || loadingCapture}
            />
          </label>
          <label className={styles.field}>
            <span>Снимок кода — JSON с repositoryId, commitHash и files</span>
            <textarea
              aria-label="Снимок кода JSON J5"
              value={codeJson}
              onChange={(event) => { setCodeJson(event.target.value); invalidate(); }}
              disabled={disabled || loadingCapture}
            />
          </label>
          <label className={styles.field}>
            <span>Правила доступа — JSON с rules и unknownOperationIds</span>
            <textarea
              aria-label="Правила доступа JSON J5"
              value={accessPolicyJson}
              onChange={(event) => { setAccessPolicyJson(event.target.value); invalidate(); }}
              disabled={disabled || loadingCapture}
            />
          </label>
          <p className={styles.note}>
            Не вводите адрес исполнителя, логины, пароли, ключи и идентификаторы артефактов: их определяет сервер.
          </p>
        </>
      )}
      <button
        type="button"
        className={styles.secondary}
        onClick={() => { void prepare(); }}
        disabled={disabled || loadingCatalogs || loadingCapture || !selectedProfile}
      >
        <FileCheck2 size={15} /> {loadingCapture ? 'Проверяем материалы…'
          : capture ? 'Четыре материала готовы' : 'Проверить и сохранить материалы'}
      </button>
      {capture && (
        <div className={styles.approvalSummary} role="status">
          <strong>Материалы J5 подготовлены</strong>
          <span>Профиль: {capture.profile.label}</span>
          <span>Источник: {capture.sourceLabel}</span>
          <span>Подтверждено четыре материала: API, код, правила доступа и разрешённая среда.</span>
        </div>
      )}
      {mode === 'STORED_SOURCE' && sources.length === 0 && !loadingCatalogs && (
        <div className={styles.warning} role="status">
          Для этой области нет сохранённых материалов. Выберите профиль, разрешающий ручной ввод, либо зарегистрируйте источник на сервере.
        </div>
      )}
      {error && <div className={styles.error} role="alert">{error}</div>}
    </section>
  );
};

export default J5SecurityContextForm;
