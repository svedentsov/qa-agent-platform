import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const investigationCss = readFileSync(
  join(process.cwd(), 'src/features/push-quality/PushQualityInvestigation.module.css'),
  'utf8',
);

describe('PushQualityInvestigation affected-row layout contracts', () => {
  it('lets data-table rows grow with every evaluator result hit target', () => {
    expect(investigationCss).toMatch(
      /\.affectedDataTable\s+:global\(\[data-table-row='true'\]\s*>\s*\[role='cell'\]\)\s*\{[^}]*align-self:\s*stretch;[^}]*height:\s*auto\s*!important;[^}]*min-height:\s*48px;[^}]*max-height:\s*none\s*!important;[^}]*overflow:\s*visible;[^}]*white-space:\s*normal;/s,
    );
    expect(investigationCss).toMatch(
      /\.resultButtons\s*\{[^}]*display:\s*flex;[^}]*width:\s*100%;[^}]*flex-wrap:\s*wrap;/s,
    );

    const resultsCellRule = investigationCss.match(
      /\.affectedDataTable\s+:global\(\[data-table-row='true'\]\s*>\s*\[role='cell'\]\[data-column-key='results'\]\)\s*\{([^}]*)\}/s,
    )?.[1];
    expect(resultsCellRule).toBeDefined();
    expect(resultsCellRule).toMatch(/align-self:\s*start;/);
    expect(resultsCellRule).toMatch(/height:\s*auto\s*!important;/);
    expect(resultsCellRule).not.toMatch(/align-self:\s*stretch;/);
  });

  it('keeps each evaluator result as an independently sized control', () => {
    expect(investigationCss).toMatch(
      /\.affectedDataTable\s+\.resultButtons\s*>\s*:global\(button\)\s*\{[^}]*height:\s*auto\s*!important;[^}]*min-height:\s*36px\s*!important;[^}]*max-height:\s*none\s*!important;/s,
    );
  });
});
