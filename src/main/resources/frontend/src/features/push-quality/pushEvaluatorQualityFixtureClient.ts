import type {
  CreatePushEvaluatorQualityComparisonRequestV1,
  PushEvaluatorQualityComparisonAcceptedV1,
  PushEvaluatorQualityComparisonLifecycleAcceptedV1,
  PushEvaluatorQualityDecisionCommittedV1,
  PushEvaluatorQualityDecisionRequestV1,
  PushEvaluatorQualityPreflightRequestV1,
  PushQualityAnnotationVoteRequestV1,
} from './pushEvaluatorQualityApiContract.generated';
import type {
  PushEvaluatorQualityClient,
  PushEvaluatorQualityAnnotationMode,
  PushEvaluatorQualityAssignmentCommandContext,
  PushEvaluatorQualityCommandContext,
  PushEvaluatorQualityComparisonItemsQuery,
  PushEvaluatorQualityComparisonListQuery,
  PushEvaluatorQualityComparisonQuery,
  PushEvaluatorQualityDecisionContext,
  PushEvaluatorQualityEvaluatorQuery,
  PushEvaluatorQualityMatrixQuery,
  PushEvaluatorQualityRequestOptions,
} from './pushEvaluatorQualityClient';
import { normalizePushEvaluatorQualityDetail } from './pushEvaluatorQualityClient';
import {
  buildPushEvaluatorQualityFixtureBundle,
  PUSH_EVALUATOR_QUALITY_FIXTURE_VERSION,
  type PushEvaluatorQualityFixtureBundle,
  type PushEvaluatorQualityFixtureScenario,
} from './pushEvaluatorQualityContractFixtures';

const clone = <T,>(value: T): T => value === undefined
  ? value
  : JSON.parse(JSON.stringify(value)) as T;

export class PushEvaluatorQualityFixtureError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    message: string,
  ) {
    super(message);
    this.name = 'PushEvaluatorQualityFixtureError';
  }
}

const abortError = (): DOMException => new DOMException(
  'Fixture request aborted',
  'AbortError',
);

export interface ContractFixtureClientOptions {
  delayMs?: number;
}

/**
 * A deterministic in-memory implementation of the production client boundary.
 * It never calls fetch and all mutation-like methods only update this instance.
 */
export class ContractFixtureClient implements PushEvaluatorQualityClient {
  readonly fixtureVersion = PUSH_EVALUATOR_QUALITY_FIXTURE_VERSION;

  private bundle: PushEvaluatorQualityFixtureBundle;

  private readonly delayMs: number;

  private pendingProjectionReads = 0;

  private expectedProjectionVersion: number | null = null;

  constructor(
    readonly scenario: PushEvaluatorQualityFixtureScenario = 'normal-pair',
    options: ContractFixtureClientOptions = {},
  ) {
    this.bundle = buildPushEvaluatorQualityFixtureBundle(scenario);
    this.delayMs = options.delayMs
      ?? (scenario === 'loading' ? 1_500 : 0);
  }

