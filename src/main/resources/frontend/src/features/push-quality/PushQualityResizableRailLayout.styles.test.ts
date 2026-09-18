import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const styles = readFileSync(
  join(process.cwd(), 'src/features/push-quality/PushQualityResizableRailLayout.module.css'),
  'utf8',
);

describe('PushQualityResizableRailLayout visual contract', () => {
  it('keeps the shared right rail flat without a drop shadow', () => {
    const railRule = styles.match(/\.rail\s*\{\s*display:\s*grid;([^}]*)\}/s)?.[1] ?? '';

    expect(railRule).toContain('box-shadow: none;');
    expect(railRule).not.toContain('var(--data-table-frame-left-outset-shadow)');
    expect(styles).not.toContain('box-shadow: var(--data-table-frame-left-outset-shadow);');
  });
});
