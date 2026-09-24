import { describe, expect, it } from 'vitest';
import type { PushProfileForm } from './pushProfileApi';
import { diffPushProfileForms } from './pushProfileVersionDiff';

const versionA = '40000000-0000-4000-8000-000000000001';
const versionB = '40000000-0000-4000-8000-000000000002';

const profile = (): PushProfileForm => ({
  schemaVersion: 'push-evaluation-profile-v2',
  name: 'Профиль',
  description: 'Описание',
  preset: 'RECOMMENDED',
  evaluatorBindings: [
    {
      evaluatorCode: 'CHECK_A',
      evaluatorVersionId: versionA,
      referenceBindings: { BRAND_DICTIONARY: versionA },
      enabled: true,
    },
    {
      evaluatorCode: 'CHECK_B',
      evaluatorVersionId: versionB,
      enabled: true,
    },
  ],
  scoreFormula: {
    schemaVersion: 'push-profile-score-formula-v3',
    reducer: 'WEIGHTED_MEAN',
    groups: [
      { groupId: 'QUALITY', label: 'Качество', weight: 100, order: 0, aggregation: 'AVERAGE', participatesInCalculation: true, enabled: true },
    ],
    evaluatorWeights: [
      { evaluatorCode: 'CHECK_A', evaluatorVersionId: versionA, groupId: 'QUALITY', weight: 50, aggregation: 'AVERAGE', participatesInCalculation: true, enabled: true },
      { evaluatorCode: 'CHECK_B', evaluatorVersionId: versionB, groupId: 'QUALITY', weight: 50, aggregation: 'AVERAGE', participatesInCalculation: true, enabled: true },
    ],
    missingResultPolicy: 'EXCLUDE_WITH_COVERAGE',
    minimumCoverage: 0.9,
    displayBands: [
      { bandCode: 'LOW', label: 'Низкая', lowerInclusive: 0, upperExclusive: 0.5, colorToken: 'red' },
      { bandCode: 'HIGH', label: 'Высокая', lowerInclusive: 0.5, upperExclusive: 1, colorToken: 'green' },
    ],
    roundingPolicy: { mode: 'HALF_UP', displayScale: 1 },
  },
  decisionPolicy: {
    schemaVersion: 'push-score-decision-policy-v1',
    rowVerdictBands: [
      { verdict: 'REVIEW', minInclusive: 0, maxExclusive: 0.5 },
      { verdict: 'PASS', minInclusive: 0.5, maxInclusive: 1 },
    ],
    floorRules: [{ scope: 'EVALUATOR', targets: ['CHECK_A'], minimumScore: 0.4, operator: 'GREATER_THAN_OR_EQUAL', onBreach: 'REVIEW', allowAdvisory: false, hardGate: true }],
    incompleteResultAction: 'REVIEW',
    batchPolicy: { inheritWorstRowVerdict: true, partialFailureAction: 'REVIEW', incompleteAuditAction: 'REVIEW', minimumScore: 0.5, belowMinimumAction: 'REVIEW' },
    platformHardGatePolicyVersion: 'push-hard-gates-v1',
  },
});