  private async settle<T>(
    value: T,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<T> {
    if (options?.signal?.aborted) throw abortError();
    if (this.delayMs > 0) {
      await new Promise<void>((resolve, reject) => {
        const timeoutId = window.setTimeout(resolve, this.delayMs);
        options?.signal?.addEventListener('abort', () => {
          window.clearTimeout(timeoutId);
          reject(abortError());
        }, { once: true });
      });
    }
    if (options?.signal?.aborted) throw abortError();
    return clone(value);
  }

  private assertReadable(resource: 'matrix' | 'evaluator' | 'comparison' | 'items') {
    if (this.scenario === 'permission-denied') {
      throw new PushEvaluatorQualityFixtureError(
        403,
        'PUSH_QUALITY_EVALUATOR_QUALITY_READ_REQUIRED',
        'Недостаточно прав для просмотра качества проверки.',
      );
    }
    if (this.scenario === 'safe-not-found') {
      throw new PushEvaluatorQualityFixtureError(
        404,
        'PUSH_EVALUATOR_QUALITY_NOT_FOUND',
        'Проверка или сравнение не найдено.',
      );
    }
    if (this.scenario === 'partial-error' && resource === 'items') {
      throw new PushEvaluatorQualityFixtureError(
        503,
        'EVIDENCE_PROJECTION_UNAVAILABLE',
        'Сводка доступна, но строки доказательств временно не загружены.',
      );
    }
  }

  async getMatrix(
    query: PushEvaluatorQualityMatrixQuery,
    options?: PushEvaluatorQualityRequestOptions,
  ) {
    this.assertReadable('matrix');
    const limit = query.limit ?? 50;
    const cursorMatch = query.cursor?.match(/^fixture-matrix-cursor-(\d+)$/);
    const offset = cursorMatch ? Number(cursorMatch[1]) : 0;
    const rows = this.bundle.matrix.rows.slice(offset, offset + limit);
    const nextOffset = offset + rows.length;
    return this.settle({
      ...this.bundle.matrix,
      rows,
      nextCursor: nextOffset < this.bundle.matrix.totalRows
        ? `fixture-matrix-cursor-${nextOffset}`
        : null,
      hasMore: nextOffset < this.bundle.matrix.totalRows,
    }, options);
  }

  async getEvaluatorQuality(
    _query: PushEvaluatorQualityEvaluatorQuery,
    options?: PushEvaluatorQualityRequestOptions,
  ) {
    this.assertReadable('evaluator');
    return this.settle(
      normalizePushEvaluatorQualityDetail(this.bundle.evaluator),
      options,
    );
  }

  async listComparisons(
    _query: PushEvaluatorQualityComparisonListQuery,
    options?: PushEvaluatorQualityRequestOptions,
  ) {
    this.assertReadable('evaluator');
    return this.settle({
      items: this.bundle.evaluator.comparisons,
      nextCursor: null,
      hasMore: false,
      readModelVersion: this.bundle.evaluator.readModelVersion,
      totalItems: this.bundle.evaluator.comparisons.length,
      capabilities: this.bundle.evaluator.capabilities,
    }, options);
  }

  async preflightComparison(
    _query: PushEvaluatorQualityEvaluatorQuery,
    request: PushEvaluatorQualityPreflightRequestV1,
    options?: PushEvaluatorQualityRequestOptions,
  ) {
    this.assertReadable('evaluator');
    const approvalOnlySavedVersion = request.baselineMode === 'SAVED_VERSION'
      && request.purpose === 'APPROVAL';
    return this.settle({
      ...this.bundle.preflight,
      type: request.type,
      purpose: request.purpose,
      eligible: approvalOnlySavedVersion ? false : this.bundle.preflight.eligible,
      reasonCodes: approvalOnlySavedVersion
        ? ['SAVED_VERSION_COMPARISON_EXPLORATORY_ONLY']
        : request.baselineMode === 'MANUAL_RUN' && request.purpose === 'APPROVAL'
          ? ['MANUAL_RUN_REPLAY_ON_SHARED_REVISIONS', ...this.bundle.preflight.reasonCodes]
          : this.bundle.preflight.reasonCodes,
    }, options);
  }

  async createComparison(
    _query: PushEvaluatorQualityEvaluatorQuery,
    request: CreatePushEvaluatorQualityComparisonRequestV1,
    context: PushEvaluatorQualityCommandContext,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityComparisonAcceptedV1> {
    if (!request.preflightId || !context.idempotencyKey) {
      throw new PushEvaluatorQualityFixtureError(
        422,
        'FIXTURE_COMMAND_INVALID',
        'Preflight и idempotency key обязательны.',
      );
    }
    this.bundle.comparison.summary.status = 'RUN_SLOTS_RESERVED';
    return this.settle({
      comparisonId: this.bundle.comparison.summary.comparisonId,
      status: 'RUN_SLOTS_RESERVED',
      location: `/api/v1/fixture/quality-comparisons/${this.bundle.comparison.summary.comparisonId}`,
      readModelVersion: this.bundle.comparison.readModelVersion,
    }, options);
  }

  async getComparison(
    _query: PushEvaluatorQualityComparisonQuery,
    options?: PushEvaluatorQualityRequestOptions,
  ) {
    this.assertReadable('comparison');
    if (this.expectedProjectionVersion != null
      && this.bundle.comparison.summary.projectionPending) {
      if (this.pendingProjectionReads > 0) {
        this.pendingProjectionReads -= 1;
      } else {
        this.bundle.comparison.readModelVersion = this.expectedProjectionVersion;
        this.bundle.comparison.summary.readModelVersion = this.expectedProjectionVersion;
        this.bundle.comparison.summary.projectionPending = false;
        this.bundle.comparison.capabilities.canDecide = true;
        this.expectedProjectionVersion = null;
      }
    }
    return this.settle(this.bundle.comparison, options);
  }

  async cancelComparison(
    _query: PushEvaluatorQualityComparisonQuery,
    context: PushEvaluatorQualityCommandContext,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityComparisonLifecycleAcceptedV1> {
    if (!context.idempotencyKey
      || !this.bundle.comparison.capabilities.canCancelOrRetry) {
      throw new PushEvaluatorQualityFixtureError(
        409, 'COMPARISON_CANCEL_NOT_ALLOWED',
        'Сравнение нельзя отменить в текущем состоянии.',
      );
    }
    this.bundle.comparison.summary.status = 'CANCELLED';
    this.bundle.comparison.summary.readModelVersion += 1;
    return this.settle({
      comparisonId: this.bundle.comparison.summary.comparisonId,
      status: 'CANCELLED',
      readModelVersion: this.bundle.comparison.summary.readModelVersion,
      completedSlotsReused: 0,
      slotsChanged: 4,
      idempotentReplay: false,
    }, options);
  }

  async retryComparison(
    _query: PushEvaluatorQualityComparisonQuery,
    context: PushEvaluatorQualityCommandContext,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityComparisonLifecycleAcceptedV1> {
    if (!context.idempotencyKey
      || !this.bundle.comparison.capabilities.canCancelOrRetry
      || this.bundle.comparison.summary.status !== 'FAILED') {
      throw new PushEvaluatorQualityFixtureError(
        409, 'COMPARISON_RETRY_NOT_ALLOWED',
        'Повтор доступен только для failed comparison.',
      );
    }
    this.bundle.comparison.summary.status = 'VALIDATING';
    this.bundle.comparison.summary.readModelVersion += 1;
    return this.settle({
      comparisonId: this.bundle.comparison.summary.comparisonId,
      status: 'VALIDATING',
      readModelVersion: this.bundle.comparison.summary.readModelVersion,
      completedSlotsReused: 3,
      slotsChanged: 1,
      idempotentReplay: false,
    }, options);
  }

  async listComparisonItems(
    query: PushEvaluatorQualityComparisonItemsQuery,
    options?: PushEvaluatorQualityRequestOptions,
  ) {
    this.assertReadable('items');
    const filtered = query.transition
      ? this.bundle.items.items.filter(item => (
        item.evidenceKind === 'FULL_ORACLE_EVIDENCE'
        && item.transition === query.transition
      ))
      : this.bundle.items.items;
    const limit = query.limit ?? 50;
    const cursorMatch = query.cursor?.match(/^fixture-cursor-(\d+)$/);
    const offset = cursorMatch ? Number(cursorMatch[1]) : 0;
    const page = filtered.slice(offset, offset + limit);
    const nextOffset = offset + page.length;
    return this.settle({
      items: page,
      nextCursor: nextOffset < filtered.length
        ? `fixture-cursor-${nextOffset}`
        : null,
      hasMore: nextOffset < filtered.length,
      totalItems: filtered.length,
      capabilities: this.bundle.items.capabilities,
    }, options);
  }

  async submitDecision(
    _query: PushEvaluatorQualityComparisonQuery,
    request: PushEvaluatorQualityDecisionRequestV1,
    context: PushEvaluatorQualityDecisionContext,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<PushEvaluatorQualityDecisionCommittedV1> {
    if (!this.bundle.comparison.capabilities.canDecide) {
      throw new PushEvaluatorQualityFixtureError(
        409,
        this.bundle.comparison.reasonCodes[0] ?? 'DECISION_NOT_ALLOWED',
        'Вердикт недоступен в текущем состоянии сравнения.',
      );
    }
    if (context.ifMatch !== request.contentHash) {
      throw new PushEvaluatorQualityFixtureError(
        412,
        'COMPARISON_CONTENT_CHANGED',
        'Сравнение изменилось. Обновите данные и повторите решение.',
      );
    }
    const eventId = '99999999-9999-4999-8999-999999999902';
    this.bundle.comparison.summary.humanDecision = {
      verdict: request.verdict,
      rationale: request.rationale,
      actor: 'fixture-reviewer',
      decidedAt: '2026-08-30T09:45:00Z',
      eventId,
    };
    this.bundle.comparison.summary.projectionPending = true;
    this.bundle.comparison.capabilities.canDecide = false;
    this.expectedProjectionVersion = this.bundle.comparison.readModelVersion + 1;
    this.pendingProjectionReads = 1;
    return this.settle({
      eventId,
      aggregateRevision: 3,
      expectedReadModelVersion: this.expectedProjectionVersion,
      committedAt: '2026-08-30T09:45:00Z',
    }, options);
  }

  async listAnnotationBatches(
    _projectId: string,
    options?: PushEvaluatorQualityRequestOptions,
  ) {
    return this.settle(this.bundle.annotationBatches, options);
  }

  async getMyAnnotationAssignment(
    _projectId: string,
    _batchId: string,
    _mode: PushEvaluatorQualityAnnotationMode = 'REVIEWER',
    options?: PushEvaluatorQualityRequestOptions,
  ) {
    return this.settle(this.bundle.assignment, options);
  }

  async submitAnnotationVote(
    _projectId: string,
    annotationUnitId: string,
    _request: PushQualityAnnotationVoteRequestV1,
    context: PushEvaluatorQualityAssignmentCommandContext,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<void> {
    if (!context.idempotencyKey) {
      throw new PushEvaluatorQualityFixtureError(422, 'IDEMPOTENCY_KEY_REQUIRED', 'Idempotency key обязателен.');
    }
    if (context.ifMatch !== String(this.bundle.assignment.assignmentRevision)) {
      throw new PushEvaluatorQualityFixtureError(
        412, 'ANNOTATION_ASSIGNMENT_STALE',
        'Assignment изменился. Получите актуальную строку.',
      );
    }
    if (context.leaseToken !== this.bundle.assignment.leaseToken) {
      throw new PushEvaluatorQualityFixtureError(
        409, 'ANNOTATION_ASSIGNMENT_LEASE_INVALID',
        'Lease разметки истёк или принадлежит другой сессии.',
      );
    }
    const unit = this.bundle.assignment.units.find(item => (
      item.annotationUnitId === annotationUnitId
    ));
    if (!unit) {
      throw new PushEvaluatorQualityFixtureError(404, 'ANNOTATION_UNIT_NOT_FOUND', 'Строка разметки не найдена.');
    }
    unit.state = 'VOTED';
    this.bundle.assignment.progress += 1;
    this.bundle.assignment.assignmentRevision += 1;
    await this.settle(undefined, options);
  }

  async submitAnnotationAdjudication(
    projectId: string,
    annotationUnitId: string,
    request: PushQualityAnnotationVoteRequestV1,
    context: PushEvaluatorQualityAssignmentCommandContext,
    options?: PushEvaluatorQualityRequestOptions,
  ): Promise<void> {
    await this.submitAnnotationVote(
      projectId,
      annotationUnitId,
      request,
      context,
      options,
    );
    const unit = this.bundle.assignment.units.find(item => (
      item.annotationUnitId === annotationUnitId
    ));
    if (unit) unit.state = 'ADJUDICATED';
  }
}
