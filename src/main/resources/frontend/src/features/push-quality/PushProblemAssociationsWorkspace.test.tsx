import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import type { ReactNode } from 'react';
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from '@testing-library/react';
import {
  afterEach,
  beforeEach,
  describe,
  expect,
  it,
  vi,
} from 'vitest';
import type {
  PushProblemAssociationOccurrencesResponse,
  PushProblemAssociationsResponse,
} from './pushQualityApiContract.generated';
import { PushProblemAssociationsWorkspace } from './PushProblemAssociationsWorkspace';

const {
  getAssociations,
  getOccurrences,
  getRowDetail,
  listProjects,
  replace,
  setProject,
} = vi.hoisted(() => ({
  getAssociations: vi.fn(),
  getOccurrences: vi.fn(),
  getRowDetail: vi.fn(),
  listProjects: vi.fn(),
  replace: vi.fn(),
  setProject: vi.fn(),
}));

vi.mock('../../hooks/useRouter', () => ({
  useRouter: () => ({
    pathname: window.location.pathname,
    replace,
    search: window.location.search,
  }),
}));

vi.mock('../tms/useTestCasesStore', () => ({
  useTestCasesStore: (selector: (state: unknown) => unknown) => selector({
    selectedProjectId: 'project-1',
    setSelectedProjectId: setProject,
  }),
}));

vi.mock('./PushQualitySectionShell', () => ({
  PushQualitySectionShell: ({ children }: { children: ReactNode }) => (
    <main>{children}</main>
  ),
}));

vi.mock('./PushQualityResizableRailLayout', () => ({
  PushQualityResizableRailLayout: ({
    main,
    rail,
  }: {
    main: ReactNode;
    rail: ReactNode;
  }) => <div><div>{main}</div><aside>{rail}</aside></div>,
}));

vi.mock('./api', () => ({
  getPushProblemAssociationOccurrences: getOccurrences,
  getPushProblemAssociations: getAssociations,
  getPushRowDetail: getRowDetail,
  listPushEvaluationProjects: listProjects,
}));

const evaluators = [
  {
    ordinal: 0,
    evaluatorCode: 'E101',
    evaluatorName: 'Наркотики',
    evaluatorDescription: 'Запрещённый контент',
    evaluatorVersion: 1,
    evaluatorFingerprint: 'fingerprint-e101',
    familyCode: 'ETHICS',
    scoreGroupId: '1.1',
    uiMacroGroupCode: 'SAFETY_ETHICS',
    eligibleRows: 20,
    problemRows: 8,
    problemPrevalence: 0.4,
  },
  {
    ordinal: 1,
    evaluatorCode: 'E102',
    evaluatorName: 'Оружие',
    evaluatorDescription: 'Опасные товары',
    evaluatorVersion: 1,
    evaluatorFingerprint: 'fingerprint-e102',
    familyCode: 'ETHICS',
    scoreGroupId: '1.1',
    uiMacroGroupCode: 'SAFETY_ETHICS',
    eligibleRows: 20,
    problemRows: 7,
    problemPrevalence: 0.35,
  },
] as const;

const pair = {
  leftOrdinal: 0,
  rightOrdinal: 1,
  eligibleRows: 20,
  leftProblemRows: 8,
  rightProblemRows: 7,
  coAffectedRows: 5,
  unionProblemRows: 10,
  coProblemRate: 0.25,
  jaccard: 0.5,
  lift: 25 / 14,
  supportRuns: 4,
  latestOccurrenceAt: '2026-08-29T08:00:00Z',
  lowSupport: false,
} as const;

