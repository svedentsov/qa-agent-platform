import React, { useEffect, useMemo, useRef, useState } from 'react';
import { ListChecks, RefreshCw, ShieldCheck } from 'lucide-react';
import { v4 as uuidv4 } from 'uuid';
import type {
  ContextClaim,
  CreateJ7ReleaseContextRequest,
  J7JourneySource,
  J7ReleaseContextCaptureView,
  J7SourceRunOption,
  QaAssistantClient,
  QaAssistantScope,
} from './types';
import styles from './QaAssistantPanel.module.css';

export const J7_JOURNEY_SOURCES: J7JourneySource[] = [
  'J1_REQUIREMENTS',
  'J2_REGRESSION',
  'J3_DEFECT_RETEST',
  'J5_SECURITY',
  'J6_TEST_DATA',
];

const fallbackSourceLabels: Record<J7JourneySource, string> = {
  J1_REQUIREMENTS: 'J1 — требования и тесты',
  J2_REGRESSION: 'J2 — влияние изменений и регрессия',
  J3_DEFECT_RETEST: 'J3 — разбор дефекта и повторная проверка',
  J5_SECURITY: 'J5 — проверка безопасности',
  J6_TEST_DATA: 'J6 — безопасные тестовые данные',
};

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const ZERO_UUID = '00000000-0000-0000-0000-000000000000';
const HASH_PATTERN = /^[0-9a-f]{64}$/;
const REVISION_PATTERN = /^(?:[0-9a-f]{40}|[0-9a-f]{64})$/;
const TOKEN_PATTERN = /^[A-Za-z0-9][A-Za-z0-9._:/-]*$/;

const exactUuid = (value?: string | null) => Boolean(
  value && value !== ZERO_UUID && UUID_PATTERN.test(value),
);

const exactDate = (value?: string | null) => (
  value ? Date.parse(value) : Number.NaN
);

const contextFailureMessage = (failure: unknown, fallback: string) => {
  const raw = failure instanceof Error ? failure.message : fallback;
  if (raw.includes('J7_RELEASE_CONTEXT_SOURCE_RUNS_DUPLICATED')) {
    return 'Сервер обнаружил один и тот же запуск в разных частях J1–J6. Обновите список.';
  }
  if (raw.includes('J7_RELEASE_CONTEXT_SOURCE_RUNS_INVALID')
    || raw.includes('J7_RELEASE_CONTEXT_SOURCE_BINDING_MISMATCH')) {
    return 'Один из выбранных запусков больше не допущен к выпуску. Обновите список J1–J6.';
  }
  if (raw.includes('J7_RELEASE_CONTEXT_TRUSTED_ACTOR_REQUIRED')) {
    return 'Сервер не подтвердил учётную запись пользователя для фиксации выпуска.';
  }
  if (raw.includes('J7_RELEASE_CONTEXT_CAPTURE_NOT_FOUND')) {
    return 'Сохранённый снимок выпуска больше не найден. Создайте новый снимок.';
  }
  return raw;
};

const emptySelection = (): Record<J7JourneySource, string> => ({
  J1_REQUIREMENTS: '',
  J2_REGRESSION: '',
  J3_DEFECT_RETEST: '',
  J5_SECURITY: '',
  J6_TEST_DATA: '',
});

const validateEligibleRuns = (value: J7SourceRunOption[]) => {
  if (!Array.isArray(value)) {
    throw new Error('Сервер не вернул список завершённых запусков пяти источников J1, J2, J3, J5 и J6');
  }
  const seen = new Set<string>();
  value.forEach((option) => {
    const startedAt = exactDate(option?.startedAt);
    const completedAt = exactDate(option?.completedAt);
    if (!option
      || !J7_JOURNEY_SOURCES.includes(option.source)
      || !option.sourceLabel?.trim()
      || !exactUuid(option.runId)
      || !Number.isFinite(startedAt)
      || !Number.isFinite(completedAt)
      || completedAt < startedAt
      || seen.has(option.runId)) {
      throw new Error('Сервер вернул повреждённый или повторяющийся запуск пяти источников J1, J2, J3, J5 и J6');
    }
    seen.add(option.runId);
  });
  J7_JOURNEY_SOURCES.forEach((source) => {
    const labels = new Set(value
      .filter((option) => option.source === source)
      .map((option) => option.sourceLabel.trim()));
    if (labels.size > 1) {
      throw new Error('Сервер вернул противоречивые названия источника пяти источников J1, J2, J3, J5 и J6');
    }
  });
  return [...value].sort((left, right) => (
    J7_JOURNEY_SOURCES.indexOf(left.source) - J7_JOURNEY_SOURCES.indexOf(right.source)
    || exactDate(right.completedAt) - exactDate(left.completedAt)
  ));
};

