import { describe, expect, it } from 'vitest';
import {
  pushProfileErrorMessage,
  pushProfileFamilyHref,
  pushProfileFormErrors,
  pushProfileFormValidation,
  pushScoreFormulaErrors,
} from './pushProfileModel';
import { defaultPushScoreFormula } from './pushProfileScoreFormula';
import type { PushProfileForm } from './pushProfileApi';

const form = (): PushProfileForm => ({
  schemaVersion: 'push-evaluation-profile-v2',
  name: 'Профиль',
  description: null,
  preset: 'RECOMMENDED',
  evaluatorBindings: [{
    evaluatorCode: 'TITLE_LENGTH',
    evaluatorVersionId: '00000000-0000-4000-8000-000000000001',
    enabled: true,
  }],
});

describe('push profile form model', () => {
  it('builds one canonical route for a selected draft or published version', () => {
    expect(pushProfileFamilyHref('family-1', 'project-1', { draftId: 'draft-1' }))
      .toBe('/ai-agent-testing/push-quality/profiles/family-1?projectId=project-1&draftId=draft-1');
    expect(pushProfileFamilyHref('family-1', 'project-1', { version: 5 }))
      .toBe('/ai-agent-testing/push-quality/profiles/family-1?projectId=project-1&version=5');
  });

  it('accepts a profile that pins one exact evaluator version', () => {
    expect(pushProfileFormErrors(form())).toEqual([]);
  });

  it('accepts a historical read-only form without current status flags', () => {
    const historical = form();
    historical.schemaVersion = 'push-evaluation-profile-v1';
    historical.evaluatorBindings = historical.evaluatorBindings.map(({ enabled: _enabled, ...binding }) => binding);
    expect(pushProfileFormErrors(historical)).toEqual([]);
  });

  it('requires at least one evaluator', () => {
    const source = form();
    source.evaluatorBindings = [];
    expect(pushProfileFormErrors(source)).toEqual([
      'Выберите хотя бы одну проверку.',
    ]);
  });

  it('does not count an enabled check inside a disabled group as executable', () => {
    const source = form();
    const formula = defaultPushScoreFormula(source.evaluatorBindings);
    source.scoreFormula = {
      ...formula,
      groups: formula.groups.map(group => ({ ...group, enabled: false })),
    };

    expect(pushProfileFormValidation(source).fieldErrors.evaluators).toContain(
      'Включите хотя бы одну проверку вне выключенной группы.',
    );
    expect(source.evaluatorBindings[0].enabled).toBe(true);
  });

  it('maps required identity errors back to their controls', () => {
    const source = form();
    source.name = '   ';

    expect(pushProfileFormValidation(source).fieldErrors).toMatchObject({
      name: ['Укажите название профиля.'],
    });
  });

  it('reports a group that cannot fit positive integer weights instead of accepting zero', () => {
    const source = form();
    source.evaluatorBindings = Array.from({ length: 101 }, (_, index) => ({
      evaluatorCode: `CHECK_${String(index).padStart(3, '0')}`,
      evaluatorVersionId: `00000000-0000-4000-8000-${String(index + 1).padStart(12, '0')}`,
    }));
    source.scoreFormula = {
      schemaVersion: 'push-profile-score-formula-v2',
      reducer: 'WEIGHTED_MEAN',
      groups: [{ groupId: 'QUALITY', label: 'Качество', weight: 100, order: 0 }],
      evaluatorWeights: source.evaluatorBindings.map((binding, index) => ({
        ...binding,
        groupId: 'QUALITY',
        weight: index < 100 ? 1 : 0,
      })),
      missingResultPolicy: 'EXCLUDE_WITH_COVERAGE',
      minimumCoverage: 0.9,
      displayBands: [{
        bandCode: 'ALL',
        label: 'Весь диапазон',
        lowerInclusive: 0,
        upperExclusive: 1,
        colorToken: 'success',
      }],
      roundingPolicy: { mode: 'HALF_UP', displayScale: 1 },
    };

    expect(pushProfileFormValidation(source).fieldErrors.formula).toEqual(expect.arrayContaining([
      'Вес каждой проверки должен быть целым числом от 1% до 100%.',
      expect.stringContaining('В группе «Качество» 101 проверок'),
    ]));
  });

  it('uses one structural formula validator for exact membership, coverage, and display bands', () => {
    const source = form();
    const valid = defaultPushScoreFormula(source.evaluatorBindings);
    expect(pushScoreFormulaErrors(valid, source.evaluatorBindings)).toEqual([]);
    expect(valid.groups[0].groupId).toMatch(/^GROUP_[A-Z0-9]+$/);
    expect(valid.evaluatorWeights.every(member => member.groupId === valid.groups[0].groupId))
      .toBe(true);

    expect(pushScoreFormulaErrors({ ...valid, minimumCoverage: 0 }, source.evaluatorBindings))
      .toContain('Укажите минимальное покрытие от 0,01 до 1.');
    expect(pushScoreFormulaErrors({
      ...valid,
      displayBands: valid.displayBands.map((band, index) => index === 1
        ? { ...band, lowerInclusive: 0.6 }
        : band),
    }, source.evaluatorBindings)).toContain(
      'Диапазоны оценки должны без разрывов покрывать значения от 0 до 1.',
    );
    expect(pushScoreFormulaErrors({
      ...valid,
      evaluatorWeights: valid.evaluatorWeights.map(member => ({
        ...member,
        evaluatorVersionId: '00000000-0000-4000-8000-000000000099',
      })),
    }, source.evaluatorBindings)).toContain(
      'В расчёте оценки можно использовать только выбранные проверки с их точными версиями.',
    );
  });

  it('validates the active budget without deleting a disabled check weight', () => {
    const source = form();
    const paused = {
      evaluatorCode: 'PAUSED_CHECK',
      evaluatorVersionId: '00000000-0000-4000-8000-000000000002',
      enabled: false,
    };
    source.evaluatorBindings.push(paused);
    const valid = defaultPushScoreFormula(source.evaluatorBindings.slice(0, 1));
    const configured = {
      ...valid,
      evaluatorWeights: [
        ...valid.evaluatorWeights,
        {
          ...paused,
          groupId: valid.groups[0].groupId,
          weight: 25,
          aggregation: 'AVERAGE' as const,
          participatesInCalculation: true,
        },
      ],
    };

    expect(pushScoreFormulaErrors(configured, source.evaluatorBindings)).toEqual([]);
    expect(pushScoreFormulaErrors({
      ...configured,
      evaluatorWeights: configured.evaluatorWeights.map(member => (
        member.evaluatorCode === paused.evaluatorCode
          ? { ...member, enabled: true }
          : member
      )),
    }, source.evaluatorBindings)).toContain('Статус проверки в выборе и формуле должен совпадать.');
  });

  it('matches the bounded formula contract for editable structural fields', () => {
    const source = form();
    const valid = defaultPushScoreFormula(source.evaluatorBindings);
    const cases: Array<{
      name: string;
      candidate: PushProfileForm['scoreFormula'];
      error: string;
    }> = [
      {
        name: 'schema',
        candidate: {
          ...valid,
          schemaVersion: 'push-profile-score-formula-v4',
        } as unknown as PushProfileForm['scoreFormula'],
        error: 'Версия схемы или reducer формулы не поддерживается.',
      },
      {
        name: 'blank group label',
        candidate: {
          ...valid,
          groups: valid.groups.map(group => ({ ...group, label: '   ' })),
        },
        error: 'У каждой scoring-группы должны быть корректные код и название.',
      },
      {
        name: 'duplicate display code',
        candidate: {
          ...valid,
          displayBands: valid.displayBands.map(band => ({ ...band, bandCode: 'SAME' })),
        },
        error: 'Коды визуальных диапазонов оценки не должны повторяться.',
      },
      {
        name: 'rounding',
        candidate: {
          ...valid,
          roundingPolicy: { mode: 'HALF_UP', displayScale: 4 },
        } as unknown as PushProfileForm['scoreFormula'],
        error: 'Формула поддерживает только HALF_UP и display scale от 0 до 3.',
      },
    ];

    cases.forEach(({ name, candidate, error }) => {
      expect(pushScoreFormulaErrors(candidate, source.evaluatorBindings), name).toContain(error);
    });
  });

  it('turns profile failure codes into actionable messages', () => {
    const conflict = Object.assign(
      new Error('PROFILE_DRAFT_VERSION_CONFLICT'),
      { status: 412 },
    );

    expect(pushProfileErrorMessage(conflict)).toBe(
      'На сервере уже сохранена более новая версия черновика.',
    );
    expect(pushProfileErrorMessage(new Error('PROFILE_UNKNOWN_FAILURE'))).toBe(
      'Сервер не смог выполнить операцию с профилем. Повторите попытку.',
    );
  });

});
