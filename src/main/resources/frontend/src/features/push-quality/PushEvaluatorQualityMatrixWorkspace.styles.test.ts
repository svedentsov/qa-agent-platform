import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const matrixCss = readFileSync(
  join(process.cwd(), 'src/features/push-quality/PushEvaluatorQualityMatrixWorkspace.module.css'),
  'utf8',
);

describe('PushEvaluatorQualityMatrixWorkspace responsive matrix contracts', () => {
  it('caps the frozen evaluator column so it cannot cover a mobile result cell', () => {
    expect(matrixCss).toMatch(
      /\.tableScroll\s+\.evaluatorColumn\s*\{[^}]*width:\s*260px;[^}]*min-width:\s*260px;[^}]*max-width:\s*260px;[^}]*overflow:\s*hidden;/s,
    );
    expect(matrixCss).toMatch(
      /@media\s*\(max-width:\s*760px\)[\s\S]*?\.tableScroll\s+\.evaluatorColumn\s*\{[^}]*width:\s*210px;[^}]*min-width:\s*210px;[^}]*max-width:\s*210px;/s,
    );
  });

  it('keeps the matrix result control large enough for touch input', () => {
    expect(matrixCss).toMatch(/\.cellButton\s*\{[^}]*min-height:\s*48px;/s);
    expect(matrixCss).toMatch(/\.preview\s*\{[^}]*box-sizing:\s*border-box;/s);
  });

  it('keeps the Matrix refresh action at the coarse-pointer touch floor', () => {
    expect(matrixCss).toMatch(
      /\.refreshAction\s*\{[^}]*min-width:\s*44px;[^}]*min-height:\s*44px;/s,
    );
  });
});
