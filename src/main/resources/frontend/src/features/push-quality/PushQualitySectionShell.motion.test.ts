import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

const source = readFileSync(
  resolve(
    process.cwd(),
    'src/features/push-quality/PushQualitySectionShell.module.css',
  ),
  'utf8',
);

describe('Push Quality navigation motion contract', () => {
  it('keeps content static and animates only navigation state for 150ms', () => {
    expect(source).not.toContain('push-quality-content-enter');
    expect(source).not.toMatch(/\.sectionBody\s*>\s*\*\s*\{[^}]*animation:/s);
    expect(source).toMatch(/transition:\s*color 150ms/s);
    expect(source).toMatch(/transition:\s*background-color 150ms/s);
  });

  it('turns navigation motion off when reduced motion is requested', () => {
    const reducedMotion = source.match(
      /@media \(prefers-reduced-motion: reduce\)\s*\{([\s\S]*)\}\s*$/,
    )?.[1] ?? '';
    expect(reducedMotion).toContain('scroll-behavior: auto');
    expect(reducedMotion.match(/transition-duration:\s*0s/g)).toHaveLength(2);
  });
});
