export type PushQualityScoreCellTone =
  | 'excellent'
  | 'good'
  | 'watch'
  | 'risk'
  | 'missing';

const finite = (value: number | null | undefined): value is number => (
  typeof value === 'number' && Number.isFinite(value)
);

/**
 * Canonical score bands for Push Quality heatmaps.
 *
 * Keep matrix surfaces spatially and semantically consistent by routing every
 * 0–100 score through this function instead of repeating local thresholds.
 */
export const pushQualityScoreCellTone = (
  score: number | null | undefined,
): PushQualityScoreCellTone => {
  if (!finite(score)) return 'missing';
  if (score >= 99) return 'excellent';
  if (score >= 95) return 'good';
  if (score >= 80) return 'watch';
  return 'risk';
};
