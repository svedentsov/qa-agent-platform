import {
  $convertFromMarkdownString,
  $convertToMarkdownString,
} from '@lexical/markdown';
import { createEditor } from 'lexical';
import { describe, expect, it } from 'vitest';

import { MARKDOWN_TRANSFORMERS } from '../knowledge/components/editor';
import {
  PUSH_EVALUATOR_REFERENCE_MARKDOWN_TRANSFORMER,
  PushEvaluatorReferenceMarkerNode,
} from './PushEvaluatorReferenceAttachment';

describe('PushEvaluatorReferenceMarkerNode', () => {
  it('normalizes an inline marker into an atomic block at the authored position', () => {
    const source = 'До {{reference:EDITORIAL_LEXICON}} после.';
    const transformers = [
      PUSH_EVALUATOR_REFERENCE_MARKDOWN_TRANSFORMER,
      ...MARKDOWN_TRANSFORMERS,
    ];
    const editor = createEditor({
      namespace: 'PushEvaluatorReferenceMarkerNodeTest',
      nodes: [PushEvaluatorReferenceMarkerNode],
      onError: error => { throw error; },
    });
    let exported = '';

    editor.update(() => {
      $convertFromMarkdownString(source, transformers);
      exported = $convertToMarkdownString(transformers);
    }, { discrete: true });

    expect(exported).toBe([
      'До',
      '',
      '{{reference:EDITORIAL_LEXICON}}',
      '',
      'после.',
    ].join('\n'));
  });
});
