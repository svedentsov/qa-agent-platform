import type {
  PushAllEvaluatorRow,
  PushEvaluatorResultSummaryItem,
} from './types';

export const PUSH_QUALITY_TABLE_FILTER_SCOPES = [
  'sourceRows',
  'checks',
  'results',
] as const;

export type PushQualityTableFilterScope =
  typeof PUSH_QUALITY_TABLE_FILTER_SCOPES[number];

export type PushQualitySourceRowsFilterState = {
  evaluatorCode?: string;
  effectiveVerdict?: string;
  severity?: string;
};

export type PushQualitySourceRowsVerdict =
  | 'PASS'
  | 'WARN'
  | 'REVIEW'
  | 'BLOCK';

export type PushQualitySourceRowsSeverity =
  | 'INFO'
  | 'LOW'
  | 'MEDIUM'
  | 'HIGH'
  | 'CRITICAL';

export type PushQualityChecksFilterState = {
  status: PushQualityChecksStatus | null;
  group: PushQualityChecksGroup | null;
  evaluatorCode?: string | null;
};

export type PushQualityChecksStatus = PushEvaluatorResultSummaryItem['status'];

export type PushQualityChecksGroup =
  | 'STRUCTURE'
  | 'LANGUAGE_STYLE'
  | 'PRESENTATION'
  | 'CONTEXT_DATA'
  | 'MARKETING_BRAND'
  | 'SAFETY_ETHICS';

export type PushQualityResultsFilterState = {
  statuses: readonly PushAllEvaluatorRow['status'][];
  evaluatorCodes: readonly string[];
  evaluatorMode: PushQualityResultsEvaluatorMode;
  minimumScore: number | null;
  maximumScore: number | null;
};

export type PushQualityResultsEvaluatorMode = 'include' | 'exclude';

export type PushQualityTableFilterState = {
  sourceRows: PushQualitySourceRowsFilterState;
  checks: PushQualityChecksFilterState;
  results: PushQualityResultsFilterState;
};

export type PushQualityTableFilterErrorCode =
  | 'INVALID_ENUM'
  | 'INVALID_RANGE'
  | 'CONFLICTING_VALUES';

export type PushQualityTableFilterError = {
  scope: PushQualityTableFilterScope;
  key: string;
  code: PushQualityTableFilterErrorCode;
  value: string;
  message: string;
};

export type PushQualityTableFilterUrlParseResult = {
  state: PushQualityTableFilterState;
  errors: readonly PushQualityTableFilterError[];
};

export const PUSH_QUALITY_SOURCE_ROWS_FILTER_KEYS = [
  'evaluatorCode',
  'effectiveVerdict',
  'severity',
] as const;

export const PUSH_QUALITY_CHECKS_FILTER_KEYS = [
  'checksStatus',
  'checksGroup',
  'checksEvaluator',
] as const;

export const PUSH_QUALITY_RESULTS_FILTER_KEYS = [
  'resultsStatus',
  'resultsEvaluator',
  'resultsEvaluatorMode',
  'resultsMinScore',
  'resultsMaxScore',
] as const;

const SOURCE_VERDICTS = [
  'PASS',
  'WARN',
  'REVIEW',
  'BLOCK',
] as const satisfies readonly PushQualitySourceRowsVerdict[];

const SOURCE_SEVERITIES = [
  'INFO',
  'LOW',
  'MEDIUM',
  'HIGH',
  'CRITICAL',
] as const satisfies readonly PushQualitySourceRowsSeverity[];

const CHECK_STATUSES = [
  'COMPLETED',
  'PARTIAL',
  'NOT_CALCULATED',
] as const satisfies readonly PushQualityChecksStatus[];

const CHECK_GROUPS = [
  'STRUCTURE',
  'LANGUAGE_STYLE',
  'PRESENTATION',
  'CONTEXT_DATA',
  'MARKETING_BRAND',
  'SAFETY_ETHICS',
] as const satisfies readonly PushQualityChecksGroup[];

const RESULT_STATUSES = [
  'COMPLETED',
  'ABSTAINED',
  'SKIPPED',
  'UNAVAILABLE',
  'FAILED',
  'NOT_CALCULATED',
] as const satisfies readonly PushAllEvaluatorRow['status'][];

const RESULT_MODES = ['include', 'exclude'] as const;

const BASE_URL = 'http://localhost';
const SCORE_MIN = 0;
const SCORE_MAX = 100;

