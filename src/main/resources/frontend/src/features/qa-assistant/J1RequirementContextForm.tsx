import React, { useEffect, useMemo, useRef, useState } from 'react';
import { FileText, Plus, RefreshCw, ShieldCheck, Trash2 } from 'lucide-react';
import { v4 as uuidv4 } from 'uuid';
import type {
  ContextClaim,
  CreateJ1RequirementContextRequest,
  J1AcceptanceCriterion,
  J1ApprovedRequirementOption,
  J1ManualAcceptanceCriterion,
  J1RequirementContextCaptureView,
  J1RequirementView,
  QaAssistantClient,
  QaAssistantScope,
} from './types';
import styles from './QaAssistantPanel.module.css';

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const ZERO_UUID = '00000000-0000-0000-0000-000000000000';
const HASH_PATTERN = /^[0-9a-f]{64}$/;
const STABLE_KEY_PATTERN = /^[A-Za-z0-9][A-Za-z0-9._:-]{0,119}$/;

type SourceMode = 'APPROVED_REQUIREMENT' | 'MANUAL_INPUT';
type EditorCriterion = J1ManualAcceptanceCriterion & { editorId: string };

const scopeKey = (scope: QaAssistantScope) => [
  scope.tenantId, scope.projectId, scope.sessionId, scope.workspaceId,
].join('|');

const createCriterion = (): EditorCriterion => ({
  editorId: uuidv4(),
  statement: '',
  verifiable: true,
});

const exactUuid = (value?: string | null) => Boolean(
  value && value !== ZERO_UUID && UUID_PATTERN.test(value),
);

const exactDate = (value?: string | null) => (value ? Date.parse(value) : Number.NaN);

const exactText = (value: unknown, maximum: number) => (
  typeof value === 'string'
  && value.length > 0
  && value.length <= maximum
  && value === value.trim()
);

const exactOptionalText = (value: unknown, maximum: number) => (
  typeof value === 'string'
  && value.length <= maximum
  && value === value.trim()
);

const exactTextList = (value: unknown, maximumItems: number, maximumLength: number) => {
  if (!Array.isArray(value) || value.length > maximumItems) return false;
  if (value.some((item) => !exactText(item, maximumLength))) return false;
  return new Set(value).size === value.length;
};

const exactCriteria = (value: unknown) => {
  if (!Array.isArray(value) || value.length > 256) return false;
  if (value.some((criterion) => (
    !criterion
    || typeof criterion !== 'object'
    || !STABLE_KEY_PATTERN.test((criterion as J1AcceptanceCriterion).criterionId || '')
    || !exactText((criterion as J1AcceptanceCriterion).statement, 4_000)
    || typeof (criterion as J1AcceptanceCriterion).verifiable !== 'boolean'
  ))) return false;
  return new Set(value.map((criterion) => criterion.criterionId)).size === value.length;
};

const validateApprovedRequirements = (value: J1ApprovedRequirementOption[]) => {
  if (!Array.isArray(value)) {
    throw new Error('Сервер не вернул список утверждённых требований');
  }
  const ids = new Set<string>();
  value.forEach((option) => {
    const approvedAt = exactDate(option?.approvedAt);
    const updatedAt = exactDate(option?.updatedAt);
    const reasonIsConsistent = option?.canUse
      ? option.unavailableReason === ''
      : exactText(option?.unavailableReason, 1_000);
    if (!option
      || !exactUuid(option.requirementId)
      || ids.has(option.requirementId)
      || !exactText(option.title, 500)
      || !exactText(option.statement, 20_000)
      || !exactText(option.type, 50)
      || !exactText(option.priority, 20)
      || !exactOptionalText(option.sourceType, 30)
      || !exactOptionalText(option.sourceReference, 1_000)
      || !exactText(option.approvedBy, 255)
      || !Number.isFinite(approvedAt)
      || !Number.isFinite(updatedAt)
      || updatedAt < approvedAt
      || !exactCriteria(option.acceptanceCriteria)
      || (option.canUse && option.acceptanceCriteria.length === 0)
      || !exactTextList(option.businessRules, 256, 4_000)
      || !exactTextList(option.openQuestions, 128, 4_000)
      || !exactTextList(option.sourceReferences, 256, 1_000)
      || typeof option.canUse !== 'boolean'
      || !reasonIsConsistent) {
      throw new Error('Сервер вернул повреждённое или противоречивое утверждённое требование');
    }
    ids.add(option.requirementId);
  });
  return [...value];
};

