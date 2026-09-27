import type { PushGlobalEvaluatorDefinitionSummaryV1 } from './pushGlobalEvaluatorApi';
import { pushMachineValueLabel } from './pushQualityLabels';

export type PushEvaluatorCreateDraft = {
  evaluatorCode: string;
  familyCode: string;
  label: string;
  description: string;
};

export const EMPTY_PUSH_EVALUATOR_CREATE_DRAFT: PushEvaluatorCreateDraft = {
  evaluatorCode: 'CUSTOM_',
  familyCode: 'GENERAL',
  label: '',
  description: '',
};

export type PushEvaluatorCatalogProjection = {
  query: string;
  lifecycle: string;
  family: string;
};

export const normalizePushEvaluatorCode = (value: string): string => value
  .trim()
  .toUpperCase()
  .replace(/[^A-Z0-9_]/g, '_');

export const projectPushEvaluatorCatalog = (
  evaluators: readonly PushGlobalEvaluatorDefinitionSummaryV1[],
  projection: PushEvaluatorCatalogProjection,
): PushGlobalEvaluatorDefinitionSummaryV1[] => {
  const needle = projection.query.trim().toLocaleLowerCase('ru-RU');
  return evaluators
    .filter(item => !needle || [
      item.evaluatorCode,
      item.label,
      item.description,
      item.familyCode,
    ].some(value => value.toLocaleLowerCase('ru-RU').includes(needle)))
    .filter(item => !projection.lifecycle
      || item.lifecycleState === projection.lifecycle)
    .filter(item => !projection.family || item.familyCode === projection.family);
};

export const pushEvaluatorSortValue = (
  item: PushGlobalEvaluatorDefinitionSummaryV1,
  field: string,
): string | number | null | undefined => {
  if (field === 'familyCode') return pushMachineValueLabel(item.familyCode);
  if (field === 'createdAt' || field === 'updatedAt') {
    return Date.parse(item[field]);
  }
  const value = item[field as keyof PushGlobalEvaluatorDefinitionSummaryV1];
  return typeof value === 'string' || typeof value === 'number' || value == null
    ? value
    : undefined;
};

export const pushEvaluatorFamilyOptions = (
  evaluators: readonly PushGlobalEvaluatorDefinitionSummaryV1[],
): string[] => Array.from(new Set(evaluators.map(item => item.familyCode)))
  .sort((left, right) => left.localeCompare(right, 'ru-RU'));

export const findPushEvaluatorCatalogSelection = (
  evaluators: readonly PushGlobalEvaluatorDefinitionSummaryV1[],
  evaluatorCode: string,
): PushGlobalEvaluatorDefinitionSummaryV1 | null => evaluators.find(
  item => item.evaluatorCode === evaluatorCode,
) ?? null;

export const findPushEvaluatorCatalogSelectionIndex = (
  evaluators: readonly PushGlobalEvaluatorDefinitionSummaryV1[],
  evaluatorCode: string,
): number => evaluators.findIndex(item => item.evaluatorCode === evaluatorCode);