const response: PushProblemAssociationsResponse = {
  contractVersion: 'push-evaluator-problem-associations-v1',
  projectId: 'project-1',
  snapshot: {
    token: 'a'.repeat(64),
    generatedAt: '2026-08-29T08:05:00Z',
    dataWatermark: '2026-08-29T08:00:00Z',
    expiresAt: '2026-08-29T08:20:00Z',
  },
  selection: {
    from: '2026-06-01T00:00:00Z',
    to: '2026-08-29T08:05:00Z',
    segmentId: 'segment-a',
    profileId: null,
    source: null,
    runTypes: ['INITIAL', 'FULL_RESCORE'],
    rowVerdicts: [],
    minimumSupportRows: 10,
    minimumSupportRuns: 3,
    includeLowSupport: true,
  },
  population: {
    foundRuns: 4,
    includedRuns: 4,
    excludedRuns: 0,
    rowObservations: 20,
    observedResults: 40,
    eligibleResults: 40,
    expectedResults: 40,
    evaluatorCount: 2,
  },
  comparability: {
    status: 'COMPARABLE',
    segmentId: 'segment-a',
    configurationFingerprint: 'same-config',
    excludedRunReasonCounts: {},
  },
  problemPolicy: {
    version: 'push-evaluator-problem-signal-v1',
    mode: 'LOW_SCORE_OR_FINDING',
    scoreBelow: 95,
    thresholdSource: 'ANALYTICS_POLICY',
    rowVerdictUsage: 'FILTER_ONLY',
    unscoredTreatment: 'EXCLUDED',
  },
  scales: {
    jaccard: { type: 'FIXED', boundaries: [0, 0.15, 0.3, 0.5, 0.75, 1] },
    count: { type: 'POPULATION_STEPS', boundaries: [0, 10, 20, 40] },
    lift: {
      type: 'FIXED_AROUND_ONE',
      boundaries: [0, 0.75, 1.25, 1.75, 2.5, 1_000_000_000],
    },
  },
  supportRules: {
    rows: { minimum: 1, maximum: 100000, defaultValue: 10 },
    runs: { minimum: 1, maximum: 10000, defaultValue: 3 },
  },
  evaluators: [...evaluators],
  pairs: [pair],
  rankedPairs: [{ leftOrdinal: 0, rightOrdinal: 1, rank: 1 }],
  clusters: { available: false, algorithm: null, version: null, items: [] },
  facets: { segments: [], profiles: [], sources: [], runTypes: [] },
  capabilities: { clusters: false, aggregateExport: false },
};

const occurrences: PushProblemAssociationOccurrencesResponse = {
  contractVersion: 'push-evaluator-problem-associations-v1',
  projectId: 'project-1',
  snapshotToken: 'a'.repeat(64),
  pair,
  leftEvaluator: evaluators[0],
  rightEvaluator: evaluators[1],
  page: 0,
  size: 25,
  totalItems: 0,
  totalPages: 0,
  runs: [],
  leftExcludedStatusCounts: {},
  rightExcludedStatusCounts: {},
  items: [],
};

const renderWorkspace = () => {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <PushProblemAssociationsWorkspace />
    </QueryClientProvider>,
  );
};

