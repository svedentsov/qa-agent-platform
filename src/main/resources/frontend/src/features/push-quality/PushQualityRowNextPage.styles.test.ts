import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

const tableStyles = readFileSync(
  resolve(
    process.cwd(),
    'src/components/table/styles/Table.module.css',
  ),
  'utf8',
);

const rule = (selector: string): string => (
  tableStyles.match(new RegExp(`\\.${selector}\\s*\\{[^}]*\\}`, 's'))?.[0] ?? ''
);

describe('Push Quality row-next table style contracts', () => {
  it('left-aligns the non-LLM marker in the runs column', () => {
    const nonLlmCallsCell = rule('nonLlmIndicator');

    expect(nonLlmCallsCell).toContain('display: inline-flex');
    expect(nonLlmCallsCell).toContain('width: 100%');
    expect(nonLlmCallsCell).toContain('align-items: center');
    expect(nonLlmCallsCell).toContain('justify-content: flex-start');
    expect(nonLlmCallsCell).not.toContain('justify-content: center');
  });
});