const validateCapture = (
  capture: J7ReleaseContextCaptureView,
  scope: QaAssistantScope,
  request: CreateJ7ReleaseContextRequest,
  options: J7SourceRunOption[],
  expectedCaptureId?: string,
) => {
  const createdAt = exactDate(capture?.createdAt);
  const completedAt = exactDate(capture?.completedAt);
  const asOf = exactDate(capture?.asOf);
  const selected = Array.isArray(capture?.sourceRuns) ? capture.sourceRuns : [];
  const claims = Array.isArray(capture?.contextClaims) ? capture.contextClaims : [];
  const expectedKinds = ['QUALITY_EVIDENCE', 'RELEASE_CANDIDATE'];
  const actualKinds = claims.map((claim) => claim.kind).sort();
  const expectedRuns = J7_JOURNEY_SOURCES.map((source) => `${source}:${request.sourceRuns[source]}`)
    .sort().join('|');
  const actualRuns = selected.map((sourceRun) => `${sourceRun.source}:${sourceRun.runId}`)
    .sort().join('|');
  const selectedIds = selected.map((sourceRun) => sourceRun.runId);
  const matchingTimes = selected.every((sourceRun) => {
    const option = options.find((item) => item.source === sourceRun.source
      && item.runId === sourceRun.runId);
    return option
      && Number.isFinite(exactDate(sourceRun.completedAt))
      && exactDate(option.completedAt) === exactDate(sourceRun.completedAt);
  });

  if (!capture
    || !exactUuid(capture.captureId)
    || (expectedCaptureId && capture.captureId !== expectedCaptureId)
    || capture.workspaceId !== scope.workspaceId
    || capture.releaseId !== request.releaseId
    || capture.releaseVersion !== request.releaseVersion
    || capture.candidateId !== request.candidateId
    || capture.environment !== request.environment
    || !REVISION_PATTERN.test(capture.sourceRevision)
    || !HASH_PATTERN.test(capture.sourceReceiptSetHash)
    || !capture.requestedBy?.trim()
    || !Number.isFinite(asOf)
    || !Number.isFinite(createdAt)
    || !Number.isFinite(completedAt)
    || capture.asOf !== capture.createdAt
    || asOf !== createdAt
    || completedAt < createdAt
    || selected.length !== J7_JOURNEY_SOURCES.length
    || new Set(selected.map((item) => item.source)).size !== J7_JOURNEY_SOURCES.length
    || new Set(selectedIds).size !== J7_JOURNEY_SOURCES.length
    || actualRuns !== expectedRuns
    || !matchingTimes
    || selected.some((sourceRun) => exactDate(sourceRun.completedAt) > asOf)
    || claims.length !== 2
    || actualKinds.join('|') !== expectedKinds.join('|')
    || claims.some((claim) => claim.schemaVersion !== 1
      || !exactUuid(claim.artifactRef)
      || !exactUuid(claim.evidenceReceiptRef)
      || claim.artifactRef === claim.evidenceReceiptRef)
    || new Set(claims.flatMap((claim) => [
      claim.artifactRef, claim.evidenceReceiptRef,
    ])).size !== 4) {
    throw new Error('Сервер не подтвердил точный снимок кандидата и доказательств J7');
  }
  return capture;
};

export interface J7ReleaseContextFormProps {
  scope: QaAssistantScope;
  client: QaAssistantClient;
  disabled: boolean;
  onContextChange: (claims: ContextClaim[]) => void;
}

