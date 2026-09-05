import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const rowNextCss = readFileSync(
  join(process.cwd(), 'src/features/push-quality/PushLlmExchangeViewer.module.css'),
  'utf8',
);

describe('Push Quality row prompt Markdown table styles', () => {
  it('keeps example tables inside the saved LLM request panel', () => {
    expect(rowNextCss).toMatch(
      /\.payloadMarkdown\s+table\s*\{[^}]*width:\s*100%;[^}]*min-width:\s*0;[^}]*max-width:\s*100%;[^}]*border-collapse:\s*collapse;[^}]*table-layout:\s*fixed;/s,
    );
    expect(rowNextCss).toMatch(
      /\.payloadMarkdown\s+th,\s*\.payloadMarkdown\s+td\s*\{[^}]*vertical-align:\s*top;[^}]*overflow-wrap:\s*anywhere;/s,
    );
  });
});
