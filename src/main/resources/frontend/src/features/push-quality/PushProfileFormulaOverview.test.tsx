import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { PushProfileFormulaOverview } from './PushProfileFormulaOverview';
import type { FormulaSelection } from './pushProfileFormulaOverviewModel';
import type { PushProfileFormV2 } from './pushProfileScoreFormula';

const model = {
  hasFormula: true,
  topLevelTerms: [
    {
      kind: 'GROUP',
      id: 'quality',
      label: 'Качество контента',
      groupId: 'quality',
      selection: { kind: 'GROUP', groupId: 'quality' },
      weight: 70,
      configuredWeight: 70,
      configuredSharePercent: 70,
      active: true,
      aggregation: 'AVERAGE',
      aggregationLabel: 'Среднее с учётом весов',
      aggregationExpression: 'G = Σ(vᵢ × sᵢ) / Σvᵢ',
      children: [
        {
          kind: 'EVALUATOR',
          id: 'tone',
          label: 'Тональность',
          evaluatorCode: 'tone',
          groupId: 'quality',
          selection: { kind: 'EVALUATOR', evaluatorCode: 'tone' },
          weight: 60,
          configuredWeight: 60,
          configuredSharePercent: 60,
          fullCompositionShare: 42,
          active: true,
          reason: null,
        },
        {
          kind: 'EVALUATOR',
          id: 'length',
          label: 'Длина текста',
          evaluatorCode: 'length',
          groupId: 'quality',
          selection: { kind: 'EVALUATOR', evaluatorCode: 'length' },
          weight: 40,
          configuredWeight: 40,
          configuredSharePercent: 40,
          fullCompositionShare: 28,
          active: true,
          reason: null,
        },
      ],
    },
    {
      kind: 'EVALUATOR',
      id: 'brand',
      label: 'Бренд',
      level: 'TOP_LEVEL',
      evaluatorCode: 'brand',
      groupId: null,
      selection: { kind: 'EVALUATOR', evaluatorCode: 'brand' },
      weight: 30,
      configuredWeight: 30,
      configuredSharePercent: 30,
      active: true,
      reason: null,
    },
  ],
  groups: [],
  standaloneEvaluators: [],
  participatingTerms: [],
  excludedTerms: [
    {
      kind: 'EVALUATOR',
      id: 'legacy',
      label: 'Архивная проверка',
      evaluatorCode: 'legacy',
      groupId: null,
      selection: { kind: 'EVALUATOR', evaluatorCode: 'legacy' },
      weight: 0,
      configuredWeight: 0,
      configuredSharePercent: 0,
      active: false,
      reasonLabel: 'Вне числовой оценки',
    },
  ],
  coverage: {
    policy: 'EXCLUDE_WITH_COVERAGE',
    minimumCoverage: 0.9,
  },
  denominator: {
    label: 'Сумма весов участников с оценкой',
    description: 'При полном составе сумма настроенных весов равна 100%; при неполном составе знаменатель определяется сервером по допустимым результатам.',
  },
  actualScore: null,
  topLevelParticipatingWeightTotal: 100,
};

model.groups = model.topLevelTerms.filter(term => term.kind === 'GROUP');
model.standaloneEvaluators = model.topLevelTerms.filter(term => term.kind === 'EVALUATOR');
model.participatingTerms = model.topLevelTerms;

vi.mock('./pushProfileFormulaOverviewModel', () => ({
  buildPushProfileFormulaOverviewModel: vi.fn(() => model),
}));

const form = {
  schemaVersion: 'push-evaluation-profile-v2',
  name: 'Профиль',
  description: null,
  preset: 'RECOMMENDED',
  evaluatorBindings: [],
  scoreFormula: {
    schemaVersion: 'push-profile-score-formula-v3',
    reducer: 'WEIGHTED_MEAN',
    groups: [],
    evaluatorWeights: [],
    missingResultPolicy: 'EXCLUDE_WITH_COVERAGE',
    minimumCoverage: 0.9,
    displayBands: [],
    roundingPolicy: { mode: 'HALF_UP', displayScale: 1 },
  },
} as unknown as PushProfileFormV2;

const renderOverview = (
  selection: FormulaSelection = null,
  onSelectionChange = vi.fn(),
) => render(
  <PushProfileFormulaOverview
    form={form}
    selection={selection}
    onSelectionChange={onSelectionChange}
  />,
);

