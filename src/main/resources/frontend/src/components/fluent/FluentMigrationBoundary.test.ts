import { readdirSync, readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

const migratedRoots = [
  'src/features/schedule',
  'src/features/agentops',
  'src/features/agents',
  'src/features/skills',
  'src/features/skill-curator',
  'src/features/agent-doctor-health',
  'src/features/agent-experience-memory',
  'src/features/agent-learning',
  'src/features/ai-agent-testing',
  'src/features/iam',
  'src/features/audit',
];

const forbiddenLegacyImport = /from\s+['"][^'"]*(?:components\/(?:Modal(?:Overlay)?|SearchInput)|components\/table\/DataTable|toggle-group\/molecules\/ToggleGroup)['"]/;

const sourceFiles = (directory: string): string[] => readdirSync(directory, { withFileTypes: true }).flatMap((entry) => {
  const path = resolve(directory, entry.name);
  if (entry.isDirectory()) return sourceFiles(path);
  return /\.(?:ts|tsx)$/.test(entry.name) && !/\.(?:test|spec)\.(?:ts|tsx)$/.test(entry.name) ? [path] : [];
});

describe('граница миграции Fluent UI', () => {
  it('не допускает новые прямые импорты legacy Modal, DataTable, SearchInput и ToggleGroup', () => {
    const violations = migratedRoots.flatMap((root) => sourceFiles(resolve(root)))
      .filter((file) => forbiddenLegacyImport.test(readFileSync(file, 'utf8')))
      .map((file) => file.replace(`${resolve('.')}\\`, ''));

    expect(violations).toEqual([]);
  });

  it('не допускает самописные modal/drawer overlays в мигрированной области', () => {
    const customOverlayPattern = /aria-modal=|role=["']dialog["']|styles\.(?:modalBackdrop|drawerOverlay|drawerBackdrop)/;
    const violations = migratedRoots.flatMap((root) => sourceFiles(resolve(root)))
      .filter((file) => customOverlayPattern.test(readFileSync(file, 'utf8')))
      .map((file) => file.replace(`${resolve('.')}\\`, ''));

    expect(violations).toEqual([]);
  });
});
