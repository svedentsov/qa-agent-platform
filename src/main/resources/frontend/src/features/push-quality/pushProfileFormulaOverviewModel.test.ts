import { describe, expect, it } from 'vitest';
import type {
  PushProfileFormV2,
  PushScoreFormulaDefinitionV3,
} from './pushProfileScoreFormula';
import {
  buildPushProfileFormulaOverviewModel,
  PUSH_SCORE_AGGREGATION_DETAILS,
} from './pushProfileFormulaOverviewModel';

const formula = (): PushScoreFormulaDefinitionV3 => ({
  schemaVersion: 'push-profile-score-formula-v3',
  reducer: 'WEIGHTED_MEAN',
  groups: [
    {
      groupId: 'QUALITY',
      label: 'Качество',
      weight: 60,
      order: 1,
      aggregation: 'AVERAGE',
      participatesInCalculation: true,
      enabled: true,
    },
    {
      groupId: 'RISK',
      label: 'Риск',
      weight: 20,
      order: 0,
      aggregation: 'MINIMUM',
      participatesInCalculation: true,
      enabled: true,
    },
    {
      groupId: 'ARCHIVED',
      label: 'Архивная группа',
      weight: 10,
      order: 2,
      aggregation: 'P95',
      participatesInCalculation: true,
      enabled: false,
    },
  ],
  evaluatorWeights: [
    {
      evaluatorCode: 'CORE',
      evaluatorVersionId: 'core-v1',
      groupId: 'QUALITY',
      weight: 70,
      aggregation: 'AVERAGE',
      participatesInCalculation: true,
      enabled: true,
    },
    {
      evaluatorCode: 'EDGE',
      evaluatorVersionId: 'edge-v1',
      groupId: 'QUALITY',
      weight: 30,
      aggregation: 'P50',
      participatesInCalculation: true,
      enabled: true,
    },
    {
      evaluatorCode: 'DISABLED_CHECK',
      evaluatorVersionId: 'disabled-v1',
      groupId: 'QUALITY',
      weight: 5,
      aggregation: 'MAXIMUM',
      participatesInCalculation: true,
      enabled: false,
    },
    {
      evaluatorCode: 'ADVISORY_CHECK',
      evaluatorVersionId: 'advisory-v1',
      groupId: 'QUALITY',
      weight: 5,
      aggregation: 'P99',
      participatesInCalculation: false,
      enabled: true,
    },
    {
      evaluatorCode: 'RISK_CHECK',
      evaluatorVersionId: 'risk-v1',
      groupId: 'RISK',
      weight: 100,
      aggregation: 'MINIMUM',
      participatesInCalculation: true,
      enabled: true,
    },
    {
      evaluatorCode: 'ARCHIVED_CHECK',
      evaluatorVersionId: 'archived-v1',
      groupId: 'ARCHIVED',
      weight: 100,
      aggregation: 'P95',
      participatesInCalculation: true,
      enabled: true,
    },
    {
      evaluatorCode: 'STANDALONE',
      evaluatorVersionId: 'standalone-v1',
      groupId: null,
      weight: 10,
      aggregation: 'P99',
      participatesInCalculation: true,
      enabled: true,
    },
  ],
  missingResultPolicy: 'EXCLUDE_WITH_COVERAGE',
  minimumCoverage: 0.9,
  displayBands: [{
    bandCode: 'ALL',
    label: 'Весь диапазон',
    lowerInclusive: 0,
    upperExclusive: 1,
    colorToken: 'neutral',
  }],
  roundingPolicy: { mode: 'HALF_UP', displayScale: 1 },
});
const form = (scoreFormula = formula()): PushProfileFormV2 => ({
  schemaVersion: 'push-evaluation-profile-v2',
  name: 'Профиль',
  description: null,
  preset: 'RECOMMENDED',
  evaluatorBindings: scoreFormula.evaluatorWeights.map(member => ({
    evaluatorCode: member.evaluatorCode,
    evaluatorVersionId: member.evaluatorVersionId,
    enabled: member.enabled,
  })),
  scoreFormula,
});