beforeEach(() => {
  window.history.replaceState(
    {},
    '',
    '/ai-agent-testing/push-quality/related-issues?projectId=project-1',
  );
  window.matchMedia = vi.fn().mockReturnValue({
    matches: false,
    addEventListener: vi.fn(),
    removeEventListener: vi.fn(),
  });
  listProjects.mockResolvedValue([{ id: 'project-1', name: 'Проект' }]);
  getAssociations.mockResolvedValue(response);
  getOccurrences.mockResolvedValue(occurrences);
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe('PushProblemAssociationsWorkspace', () => {
  it('renders one canonical pair in mirrored cells and opens one lazy detail request', async () => {
    renderWorkspace();

    const grid = await screen.findByRole('grid', {
      name: /Матрица связанных проблем/,
    });
    expect(screen.getAllByText('self')).toHaveLength(2);
    expect(within(grid).getAllByRole('button', {
      name: /Наркотики.*Оружие.*Jaccard = AB \/ U: 0,50.*AB: 5.*N: 20.*A: 8.*B: 7.*U: 10/,
    })).toHaveLength(2);
    expect(screen.getByText('eligible / observed / expected')).toBeTruthy();
    expect(screen.getByText(/ANALYTICS_POLICY.*score < 95/)).toBeTruthy();
    expect(getAssociations).toHaveBeenCalledTimes(1);

    const mirroredCells = within(grid).getAllByRole('button', {
      name: /Наркотики.*Оружие.*Jaccard = AB \/ U: 0,50/,
    });
    mirroredCells[0].focus();
    fireEvent.keyDown(mirroredCells[0], { key: 'PageDown' });
    expect(document.activeElement).toBe(mirroredCells[1]);
    fireEvent.keyDown(mirroredCells[1], { key: 'PageUp' });
    expect(document.activeElement).toBe(mirroredCells[0]);
    fireEvent.keyDown(mirroredCells[0], { key: 'End', ctrlKey: true });
    expect(document.activeElement).toBe(mirroredCells[1]);
    fireEvent.keyDown(mirroredCells[1], { key: 'Home', ctrlKey: true });
    expect(document.activeElement).toBe(mirroredCells[0]);
    fireEvent.click(mirroredCells[0]);

    expect(await screen.findByRole('heading', {
      name: /Наркотики.*Оружие/,
    })).toBeTruthy();
    await waitFor(() => expect(getOccurrences).toHaveBeenCalledTimes(1));
    expect(grid.querySelectorAll('[data-selected="true"]')).toHaveLength(2);
    expect(screen.getByRole('button', {
      name: /Выбрана.*Наркотики.*Оружие/,
    }).getAttribute('aria-pressed')).toBe('true');
    expect(replace).toHaveBeenCalledWith(expect.stringContaining(
      'leftEvaluator=E101',
    ));

    const inspector = screen.getByRole('complementary', {
      name: 'Детализация пары: Наркотики и Оружие',
    });
    expect(inspector.getAttribute('data-inline')).toBe('true');
    expect(inspector.getAttribute('aria-modal')).toBeNull();
    expect(document.querySelector('[data-details-drawer-backdrop="true"]')).toBeNull();
    expect(document.body.classList.contains('qa-body-scroll-locked')).toBe(false);

    fireEvent.click(within(inspector).getByRole('button', {
      name: 'Закрыть детализацию пары',
    }));
    await waitFor(() => expect(screen.queryByRole('complementary', {
      name: 'Детализация пары: Наркотики и Оружие',
    })).toBeNull());
    await waitFor(() => expect(document.activeElement).toBe(mirroredCells[0]));
    expect(replace.mock.calls.at(-1)?.[0]).not.toContain('leftEvaluator=');
  });

  it('uses a trapped mobile modal and restores focus when Escape closes the pair', async () => {
    window.matchMedia = vi.fn().mockReturnValue({
      matches: true,
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    });
    renderWorkspace();

    const trigger = await screen.findByRole('button', {
      name: /Наркотики \(E101\) и Оружие \(E102\).*Jaccard = AB \/ U: 0,50/,
    });
    trigger.focus();
    fireEvent.click(trigger);

    const dialog = await screen.findByRole('dialog', {
      name: 'Детализация пары: Наркотики и Оружие',
    });
    expect(dialog.getAttribute('aria-modal')).toBe('true');
    expect(dialog.getAttribute('data-inline')).toBeNull();
    expect(document.querySelector('[data-details-drawer-backdrop="true"]')).toBeTruthy();
    expect(document.body.classList.contains('qa-body-scroll-locked')).toBe(true);
    await waitFor(() => expect(document.activeElement).toBe(
      within(dialog).getByRole('button', { name: 'Назад' }),
    ));

    fireEvent.keyDown(document, { key: 'Escape' });
    await waitFor(() => expect(screen.queryByRole('dialog', {
      name: 'Детализация пары: Наркотики и Оружие',
    })).toBeNull());
    await waitFor(() => expect(document.activeElement).toBe(trigger));
    expect(document.body.classList.contains('qa-body-scroll-locked')).toBe(false);
    expect(replace.mock.calls.at(-1)?.[0]).not.toContain('leftEvaluator=');
  });

  it('keeps the mobile Back and shared close actions wired to pair selection', async () => {
    window.matchMedia = vi.fn().mockReturnValue({
      matches: true,
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
    });
    renderWorkspace();

    const trigger = await screen.findByRole('button', {
      name: /Наркотики \(E101\) и Оружие \(E102\).*Jaccard = AB \/ U: 0,50/,
    });
    fireEvent.click(trigger);
    let dialog = await screen.findByRole('dialog', {
      name: 'Детализация пары: Наркотики и Оружие',
    });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Назад' }));
    await waitFor(() => expect(screen.queryByRole('dialog', {
      name: 'Детализация пары: Наркотики и Оружие',
    })).toBeNull());
    expect(replace.mock.calls.at(-1)?.[0]).not.toContain('leftEvaluator=');

    fireEvent.click(trigger);
    dialog = await screen.findByRole('dialog', {
      name: 'Детализация пары: Наркотики и Оружие',
    });
    fireEvent.click(within(dialog).getByRole('button', {
      name: 'Закрыть детализацию пары',
    }));
    await waitFor(() => expect(screen.queryByRole('dialog', {
      name: 'Детализация пары: Наркотики и Оружие',
    })).toBeNull());
    expect(replace.mock.calls.at(-1)?.[0]).not.toContain('leftEvaluator=');
  });
});