const validateRequirement = (requirement: J1RequirementView) => {
  if (!requirement
    || !exactUuid(requirement.requirementId)
    || !exactText(requirement.title, 500)
    || !exactText(requirement.statement, 20_000)
    || !exactCriteria(requirement.acceptanceCriteria)
    || !exactTextList(requirement.businessRules, 256, 4_000)
    || !exactTextList(requirement.openQuestions, 128, 4_000)
    || !exactTextList(requirement.sourceReferences, 256, 1_000)) {
    throw new Error('Сервер вернул повреждённый снимок требования J1');
  }
  return requirement;
};

const sameStringList = (left: string[], right: string[]) => (
  left.length === right.length && left.every((value, index) => value === right[index])
);

const sameCriteria = (
  actual: J1AcceptanceCriterion[],
  expected: J1AcceptanceCriterion[],
) => actual.length === expected.length && actual.every((criterion, index) => (
  criterion.criterionId === expected[index].criterionId
  && criterion.statement === expected[index].statement
  && criterion.verifiable === expected[index].verifiable
));

const validateCapture = (
  capture: J1RequirementContextCaptureView,
  scope: QaAssistantScope,
  request: CreateJ1RequirementContextRequest,
  approvedOption?: J1ApprovedRequirementOption,
  expectedCaptureId?: string,
) => {
  const requirement = validateRequirement(capture?.requirement);
  const claim = capture?.contextClaim;
  const sourceMatches = request.source.kind === 'APPROVED_REQUIREMENT'
    ? capture.sourceKind === 'APPROVED_REQUIREMENT'
      && capture.sourceRequirementId === request.source.requirementId
      && approvedOption?.requirementId === request.source.requirementId
    : capture.sourceKind === 'MANUAL_INPUT' && capture.sourceRequirementId == null;

  let contentMatches = false;
  if (request.source.kind === 'APPROVED_REQUIREMENT' && approvedOption) {
    contentMatches = requirement.requirementId === approvedOption.requirementId
      && requirement.title === approvedOption.title
      && requirement.statement === approvedOption.statement
      && sameCriteria(requirement.acceptanceCriteria, approvedOption.acceptanceCriteria)
      && sameStringList(requirement.businessRules, approvedOption.businessRules)
      && sameStringList(requirement.openQuestions, approvedOption.openQuestions)
      && sameStringList(requirement.sourceReferences, approvedOption.sourceReferences);
  } else if (request.source.kind === 'MANUAL_INPUT') {
    const expectedCriteria = request.source.acceptanceCriteria.map((criterion, index) => ({
      criterionId: `AC-${String(index + 1).padStart(3, '0')}`,
      ...criterion,
    }));
    contentMatches = requirement.title === request.source.title
      && requirement.statement === request.source.statement
      && sameCriteria(requirement.acceptanceCriteria, expectedCriteria)
      && sameStringList(requirement.businessRules, request.source.businessRules)
      && sameStringList(requirement.openQuestions, request.source.openQuestions)
      && sameStringList(requirement.sourceReferences, request.source.sourceReferences);
  }

  if (!capture
    || !exactUuid(capture.captureId)
    || (expectedCaptureId && capture.captureId !== expectedCaptureId)
    || capture.workspaceId !== scope.workspaceId
    || !sourceMatches
    || !contentMatches
    || !exactText(capture.requestedBy, 160)
    || !HASH_PATTERN.test(capture.artifactHash)
    || !claim
    || claim.kind !== 'REQUIREMENT_SNAPSHOT'
    || claim.schemaVersion !== 1
    || !exactUuid(claim.artifactRef)
    || !exactUuid(claim.evidenceReceiptRef)
    || claim.artifactRef === claim.evidenceReceiptRef
    || claim.artifactRef === capture.captureId
    || claim.evidenceReceiptRef === capture.captureId
    || !Number.isFinite(exactDate(capture.capturedAt))
    || typeof capture.createdNew !== 'boolean') {
    throw new Error('Сервер не подтвердил точный снимок требования J1');
  }
  return capture;
};

