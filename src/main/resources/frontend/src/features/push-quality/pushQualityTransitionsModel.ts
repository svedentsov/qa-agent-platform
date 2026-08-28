import type {
  PushCompareResponse,
  PushEvaluationHistoryItem,
} from './types';

export type PushTransitionMode =
  | 'system-verdict'
  | 'effective-verdict'
  | 'score-bin'
  | 'evaluator-outcome';

export type PushTransitionDirection =
  | 'improved'
  | 'stable'
  | 'regressed';

export type PushTransitionCategory = {
  id: string;
  label: string;
  shortLabel: string;
  rank: number;
};

export type PushTransitionCell = {
  baselineState: string;
  candidateState: string;
  count: number;
};

export type PushTransitionSnapshot = {
  mode: PushTransitionMode;
  title: string;
  unitLabel: string;
  categories: PushTransitionCategory[];
  cells: PushTransitionCell[];
  matchedPopulation: number;
  baselinePopulation: number;
  candidatePopulation: number;
  onlyBaseline: number;
  onlyCandidate: number;
  unmatched: number;
  coverageBaseline: number;
  coverageCandidate: number;
  baselineHardGates: number;
  candidateHardGates: number;
};

export type PushTransitionScope = {
  uiGroup: string;
  formulaGroup: string;
  evaluator: string;
};

export type PushTransitionMatchedRow = {
  stableRowId: string;
  pushText: string;
  baselineState: string;
  candidateState: string;
  baselineScore: number;
  candidateScore: number;
  baselineSystemVerdict: string;
  candidateSystemVerdict: string;
  baselineEffectiveVerdict: string;
  candidateEffectiveVerdict: string;
  reason: string;
  evaluatorBreakdown: Array<{
    evaluator: string;
    baseline: string;
    candidate: string;
  }>;
};

export type PushTransitionEvidence = {
  rowId: string;
  summary: string;
  cards: Array<{
    label: string;
    baseline: string;
    candidate: string;
  }>;
};

export type PushTransitionPairCandidate = {
  baselineRunId: string;
  candidateRunId: string;
};

export type PushTransitionResolvedPair = PushTransitionPairCandidate & {
  compare: PushCompareResponse;
};

const DEFAULT_PAIR_PROBE_LIMIT = 24;

const knownSegment = (value: string | undefined): value is string => (
  Boolean(value && value !== 'unknown')
);

/**
 * Produces a bounded list of server-derived pair candidates. Equal totalRows
 * is a lossless precondition of the current server compare contract; trend
 * segment only affects probe order. Compare API remains authoritative.
 */
export const pushTransitionPairCandidates = (
  runs: readonly PushEvaluationHistoryItem[],
  segmentByRun: ReadonlyMap<string, string>,
  fixedCandidateRunId: string | null = null,
  limit = DEFAULT_PAIR_PROBE_LIMIT,
): PushTransitionPairCandidate[] => {
  if (limit <= 0 || runs.length < 2) return [];
  const candidateIndexes = fixedCandidateRunId
    ? [runs.findIndex(run => run.runId === fixedCandidateRunId)]
    : runs.map((_, index) => index).reverse();
  const candidates = candidateIndexes
    .filter(candidateIndex => candidateIndex > 0)
    .map(candidateIndex => {
      const candidate = runs[candidateIndex]!;
      const candidateSegment = segmentByRun.get(candidate.runId);
      const baselines = runs
      .slice(0, candidateIndex)
      .filter(run => run.totalRows > 0 && run.totalRows === candidate.totalRows)
      .map((run, index) => ({
        run,
        index,
        sameSegment: knownSegment(candidateSegment)
          && segmentByRun.get(run.runId) === candidateSegment,
      }))
      .sort((left, right) => (
        Number(right.sameSegment) - Number(left.sameSegment)
        || right.index - left.index
      ))
      .map(({ run }) => run);
      return { baselines, candidate };
    })
    .filter(candidate => candidate.baselines.length > 0);
  const pairs: PushTransitionPairCandidate[] = [];

  // Breadth-first allocation prevents one dense population family from
  // consuming the entire bounded compare budget before older candidates get
  // one authoritative probe of their own.
  for (let baselineRank = 0; ; baselineRank += 1) {
    let addedAtRank = false;
    for (const { baselines, candidate } of candidates) {
      const baseline = baselines[baselineRank];
      if (!baseline) continue;
      addedAtRank = true;
      pairs.push({
        baselineRunId: baseline.runId,
        candidateRunId: candidate.runId,
      });
      if (pairs.length >= limit) return pairs;
    }
    if (!addedAtRank) break;
  }
  return pairs;
};

