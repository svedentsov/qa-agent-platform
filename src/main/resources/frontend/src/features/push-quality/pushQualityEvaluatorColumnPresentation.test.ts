import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

import { PUSH_QUALITY_EVALUATOR_COLUMN_WIDTHS } from './pushQualityEvaluatorColumnPresentation';

const featureFile = (fileName: string): string => readFileSync(
  resolve(process.cwd(), 'src/features/push-quality', fileName),
  'utf8',
);

describe('Push Quality evaluator column widths', () => {
  it('sizes evaluator names by content and descriptions by available space', () => {
    expect(PUSH_QUALITY_EVALUATOR_COLUMN_WIDTHS).toEqual({
      name: 'minmax(240px, max-content)',
      description: 'minmax(240px, 1fr)',
    });
  });

  it.each([
    'PushEvaluatorResultsSummaryTable.tsx',
    'PushAllEvaluatorResultsTable.tsx',
  ])('uses the shared defaults in %s', fileName => {
    const source = featureFile(fileName);

    expect(source).toContain('PUSH_QUALITY_EVALUATOR_COLUMN_WIDTHS.name');
    expect(source).toContain('PUSH_QUALITY_EVALUATOR_COLUMN_WIDTHS.description');
  });
});