describe('push profile formula overview model', () => {
  it('keeps groups and standalone checks at the top level without double-counting children', () => {
    const model = buildPushProfileFormulaOverviewModel(form(), new Map([
      ['CORE', 'Основная проверка'],
      ['STANDALONE', 'Самостоятельная проверка'],
    ]));

    expect(model.groups.map(group => group.id)).toEqual([
      'RISK',
      'QUALITY',
      'ARCHIVED',
    ]);
    expect(model.topLevelTerms.map(term => term.id)).toEqual([
      'RISK',
      'QUALITY',
      'ARCHIVED',
      'STANDALONE',
    ]);
    expect(model.topLevelTerms.filter(term => term.kind === 'EVALUATOR'))
      .toHaveLength(1);
    expect(model.groups.find(group => group.id === 'QUALITY')?.children.map(child => child.id))
      .toEqual(['CORE', 'EDGE', 'DISABLED_CHECK', 'ADVISORY_CHECK']);
    expect(model.groups.flatMap(group => group.children).filter(child => child.id === 'CORE'))
      .toHaveLength(1);
    expect(model.allTerms).toHaveLength(10);
    expect(model.allTerms.map(term => term.id)).toEqual(expect.arrayContaining([
      'CORE',
      'EDGE',
      'RISK_CHECK',
      'ARCHIVED_CHECK',
      'STANDALONE',
    ]));
    expect(model.groups.find(group => group.id === 'QUALITY')?.children[0]?.label)
      .toBe('Основная проверка');
  });

  it('preserves inactive children and explains effective participation through the parent', () => {
    const model = buildPushProfileFormulaOverviewModel(form());
    const quality = model.groups.find(group => group.id === 'QUALITY')!;
    const archived = model.groups.find(group => group.id === 'ARCHIVED')!;
    const disabled = quality.children.find(child => child.id === 'DISABLED_CHECK')!;
    const advisory = quality.children.find(child => child.id === 'ADVISORY_CHECK')!;
    const archivedChild = archived.children[0]!;

    expect(quality.active).toBe(true);
    expect(quality.childrenParticipatingWeightTotal).toBe(100);
    expect(disabled).toMatchObject({
      active: false,
      enabled: false,
      reason: 'DISABLED',
      reasonLabel: 'Выключена',
      groupId: 'QUALITY',
    });
    expect(advisory).toMatchObject({
      active: false,
      enabled: true,
      participatesInCalculation: false,
      reason: 'OUTSIDE_NUMERIC_SCORE',
      reasonLabel: 'Вне числовой оценки',
    });
    expect(archivedChild).toMatchObject({
      active: false,
      enabled: true,
      parentEnabled: false,
      reason: 'GROUP_DISABLED',
      reasonLabel: 'Группа выключена',
    });
    expect(model.excludedTerms.map(term => term.id)).toEqual(expect.arrayContaining([
      'ARCHIVED',
      'ARCHIVED_CHECK',
      'DISABLED_CHECK',
      'ADVISORY_CHECK',
    ]));
  });

  it('exposes all supported operations, configured shares, and coverage rules without a runtime score', () => {
    const operations = ['MAXIMUM', 'AVERAGE', 'MINIMUM', 'P50', 'P95', 'P99'] as const;
    expect(operations.map(code => PUSH_SCORE_AGGREGATION_DETAILS[code].label)).toEqual([
      'Максимум',
      'Среднее с учётом весов',
      'Минимум',
      'Перцентиль P50',
      'Перцентиль P95',
      'Перцентиль P99',
    ]);
    expect(operations.map(code => PUSH_SCORE_AGGREGATION_DETAILS[code].expression)).toEqual([
      'G = max(sᵢ)',
      'G = Σ(vᵢ × sᵢ) / Σ(vᵢ)',
      'G = min(sᵢ)',
      'G = P50(sᵢ)',
      'G = P95(sᵢ)',
      'G = P99(sᵢ)',
    ]);

    const model = buildPushProfileFormulaOverviewModel(form());
    expect(model.topLevelConfiguredWeightTotal).toBe(100);
    expect(model.topLevelParticipatingWeightTotal).toBe(90);
    expect(model.topLevelExcludedWeightTotal).toBe(10);
    expect(model.denominator).toMatchObject({
      configuredWeight: 90,
      runtimeWeight: null,
    });
    expect(model.coverage).toMatchObject({
      policy: 'EXCLUDE_WITH_COVERAGE',
      minimumCoverage: 0.9,
      basis: 'WEIGHTED_APPLICABLE_RESULTS',
    });
    expect(model.actualScore).toBeNull();
    expect(model.groups.every(group => group.actualContribution === null)).toBe(true);
    expect(model.topLevelExpression).toContain('Σ(участвующие веса с оценкой)');
  });

  it('returns an explicit empty structure when the profile has no score formula', () => {
    const source = form();
    delete source.scoreFormula;

    const model = buildPushProfileFormulaOverviewModel(source);

    expect(model).toMatchObject({
      hasFormula: false,
      reducer: null,
      topLevelExpression: null,
      actualScore: null,
    });
    expect(model.topLevelTerms).toEqual([]);
    expect(model.coverage.description).toBe('Формула оценки не настроена.');
  });
});