export const pushTransitionCompareIsCompatible = (
  compare: PushCompareResponse,
  metricKey = 'batch_quality_score',
): boolean => compare.populationCompatibilityStatus === 'COMPATIBLE'
  && compare.metrics.some(metric => (
    metric.metricKey === metricKey
    && metric.comparabilityStatus === 'COMPARABLE'
  ));

export const resolvePushTransitionPair = async (
  candidates: readonly PushTransitionPairCandidate[],
  comparePair: (
    baselineRunId: string,
    candidateRunId: string,
  ) => Promise<PushCompareResponse>,
): Promise<PushTransitionResolvedPair | null> => {
  for (const candidate of candidates) {
    const compare = await comparePair(
      candidate.baselineRunId,
      candidate.candidateRunId,
    );
    if (pushTransitionCompareIsCompatible(compare)) {
      return { ...candidate, compare };
    }
  }
  return null;
};

export const PUSH_TRANSITION_MODE_OPTIONS: ReadonlyArray<{
  id: PushTransitionMode;
  label: string;
}> = [
  { id: 'system-verdict', label: 'System verdict' },
  { id: 'effective-verdict', label: 'Effective verdict' },
  { id: 'score-bin', label: 'Диапазон row score' },
  { id: 'evaluator-outcome', label: 'Evaluator outcome' },
];

const VERDICT_CATEGORIES: PushTransitionCategory[] = [
  { id: 'PASS', label: 'PASS', shortLabel: 'PASS', rank: 0 },
  { id: 'WARN', label: 'WARN', shortLabel: 'WARN', rank: 1 },
  { id: 'REVIEW', label: 'REVIEW', shortLabel: 'REVIEW', rank: 2 },
  { id: 'BLOCK', label: 'BLOCK', shortLabel: 'BLOCK', rank: 3 },
];

const SCORE_BIN_CATEGORIES: PushTransitionCategory[] = [
  { id: 'BIN_4', label: '0,75–1,00', shortLabel: '0,75–1,00', rank: 0 },
  { id: 'BIN_3', label: '0,50–0,74', shortLabel: '0,50–0,74', rank: 1 },
  { id: 'BIN_2', label: '0,25–0,49', shortLabel: '0,25–0,49', rank: 2 },
  { id: 'BIN_1', label: '0,00–0,24', shortLabel: '0,00–0,24', rank: 3 },
];

const OUTCOME_CATEGORIES: PushTransitionCategory[] = [
  { id: 'COMPLETED', label: 'COMPLETED', shortLabel: 'DONE', rank: 0 },
  { id: 'ABSTAINED', label: 'ABSTAINED', shortLabel: 'ABST.', rank: 1 },
  { id: 'SKIPPED', label: 'SKIPPED', shortLabel: 'SKIP', rank: 2 },
  { id: 'UNAVAILABLE', label: 'UNAVAILABLE', shortLabel: 'UNAV.', rank: 3 },
  { id: 'FAILED', label: 'FAILED', shortLabel: 'FAILED', rank: 4 },
  { id: 'NOT_CALCULATED', label: 'NOT_CALCULATED', shortLabel: 'N/C', rank: 5 },
];

const cellsFromMatrix = (
  categories: readonly PushTransitionCategory[],
  matrix: readonly (readonly number[])[],
): PushTransitionCell[] => categories.flatMap((baseline, rowIndex) => (
  categories.map((candidate, columnIndex) => ({
    baselineState: baseline.id,
    candidateState: candidate.id,
    count: matrix[rowIndex]?.[columnIndex] ?? 0,
  }))
));

