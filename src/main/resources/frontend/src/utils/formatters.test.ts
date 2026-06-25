import { describe, expect, it } from 'vitest';
import { cleanLlmResponse } from './formatters';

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