type UrlInput = string | URL;

type UrlInputShape = {
  url: URL;
  output: (next: URL) => string;
};

const setOf = <T extends string>(values: readonly T[]): ReadonlySet<string> => (
  new Set(values)
);

const parseUrlInput = (input: UrlInput): UrlInputShape => {
  if (input instanceof URL) {
    return {
      url: new URL(input.toString()),
      output: next => next.toString(),
    };
  }

  const value = input.trim();
  const isAbsolute = /^[a-z][a-z\d+.-]*:\/\//i.test(value);
  if (isAbsolute) {
    return {
      url: new URL(value),
      output: next => next.toString(),
    };
  }

  const isQueryOnly = value.startsWith('?');
  const isHashOnly = value.startsWith('#');
  const pathValue = isQueryOnly || isHashOnly
    ? `/${value}`
    : (value.startsWith('/') ? value : `/${value}`);
  return {
    url: new URL(pathValue, BASE_URL),
    output: next => {
      if (isQueryOnly) return `${next.search}${next.hash}`;
      if (isHashOnly) return next.hash;
      return `${next.pathname}${next.search}${next.hash}`;
    },
  };
};

const uniqueNonEmpty = (values: readonly string[]): string[] => (
  Array.from(new Set(values.map(value => value.trim()).filter(Boolean)))
);

const addInvalidEnumError = (
  errors: PushQualityTableFilterError[],
  scope: PushQualityTableFilterScope,
  key: string,
  value: string,
): void => {
  errors.push({
    scope,
    key,
    code: 'INVALID_ENUM',
    value,
    message: `Некорректное значение фильтра «${key}»: «${value}».`,
  });
};

const addInvalidRangeError = (
  errors: PushQualityTableFilterError[],
  scope: PushQualityTableFilterScope,
  key: string,
  value: string,
  message = `Некорректный диапазон фильтра «${key}».`,
): void => {
  errors.push({
    scope,
    key,
    code: 'INVALID_RANGE',
    value,
    message,
  });
};

const nonEmptyValues = (
  params: URLSearchParams,
  key: string,
): string[] => params.getAll(key)
  .map(value => value.trim())
  .filter(Boolean);

const addConflictingValuesError = (
  errors: PushQualityTableFilterError[],
  scope: PushQualityTableFilterScope,
  key: string,
  values: readonly string[],
): void => {
  errors.push({
    scope,
    key,
    code: 'CONFLICTING_VALUES',
    value: values.join(','),
    message: `Параметр «${key}» содержит несколько разных значений.`,
  });
};

const parseSingleText = (
  params: URLSearchParams,
  key: string,
  scope: PushQualityTableFilterScope,
  errors: PushQualityTableFilterError[],
): string | undefined => {
  const values = uniqueNonEmpty(nonEmptyValues(params, key));
  if (values.length > 1) {
    addConflictingValuesError(errors, scope, key, values);
    return undefined;
  }
  return values[0];
};

const parseSingleEnum = <T extends string>(
  params: URLSearchParams,
  key: string,
  values: readonly T[],
  scope: PushQualityTableFilterScope,
  errors: PushQualityTableFilterError[],
): T | undefined => {
  const rawValues = uniqueNonEmpty(nonEmptyValues(params, key));
  if (rawValues.length === 0) return undefined;
  const allowedValues = setOf(values);
  for (const value of rawValues) {
    if (!allowedValues.has(value)) {
      addInvalidEnumError(errors, scope, key, value);
    }
  }
  if (rawValues.length > 1) {
    addConflictingValuesError(errors, scope, key, rawValues);
  }
  if (rawValues.length !== 1 || !allowedValues.has(rawValues[0]!)) {
    return undefined;
  }
  return rawValues[0] as T;
};

const parseRepeatedEnum = <T extends string>(
  params: URLSearchParams,
  key: string,
  values: readonly T[],
  scope: PushQualityTableFilterScope,
  errors: PushQualityTableFilterError[],
): T[] => {
  const validValues = setOf(values);
  const result: T[] = [];
  for (const value of uniqueNonEmpty(params.getAll(key))) {
    if (!validValues.has(value)) {
      addInvalidEnumError(errors, scope, key, value);
      continue;
    }
    result.push(value as T);
  }
  return result;
};