const SNAPSHOTS: Record<PushTransitionMode, PushTransitionSnapshot> = {
  'system-verdict': {
    mode: 'system-verdict',
    title: 'System verdict: baseline × candidate',
    unitLabel: 'строк',
    categories: VERDICT_CATEGORIES,
    cells: cellsFromMatrix(VERDICT_CATEGORIES, [
      [57, 0, 1, 0],
      [1, 0, 0, 0],
      [1, 0, 2, 0],
      [0, 0, 0, 0],
    ]),
    matchedPopulation: 62,
    baselinePopulation: 65,
    candidatePopulation: 67,
    onlyBaseline: 2,
    onlyCandidate: 4,
    unmatched: 1,
    coverageBaseline: 97.6,
    coverageCandidate: 100,
    baselineHardGates: 1,
    candidateHardGates: 0,
  },
  'effective-verdict': {
    mode: 'effective-verdict',
    title: 'Effective verdict: baseline × candidate',
    unitLabel: 'строк',
    categories: VERDICT_CATEGORIES,
    cells: cellsFromMatrix(VERDICT_CATEGORIES, [
      [56, 0, 2, 0],
      [1, 0, 0, 0],
      [2, 0, 1, 0],
      [0, 0, 0, 0],
    ]),
    matchedPopulation: 62,
    baselinePopulation: 65,
    candidatePopulation: 67,
    onlyBaseline: 2,
    onlyCandidate: 4,
    unmatched: 1,
    coverageBaseline: 97.6,
    coverageCandidate: 100,
    baselineHardGates: 1,
    candidateHardGates: 0,
  },
  'score-bin': {
    mode: 'score-bin',
    title: 'Аналитические bins row score: baseline × candidate',
    unitLabel: 'строк',
    categories: SCORE_BIN_CATEGORIES,
    cells: cellsFromMatrix(SCORE_BIN_CATEGORIES, [
      [52, 2, 0, 0],
      [3, 2, 1, 0],
      [0, 1, 0, 0],
      [0, 0, 1, 0],
    ]),
    matchedPopulation: 62,
    baselinePopulation: 65,
    candidatePopulation: 67,
    onlyBaseline: 2,
    onlyCandidate: 4,
    unmatched: 1,
    coverageBaseline: 97.6,
    coverageCandidate: 100,
    baselineHardGates: 1,
    candidateHardGates: 0,
  },
  'evaluator-outcome': {
    mode: 'evaluator-outcome',
    title: 'Row-result outcome: baseline × candidate',
    unitLabel: 'результатов',
    categories: OUTCOME_CATEGORIES,
    cells: cellsFromMatrix(OUTCOME_CATEGORIES, [
      [5200, 8, 5, 3, 5, 8],
      [12, 14, 1, 0, 0, 0],
      [10, 0, 12, 0, 0, 0],
      [8, 0, 0, 5, 1, 0],
      [5, 0, 0, 0, 3, 0],
      [7, 0, 0, 0, 0, 5],
    ]),
    matchedPopulation: 5312,
    baselinePopulation: 5336,
    candidatePopulation: 5494,
    onlyBaseline: 17,
    onlyCandidate: 175,
    unmatched: 7,
    coverageBaseline: 97.6,
    coverageCandidate: 100,
    baselineHardGates: 1,
    candidateHardGates: 0,
  },
};

const sumCells = (cells: readonly PushTransitionCell[]): number => (
  cells.reduce((sum, cell) => sum + cell.count, 0)
);

const deterministicFactor = (value: string, base: number): number => {
  if (value === 'all') return 1;
  const hash = Array.from(value).reduce((sum, character) => (
    sum + character.charCodeAt(0)
  ), 0);
  return base + (hash % 9) / 100;
};

