import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

describe('Recharts measurement layout contract', () => {
  it('keeps the persistent measurement node out of document flow', () => {
    const css = readFileSync(resolve('src/index.css'), 'utf8');
    const rule = css.match(/#recharts_measurement_span\s*\{([^}]*)\}/)?.[1] ?? '';

    expect(rule).toMatch(/position:\s*fixed\s*!important/);
    expect(rule).toMatch(/visibility:\s*hidden\s*!important/);
    expect(rule).toMatch(/pointer-events:\s*none\s*!important/);
  });
});