const parseScore = (
  params: URLSearchParams,
  key: 'resultsMinScore' | 'resultsMaxScore',
  errors: PushQualityTableFilterError[],
): number | null => {
  const rawValues = uniqueNonEmpty(nonEmptyValues(params, key));
  if (rawValues.length === 0) return null;
  const parsedValues: number[] = [];
  for (const value of rawValues) {
    const parsed = Number(value);
    if (!Number.isFinite(parsed) || parsed < SCORE_MIN || parsed > SCORE_MAX) {
      addInvalidRangeError(
        errors,
        'results',
        key,
        value,
        `Значение «${key}» должно быть числом от ${SCORE_MIN} до ${SCORE_MAX}.`,
      );
      continue;
    }
    parsedValues.push(parsed);
  }
  const uniqueParsedValues = Array.from(new Set(parsedValues));
  if (uniqueParsedValues.length > 1) {
    addConflictingValuesError(errors, 'results', key, rawValues);
    return null;
  }
  return uniqueParsedValues[0] ?? null;
};

const parseSourceRows = (
  params: URLSearchParams,
  errors: PushQualityTableFilterError[],
): PushQualitySourceRowsFilterState => ({
  evaluatorCode: parseSingleText(params, 'evaluatorCode', 'sourceRows', errors),
  effectiveVerdict: parseSingleEnum(
    params,
    'effectiveVerdict',
    SOURCE_VERDICTS,
    'sourceRows',
    errors,
  ),
  severity: parseSingleEnum(
    params,
    'severity',
    SOURCE_SEVERITIES,
    'sourceRows',
    errors,
  ),
});

const parseChecks = (
  params: URLSearchParams,
  errors: PushQualityTableFilterError[],
): PushQualityChecksFilterState => ({
  status: parseSingleEnum(
    params,
    'checksStatus',
    CHECK_STATUSES,
    'checks',
    errors,
  ) ?? null,
  group: parseSingleEnum(
    params,
    'checksGroup',
    CHECK_GROUPS,
    'checks',
    errors,
  ) ?? null,
  evaluatorCode: parseSingleText(params, 'checksEvaluator', 'checks', errors) ?? null,
});

const parseResults = (
  params: URLSearchParams,
  errors: PushQualityTableFilterError[],
): PushQualityResultsFilterState => {
  const evaluatorCodes = uniqueNonEmpty(params.getAll('resultsEvaluator'));
  const evaluatorMode = parseSingleEnum(
    params,
    'resultsEvaluatorMode',
    RESULT_MODES,
    'results',
    errors,
  );
  const minimumScore = parseScore(params, 'resultsMinScore', errors);
  const maximumScore = parseScore(params, 'resultsMaxScore', errors);
  const isInactiveFullRange = minimumScore === SCORE_MIN
    && maximumScore === SCORE_MAX;
  const normalizedMinimumScore = isInactiveFullRange ? null : minimumScore;
  const normalizedMaximumScore = isInactiveFullRange ? null : maximumScore;
  if (normalizedMinimumScore !== null && normalizedMaximumScore !== null
    && normalizedMinimumScore > normalizedMaximumScore) {
    addInvalidRangeError(
      errors,
      'results',
      'resultsMinScore',
      `${normalizedMinimumScore},${normalizedMaximumScore}`,
      'Минимальная оценка не может быть больше максимальной.',
    );
  }
  return {
    statuses: parseRepeatedEnum(
      params,
      'resultsStatus',
      RESULT_STATUSES,
      'results',
      errors,
    ),
    evaluatorCodes,
    evaluatorMode: evaluatorCodes.length > 0
      ? (evaluatorMode ?? 'include')
      : 'include',
    minimumScore: normalizedMinimumScore,
    maximumScore: normalizedMaximumScore,
  };
};

export const parsePushQualityTableFilterUrl = (
  input: UrlInput,
): PushQualityTableFilterUrlParseResult => {
  const { url } = parseUrlInput(input);
  const errors: PushQualityTableFilterError[] = [];
  return {
    state: {
      sourceRows: parseSourceRows(url.searchParams, errors),
      checks: parseChecks(url.searchParams, errors),
      results: parseResults(url.searchParams, errors),
    },
    errors,
  };
};

const writeSingle = (
  params: URLSearchParams,
  key: string,
  value: string | undefined,
): void => {
  if (value?.trim()) params.set(key, value.trim());
};

const writeRepeated = (
  params: URLSearchParams,
  key: string,
  values: readonly string[],
): string[] => {
  const normalized = uniqueNonEmpty(values);
  normalized.forEach(value => params.append(key, value));
  return normalized;
};