describe('diffPushProfileForms', () => {
  it('does not report a semantic change when collections are merely reordered', () => {
    const base = profile();
    const draft = {
      ...profile(),
      evaluatorBindings: [...profile().evaluatorBindings].reverse(),
      scoreFormula: {
        ...profile().scoreFormula!,
        groups: [{ ...profile().scoreFormula!.groups[0], order: 5 }],
        evaluatorWeights: [...profile().scoreFormula!.evaluatorWeights].reverse(),
        displayBands: [...profile().scoreFormula!.displayBands].reverse(),
      },
      decisionPolicy: {
        ...profile().decisionPolicy!,
        rowVerdictBands: [...profile().decisionPolicy!.rowVerdictBands].reverse(),
      },
    } satisfies PushProfileForm;

    expect(diffPushProfileForms(base, draft)).toEqual({ sections: [], changedItemCount: 0 });
  });

  it('groups meaningful configuration changes under readable sections', () => {
    const base = profile();
    const draft = profile();
    draft.name = 'Новый профиль';
    draft.evaluatorBindings[0] = { ...draft.evaluatorBindings[0], evaluatorVersionId: versionB };
    draft.scoreFormula = {
      ...draft.scoreFormula!,
      evaluatorWeights: [
        { ...draft.scoreFormula!.evaluatorWeights[0], evaluatorVersionId: versionB, weight: 40 },
        { ...draft.scoreFormula!.evaluatorWeights[1], weight: 60 },
      ],
      minimumCoverage: 0.8,
    };
    draft.decisionPolicy = {
      ...draft.decisionPolicy!,
      floorRules: [{ ...draft.decisionPolicy!.floorRules[0], hardGate: false }],
    };

    const result = diffPushProfileForms(base, draft);

    expect(result.sections.map(section => section.id)).toEqual([
      'identity', 'evaluators', 'calculation', 'thresholds',
    ]);
    expect(result.changedItemCount).toBe(6);
    expect(result.sections.flatMap(section => section.items).map(item => item.label)).toEqual(expect.arrayContaining([
      'Название', 'Проверка CHECK_A', 'Расчёт проверки CHECK_A',
      'Минимальное покрытие', 'Правило блокировки проверки: CHECK_A',
    ]));
  });

  it('shows an added configuration instead of masking first publication as an empty diff', () => {
    const empty: PushProfileForm = {
      schemaVersion: 'push-evaluation-profile-v1', name: '', description: null,
      preset: 'RECOMMENDED', evaluatorBindings: [],
    };

    const result = diffPushProfileForms(empty, profile());

    expect(result.changedItemCount).toBeGreaterThan(0);
    expect(result.sections.flatMap(section => section.items).some(item => (
      item.change === 'ADDED'
    ))).toBe(true);
  });

  it('compares selected dictionary entries without a false change from their order', () => {
    const base = profile();
    base.evaluatorBindings[0] = {
      ...base.evaluatorBindings[0],
      referenceEntryBindings: { BRAND_DICTIONARY: [versionA, versionB] },
    };
    const reordered = profile();
    reordered.evaluatorBindings[0] = {
      ...reordered.evaluatorBindings[0],
      referenceEntryBindings: { BRAND_DICTIONARY: [versionB, versionA] },
    };

    expect(diffPushProfileForms(base, reordered)).toEqual({ sections: [], changedItemCount: 0 });

    reordered.evaluatorBindings[0] = {
      ...reordered.evaluatorBindings[0],
      referenceEntryBindings: { BRAND_DICTIONARY: [versionA] },
    };

    const result = diffPushProfileForms(base, reordered);
    expect(result.sections.map(section => section.id)).toEqual(['evaluators']);
    expect(result.sections[0].items[0]).toMatchObject({
      label: 'Проверка CHECK_A',
      change: 'MODIFIED',
    });
  });

  it('provides readable review text while keeping raw IDs in technical values', () => {
    const groupId = 'GROUP_QUALITY1';
    const base = profile();
    const draft = profile();
    for (const form of [base, draft]) {
      form.scoreFormula!.groups[0].groupId = groupId;
      form.scoreFormula!.evaluatorWeights.forEach(member => { member.groupId = groupId; });
      form.scoreFormula!.scoreBandOverrides = [{
        scope: 'GROUP', target: groupId,
        redLowerInclusive: 0, yellowLowerInclusive: 0.5, greenLowerInclusive: 0.8,
      }];
      form.decisionPolicy!.floorRules = [{
        scope: 'GROUP', targets: [groupId], minimumScore: 0.4,
        operator: 'GREATER_THAN_OR_EQUAL', onBreach: 'REVIEW',
        allowAdvisory: false, hardGate: true,
      }];
    }
    draft.evaluatorBindings[0].evaluatorVersionId = versionB;
    draft.scoreFormula!.scoreBandOverrides![0].greenLowerInclusive = 0.9;
    draft.decisionPolicy!.floorRules[0].minimumScore = 0.6;

    const items = diffPushProfileForms(base, draft).sections.flatMap(section => section.items);
    expect(items.map(candidate => `${candidate.label} ${candidate.summary}`).join(' '))
      .not.toMatch(/GROUP_QUALITY1|40000000-0000-4000-8000/);
    expect(items).toEqual(expect.arrayContaining([
      expect.objectContaining({ label: 'Порог группы Качество', summary: 'Изменены: зелёная граница.' }),
      expect.objectContaining({ label: 'Правило блокировки группы: Качество', summary: 'Изменены: минимальная оценка.' }),
      expect.objectContaining({ label: 'Проверка CHECK_A', summary: 'Изменены: закреплённая версия проверки.' }),
    ]));
    expect(items.find(candidate => candidate.label === 'Проверка CHECK_A')?.after).toContain(versionB);
    expect(items.find(candidate => candidate.label === 'Проверка CHECK_A')?.evaluatorCodes).toEqual(['CHECK_A']);
  });
});
