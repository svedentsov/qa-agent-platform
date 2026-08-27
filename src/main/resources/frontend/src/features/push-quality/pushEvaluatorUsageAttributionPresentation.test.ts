import { describe, expect, it } from 'vitest';
import type {
  PushEvaluatorUsageAttributionLineageV1,
  PushEvaluatorUsageAttributionSummaryV1,
} from './pushQualityAuditApiContract.generated';
import {
  compactPushEvaluatorRateCardId,
  formatPushEvaluatorAllocation,
  formatPushEvaluatorAuthoritativeTokens,
  formatPushEvaluatorAttributedCost,
  formatPushEvaluatorLineageCost,
  formatPushEvaluatorLineageUsage,
  pushEvaluatorAttributionStatusLabel,
  selectPushEvaluatorAuthoritativeUsage,
  selectPushEvaluatorSummaryUsage,
} from './pushEvaluatorUsageAttributionPresentation';

const lineage = (
  overrides: Partial<PushEvaluatorUsageAttributionLineageV1> = {},
): PushEvaluatorUsageAttributionLineageV1 => ({
  status: 'EXACT',
  provider: 'OLLAMA',
  model: 'qwen3:32b',
  currency: 'USD',
  rateCardVersionId: '11111111-2222-3333-4444-555555555555',
  attemptCount: 2,
  inputTokens: 120,
  outputTokens: 30,
  latencyMillis: 250,
  attributedCost: 0.012345,
  allocationMethod: 'SINGLE',
  allocationFraction: 1,
  ...overrides,
});

describe('evaluator usage attribution presentation', () => {
  it('shows an authoritative amount only with one confirmed currency', () => {
    const attribution: PushEvaluatorUsageAttributionSummaryV1 = {
      status: 'EXACT',
      attributedCost: 0.012345,
      lineage: [lineage()],
    };

    expect(pushEvaluatorAttributionStatusLabel(attribution.status))
      .toBe('Точная');
    expect(formatPushEvaluatorAttributedCost(attribution, true))
      .toBe('0,012345 USD');
  });

  it('does not invent a cost for incomplete or contradictory lineage', () => {
    expect(formatPushEvaluatorAttributedCost({
      status: 'PARTIAL',
      attributedCost: null,
      lineage: [lineage({ status: 'PARTIAL', attributedCost: null })],
    }, true)).toBe('Не рассчитана');
    expect(formatPushEvaluatorAttributedCost({
      status: 'EXACT',
      attributedCost: 1,
      lineage: [lineage(), lineage({ currency: 'RUB' })],
    }, true)).toBe('Валюта не подтверждена');
    expect(formatPushEvaluatorAttributedCost(undefined, true)).toBe('Нет данных');
  });

  it('keeps rate-card and allocation lineage compact without dropping identity', () => {
    const item = lineage({
      allocationMethod: 'EQUAL_BY_BOUND_EVALUATOR_V1',
      allocationFraction: 0.25,
    });

    expect(formatPushEvaluatorAllocation(lineage()).replace(/\s/g, ' '))
      .toBe('Один вызов — одна проверка · 100 %');
    expect(compactPushEvaluatorRateCardId(item.rateCardVersionId))
      .toBe('11111111…5555');
    expect(formatPushEvaluatorAllocation(item).replace(/\s/g, ' '))
      .toBe('Поровну между привязанными проверками · 25 %');
    expect(formatPushEvaluatorLineageUsage(item, true))
      .toBe('2 выз. · 150 токенов');
    expect(formatPushEvaluatorLineageCost(item, true)).toBe('0,012345 USD');
  });

  it('hides aggregate and lineage cost when usage is unavailable', () => {
    const attribution: PushEvaluatorUsageAttributionSummaryV1 = {
      status: 'PARTIAL',
      attributedCost: 0.012345,
      lineage: [lineage({ status: 'PARTIAL' })],
    };

    expect(formatPushEvaluatorAttributedCost(attribution, false)).toBe('—');
    expect(formatPushEvaluatorLineageCost(attribution.lineage[0], false)).toBe('—');
  });

  it('fails closed until confirmed summary usage and execution detail agree', () => {
    const execution = {
      inputTokens: 0,
      outputTokens: 0,
      latencyMillis: 0,
    };

    expect(selectPushEvaluatorAuthoritativeUsage(false, execution)).toBeNull();
    expect(selectPushEvaluatorAuthoritativeUsage(true, undefined)).toBeNull();
    expect(formatPushEvaluatorAuthoritativeTokens(
      selectPushEvaluatorAuthoritativeUsage(false, execution),
    )).toBe('—');
    expect(formatPushEvaluatorLineageUsage(lineage({
      inputTokens: 0,
      outputTokens: 0,
      latencyMillis: 0,
    }), false)).toBe('—');

    expect(selectPushEvaluatorAuthoritativeUsage(true, execution))
      .toEqual(execution);
    expect(formatPushEvaluatorAuthoritativeTokens(execution)).toBe('0');
  });

  it('does not present legacy summary zeroes as observed usage', () => {
    const summary = {
      evaluatorCode: 'M-01',
      evaluatorName: 'Оффер',
      evaluatorDescription: null,
      familyCode: 'MARKETING',
      scoreGroupId: 'marketing',
      expectedRows: 1,
      observedRows: 1,
      scoredRows: 1,
      notApplicableRows: 0,
      failedRows: 0,
      missingRows: 0,
      coveragePercent: 100,
      averageScore: 98,
      inputTokens: 0,
      outputTokens: 0,
      processingDurationMillis: 0,
      usageAvailable: false,
      status: 'COMPLETED' as const,
    };

    expect(selectPushEvaluatorSummaryUsage(summary)).toBeNull();
    expect(formatPushEvaluatorAuthoritativeTokens(
      selectPushEvaluatorSummaryUsage(summary),
    )).toBe('—');
    expect(selectPushEvaluatorSummaryUsage({
      ...summary,
      usageAvailable: true,
    })).toEqual({
      inputTokens: 0,
      outputTokens: 0,
      latencyMillis: 0,
    });
  });

  it('uses execution-detail values and rejects malformed usage', () => {
    const detailUsage = selectPushEvaluatorAuthoritativeUsage(true, {
      inputTokens: 140,
      outputTokens: 35,
      latencyMillis: 875,
    });

    expect(detailUsage).toEqual({
      inputTokens: 140,
      outputTokens: 35,
      latencyMillis: 875,
    });
    expect(formatPushEvaluatorAuthoritativeTokens(detailUsage)).toBe('175');
    expect(selectPushEvaluatorAuthoritativeUsage(true, {
      inputTokens: Number.NaN,
      outputTokens: 0,
      latencyMillis: 0,
    })).toBeNull();
  });
});
