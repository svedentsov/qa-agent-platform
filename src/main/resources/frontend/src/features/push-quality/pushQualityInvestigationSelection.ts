import type { PushRowDetail } from './types';
import type {
  PushInvestigationAffectedRowsResponse,
  PushInvestigationAnomaly,
  PushInvestigationCell,
  PushInvestigationExactResultSelection,
  PushInvestigationHierarchyRow,
  PushQualityInvestigationResponse,
} from './pushQualityInvestigationTypes';
import type {
  PushQualityInvestigationRouteState,
  PushQualityInvestigationRouteUpdates,
} from './pushQualityInvestigationRoute';
import { parseV2EvaluatorResults } from './pushQualityRowV2Presentation';

export type PushInvestigationAggregateSelection = {
  selectionId: string;
  runId: string;
  anomaly: PushInvestigationAnomaly | null;
  row: PushInvestigationHierarchyRow | null;
  cell: PushInvestigationCell | null;
};

const selectedHierarchyRow = (
  rows: readonly PushInvestigationHierarchyRow[],
  route: PushQualityInvestigationRouteState,
): PushInvestigationHierarchyRow | null => {
  if (route.evaluatorCode) {
    const evaluator = rows.find(row => (
      row.nodeType === 'EVALUATOR' && row.code === route.evaluatorCode
    ));
    if (evaluator) return evaluator;
  }
  if (route.family) {
    const family = rows.find(row => (
      row.nodeType === 'FAMILY' && row.code === route.family
    ));
    if (family) return family;
  }
  if (route.group) {
    return rows.find(row => (
      (row.nodeType === 'MACRO_GROUP' || row.nodeType === 'SCORE_GROUP')
      && row.code === route.group
    )) ?? null;
  }
  return null;
};

export const resolvePushInvestigationAggregateSelection = (
  response: PushQualityInvestigationResponse,
  route: PushQualityInvestigationRouteState,
): PushInvestigationAggregateSelection | null => {
  const anomaly = route.anomalyId
    ? response.anomalies.find(item => item.anomalyId === route.anomalyId) ?? null
    : null;
  if (anomaly?.selectionId) {
    return {
      selectionId: anomaly.selectionId,
      runId: anomaly.runId,
      anomaly,
      row: anomaly.nodeId
        ? response.hierarchyRows.find(item => item.nodeId === anomaly.nodeId) ?? null
        : null,
      cell: null,
    };
  }

  const row = selectedHierarchyRow(response.hierarchyRows, route);
  const runId = route.candidateRunId ?? response.selection.candidateRunId;
  if (!row || !runId) return null;
  const cell = row.cells.find(item => item.runId === runId) ?? null;
  if (!cell?.selectionId) return null;
  return {
    selectionId: cell.selectionId,
    runId,
    anomaly: null,
    row,
    cell,
  };
};

export const resolvePushInvestigationExactResult = (
  response: PushInvestigationAffectedRowsResponse | undefined,
  route: PushQualityInvestigationRouteState,
): PushInvestigationExactResultSelection | null => {
  if (
    !response
    || !route.rowId
    || !route.rowEvaluationId
    || !route.evaluatorCode
  ) return null;
  const row = response.items.find(item => item.rowId === route.rowId);
  if (!row) return null;
  const result = row.results.find(item => (
    item.rowEvaluationId === route.rowEvaluationId
    && item.evaluatorCode === route.evaluatorCode
  ));
  if (!result?.rowEvaluationId) return null;
  return {
    runId: response.selection.runId,
    rowId: row.rowId,
    rowNumber: row.rowNumber,
    rowEvaluationId: result.rowEvaluationId,
    evaluatorCode: result.evaluatorCode,
    result,
    row,
  };
};

export const pushInvestigationExactDetailMatches = (
  detail: PushRowDetail,
  selection: PushInvestigationExactResultSelection,
): boolean => {
  if (
    detail.runId !== selection.runId
    || detail.rowId !== selection.rowId
    || detail.rowEvaluationId !== selection.rowEvaluationId
  ) return false;
  return parseV2EvaluatorResults(detail.displayMetrics).some(
    result => result.evaluatorCode === selection.evaluatorCode,
  );
};

export const pushInvestigationRunSelection = (
  runId: string,
): PushQualityInvestigationRouteUpdates => ({
  candidateRunId: runId,
  anomalyId: null,
  rowId: null,
  rowEvaluationId: null,
  evidenceOpen: null,
});

export const pushInvestigationAnomalySelection = (
  anomaly: PushInvestigationAnomaly,
  rows: readonly PushInvestigationHierarchyRow[],
): PushQualityInvestigationRouteUpdates => {
  const row = anomaly.nodeId
    ? rows.find(item => item.nodeId === anomaly.nodeId) ?? null
    : null;
  const parent = row?.parentNodeId
    ? rows.find(item => item.nodeId === row.parentNodeId) ?? null
    : null;
  return {
    candidateRunId: anomaly.runId,
    anomalyId: anomaly.anomalyId,
    group: row?.nodeType === 'MACRO_GROUP' || row?.nodeType === 'SCORE_GROUP'
      ? row.code
      : parent?.nodeType === 'MACRO_GROUP' || parent?.nodeType === 'SCORE_GROUP'
        ? parent.code
        : null,
    family: row?.nodeType === 'FAMILY' ? row.code : null,
    evaluatorCode: anomaly.evaluatorCode
      ?? (row?.nodeType === 'EVALUATOR' ? row.code : null),
    rowId: null,
    rowEvaluationId: null,
    evidenceOpen: null,
  };
};

export const pushInvestigationCellSelection = (
  row: PushInvestigationHierarchyRow,
  runId: string,
  allRows: readonly PushInvestigationHierarchyRow[],
): PushQualityInvestigationRouteUpdates => {
  const ancestors: PushInvestigationHierarchyRow[] = [];
  let current = row;
  while (current.parentNodeId) {
    const parent = allRows.find(item => item.nodeId === current.parentNodeId);
    if (!parent) break;
    ancestors.unshift(parent);
    current = parent;
  }
  const group = [row, ...ancestors].find(item => (
    item.nodeType === 'MACRO_GROUP' || item.nodeType === 'SCORE_GROUP'
  ));
  const family = [row, ...ancestors].find(item => item.nodeType === 'FAMILY');
  return {
    candidateRunId: runId,
    anomalyId: null,
    group: group?.code ?? null,
    family: family?.code ?? null,
    evaluatorCode: row.nodeType === 'EVALUATOR' ? row.code : null,
    rowId: null,
    rowEvaluationId: null,
    evidenceOpen: null,
  };
};

export const pushInvestigationResultSelection = (
  runId: string,
  rowId: string,
  rowEvaluationId: string,
  evaluatorCode: string,
): PushQualityInvestigationRouteUpdates => ({
  candidateRunId: runId,
  evaluatorCode,
  rowId,
  rowEvaluationId,
  evidenceOpen: true,
});

export const closePushInvestigationEvidence = (): PushQualityInvestigationRouteUpdates => ({
  rowId: null,
  rowEvaluationId: null,
  evidenceOpen: null,
});
