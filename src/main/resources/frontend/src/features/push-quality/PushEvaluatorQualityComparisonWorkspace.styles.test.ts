import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const comparisonCss = readFileSync(
  join(process.cwd(), 'src/features/push-quality/PushEvaluatorQualityComparisonWorkspace.module.css'),
  'utf8',
);

describe('PushEvaluatorQualityComparisonWorkspace responsive evidence controls', () => {
  it('provides 44px evidence targets at the mobile breakpoint', () => {
    expect(comparisonCss).toMatch(
      /@media\s*\(max-width:\s*760px\)\s*\{[\s\S]*\.evidenceButton,\s*\.evidenceLink\s*\{[^}]*display:\s*inline-flex;[^}]*min-height:\s*44px;[^}]*align-items:\s*center;/s,
    );
  });
});