export const buildPushTransitionSnapshot = (
  mode: PushTransitionMode,
  scope: PushTransitionScope = {
    uiGroup: 'all',
    formulaGroup: 'all',
    evaluator: 'all',
  },
): PushTransitionSnapshot => {
  const source = SNAPSHOTS[mode];
  const factor = Math.min(
    1,
    deterministicFactor(scope.uiGroup, 0.58)
      * deterministicFactor(scope.formulaGroup, 0.36)
      * deterministicFactor(scope.evaluator, 0.08),
  );
  if (factor === 1) return {
    ...source,
    categories: source.categories.map(category => ({ ...category })),
    cells: source.cells.map(cell => ({ ...cell })),
  };

  const scale = (value: number): number => (
    value === 0 ? 0 : Math.max(1, Math.round(value * factor))
  );
  const cells = source.cells.map(cell => ({ ...cell, count: scale(cell.count) }));
  const matchedPopulation = sumCells(cells);
  const onlyBaseline = scale(source.onlyBaseline);
  const onlyCandidate = scale(source.onlyCandidate);
  const unmatched = scale(source.unmatched);
  return {
    ...source,
    categories: source.categories.map(category => ({ ...category })),
    cells,
    matchedPopulation,
    baselinePopulation: matchedPopulation + onlyBaseline + unmatched,
    candidatePopulation: matchedPopulation + onlyCandidate + unmatched,
    onlyBaseline,
    onlyCandidate,
    unmatched,
  };
};

export const pushTransitionDirection = (
  baselineState: string,
  candidateState: string,
  categories: readonly PushTransitionCategory[],
): PushTransitionDirection => {
  const baseline = categories.find(category => category.id === baselineState);
  const candidate = categories.find(category => category.id === candidateState);
  if (!baseline || !candidate || baseline.rank === candidate.rank) return 'stable';
  return candidate.rank < baseline.rank ? 'improved' : 'regressed';
};

export const pushTransitionCell = (
  snapshot: PushTransitionSnapshot,
  baselineState: string,
  candidateState: string,
): PushTransitionCell | undefined => snapshot.cells.find(cell => (
  cell.baselineState === baselineState && cell.candidateState === candidateState
));

export const pushTransitionRowTotal = (
  snapshot: PushTransitionSnapshot,
  baselineState: string,
): number => snapshot.cells.reduce((sum, cell) => (
  cell.baselineState === baselineState ? sum + cell.count : sum
), 0);

export const pushTransitionColumnTotal = (
  snapshot: PushTransitionSnapshot,
  candidateState: string,
): number => snapshot.cells.reduce((sum, cell) => (
  cell.candidateState === candidateState ? sum + cell.count : sum
), 0);

export const pushTransitionImpact = (snapshot: PushTransitionSnapshot) => {
  let improved = 0;
  let stable = 0;
  let regressed = 0;
  let resolvedProblems = 0;
  let unchangedProblems = 0;
  snapshot.cells.forEach(cell => {
    const direction = pushTransitionDirection(
      cell.baselineState,
      cell.candidateState,
      snapshot.categories,
    );
    if (direction === 'improved') improved += cell.count;
    else if (direction === 'regressed') regressed += cell.count;
    else stable += cell.count;

    const baselineCategory = snapshot.categories.find(
      category => category.id === cell.baselineState,
    );
    const candidateCategory = snapshot.categories.find(
      category => category.id === cell.candidateState,
    );
    if ((baselineCategory?.rank ?? 0) >= 2 && (candidateCategory?.rank ?? 0) < 2) {
      resolvedProblems += cell.count;
    }
    if ((baselineCategory?.rank ?? 0) >= 2 && (candidateCategory?.rank ?? 0) >= 2) {
      unchangedProblems += cell.count;
    }
  });
  return {
    improved,
    stable,
    regressed,
    net: improved - regressed,
    resolvedProblems,
    unchangedProblems,
    coverageDelta: snapshot.coverageCandidate - snapshot.coverageBaseline,
    hardGateDelta: snapshot.candidateHardGates - snapshot.baselineHardGates,
  };
};

const PUSH_TEXTS = [
  'Скидки до 50% только сегодня! Успей купить избранное.',
  'Успей купить! Ограниченное предложение.',
  'Только для вас: персональная скидка внутри.',
  'Не пропустите! Специальное предложение дня.',
  'Напоминаем: товары в вашем списке ждут вас.',
  'Доставка 0 ₽ при заказе от 2 000 ₽.',
  'Сегодня — персональные условия для вас.',
];