describe('PushProfileFormulaOverview', () => {
  it('shows a two-level structure without inventing a numeric score', () => {
    renderOverview();

    expect(screen.getByRole('heading', { name: 'Структура оценки' })).toBeTruthy();
    expect(screen.queryByRole('heading', { name: 'Итоговая оценка' })).toBeNull();
    expect(screen.getByText('Формула расчёта')).toBeTruthy();
    expect(screen.getByRole('math')).toBeTruthy();
    expect(screen.getByText('Группа (среднее с учётом весов)')).toBeTruthy();
    expect(screen.getByRole('button', { name: /Группа «Качество контента».*2 проверки/ })).toBeTruthy();
    expect(screen.getByRole('button', { name: /Самостоятельная проверка «Бренд»/ })).toBeTruthy();
    expect(screen.queryByText('G = Σ(vᵢ × sᵢ) / Σvᵢ')).toBeNull();
    expect(screen.getByRole('math').getAttribute('aria-label')).toContain('групп и самостоятельных проверок');
    expect(screen.queryByText('Неполные результаты')).toBeNull();
    expect(screen.queryByText('Итог аудита')).toBeNull();
    expect(screen.queryByText(/Выберите элемент, чтобы найти его в таблицах/)).toBeNull();
  });

  it('opens a group, exposes child checks, and toggles a shared selection', () => {
    const onSelectionChange = vi.fn();
    const view = renderOverview(null, onSelectionChange);

    const group = screen.getByRole('button', { name: /Группа «Качество контента»/ });
    fireEvent.click(group);
    expect(group.getAttribute('aria-expanded')).toBe('true');
    expect(screen.getByText('G = Σ(vᵢ × sᵢ) / Σvᵢ')).toBeTruthy();
    expect(screen.getByRole('button', { name: /Проверка «Тональность»/ })).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Свернуть' })).toBeNull();
    expect(onSelectionChange).toHaveBeenLastCalledWith({ kind: 'GROUP', groupId: 'quality' });

    fireEvent.click(screen.getByRole('button', { name: /Проверка «Тональность»/ }));
    expect(onSelectionChange).toHaveBeenLastCalledWith({
      kind: 'EVALUATOR',
      evaluatorCode: 'tone',
    });

    view.rerender(
      <PushProfileFormulaOverview
        form={form}
        selection={{ kind: 'GROUP', groupId: 'quality' }}
        onSelectionChange={onSelectionChange}
      />,
    );
    const selectedGroup = screen.getByRole('button', { name: /Группа «Качество контента»/ });
    fireEvent.click(selectedGroup);
    expect(onSelectionChange).toHaveBeenLastCalledWith(null);
    view.rerender(
      <PushProfileFormulaOverview
        form={form}
        selection={null}
        onSelectionChange={onSelectionChange}
      />,
    );
    expect(screen.getByRole('button', { name: /Группа «Качество контента»/ })
      .getAttribute('aria-pressed')).toBe('false');
  });

  it('reveals every term when a longer expression is collapsed', () => {
    const originalTerms = model.participatingTerms;
    const standalone = model.topLevelTerms[1];
    model.participatingTerms = [
      ...originalTerms,
      ...Array.from({ length: 5 }, (_, index) => ({
        ...standalone,
        id: `additional-${index}`,
        label: `Дополнительная ${index + 1}`,
        evaluatorCode: `additional-${index}`,
        selection: { kind: 'EVALUATOR', evaluatorCode: `additional-${index}` },
      })),
    ] as typeof model.participatingTerms;

    try {
      renderOverview();
      expect(screen.getByRole('button', { name: /Ещё 1 слагаемое · 30%/ })).toBeTruthy();
      expect(screen.queryByRole('button', { name: /Самостоятельная проверка «Дополнительная 5»/ })).toBeNull();

      fireEvent.click(screen.getByRole('button', { name: /Ещё 1 слагаемое/ }));
      expect(screen.getByRole('button', { name: /Самостоятельная проверка «Дополнительная 5»/ })).toBeTruthy();
      expect(screen.queryByRole('button', { name: /Свернуть слагаемые/ })).toBeNull();
      const structure = screen.getByRole('heading', { name: 'Структура оценки' }).parentElement;
      expect(structure?.querySelectorAll('[data-formula-term]').length).toBe(7);
    } finally {
      model.participatingTerms = originalTerms;
    }
  });

  it('keeps read-only formula nodes available for inspection', () => {
    render(
      <PushProfileFormulaOverview
        form={form}
        selection={null}
        onSelectionChange={vi.fn()}
        readOnly
      />,
    );

    const overview = screen.getByRole('region', { name: 'Формула расчёта' });
    expect(overview.getAttribute('data-read-only')).toBe('true');
    fireEvent.click(screen.getByRole('button', { name: /Группа «Качество контента»/ }));
    expect(screen.getByText('G = Σ(vᵢ × sᵢ) / Σvᵢ')).toBeTruthy();
  });

  it('explains a selected child’s configured share without presenting it as a runtime contribution', () => {
    renderOverview({ kind: 'EVALUATOR', evaluatorCode: 'tone' });
    fireEvent.click(screen.getByRole('button', { name: /Группа «Качество контента»/ }));

    expect(screen.getByText(/70% × 60% = 42%/)).toBeTruthy();
    expect(screen.getByText(/Фактический вклад конкретного запуска зависит/)).toBeTruthy();
  });

  it('explains excluded terms without table navigation actions', () => {
    render(
      <PushProfileFormulaOverview
        form={form}
        selection={null}
        onSelectionChange={vi.fn()}
      />,
    );

    const overview = screen.getByRole('region', { name: 'Формула расчёта' });
    expect(overview.dataset.profileFormulaOverview).toBe('true');
    expect(screen.getAllByText(/Вне числовой оценки/).length).toBeGreaterThan(0);
    expect(screen.queryByRole('button', { name: /К проверкам/ })).toBeNull();
    expect(screen.queryByRole('button', { name: /К группам/ })).toBeNull();
    expect(screen.queryByRole('button', { name: /Параметры расчёта/ })).toBeNull();
    expect(screen.queryByText(/Итоговое решение также учитывает покрытие/)).toBeNull();
  });

  it('reveals formula explanations only after opening the formula block', () => {
    renderOverview();
    const disclosure = screen.getByText('Формула расчёта').closest('details');
    expect(disclosure).toBeTruthy();
    expect(disclosure?.hasAttribute('open')).toBe(false);
    fireEvent.click(screen.getByText('Формула расчёта'));
    expect(disclosure?.hasAttribute('open')).toBe(true);
    expect(screen.getByText(/При полном составе сумма настроенных весов/)).toBeTruthy();
  });

  it('renders the configured empty state when there is no formula', () => {
    const noFormula = { ...form, scoreFormula: undefined } as PushProfileFormV2;
    render(
      <PushProfileFormulaOverview
        form={noFormula}
        selection={null}
        onSelectionChange={vi.fn()}
      />,
    );
    expect(screen.getByText('Формула оценки не настроена')).toBeTruthy();
    expect(screen.queryByRole('button', { name: /Группа/ })).toBeNull();
  });
});
