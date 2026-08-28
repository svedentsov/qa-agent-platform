import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

import {
  PUSH_QUALITY_CONTENT_COLUMN_PRESETS,
  PUSH_QUALITY_INPUT_COLUMN_WIDTHS,
} from './pushQualityInputColumnPresentation';

const featureFile = (fileName: string): string => readFileSync(
  resolve(process.cwd(), 'src/features/push-quality', fileName),
  'utf8',
);

const sharedWidthReference = (field: keyof typeof PUSH_QUALITY_INPUT_COLUMN_WIDTHS) => (
  `PUSH_QUALITY_INPUT_COLUMN_WIDTHS.${field}`
);

const sharedPresetReference = (
  field: keyof typeof PUSH_QUALITY_CONTENT_COLUMN_PRESETS,
) => `PUSH_QUALITY_CONTENT_COLUMN_PRESETS.${field}`;

describe('Push Quality content column widths', () => {
  it('keeps the source rows table measurements as the module defaults', () => {
    expect(PUSH_QUALITY_INPUT_COLUMN_WIDTHS).toMatchObject({
      pushTitle: '144px',
      pushText: '192px',
      insightTitle: '176px',
      insightDescription: '192px',
    });
    expect(PUSH_QUALITY_CONTENT_COLUMN_PRESETS).toMatchObject({
      pushTitle: { width: '144px', stretch: false },
      pushText: { width: '192px', stretch: false },
      insightTitle: { width: '176px', stretch: false },
      insightDescription: { width: '192px', stretch: false },
    });
  });

  it('keeps all evaluator content tracks fixed to the source rows defaults', () => {
    const source = featureFile('PushAllEvaluatorResultsTable.tsx');

    Object.keys(PUSH_QUALITY_CONTENT_COLUMN_PRESETS).forEach(field => {
      expect(source).toContain(sharedPresetReference(
        field as keyof typeof PUSH_QUALITY_CONTENT_COLUMN_PRESETS,
      ));
    });
  });

  it.each([
    {
      fileName: 'PushSourceRowsTable.tsx',
      fields: ['pushTitle', 'pushText', 'insightTitle', 'insightDescription'],
    },
    {
      fileName: 'PushDraftRowsPreviewTable.tsx',
      fields: ['pushTitle', 'pushText', 'insightTitle', 'insightDescription'],
    },
    {
      fileName: 'PushDatasetsPage.tsx',
      fields: ['pushTitle', 'pushText'],
    },
    {
      fileName: 'PushQualityRowNextWorkspace.tsx',
      fields: ['pushTitle', 'pushText'],
    },
  ] satisfies Array<{
    fileName: string;
    fields: Array<keyof typeof PUSH_QUALITY_INPUT_COLUMN_WIDTHS>;
  }>)('uses the shared defaults in $fileName', ({ fileName, fields }) => {
    const source = featureFile(fileName);

    fields.forEach(field => {
      expect(source).toContain(sharedWidthReference(field));
    });
  });
});