const demoVerdict = (state: string, fallback: string): string => (
  VERDICT_CATEGORIES.some(category => category.id === state) ? state : fallback
);

export const buildPushTransitionMatchedRows = (
  snapshot: PushTransitionSnapshot,
  cell: PushTransitionCell | undefined,
): PushTransitionMatchedRow[] => {
  if (!cell || cell.count === 0) return [];
  const direction = pushTransitionDirection(
    cell.baselineState,
    cell.candidateState,
    snapshot.categories,
  );
  const visibleCount = Math.min(7, cell.count);
  return Array.from({ length: visibleCount }, (_, index) => {
    const seed = `${snapshot.mode}-${cell.baselineState}-${cell.candidateState}-${index}`;
    const hash = Array.from(seed).reduce((sum, character) => (
      (sum * 31 + character.charCodeAt(0)) % 100_000
    ), 17);
    const baselineScore = Math.max(0, Math.min(1, 0.78 + (hash % 18) / 100));
    const shift = direction === 'improved' ? 0.07 + (index % 3) * 0.02
      : direction === 'regressed' ? -(0.06 + (index % 3) * 0.02)
        : ((index % 3) - 1) * 0.01;
    const candidateScore = Math.max(0, Math.min(1, baselineScore + shift));
    const baselineVerdict = demoVerdict(cell.baselineState, direction === 'improved'
      ? 'REVIEW' : 'PASS');
    const candidateVerdict = demoVerdict(cell.candidateState, direction === 'regressed'
      ? 'REVIEW' : 'PASS');
    return {
      stableRowId: `lin_demo_${hash.toString().padStart(5, '0')}`,
      pushText: PUSH_TEXTS[index % PUSH_TEXTS.length],
      baselineState: cell.baselineState,
      candidateState: cell.candidateState,
      baselineScore,
      candidateScore,
      baselineSystemVerdict: baselineVerdict,
      candidateSystemVerdict: candidateVerdict,
      baselineEffectiveVerdict: index === 1 && baselineVerdict === 'PASS'
        ? 'REVIEW' : baselineVerdict,
      candidateEffectiveVerdict: index === 2 && candidateVerdict === 'PASS'
        ? 'REVIEW' : candidateVerdict,
      reason: direction === 'improved'
        ? 'Сняты замечания к ясности формулировки и оформлению.'
        : direction === 'regressed'
          ? 'Появился новый сигнал риска в candidate.'
          : 'Существенных изменений в оценке не обнаружено.',
      evaluatorBreakdown: [
        {
          evaluator: 'Ясность формулировки',
          baseline: baselineScore.toFixed(2),
          candidate: candidateScore.toFixed(2),
        },
        {
          evaluator: 'Оформление сообщения',
          baseline: index % 2 === 0 ? 'COMPLETED' : 'ABSTAINED',
          candidate: 'COMPLETED',
        },
        {
          evaluator: 'Маркетинг и бренд',
          baseline: baselineVerdict,
          candidate: candidateVerdict,
        },
      ],
    };
  });
};

export const buildPushTransitionEvidence = (
  row: PushTransitionMatchedRow,
): PushTransitionEvidence => ({
  rowId: row.stableRowId,
  summary: 'Structured evidence запрошен только после выбора строки. Поля ниже — демонстрационный read model будущего lineage API.',
  cards: [
    {
      label: 'Семантика',
      baseline: 'Основная идея распознана; формулировка местами неоднозначна.',
      candidate: 'Основная идея сохранена, действие пользователя сформулировано точнее.',
    },
    {
      label: 'Формулировки',
      baseline: 'Есть общий призыв без уточнения выгоды.',
      candidate: 'Добавлена конкретная выгода без изменения обещания.',
    },
    {
      label: 'Оформление',
      baseline: 'Пунктуация и регистр проверены.',
      candidate: 'Пунктуация и регистр проверены; лишние усилители удалены.',
    },
    {
      label: 'Lineage',
      baseline: `${row.stableRowId} · baseline revision`,
      candidate: `${row.stableRowId} · candidate revision`,
    },
  ],
});