const assertEnum = (
  value: string | null | undefined,
  values: ReadonlySet<string>,
  key: string,
): void => {
  if (value != null && !values.has(value)) {
    throw new Error(`Некорректное значение фильтра «${key}»: «${value}».`);
  }
};

const assertScores = (
  minimumScore: number | string | null | undefined,
  maximumScore: number | string | null | undefined,
): void => {
  for (const [key, value] of [
    ['resultsMinScore', minimumScore],
    ['resultsMaxScore', maximumScore],
  ] as const) {
    if (value === undefined || value === null || String(value).trim() === '') continue;
    const parsed = Number(value);
    if (!Number.isFinite(parsed) || parsed < SCORE_MIN || parsed > SCORE_MAX) {
      throw new Error(
        `Значение «${key}» должно быть числом от ${SCORE_MIN} до ${SCORE_MAX}.`,
      );
    }
  }
  if (minimumScore !== undefined && minimumScore !== null
    && maximumScore !== undefined && maximumScore !== null
    && Number(minimumScore) > Number(maximumScore)) {
    throw new Error('Минимальная оценка не может быть больше максимальной.');
  }
};

export function serializePushQualityTableFilterUrl<
  S extends PushQualityTableFilterScope,
>(
  input: UrlInput,
  scope: S,
  state: PushQualityTableFilterState[S],
): string {
  const inputShape = parseUrlInput(input);
  const { url } = inputShape;

  if (scope === 'sourceRows') {
    const source = state as PushQualitySourceRowsFilterState;
    assertEnum(source.effectiveVerdict, setOf(SOURCE_VERDICTS), 'effectiveVerdict');
    assertEnum(source.severity, setOf(SOURCE_SEVERITIES), 'severity');
    PUSH_QUALITY_SOURCE_ROWS_FILTER_KEYS.forEach(key => url.searchParams.delete(key));
    writeSingle(url.searchParams, 'evaluatorCode', source.evaluatorCode);
    writeSingle(url.searchParams, 'effectiveVerdict', source.effectiveVerdict);
    writeSingle(url.searchParams, 'severity', source.severity);
  } else if (scope === 'checks') {
    const checks = state as PushQualityChecksFilterState;
    assertEnum(checks.status, setOf(CHECK_STATUSES), 'checksStatus');
    assertEnum(checks.group, setOf(CHECK_GROUPS), 'checksGroup');
    PUSH_QUALITY_CHECKS_FILTER_KEYS.forEach(key => url.searchParams.delete(key));
    writeSingle(url.searchParams, 'checksStatus', checks.status);
    writeSingle(url.searchParams, 'checksGroup', checks.group);
    writeSingle(url.searchParams, 'checksEvaluator', checks.evaluatorCode);
  } else {
    const results = state as PushQualityResultsFilterState;
    assertScores(results.minimumScore, results.maximumScore);
    if (results.evaluatorMode !== undefined
      && !setOf(RESULT_MODES).has(results.evaluatorMode)) {
      throw new Error(
        `Некорректный режим фильтра «resultsEvaluatorMode»: «${results.evaluatorMode}».`,
      );
    }
    const statuses = results.statuses ?? [];
    statuses.forEach(status => assertEnum(status, setOf(RESULT_STATUSES), 'resultsStatus'));
    PUSH_QUALITY_RESULTS_FILTER_KEYS.forEach(key => url.searchParams.delete(key));
    writeRepeated(url.searchParams, 'resultsStatus', statuses);
    const evaluatorCodes = writeRepeated(
      url.searchParams,
      'resultsEvaluator',
      results.evaluatorCodes ?? [],
    );
    if (evaluatorCodes.length > 0 && results.evaluatorMode === 'exclude') {
      url.searchParams.set('resultsEvaluatorMode', 'exclude');
    }
    const isInactiveFullRange = results.minimumScore === SCORE_MIN
      && results.maximumScore === SCORE_MAX;
    writeSingle(
      url.searchParams,
      'resultsMinScore',
      isInactiveFullRange || results.minimumScore == null
        ? undefined
        : String(results.minimumScore),
    );
    writeSingle(
      url.searchParams,
      'resultsMaxScore',
      isInactiveFullRange || results.maximumScore == null
        ? undefined
        : String(results.maximumScore),
    );
  }

  return inputShape.output(url);
}