const parseLines = (
  raw: string,
  label: string,
  maximumItems: number,
  maximumLength: number,
) => {
  const values = raw.split(/\r?\n/).map((value) => value.trim()).filter(Boolean);
  if (values.length > maximumItems) {
    throw new Error(`${label}: допускается не больше ${maximumItems} строк`);
  }
  if (values.some((value) => value.length > maximumLength)) {
    throw new Error(`${label}: одна из строк слишком длинная`);
  }
  if (new Set(values).size !== values.length) {
    throw new Error(`${label}: одинаковые строки нужно убрать`);
  }
  return values;
};

const contextFailureMessage = (failure: unknown, fallback: string) => {
  const raw = failure instanceof Error ? failure.message : fallback;
  if (raw.includes('J1_APPROVED_REQUIREMENT_NOT_AVAILABLE')) {
    return 'Выбранное утверждённое требование больше недоступно. Обновите список.';
  }
  if (raw.includes('J1_APPROVED_REQUIREMENT_NOT_READY')) {
    return 'Выбранное требование ещё нельзя использовать. Обновите список или введите требование вручную.';
  }
  if (raw.includes('J1_REQUIREMENT_TRUSTED_ACTOR_REQUIRED')) {
    return 'Сервер не подтвердил учётную запись пользователя для фиксации требования.';
  }
  if (raw.includes('J1_REQUIREMENT_CAPTURE_NOT_FOUND_OR_UNVERIFIED')) {
    return 'Сохранённый снимок требования не найден или не прошёл повторную проверку.';
  }
  return raw;
};

export interface J1RequirementContextFormProps {
  scope: QaAssistantScope;
  client: QaAssistantClient;
  disabled: boolean;
  onContextChange: (claim: ContextClaim | null) => void;
}

