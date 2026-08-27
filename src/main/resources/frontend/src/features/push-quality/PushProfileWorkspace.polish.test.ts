import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

const styles = readFileSync(resolve(
  process.cwd(),
  'src/features/push-quality/PushProfileWorkspace.module.css',
), 'utf8');

describe('PushProfileWorkspace polish contracts', () => {
  it('keeps every formula group in one column regardless of the generic fieldset grid', () => {
    expect(styles).toMatch(
      /\.groupSelector\.formulaGroup\s*\{[^}]*grid-template-columns:\s*minmax\(0,\s*1fr\)/s,
    );
  });
});
