import { readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const featureRoot = join(process.cwd(), 'src', 'features', 'ai-agent-testing');

const collectFiles = (directory: string, extension: RegExp): string[] => readdirSync(directory, { withFileTypes: true })
  .flatMap((entry) => {
    const path = join(directory, entry.name);
    return entry.isDirectory() ? collectFiles(path, extension) : extension.test(entry.name) ? [path] : [];
  });

const productionSources = collectFiles(featureRoot, /\.tsx?$/)
  .filter((path) => !path.includes('.test.'));
const styleSources = collectFiles(featureRoot, /\.module\.css$/);
const readSource = (path: string) => readFileSync(path, 'utf8');
const retiredName = String.fromCharCode(102, 108, 117, 101, 110, 116);
const retiredClassPrefix = String.fromCharCode(102, 117, 105, 45);

describe('Agent testing Legacy UI contract', () => {
  it('has no retired UI package imports or local adapters', () => {
    const retiredPackage = new RegExp(`@${retiredName}ui`);
    const retiredAdapter = new RegExp(`components[\\\\/]${retiredName}`);
    const violations = productionSources.filter((path) => {
      const source = readSource(path);
      return retiredPackage.test(source) || retiredAdapter.test(source);
    });

    expect(violations).toEqual([]);
  });

  it('routes dropdowns through the shared Select primitive', () => {
    const nativeSelectPattern = new RegExp(String.fromCharCode(60) + 'select\\b');
    const nativeDropdowns = productionSources.filter((path) => nativeSelectPattern.test(readSource(path)));
    const missingOptions = productionSources.flatMap((path) => {
      const source = readSource(path);
      return [...source.matchAll(/<Select\b([\s\S]*?)\/>/g)]
        .filter((match) => !/\boptions=/.test(match[1]))
        .map((_, index) => `${path}: Select #${index + 1}`);
    });

    expect(nativeDropdowns).toEqual([]);
    expect(missingOptions).toEqual([]);
  });

  it('keeps styles independent from retired selectors and tokens', () => {
    const retiredSelector = new RegExp(`(?:${retiredClassPrefix}|${retiredName}|--color(?:Neutral|Brand|Stroke))`, 'i');
    const violations = styleSources.filter((path) => retiredSelector.test(readSource(path)));

    expect(violations).toEqual([]);
  });

  it('does not use inline styles or direct style mutation', () => {
    const violations = productionSources.filter((path) => /\bstyle=|\.style\./.test(readSource(path)));

    expect(violations).toEqual([]);
  });
});