/** Создаёт серверный REQUIREMENT_SNAPSHOT без ручного ввода служебных UUID. */
export const J1RequirementContextForm: React.FC<J1RequirementContextFormProps> = ({
  scope,
  client,
  disabled,
  onContextChange,
}) => {
  const exactScopeKey = scopeKey(scope);
  const [mode, setMode] = useState<SourceMode>('APPROVED_REQUIREMENT');
  const [options, setOptions] = useState<J1ApprovedRequirementOption[]>([]);
  const [selectedRequirementId, setSelectedRequirementId] = useState('');
  const [title, setTitle] = useState('');
  const [statement, setStatement] = useState('');
  const [criteria, setCriteria] = useState<EditorCriterion[]>([createCriterion()]);
  const [businessRules, setBusinessRules] = useState('');
  const [openQuestions, setOpenQuestions] = useState('');
  const [sourceReferences, setSourceReferences] = useState('');
  const [capture, setCapture] = useState<J1RequirementContextCaptureView | null>(null);
  const [loadingOptions, setLoadingOptions] = useState(false);
  const [loadingCapture, setLoadingCapture] = useState(false);
  const [error, setError] = useState('');
  const pendingRequest = useRef<{
    fingerprint: string;
    request: CreateJ1RequirementContextRequest;
  } | null>(null);
  const mounted = useRef(true);
  const optionsGeneration = useRef(0);
  const captureGeneration = useRef(0);
  const currentScope = useRef(exactScopeKey);
  const catalogScope = useRef('');
  const callback = useRef(onContextChange);

  currentScope.current = exactScopeKey;
  callback.current = onContextChange;

  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      optionsGeneration.current += 1;
      captureGeneration.current += 1;
    };
  }, []);

  const selectedOption = useMemo(() => options.find(
    (option) => option.requirementId === selectedRequirementId,
  ) || null, [options, selectedRequirementId]);
  const unavailableOptions = useMemo(() => options.filter((option) => !option.canUse), [options]);

  const invalidate = () => {
    captureGeneration.current += 1;
    setCapture(null);
    setError('');
    pendingRequest.current = null;
    callback.current(null);
  };

  const loadOptions = async () => {
    const generation = ++optionsGeneration.current;
    const requestedScopeKey = exactScopeKey;
    const requestedScope = { ...scope };
    captureGeneration.current += 1;
    catalogScope.current = '';
    setLoadingOptions(true);
    setLoadingCapture(false);
    setOptions([]);
    setSelectedRequirementId('');
    setCapture(null);
    setError('');
    pendingRequest.current = null;
    callback.current(null);
    try {
      const response = await client.listJ1ApprovedRequirements(requestedScope);
      if (!mounted.current || generation !== optionsGeneration.current
        || requestedScopeKey !== currentScope.current) return;
      const exact = validateApprovedRequirements(response);
      catalogScope.current = requestedScopeKey;
      setOptions(exact);
      setSelectedRequirementId(exact.find((option) => option.canUse)?.requirementId || '');
    } catch (failure) {
      if (!mounted.current || generation !== optionsGeneration.current
        || requestedScopeKey !== currentScope.current) return;
      setOptions([]);
      setSelectedRequirementId('');
      setError(contextFailureMessage(
        failure, 'Не удалось получить утверждённые требования текущего проекта',
      ));
    } finally {
      if (mounted.current && generation === optionsGeneration.current
        && requestedScopeKey === currentScope.current) setLoadingOptions(false);
    }
  };

  useEffect(() => {
    void loadOptions();
    // Список принадлежит точной серверной рабочей области.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [client, exactScopeKey]);

  const changeMode = (next: SourceMode) => {
    if (next === mode) return;
    setMode(next);
    invalidate();
  };

  const changeText = (setter: (value: string) => void, value: string) => {
    setter(value);
    invalidate();
  };

  const updateCriterion = (editorId: string, patch: Partial<J1ManualAcceptanceCriterion>) => {
    setCriteria((current) => current.map((criterion) => (
      criterion.editorId === editorId ? { ...criterion, ...patch } : criterion
    )));
    invalidate();
  };

  const removeCriterion = (editorId: string) => {
    setCriteria((current) => current.filter((criterion) => criterion.editorId !== editorId));
    invalidate();
  };

  const manualSource = () => {
    const exactTitle = title.trim();
    const exactStatement = statement.trim();
    if (!exactTitle || exactTitle.length > 500) {
      throw new Error('Название требования должно содержать от 1 до 500 знаков');
    }
    if (!exactStatement || exactStatement.length > 20_000) {
      throw new Error('Описание требования должно содержать от 1 до 20 000 знаков');
    }
    if (criteria.length < 1 || criteria.length > 256) {
      throw new Error('Добавьте хотя бы один критерий приёмки');
    }
    const exactCriteria = criteria.map((criterion) => ({
      statement: criterion.statement.trim(),
      verifiable: criterion.verifiable,
    }));
    if (exactCriteria.some((criterion) => (
      !criterion.statement || criterion.statement.length > 4_000
    ))) {
      throw new Error('Каждый критерий приёмки должен содержать от 1 до 4 000 знаков');
    }
    if (new Set(exactCriteria.map((criterion) => criterion.statement)).size !== exactCriteria.length) {
      throw new Error('Одинаковые критерии приёмки нужно убрать');
    }
    if (!exactCriteria.some((criterion) => criterion.verifiable)) {
      throw new Error('Хотя бы один критерий приёмки должен быть проверяемым');
    }
    return {
      kind: 'MANUAL_INPUT' as const,
      title: exactTitle,
      statement: exactStatement,
      acceptanceCriteria: exactCriteria,
      businessRules: parseLines(businessRules, 'Правила', 256, 4_000),
      openQuestions: parseLines(openQuestions, 'Открытые вопросы', 128, 4_000),
      sourceReferences: parseLines(sourceReferences, 'Ссылки на источники', 256, 1_000),
    };
  };

  const prepare = async () => {
    if (mode === 'APPROVED_REQUIREMENT' && catalogScope.current !== exactScopeKey) {
      setError('Дождитесь требований для текущей рабочей области');
      return;
    }
    let source: CreateJ1RequirementContextRequest['source'];
    let approvedOption: J1ApprovedRequirementOption | undefined;
    try {
      if (mode === 'APPROVED_REQUIREMENT') {
        if (!selectedOption?.canUse) {
          throw new Error('Выберите доступное утверждённое требование или введите его вручную');
        }
        approvedOption = selectedOption;
        source = {
          kind: 'APPROVED_REQUIREMENT',
          requirementId: selectedOption.requirementId,
        };
      } else {
        source = manualSource();
      }
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Проверьте поля требования');
      return;
    }

    const fingerprint = JSON.stringify([exactScopeKey, source]);
    if (!pendingRequest.current || pendingRequest.current.fingerprint !== fingerprint) {
      pendingRequest.current = {
        fingerprint,
        request: {
          source,
          idempotencyKey: `j1-requirement-context-${uuidv4()}`,
        },
      };
    }
    const exactRequest = pendingRequest.current.request;
    const generation = ++captureGeneration.current;
    const requestedScopeKey = exactScopeKey;
    const requestedScope = { ...scope };
    setLoadingCapture(true);
    setError('');
    try {
      const response = capture
        ? await client.findJ1RequirementContextCapture(requestedScope, capture.captureId)
        : await client.createJ1RequirementContextCapture(requestedScope, exactRequest);
      if (!mounted.current || generation !== captureGeneration.current
        || requestedScopeKey !== currentScope.current) return;
      const exact = validateCapture(
        response, requestedScope, exactRequest, approvedOption, capture?.captureId,
      );
      setCapture(exact);
      callback.current(exact.contextClaim);
      pendingRequest.current = null;
    } catch (failure) {
      if (!mounted.current || generation !== captureGeneration.current
        || requestedScopeKey !== currentScope.current) return;
      setError(contextFailureMessage(failure, 'Не удалось сохранить точный снимок требования J1'));
    } finally {
      if (mounted.current && generation === captureGeneration.current
        && requestedScopeKey === currentScope.current) setLoadingCapture(false);
    }
  };

  return (
    <section className={styles.card} aria-label="Подготовка требования J1">
      <div className={styles.cardTitle}>
        <FileText size={18} />
        <div>
          <h3>Какое требование нужно проверить?</h3>
          <span>
            Выберите утверждённое требование или заполните понятные поля вручную.
            Снимок и доказательство сервер создаст сам.
          </span>
        </div>
      </div>
      <div className={styles.approvalActions}>
        <button
          type="button"
          className={styles.secondary}
          aria-pressed={mode === 'APPROVED_REQUIREMENT'}
          onClick={() => changeMode('APPROVED_REQUIREMENT')}
          disabled={disabled || loadingCapture}
        >
          Выбрать утверждённое
        </button>
        <button
          type="button"
          className={styles.secondary}
          aria-pressed={mode === 'MANUAL_INPUT'}
          onClick={() => changeMode('MANUAL_INPUT')}
          disabled={disabled || loadingCapture}
        >
          Ввести вручную
        </button>
        <button
          type="button"
          className={styles.secondary}
          onClick={loadOptions}
          disabled={disabled || loadingOptions || loadingCapture}
        >
          <RefreshCw size={15} /> {loadingOptions ? 'Получаем требования…' : 'Обновить список'}
        </button>
      </div>

      {mode === 'APPROVED_REQUIREMENT' ? (
        <>
          <label className={styles.field}>
            <span>Утверждённое требование</span>
            <select
              aria-label="Утверждённое требование"
              value={selectedRequirementId}
              onChange={(event) => {
                setSelectedRequirementId(event.target.value);
                invalidate();
              }}
              disabled={disabled || loadingOptions || loadingCapture || options.length === 0}
            >
              {!selectedRequirementId && <option value="">Нет доступного требования</option>}
              {options.map((option) => (
                <option
                  key={option.requirementId}
                  value={option.requirementId}
                  disabled={!option.canUse}
                >
                  {option.title}{option.canUse ? '' : ` — ${option.unavailableReason}`}
                </option>
              ))}
            </select>
          </label>
          {selectedOption && (
            <div className={styles.approvalSummary} role="status">
              <strong>{selectedOption.title}</strong>
              <span>{selectedOption.statement}</span>
              <span>Тип: {selectedOption.type} · приоритет: {selectedOption.priority}</span>
              <span>
                Утвердил: {selectedOption.approvedBy} · {new Date(selectedOption.approvedAt).toLocaleString('ru-RU')}
              </span>
              <span>Критериев приёмки: {selectedOption.acceptanceCriteria.length}</span>
            </div>
          )}
          {unavailableOptions.length > 0 && (
            <div className={styles.warning} role="status">
              <strong>Пока нельзя использовать:</strong>
              {unavailableOptions.map((option) => (
                <span key={option.requirementId}>{option.title}: {option.unavailableReason}</span>
              ))}
            </div>
          )}
          {!loadingOptions && !options.some((option) => option.canUse) && (
            <p className={styles.note}>
              В проекте пока нет готового утверждённого требования. Перейдите к ручному вводу.
            </p>
          )}
        </>
      ) : (
        <>
          <div className={styles.question}>
            <label>
              <span>Название требования</span>
              <input
                aria-label="Название требования"
                value={title}
                maxLength={500}
                onChange={(event) => changeText(setTitle, event.target.value)}
                disabled={disabled || loadingCapture}
              />
            </label>
            <label>
              <span>Описание требования</span>
              <textarea
                aria-label="Описание требования"
                value={statement}
                maxLength={20_000}
                onChange={(event) => changeText(setStatement, event.target.value)}
                disabled={disabled || loadingCapture}
              />
            </label>
          </div>
          <strong>Критерии приёмки</strong>
          <p className={styles.note}>Нужен хотя бы один критерий, который можно однозначно проверить.</p>
          {criteria.map((criterion, index) => (
            <div className={styles.question} key={criterion.editorId}>
              <label>
                <span>Критерий {index + 1}</span>
                <textarea
                  aria-label={`Критерий приёмки ${index + 1}`}
                  value={criterion.statement}
                  maxLength={4_000}
                  onChange={(event) => updateCriterion(criterion.editorId, {
                    statement: event.target.value,
                  })}
                  disabled={disabled || loadingCapture}
                />
              </label>
              <label>
                <span>
                  <input
                    type="checkbox"
                    aria-label={`Критерий ${index + 1} проверяемый`}
                    checked={criterion.verifiable}
                    onChange={(event) => updateCriterion(criterion.editorId, {
                      verifiable: event.target.checked,
                    })}
                    disabled={disabled || loadingCapture}
                  /> Проверяемый
                </span>
              </label>
              <button
                type="button"
                className={styles.secondary}
                aria-label={`Удалить критерий ${index + 1}`}
                onClick={() => removeCriterion(criterion.editorId)}
                disabled={disabled || loadingCapture || criteria.length === 1}
              >
                <Trash2 size={14} /> Удалить
              </button>
            </div>
          ))}
          <div className={styles.approvalActions}>
            <button
              type="button"
              className={styles.secondary}
              onClick={() => {
                setCriteria((current) => [...current, createCriterion()]);
                invalidate();
              }}
              disabled={disabled || loadingCapture || criteria.length >= 256}
            >
              <Plus size={15} /> Добавить критерий
            </button>
          </div>
          <div className={styles.question}>
            <label>
              <span>Правила — по одному в строке</span>
              <textarea
                aria-label="Правила требования"
                value={businessRules}
                onChange={(event) => changeText(setBusinessRules, event.target.value)}
                disabled={disabled || loadingCapture}
              />
            </label>
            <label>
              <span>Открытые вопросы — по одному в строке</span>
              <textarea
                aria-label="Открытые вопросы требования"
                value={openQuestions}
                onChange={(event) => changeText(setOpenQuestions, event.target.value)}
                disabled={disabled || loadingCapture}
              />
            </label>
            <label>
              <span>Ссылки на источники — по одной в строке</span>
              <textarea
                aria-label="Ссылки на источники требования"
                value={sourceReferences}
                onChange={(event) => changeText(setSourceReferences, event.target.value)}
                disabled={disabled || loadingCapture}
              />
            </label>
          </div>
        </>
      )}

      <button
        type="button"
        className={styles.secondary}
        onClick={prepare}
        disabled={disabled
          || loadingOptions
          || loadingCapture
          || (mode === 'APPROVED_REQUIREMENT' && !selectedOption?.canUse)}
      >
        <ShieldCheck size={15} /> {loadingCapture
          ? 'Фиксируем снимок требования…'
          : capture
            ? 'Перепроверить снимок требования'
            : 'Проверить и сохранить требование'}
      </button>
      {capture && (
        <div className={styles.approvalSummary} role="status">
          <strong>Снимок требования сохранён</strong>
          <span>{capture.requirement.title}</span>
          <span>Критериев приёмки: {capture.requirement.acceptanceCriteria.length}</span>
          <span>Проверенная ссылка автоматически добавится в план и уточнения J1.</span>
        </div>
      )}
      {error && <div className={styles.error} role="alert">{error}</div>}
    </section>
  );
};

export default J1RequirementContextForm;
