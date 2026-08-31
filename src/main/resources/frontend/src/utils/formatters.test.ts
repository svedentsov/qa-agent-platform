import { describe, expect, it } from 'vitest';
import {
  cleanLlmResponse,
  formatCompactTableNumber,
  formatCompactTableUsd,
} from './formatters';

describe('compact table values', () => {
  it('keeps four visible digits with K, M, B and T suffixes', () => {
    expect(formatCompactTableNumber(999)).toBe('999');
    expect(formatCompactTableNumber(45_198)).toBe('45.20K');
    expect(formatCompactTableNumber(154_910)).toBe('154.9K');
    expect(formatCompactTableNumber(1_413_000)).toBe('1.413M');
    expect(formatCompactTableNumber(15_988_575)).toBe('15.99M');
    expect(formatCompactTableNumber(18_680_000_000)).toBe('18.68B');
    expect(formatCompactTableNumber(1_250_000_000_000)).toBe('1.250T');
  });

  it('promotes a rounded value to the next suffix', () => {
    expect(formatCompactTableNumber(999_999)).toBe('1.000M');
  });

  it('keeps four visible digits for USD values without changing their source', () => {
    expect(formatCompactTableUsd(0)).toBe('$0.000');
    expect(formatCompactTableUsd(0.0062)).toBe('$0.006');
    expect(formatCompactTableUsd(1)).toBe('$1.000');
    expect(formatCompactTableUsd(16.9855)).toBe('$16.99');
    expect(formatCompactTableUsd(-16.9855)).toBe('-$16.99');
    expect(formatCompactTableUsd(50_000_000)).toBe('$50.00M');
  });
});

describe('cleanLlmResponse', () => {
  it('extracts finalAnswer from a prefaced plain markdown JSON fence', () => {
    const raw = `Вот ответ в формате JSON:

\`\`\`
{
  "extractedFacts": [],
  "finalAnswer": "Retry window is 15 minutes."
}
\`\`\``;

    expect(cleanLlmResponse(raw)).toBe('Retry window is 15 minutes.');
  });

  it('extracts finalAnswer from a JSON object embedded after prose', () => {
    const raw = 'Plain Text{"extractedFacts":[],"finalAnswer":"SAFE-RAG-441"}';

    expect(cleanLlmResponse(raw)).toBe('SAFE-RAG-441');
  });

  it('extracts finalAnswer from malformed JSON without a closing string quote', () => {
    const raw = `\`\`\`json
{
  "extractedFacts": [],
  "finalAnswer": "Tax rate: 7.25%.
}
\`\`\``;

    expect(cleanLlmResponse(raw)).toBe('Tax rate: 7.25%.');
  });
});
