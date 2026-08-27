import type {
  CreatePushEvaluatorQualityComparisonRequestV1,
  PushEvaluatorQualityComparisonAcceptedV1,
  PushEvaluatorQualityComparisonItemPageV1,
  PushEvaluatorQualityComparisonLifecycleAcceptedV1,
  PushEvaluatorQualityComparisonPageV1,
  PushEvaluatorQualityComparisonV1,
  PushEvaluatorQualityDecisionCommittedV1,
  PushEvaluatorQualityDecisionRequestV1,
  PushEvaluatorQualityDetailV1,
  PushEvaluatorQualityMatrixV1,
  PushEvaluatorQualityMatrixMetricV1,
  PushEvaluatorQualityMetricCodeV1,
  PushEvaluatorQualityOperationalPointV1,
  PushEvaluatorQualityRunScopeV1,
  PushEvaluatorQualityPreflightRequestV1,
  PushEvaluatorQualityPreflightV1,
  PushEvaluatorQualityTruthPointV1,
  PushEvaluatorQualityTransitionV1,
  PushQualityAnnotationAssignmentV1,
  PushQualityAnnotationBatchPageV1,
  PushQualityAnnotationVoteRequestV1,
} from './pushEvaluatorQualityApiContract.generated';

export interface PushEvaluatorQualityRequestOptions {
  signal?: AbortSignal;
}

export interface PushEvaluatorQualityMatrixQuery {
  projectId: string;
  windowDays?: number;
  runScope?: PushEvaluatorQualityRunScopeV1;
  metric?: PushEvaluatorQualityMatrixMetricV1;
  query?: string;
  changesOnly?: boolean;
  cursor?: string;
  limit?: number;
  snapshotToken?: string;
}

export interface PushEvaluatorQualityEvaluatorQuery {
  projectId: string;
  evaluatorCode: string;
  windowDays?: number;
  runScope?: PushEvaluatorQualityRunScopeV1;
  metric?: PushEvaluatorQualityMetricCodeV1;
}

export interface PushEvaluatorQualityComparisonQuery {
  projectId: string;
  evaluatorCode: string;
  comparisonId: string;
}

export interface PushEvaluatorQualityComparisonItemsQuery
  extends PushEvaluatorQualityComparisonQuery {
  transition?: PushEvaluatorQualityTransitionV1;
  cursor?: string;
  limit?: number;
}

export interface PushEvaluatorQualityComparisonListQuery {
  projectId: string;
  evaluatorCode: string;
  cursor?: string;
  limit?: number;
}

export interface PushEvaluatorQualityCommandContext {
  idempotencyKey: string;
  correlationId?: string;
}

export interface PushEvaluatorQualityDecisionContext
  extends PushEvaluatorQualityCommandContext {
  ifMatch: string;
}

export interface PushEvaluatorQualityAssignmentCommandContext
  extends PushEvaluatorQualityCommandContext {
  ifMatch: string;
  leaseToken: string;
}

export type PushEvaluatorQualityAnnotationMode = 'REVIEWER' | 'ADJUDICATOR';

export type PushEvaluatorQualityDetail = PushEvaluatorQualityDetailV1 & {
  operationalTimeline: PushEvaluatorQualityOperationalPointV1[];
  truthTimeline: PushEvaluatorQualityTruthPointV1[];
};

export const normalizePushEvaluatorQualityDetail = (
  detail: PushEvaluatorQualityDetailV1,
): PushEvaluatorQualityDetail => ({
  ...detail,
  operationalTimeline: detail.timeline.filter(
    (point): point is PushEvaluatorQualityOperationalPointV1 => (
      point.pointKind === 'OPERATIONAL'
    ),
  ),
  truthTimeline: detail.timeline.filter(
    (point): point is PushEvaluatorQualityTruthPointV1 => (
      point.pointKind === 'TRUTH_BASED_QUALITY'
    ),
  ),
});

export interface PushEvaluatorQualityClient {
  getMatrix(
    query: PushEvaluatorQualityMatrixQuery,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityMatrixV1>;
  getEvaluatorQuality(
    query: PushEvaluatorQualityEvaluatorQuery,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityDetail>;
  listComparisons(
    query: PushEvaluatorQualityComparisonListQuery,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityComparisonPageV1>;
  preflightComparison(
    query: PushEvaluatorQualityEvaluatorQuery,
    request: PushEvaluatorQualityPreflightRequestV1,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityPreflightV1>;
  createComparison(
    query: PushEvaluatorQualityEvaluatorQuery,
    request: CreatePushEvaluatorQualityComparisonRequestV1,
    context: PushEvaluatorQualityCommandContext,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityComparisonAcceptedV1>;
  getComparison(
    query: PushEvaluatorQualityComparisonQuery,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityComparisonV1>;
  cancelComparison(
    query: PushEvaluatorQualityComparisonQuery,
    context: PushEvaluatorQualityCommandContext,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityComparisonLifecycleAcceptedV1>;
  retryComparison(
    query: PushEvaluatorQualityComparisonQuery,
    context: PushEvaluatorQualityCommandContext,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityComparisonLifecycleAcceptedV1>;
  listComparisonItems(
    query: PushEvaluatorQualityComparisonItemsQuery,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityComparisonItemPageV1>;
  submitDecision(
    query: PushEvaluatorQualityComparisonQuery,
    request: PushEvaluatorQualityDecisionRequestV1,
    context: PushEvaluatorQualityDecisionContext,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityDecisionCommittedV1>;
  listAnnotationBatches(
    projectId: string,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushQualityAnnotationBatchPageV1>;
  getMyAnnotationAssignment(
    projectId: string,
    batchId: string,
    mode?: PushEvaluatorQualityAnnotationMode,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushQualityAnnotationAssignmentV1>;
  submitAnnotationVote(
    projectId: string,
    annotationUnitId: string,
    request: PushQualityAnnotationVoteRequestV1,
    context: PushEvaluatorQualityAssignmentCommandContext,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<void>;
  submitAnnotationAdjudication(
    projectId: string,
    annotationUnitId: string,
    request: PushQualityAnnotationVoteRequestV1,
    context: PushEvaluatorQualityAssignmentCommandContext,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<void>;
}
