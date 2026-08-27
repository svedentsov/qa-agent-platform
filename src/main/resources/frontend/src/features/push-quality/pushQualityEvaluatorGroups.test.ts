import { describe, expect, it } from 'vitest';
import {
  PUSH_EVALUATOR_GROUPS,
  pushEvaluatorGroupCodeForFamily,
  summarizePushEvaluatorGroups,
} from './pushQualityEvaluatorGroups';
import type { PushEvaluatorResultSummaryItem } from './types';

const item = (
  evaluatorCode: string,
  familyCode: string,
  averageScore = 100,
): PushEvaluatorResultSummaryItem => ({
  evaluatorCode,
  evaluatorName: evaluatorCode,
  evaluatorDescription: null,
  familyCode,
  scoreGroupId: 'OVERALL_QUALITY',
  expectedRows: 10,
  observedRows: 10,
  scoredRows: 10,
  notApplicableRows: 0,
  failedRows: 0,
  missingRows: 0,
  coveragePercent: 100,
  averageScore,
  inputTokens: 0,
  outputTokens: 0,
  processingDurationMillis: 0,
  usageAvailable: false,
  status: 'COMPLETED',
});

const FAMILY_COUNTS: Readonly<Record<string, number>> = {
  ADDRESS: 1,
  CALENDAR: 1,
  LENGTH: 3,
  HEALTH: 2,
  ALCOHOL: 1,
  CULTURE: 1,
  LEXICON: 4,
  REPETITION: 1,
  CALL_TO_ACTION: 1,
  PROMO: 6,
  PUNCTUATION: 6,
  INDEPENDENCE: 1,
  STYLE: 8,
  COUNTRY: 1,
  COMPOSITION: 5,
  BRAND: 7,
  FORMAT: 3,
  NUMBERS: 7,
  EMOJI: 8,
  ETHICS: 8,
};

describe('push evaluator UI groups', () => {
  it('maps the current 20 backend families to six balanced UI groups', () => {
    const sourceItems = Object.entries(FAMILY_COUNTS).flatMap(
      ([familyCode, count]) => Array.from(
        { length: count },
        (_, index) => item(`${familyCode}_${index + 1}`, familyCode),
      ),
    );

    const groups = summarizePushEvaluatorGroups(sourceItems);

    expect(PUSH_EVALUATOR_GROUPS).toHaveLength(6);
    expect(new Set(
      PUSH_EVALUATOR_GROUPS.flatMap(group => group.familyCodes),
    ).size).toBe(20);
    expect(groups.map(group => group.groupCode)).toEqual([
      'STRUCTURE',
      'LANGUAGE_STYLE',
      'PRESENTATION',
      'CONTEXT_DATA',
      'MARKETING_BRAND',
      'SAFETY_ETHICS',
    ]);
    expect(groups.map(group => group.evaluatorCount)).toEqual([
      9, 13, 17, 11, 14, 11,
    ]);
    expect(groups.reduce((sum, group) => sum + group.evaluatorCount, 0))
      .toBe(75);
  });

  it('weights a group score by evaluators and safely preserves unknown families', () => {
    const groups = summarizePushEvaluatorGroups([
      item('STYLE_1', 'STYLE', 100),
      item('STYLE_2', 'STYLE', 100),
      item('LEXICON_1', 'LEXICON', 40),
      item('FUTURE_1', 'FUTURE_FAMILY', 70),
    ]);

    expect(groups.find(group => group.groupCode === 'LANGUAGE_STYLE'))
      .toMatchObject({ evaluatorCount: 3, averageScore: 80 });
    expect(groups.find(group => group.groupCode === 'CONTEXT_DATA'))
      .toMatchObject({
      groupCode: 'CONTEXT_DATA',
      label: 'Контекст и данные',
      familyCodes: ['FUTURE_FAMILY'],
      evaluatorCount: 1,
      averageScore: 70,
    });
    expect(pushEvaluatorGroupCodeForFamily('FUTURE_FAMILY'))
      .toBe('CONTEXT_DATA');
  });

  it('can keep all six chart sectors when some groups have no results', () => {
    const groups = summarizePushEvaluatorGroups([
      item('STYLE_1', 'STYLE', 90),
    ], { includeEmpty: true });

    expect(groups).toHaveLength(6);
    expect(groups.find(group => group.groupCode === 'LANGUAGE_STYLE'))
      .toMatchObject({ evaluatorCount: 1, averageScore: 90 });
    expect(groups.find(group => group.groupCode === 'STRUCTURE'))
      .toMatchObject({ evaluatorCount: 0, averageScore: null });
  });
});