/** Подготавливает RELEASE_CANDIDATE и QUALITY_EVIDENCE без ручного ввода UUID. */
export const J7ReleaseContextForm: React.FC<J7ReleaseContextFormProps> = ({
  scope,
  client,
  disabled,
  onContextChange,
}) => {
  const [releaseId, setReleaseId] = useState('release-1');
  const [releaseVersion, setReleaseVersion] = useState('1.0.0');
  const [candidateId, setCandidateId] = useState('candidate-1');
  const [environment, setEnvironment] = useState('staging');
  const [options, setOptions] = useState<J7SourceRunOption[]>([]);
  const [selectedRuns, setSelectedRuns] = useState<Record<J7JourneySource, string>>(
    emptySelection,
  );
  const [capture, setCapture] = useState<J7ReleaseContextCaptureView | null>(null);
  const [loadingRuns, setLoadingRuns] = useState(false);
  const [loadingCapture, setLoadingCapture] = useState(false);
  const [error, setError] = useState('');
  const pendingRequest = useRef<{
    fingerprint: string;
    request: CreateJ7ReleaseContextRequest;
  } | null>(null);
  const mounted = useRef(true);
  const runsGeneration = useRef(0);
  const captureGeneration = useRef(0);

  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      runsGeneration.current += 1;
      captureGeneration.current += 1;
    };
  }, []);

  const grouped = useMemo(() => Object.fromEntries(J7_JOURNEY_SOURCES.map((source) => [
    source, options.filter((option) => option.source === source),
  ])) as Record<J7JourneySource, J7SourceRunOption[]>, [options]);

  const selectionReady = J7_JOURNEY_SOURCES.every((source) => (
    selectedRuns[source]
    && grouped[source].some((option) => option.runId === selectedRuns[source])
  ))
    && new Set(Object.values(selectedRuns)).size === J7_JOURNEY_SOURCES.length;

  const invalidate = () => {
    captureGeneration.current += 1;
    setCapture(null);
    setError('');
    pendingRequest.current = null;
    onContextChange([]);
  };

  const loadRuns = async () => {
    const generation = ++runsGeneration.current;
    captureGeneration.current += 1;
    setLoadingRuns(true);
    setLoadingCapture(false);
    setError('');
    setCapture(null);
    setOptions([]);
    setSelectedRuns(emptySelection());
    pendingRequest.current = null;
    onContextChange([]);
    try {
      const response = await client.listJ7EligibleRuns(scope);
      if (!mounted.current || generation !== runsGeneration.current) return;
      const exact = validateEligibleRuns(response);
      const next = emptySelection();
      const used = new Set<string>();
      J7_JOURNEY_SOURCES.forEach((source) => {
        const option = exact.find((item) => item.source === source && !used.has(item.runId));
        if (option) {
          next[source] = option.runId;
          used.add(option.runId);
        }
      });
      setOptions(exact);
      setSelectedRuns(next);
    } catch (failure) {
      if (!mounted.current || generation !== runsGeneration.current) return;
      setOptions([]);
      setSelectedRuns(emptySelection());
      setError(contextFailureMessage(
        failure, 'Не удалось получить допущенные сервером завершённые запуски пяти источников',
      ));
    } finally {
      if (mounted.current && generation === runsGeneration.current) setLoadingRuns(false);
    }
  };

  useEffect(() => {
    void loadRuns();
    // Список привязан к закреплённой сервером рабочей области.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [scope.workspaceId, scope.sessionId, scope.tenantId, scope.projectId]);

  const changeMetadata = (setter: (value: string) => void, value: string) => {
    setter(value);
    invalidate();
  };

  const changeRun = (source: J7JourneySource, runId: string) => {
    setSelectedRuns((current) => ({ ...current, [source]: runId }));
    invalidate();
  };

  const prepare = async () => {
    const exactReleaseId = releaseId.trim();
    const exactVersion = releaseVersion.trim();
    const exactCandidate = candidateId.trim();
    const exactEnvironment = environment.trim();
    const tokens: Array<[string, string, number]> = [
      ['Идентификатор выпуска', exactReleaseId, 160],
      ['Версия выпуска', exactVersion, 120],
      ['Кандидат', exactCandidate, 160],
      ['Среда', exactEnvironment, 80],
    ];
    const invalid = tokens.find(([, value, maximum]) => (
      !TOKEN_PATTERN.test(value) || value.length > maximum
    ));
    if (invalid) {
      setError(`${invalid[0]} должен начинаться с буквы или цифры и содержать только безопасные знаки`);
      return;
    }
    if (!selectionReady) {
      setError('Нужно выбрать ровно по одному разному завершённому запуску для каждого из пяти источников J1, J2, J3, J5 и J6');
      return;
    }
    const request: CreateJ7ReleaseContextRequest = {
      releaseId: exactReleaseId,
      releaseVersion: exactVersion,
      candidateId: exactCandidate,
      environment: exactEnvironment,
      sourceRuns: { ...selectedRuns },
      idempotencyKey: '',
    };
    const fingerprint = JSON.stringify([
      exactReleaseId, exactVersion, exactCandidate, exactEnvironment, selectedRuns,
    ]);
    if (!pendingRequest.current || pendingRequest.current.fingerprint !== fingerprint) {
      pendingRequest.current = {
        fingerprint,
        request: {
          ...request,
          idempotencyKey: `j7-release-context-${uuidv4()}`,
        },
      };
    }
    const exactRequest = pendingRequest.current.request;
    const generation = ++captureGeneration.current;
    setLoadingCapture(true);
    setError('');
    try {
      const response = capture
        ? await client.findJ7ReleaseContextCapture(scope, capture.captureId)
        : await client.createJ7ReleaseContextCapture(scope, exactRequest);
      if (!mounted.current || generation !== captureGeneration.current) return;
      const exact = validateCapture(
        response, scope, exactRequest, options, capture?.captureId,
      );
      setCapture(exact);
      onContextChange(exact.contextClaims);
      pendingRequest.current = null;
    } catch (failure) {
      if (!mounted.current || generation !== captureGeneration.current) return;
      setError(contextFailureMessage(failure, 'Не удалось подготовить точный снимок выпуска J7'));
    } finally {
      if (mounted.current && generation === captureGeneration.current) setLoadingCapture(false);
    }
  };

  return (
    <section className={styles.card} aria-label="Подготовка оценки выпуска J7">
      <div className={styles.cardTitle}>
        <ListChecks size={18} />
        <div>
          <h3>Какой выпуск оценить?</h3>
          <span>
            Выберите только завершённые запуски, которые сервер допустил для текущей рабочей области.
            Служебные ссылки и доказательства сервер создаст сам.
          </span>
        </div>
      </div>
      <div className={styles.approvalActions}>
        <button
          type="button"
          className={styles.secondary}
          onClick={loadRuns}
          disabled={disabled || loadingRuns || loadingCapture}
        >
          <RefreshCw size={15} /> {loadingRuns ? 'Получаем завершённые запуски…' : 'Обновить список пяти источников'}
        </button>
      </div>
      <div className={styles.question}>
        <label>
          <span>Идентификатор выпуска</span>
          <input
            aria-label="Идентификатор выпуска"
            value={releaseId}
            onChange={(event) => changeMetadata(setReleaseId, event.target.value)}
            disabled={disabled || loadingCapture}
          />
        </label>
        <label>
          <span>Версия выпуска</span>
          <input
            aria-label="Версия выпуска"
            value={releaseVersion}
            onChange={(event) => changeMetadata(setReleaseVersion, event.target.value)}
            disabled={disabled || loadingCapture}
          />
        </label>
        <label>
          <span>Кандидат на выпуск</span>
          <input
            aria-label="Кандидат на выпуск"
            value={candidateId}
            onChange={(event) => changeMetadata(setCandidateId, event.target.value)}
            disabled={disabled || loadingCapture}
          />
        </label>
        <label>
          <span>Среда кандидата</span>
          <input
            aria-label="Среда кандидата"
            value={environment}
            onChange={(event) => changeMetadata(setEnvironment, event.target.value)}
            disabled={disabled || loadingCapture}
          />
        </label>
      </div>
      {J7_JOURNEY_SOURCES.map((source) => {
        const sourceOptions = grouped[source] || [];
        const serverLabel = sourceOptions[0]?.sourceLabel || fallbackSourceLabels[source];
        return (
          <label className={styles.field} key={source}>
            <span>{serverLabel}</span>
            <select
              aria-label={`Завершённый запуск ${source.slice(0, 2)}`}
              value={selectedRuns[source]}
              onChange={(event) => changeRun(source, event.target.value)}
              disabled={disabled || loadingRuns || loadingCapture || sourceOptions.length === 0}
            >
              {sourceOptions.length === 0 && <option value="">Нет допущенных завершённых запусков</option>}
              {sourceOptions.map((option) => (
                <option key={option.runId} value={option.runId}>
                  Завершён {new Date(option.completedAt).toLocaleString('ru-RU')}
                </option>
              ))}
            </select>
            {sourceOptions.length === 0 && !loadingRuns && (
              <em className={styles.note}>Сценарий пока нельзя включить в оценку выпуска.</em>
            )}
          </label>
        );
      })}
      {!selectionReady && !loadingRuns && (
        <div className={styles.warning} role="status">
          Для оценки нужны пять разных завершённых запусков: по одному для J1, J2, J3, J5 и J6.
        </div>
      )}
      <button
        type="button"
        className={styles.secondary}
        onClick={prepare}
        disabled={disabled || loadingRuns || loadingCapture || !selectionReady}
      >
        <ShieldCheck size={15} /> {loadingCapture
          ? 'Фиксируем снимок выпуска…'
          : capture
            ? 'Перепроверить снимок выпуска'
            : 'Проверить и сохранить выпуск'}
      </button>
      {capture && (
        <div className={styles.approvalSummary} role="status">
          <strong>Снимок выпуска и доказательств сохранён</strong>
          <span>Выпуск: {capture.releaseId} · версия {capture.releaseVersion}</span>
          <span>Кандидат: {capture.candidateId} · среда {capture.environment}</span>
          <span>Состояние данных на: {new Date(capture.asOf).toLocaleString('ru-RU')}</span>
          <span>Версия исходных материалов: <code>{capture.sourceRevision}</code></span>
          <span>Два проверенных контекста автоматически добавятся в план и запуск J7.</span>
        </div>
      )}
      {error && <div className={styles.error} role="alert">{error}</div>}
    </section>
  );
};

export default J7ReleaseContextForm;
